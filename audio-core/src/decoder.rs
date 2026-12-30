//! Symphonia + native DSF/DFF + FFmpeg fallback audio decoder.
//!
//! All PCM formats (U8/S16/S24/U24/S32/U32/F32/F64) are normalized to stereo/multichannel
//! interleaved `f32` in `[-1.0, 1.0]` without upscaling the source sample rate or bit depth.
//! Native DSD (.dsf/.dff) decoding is implemented in pure Rust (no ffmpeg.exe required):
//! - DSF: `DSD ` / `fmt ` / `data` chunks, LSB-first bits, block-interleaved channels
//! - DFF: big-endian `FRM8` -> `DSD ` -> `FSTR`/`PROP` (`FS  `, `CHNL`, `CMPR`) + `DSD ` data, MSB-first
//! - DSD-to-PCM: full-rate 5th-order CIC (decimate by 8 bits/byte) + polyphase FIR decimator to 88.2/176.4 kHz f32 with +4 dB gain
//! - DoP v1.1 packing (`0x05`/`0xFA`) for Exclusive / Direct USB output

use std::fs::File;
use std::io::{BufReader, Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::process::{Child, ChildStdout, Command, Stdio};
use std::time::Duration;
use symphonia::core::audio::{AudioBufferRef, Signal};
use symphonia::core::codecs::{Decoder, DecoderOptions, CODEC_TYPE_NULL};
use symphonia::core::errors::Error as SymphoniaError;
use symphonia::core::formats::{FormatOptions, FormatReader, SeekMode, SeekTo};
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;
use symphonia::core::units::Time;

/// Decoded PCM sample buffer. Decoders always emit normalized `f32` frames, except DoP
/// which packs 24-bit DSD-over-PCM words into `Dop24`.
#[derive(Debug, Clone)]
pub enum PcmBuffer {
    S16(Vec<i16>),
    S24(Vec<i32>),
    S32(Vec<i32>),
    F32(Vec<f32>),
    /// 24-bit DoP words stored in the low 24 bits of each `i32` (marker byte in bits 16..23).
    Dop24(Vec<i32>),
}

impl PcmBuffer {
    pub fn len_samples(&self) -> usize {
        match self {
            Self::S16(v) => v.len(),
            Self::S24(v) => v.len(),
            Self::S32(v) => v.len(),
            Self::F32(v) => v.len(),
            Self::Dop24(v) => v.len(),
        }
    }

    pub fn is_empty(&self) -> bool {
        self.len_samples() == 0
    }
}

/// A decoded interleaved PCM frame block.
#[derive(Debug, Clone)]
pub struct PcmFrame {
    pub buffer: PcmBuffer,
    pub sample_rate_hz: u32,
    pub channels: u16,
    pub frames: usize,
    pub timestamp_ms: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DecoderBackend {
    Symphonia,
    Ffmpeg,
    DsdNative,
}

impl DecoderBackend {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Symphonia => "Symphonia",
            Self::Ffmpeg => "FFmpeg",
            Self::DsdNative => "DSD Native",
        }
    }
}

#[derive(Debug, Clone, Copy)]
pub struct DecoderSpec {
    pub sample_rate_hz: u32,
    pub channels: u16,
    pub bit_depth: u32,
    pub backend: DecoderBackend,
}

/// How DSD streams are presented to output sinks.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DsdMode {
    /// Decode 1-bit DSD to 88.2/176.4 kHz PCM (works on every sink / Shared mode).
    Pcm,
    /// Native DoP v1.1 packing for bit-perfect Exclusive / Direct USB output (stereo only).
    Dop,
}

pub struct SymphoniaDecoder {
    format: Box<dyn FormatReader>,
    decoder: Box<dyn Decoder>,
    track_id: u32,
    sample_rate_hz: u32,
    channels: u16,
    bit_depth: u32,
    decoded_frames: u64,
}

impl SymphoniaDecoder {
    pub fn open(path: &Path, start_ms: u64) -> Result<Self, String> {
        let file = File::open(path).map_err(|e| format!("Failed to open file: {e}"))?;
        let mss = MediaSourceStream::new(Box::new(file), Default::default());

        let mut hint = Hint::new();
        if let Some(ext) = path.extension().and_then(|e| e.to_str()) {
            hint.with_extension(ext);
        }

        let probed = symphonia::default::get_probe()
            .format(
                &hint,
                mss,
                &FormatOptions {
                    enable_gapless: true,
                    ..Default::default()
                },
                &MetadataOptions::default(),
            )
            .map_err(|e| format!("Symphonia probe failed: {e}"))?;

        let mut format = probed.format;
        let track = format
            .tracks()
            .iter()
            .find(|t| t.codec_params.codec != CODEC_TYPE_NULL)
            .ok_or_else(|| "No supported audio track found".to_string())?;

        let track_id = track.id;
        let codec_params = track.codec_params.clone();
        let sample_rate_hz = codec_params.sample_rate.unwrap_or(44_100);
        let channels = codec_params
            .channels
            .map(|c| c.count() as u16)
            .unwrap_or(2)
            .max(1);
        let bit_depth = codec_params.bits_per_sample.unwrap_or(16);

        let mut decoder = symphonia::default::get_codecs()
            .make(&codec_params, &DecoderOptions::default())
            .map_err(|e| format!("Symphonia codec init failed: {e}"))?;

        let mut decoded_frames = 0u64;
        if start_ms > 0 {
            let seek_res = format.seek(
                SeekMode::Accurate,
                SeekTo::Time {
                    time: Time::from(Duration::from_millis(start_ms)),
                    track_id: Some(track_id),
                },
            );
            if seek_res.is_ok() {
                decoder.reset();
                decoded_frames = (start_ms as u128 * sample_rate_hz as u128 / 1000) as u64;
            }
        }

        Ok(Self {
            format,
            decoder,
            track_id,
            sample_rate_hz,
            channels,
            bit_depth,
            decoded_frames,
        })
    }

    pub fn spec(&self) -> DecoderSpec {
        DecoderSpec {
            sample_rate_hz: self.sample_rate_hz,
            channels: self.channels,
            bit_depth: self.bit_depth,
            backend: DecoderBackend::Symphonia,
        }
    }

    pub fn seek(&mut self, position_ms: u64) -> Result<(), String> {
        self.format
            .seek(
                SeekMode::Accurate,
                SeekTo::Time {
                    time: Time::from(Duration::from_millis(position_ms)),
                    track_id: Some(self.track_id),
                },
            )
            .map_err(|e| format!("Symphonia seek failed: {e}"))?;
        self.decoder.reset();
        self.decoded_frames = (position_ms as u128 * self.sample_rate_hz as u128 / 1000) as u64;
        Ok(())
    }

    /// Reads the next decodable packet block. Damaged packets are skipped (recoverable corruption)
    /// and only a genuine end-of-stream terminates iteration.
    pub fn next_frame(&mut self) -> Result<Option<PcmFrame>, String> {
        loop {
            let packet = match self.format.next_packet() {
                Ok(packet) => packet,
                Err(SymphoniaError::IoError(ref err))
                    if err.kind() == std::io::ErrorKind::UnexpectedEof =>
                {
                    return Ok(None);
                }
                Err(SymphoniaError::ResetRequired) => {
                    self.decoder.reset();
                    continue;
                }
                Err(err) => return Err(format!("Packet read error: {err}")),
            };

            if packet.track_id() != self.track_id {
                continue;
            }

            match self.decoder.decode(&packet) {
                Ok(decoded) => {
                    let frame =
                        convert_audio_buffer(&decoded, self.sample_rate_hz, self.decoded_frames);
                    self.decoded_frames = self.decoded_frames.saturating_add(frame.frames as u64);
                    if frame.frames == 0 {
                        continue;
                    }
                    return Ok(Some(frame));
                }
                Err(SymphoniaError::DecodeError(_)) => {
                    // Recoverable corrupted packet: skip it and keep decoding.
                    continue;
                }
                Err(SymphoniaError::IoError(ref err))
                    if err.kind() == std::io::ErrorKind::UnexpectedEof =>
                {
                    return Ok(None);
                }
                Err(SymphoniaError::ResetRequired) => {
                    self.decoder.reset();
                    continue;
                }
                Err(err) => return Err(format!("Symphonia decode error: {err}")),
            }
        }
    }
}

fn convert_audio_buffer(
    audio_buf: &AudioBufferRef<'_>,
    fallback_rate: u32,
    start_frame: u64,
) -> PcmFrame {
    let spec = *audio_buf.spec();
    let sample_rate_hz = if spec.rate > 0 { spec.rate } else { fallback_rate };
    let channels = spec.channels.count().max(1) as u16;
    let frames = audio_buf.frames();
    let ch_count = channels as usize;
    let timestamp_ms = if sample_rate_hz > 0 {
        (start_frame as u128 * 1000 / sample_rate_hz as u128) as u64
    } else {
        0
    };

    let mut out = Vec::with_capacity(frames * ch_count);
    match audio_buf {
        AudioBufferRef::U8(buf) => {
            const SCALE: f32 = 1.0 / 128.0;
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push((((buf.chan(ch)[f] as f32) - 128.0) * SCALE).clamp(-1.0, 1.0));
                }
            }
        }
        AudioBufferRef::U16(buf) => {
            const SCALE: f32 = 1.0 / 32_768.0;
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push((((buf.chan(ch)[f] as f32) - 32_768.0) * SCALE).clamp(-1.0, 1.0));
                }
            }
        }
        AudioBufferRef::S8(buf) => {
            const SCALE: f32 = 1.0 / 128.0;
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(((buf.chan(ch)[f] as f32) * SCALE).clamp(-1.0, 1.0));
                }
            }
        }
        AudioBufferRef::S16(buf) => {
            const SCALE: f32 = 1.0 / 32_768.0;
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(((buf.chan(ch)[f] as f32) * SCALE).clamp(-1.0, 1.0));
                }
            }
        }
        AudioBufferRef::U24(buf) => {
            const SCALE: f32 = 1.0 / 8_388_608.0;
            for f in 0..frames {
                for ch in 0..ch_count {
                    let s = buf.chan(ch)[f].inner() as f32 - 8_388_608.0;
                    out.push((s * SCALE).clamp(-1.0, 1.0));
                }
            }
        }
        AudioBufferRef::S24(buf) => {
            const SCALE: f32 = 1.0 / 8_388_608.0;
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(((buf.chan(ch)[f].inner() as f32) * SCALE).clamp(-1.0, 1.0));
                }
            }
        }
        AudioBufferRef::U32(buf) => {
            const SCALE: f32 = 1.0 / 2_147_483_648.0;
            for f in 0..frames {
                for ch in 0..ch_count {
                    let s = buf.chan(ch)[f] as f64 - 2_147_483_648.0;
                    out.push(((s as f32) * SCALE).clamp(-1.0, 1.0));
                }
            }
        }
        AudioBufferRef::S32(buf) => {
            const SCALE: f32 = 1.0 / 2_147_483_648.0;
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(((buf.chan(ch)[f] as f32) * SCALE).clamp(-1.0, 1.0));
                }
            }
        }
        AudioBufferRef::F32(buf) => {
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(buf.chan(ch)[f].clamp(-1.0, 1.0));
                }
            }
        }
        AudioBufferRef::F64(buf) => {
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(((buf.chan(ch)[f] as f32)).clamp(-1.0, 1.0));
                }
            }
        }
    }

    PcmFrame {
        buffer: PcmBuffer::F32(out),
        sample_rate_hz,
        channels,
        frames,
        timestamp_ms,
    }
}

// ---------------------------------------------------------------------------
// Native DSD (DSF / DFF) decoder
// ---------------------------------------------------------------------------

/// Full-rate DSD bit stage: 5th-order CIC low-pass, decimating by 8 (one byte = 8 bits).
///
/// Averaging 8 bits with a plain boxcar LUT (the old approach) has only first-order
/// sinc nulls: shaped DSD ultrasonic noise around 352.8 kHz ± 20 kHz wraps around the
/// null with just ~25-30 dB of rejection and aliases straight into the audible 0-20 kHz
/// band, causing constant hiss ("sôi") on DSF/DFF playback. A 5th-order CIC with R = 8
/// raises those nulls to the 5th power, rejecting the wrapped noise by > 95 dB in the
/// audio band while costing only 5 integer adds per DSD bit (no multiplies).
/// A small sinc^5 droop (-0.27 dB at 20 kHz) is inaudible.
struct DsdBitCic {
    integ: [i32; 5],
    comb: [i32; 5],
}

impl DsdBitCic {
    /// R^ORDER for R = 8, ORDER = 5.
    const GAIN: f32 = 32_768.0;

    fn new() -> Self {
        Self {
            integ: [0; 5],
            comb: [0; 5],
        }
    }

    fn reset(&mut self) {
        self.integ = [0; 5];
        self.comb = [0; 5];
    }

    /// Feeds 8 DSD bits (one byte) in time order and returns one filtered sample.
    /// `msb_first` is true for DFF (MSB = oldest bit) and false for DSF (LSB = oldest bit).
    #[inline]
    fn push_byte(&mut self, byte: u8, msb_first: bool) -> f32 {
        for i in 0..8u32 {
            let shift = if msb_first { 7 - i } else { i };
            let bit = ((byte >> shift) & 1) as i32;
            let sample = bit * 2 - 1; // 0 -> -1.0, 1 -> +1.0
            // Wrapping two's-complement integrators; the comb section below cancels the growth.
            self.integ[0] = self.integ[0].wrapping_add(sample);
            self.integ[1] = self.integ[1].wrapping_add(self.integ[0]);
            self.integ[2] = self.integ[2].wrapping_add(self.integ[1]);
            self.integ[3] = self.integ[3].wrapping_add(self.integ[2]);
            self.integ[4] = self.integ[4].wrapping_add(self.integ[3]);
        }
        let mut d = self.integ[4];
        for c in self.comb.iter_mut() {
            let out = d.wrapping_sub(*c);
            *c = d;
            d = out;
        }
        d as f32 / Self::GAIN
    }
}

#[inline]
fn reverse_bits_u8(b: u8) -> u8 {
    b.reverse_bits()
}

/// Symmetric Blackman-Harris windowed-sinc FIR low-pass decimator (runs after the
/// bit-level CIC). Cutoff is 0.40 of the output sample rate with a transition band
/// that reaches the Blackman-Harris > 92 dB stopband by the output Nyquist (0.5).
struct CicDecimator {
    coeffs: Vec<f32>,
    delay: Vec<f32>,
    write_pos: usize,
    k: usize,
    counter: usize,
}

impl CicDecimator {
    fn new(k: usize) -> Self {
        let k = k.max(1);
        let num_taps = (k * 48).clamp(128, 256);
        let coeffs = design_blackman_harris_lpf(num_taps, 0.40 / k as f64);
        Self {
            coeffs,
            delay: vec![0.0; num_taps],
            write_pos: 0,
            k,
            counter: 0,
        }
    }

    #[inline]
    fn push(&mut self, x: f32) -> Option<f32> {
        let n = self.delay.len();
        self.delay[self.write_pos] = x;
        self.write_pos = if self.write_pos + 1 == n { 0 } else { self.write_pos + 1 };

        self.counter += 1;
        if self.counter < self.k {
            return None;
        }
        self.counter = 0;

        // Convolve newest-to-oldest across the circular delay in two contiguous slices
        // (no per-tap wrap branch), which lets the compiler vectorise the FIR loop.
        let split = self.write_pos;
        let mut acc = 0.0f32;
        for (d, c) in self.delay[..split]
            .iter()
            .rev()
            .zip(self.coeffs[..split].iter())
        {
            acc += *d * *c;
        }
        for (d, c) in self.delay[split..]
            .iter()
            .rev()
            .zip(self.coeffs[split..].iter())
        {
            acc += *d * *c;
        }
        Some(acc)
    }

    fn reset(&mut self) {
        self.delay.fill(0.0);
        self.write_pos = 0;
        self.counter = 0;
    }
}

fn design_blackman_harris_lpf(num_taps: usize, norm_cutoff: f64) -> Vec<f32> {
    let m = (num_taps - 1) as f64;
    let center = m / 2.0;
    let mut taps = Vec::with_capacity(num_taps);
    let mut sum = 0.0f64;

    for i in 0..num_taps {
        let n = i as f64;
        let x = n - center;
        let sinc = if x.abs() < 1e-9 {
            2.0 * norm_cutoff
        } else {
            (2.0 * std::f64::consts::PI * norm_cutoff * x).sin() / (std::f64::consts::PI * x)
        };
        // 4-term Blackman-Harris window (> 92 dB stopband attenuation)
        let w_arg = 2.0 * std::f64::consts::PI * n / m;
        let window = 0.35875
            - 0.48829 * w_arg.cos()
            + 0.14128 * (2.0 * w_arg).cos()
            - 0.01168 * (3.0 * w_arg).cos();
        let val = sinc * window;
        sum += val;
        taps.push(val);
    }

    let inv_sum = if sum.abs() > 1e-12 { 1.0 / sum } else { 1.0 };
    taps.into_iter().map(|v| (v * inv_sum) as f32).collect()
}

#[derive(Debug, Clone)]
enum DsdContainer {
    Dsf {
        data_offset: u64,
        block_size_per_channel: u64,
        bytes_per_channel: u64,
        data_size: u64,
    },
    Dff {
        data_offset: u64,
        bytes_per_channel: u64,
        msb_first: bool,
    },
}

pub struct DsdDecoder {
    file: File,
    container: DsdContainer,
    dsd_rate_hz: u32,
    channels: u16,
    total_bits_per_channel: u64,
    bit_pos: u64,
    mode: DsdMode,
    output_rate_hz: u32,
    cic_k: usize,
    cic: Vec<CicDecimator>,
    bit_cic: Vec<DsdBitCic>,
    frame_index_out: u64,
    channels_buf: Vec<Vec<u8>>,
    // DSF stores channels in interleaved physical blocks; this cache reads several whole
    // blocks sequentially so small DoP/PCM chunks no longer bounce the file cursor back
    // and forth between channels (and between blocks for DSD128+).
    dsf_cache_start_block: u64,
    dsf_cache_valid_blocks: usize,
    dsf_cache_blocks: usize,
    dsf_cache_raw: Vec<u8>,
}

impl DsdDecoder {
    pub fn open(path: &Path, mode: DsdMode, start_ms: u64) -> Result<Self, String> {
        let ext = path
            .extension()
            .and_then(|e| e.to_str())
            .map(|s| s.to_ascii_lowercase())
            .unwrap_or_default();
        let mut file = File::open(path).map_err(|e| format!("Failed to open DSD file: {e}"))?;

        let parsed = match ext.as_str() {
            "dsf" => parse_dsf_header(&mut file, path)?,
            "dff" => parse_dff_header(&mut file, path)?,
            _ => {
                // Sniff container magic when extension is unusual.
                let mut magic = [0u8; 4];
                file.seek(SeekFrom::Start(0))
                    .map_err(|e| format!("DSD seek failed: {e}"))?;
                file.read_exact(&mut magic)
                    .map_err(|e| format!("DSD header read failed: {e}"))?;
                if &magic == b"DSD " {
                    parse_dsf_header(&mut file, path)?
                } else if &magic == b"FRM8" {
                    parse_dff_header(&mut file, path)?
                } else {
                    return Err(format!(
                        "Unsupported DSD container for {}",
                        path.display()
                    ));
                }
            }
        };

        let ParsedDsd {
            container,
            dsd_rate_hz,
            channels,
            total_bits_per_channel,
        } = parsed;

        if dsd_rate_hz < 64_000 || channels == 0 {
            return Err(format!(
                "Invalid DSD stream: {} Hz, {} channels",
                dsd_rate_hz, channels
            ));
        }

        let (output_rate_hz, cic_k) = match mode {
            DsdMode::Pcm => {
                // DSD64 -> 88.2 kHz, DSD128+ -> 176.4 kHz (all with integer decimation).
                let target = if dsd_rate_hz >= 5_644_800 {
                    176_400u32
                } else {
                    88_200u32
                };
                let mut chosen = None;
                for cand in [target, 88_200u32] {
                    let lut_rate = dsd_rate_hz / 8;
                    if dsd_rate_hz % 8 == 0 && lut_rate % cand == 0 {
                        let k = lut_rate / cand;
                        if k >= 1 {
                            chosen = Some((cand, k as usize));
                            break;
                        }
                    }
                }
                chosen.ok_or_else(|| {
                    format!("Unsupported DSD rate for PCM conversion: {dsd_rate_hz} Hz")
                })?
            }
            DsdMode::Dop => {
                if channels != 2 {
                    return Err("DoP output requires stereo DSD content".to_string());
                }
                if dsd_rate_hz % 16 != 0 {
                    return Err(format!(
                        "Unsupported DSD rate for DoP output: {dsd_rate_hz} Hz"
                    ));
                }
                (dsd_rate_hz / 16, 1usize)
            }
        };

        let total_bits_per_channel = match container {
            DsdContainer::Dsf { bytes_per_channel, .. }
            | DsdContainer::Dff { bytes_per_channel, .. } => {
                total_bits_per_channel.min(bytes_per_channel.saturating_mul(8))
            }
        };
        if total_bits_per_channel == 0 {
            return Err("DSD stream contains no audio data".to_string());
        }

        let ch = channels as usize;
        let (dsf_cache_blocks, dsf_cache_raw) = match &container {
            DsdContainer::Dsf {
                block_size_per_channel,
                ..
            } => {
                let block_bytes = (*block_size_per_channel as usize)
                    .max(1)
                    .saturating_mul(ch);
                // Target ~256 KiB of cached DSF data, capped at 8 blocks.
                let blocks = (262_144usize / block_bytes.max(1)).clamp(1, 8);
                (blocks, vec![0u8; blocks * block_bytes])
            }
            _ => (0, Vec::new()),
        };
        let mut decoder = Self {
            file,
            container,
            dsd_rate_hz,
            channels,
            total_bits_per_channel,
            bit_pos: 0,
            mode,
            output_rate_hz,
            cic_k,
            cic: (0..ch).map(|_| CicDecimator::new(cic_k)).collect(),
            bit_cic: (0..ch).map(|_| DsdBitCic::new()).collect(),
            frame_index_out: 0,
            channels_buf: (0..ch).map(|_| Vec::new()).collect(),
            dsf_cache_start_block: 0,
            dsf_cache_valid_blocks: 0,
            dsf_cache_blocks,
            dsf_cache_raw,
        };
        if start_ms > 0 {
            decoder.seek(start_ms)?;
        }
        Ok(decoder)
    }

    pub fn spec(&self) -> DecoderSpec {
        DecoderSpec {
            sample_rate_hz: self.output_rate_hz,
            channels: self.channels,
            bit_depth: 24,
            backend: DecoderBackend::DsdNative,
        }
    }

    pub fn source_dsd_rate_hz(&self) -> u32 {
        self.dsd_rate_hz
    }

    fn group_bits(&self) -> u64 {
        match self.mode {
            DsdMode::Dop => 16,
            DsdMode::Pcm => (self.cic_k * 8) as u64,
        }
    }

    fn reset_filters(&mut self) {
        for c in self.cic.iter_mut() {
            c.reset();
        }
        for c in self.bit_cic.iter_mut() {
            c.reset();
        }
    }

    pub fn seek(&mut self, position_ms: u64) -> Result<(), String> {
        let raw_bits = (position_ms as u128 * self.dsd_rate_hz as u128 / 1000) as u64;
        let align = match self.mode {
            DsdMode::Pcm => (self.cic_k * 8) as u64,
            DsdMode::Dop => 16,
        };
        let aligned = (raw_bits / align) * align;
        let aligned = aligned.min(self.total_bits_per_channel);
        self.bit_pos = aligned;
        self.reset_filters();
        self.frame_index_out = match self.mode {
            DsdMode::Pcm => aligned / self.group_bits(),
            DsdMode::Dop => aligned / 16,
        };
        Ok(())
    }

    fn read_bytes_per_channel(&mut self, start_byte: u64, count: usize) -> Result<(), String> {
        let ch_count = self.channels as usize;
        for buf in self.channels_buf.iter_mut() {
            buf.clear();
            buf.resize(count, 0);
        }
        if count == 0 {
            return Ok(());
        }

        match self.container {
            DsdContainer::Dsf {
                block_size_per_channel,
                ..
            } => {
                let block_size = block_size_per_channel.max(1) as usize;
                let mut byte_pos = start_byte;
                let mut copied = 0usize;
                while copied < count {
                    let block = byte_pos / block_size as u64;
                    let within = (byte_pos % block_size as u64) as usize;
                    let take = (count - copied).min(block_size - within);
                    self.ensure_dsf_cache(block)?;
                    let rel_block = (block - self.dsf_cache_start_block) as usize;
                    let raw_block_base = rel_block * ch_count * block_size;
                    for (ch, buf) in self.channels_buf.iter_mut().enumerate() {
                        let off = raw_block_base + ch * block_size + within;
                        buf[copied..copied + take]
                            .copy_from_slice(&self.dsf_cache_raw[off..off + take]);
                    }
                    copied += take;
                    byte_pos += take as u64;
                }
            }
            DsdContainer::Dff { data_offset, .. } => {
                let mut raw = vec![0u8; count * ch_count];
                let off = data_offset + start_byte * ch_count as u64;
                self.file
                    .seek(SeekFrom::Start(off))
                    .map_err(|e| format!("DFF seek failed: {e}"))?;
                self.file
                    .read_exact(&mut raw)
                    .map_err(|e| format!("DFF read failed: {e}"))?;
                for (i, &b) in raw.iter().enumerate() {
                    self.channels_buf[i % ch_count][i / ch_count] = b;
                }
            }
        }
        Ok(())
    }

    /// Ensures the DSF block cache contains `first_block`, refilling it with one
    /// sequential read of up to `dsf_cache_blocks` physical blocks.
    fn ensure_dsf_cache(&mut self, first_block: u64) -> Result<(), String> {
        if self.dsf_cache_valid_blocks > 0
            && first_block >= self.dsf_cache_start_block
            && first_block - self.dsf_cache_start_block < self.dsf_cache_valid_blocks as u64
        {
            return Ok(());
        }
        let (data_offset, block_size, data_size) = match self.container {
            DsdContainer::Dsf {
                data_offset,
                block_size_per_channel,
                data_size,
                ..
            } => (data_offset, block_size_per_channel.max(1), data_size),
            _ => return Ok(()),
        };
        let ch_count = self.channels as u64;
        let block_bytes = block_size.saturating_mul(ch_count);
        let block_start_byte = first_block.saturating_mul(block_bytes);
        self.dsf_cache_start_block = first_block;
        if block_bytes == 0
            || self.dsf_cache_blocks == 0
            || block_start_byte >= data_size
            || self.dsf_cache_raw.is_empty()
        {
            self.dsf_cache_valid_blocks = 0;
            return Ok(());
        }
        let max_bytes = self.dsf_cache_raw.len() as u64;
        let to_read = (self.dsf_cache_blocks as u64)
            .saturating_mul(block_bytes)
            .min(data_size - block_start_byte)
            .min(max_bytes) as usize;
        if to_read == 0 {
            self.dsf_cache_valid_blocks = 0;
            return Ok(());
        }
        let file_off = data_offset + block_start_byte;
        self.file
            .seek(SeekFrom::Start(file_off))
            .map_err(|e| format!("DSF seek failed: {e}"))?;
        self.file
            .read_exact(&mut self.dsf_cache_raw[..to_read])
            .map_err(|e| format!("DSF read failed: {e}"))?;
        if to_read < self.dsf_cache_raw.len() {
            self.dsf_cache_raw[to_read..].fill(0);
        }
        let block_bytes_usize = block_bytes as usize;
        self.dsf_cache_valid_blocks = (to_read + block_bytes_usize - 1) / block_bytes_usize;
        Ok(())
    }

    fn next_dop_frame(&mut self) -> Result<Option<PcmFrame>, String> {
        let remaining_frames = self
            .total_bits_per_channel
            .saturating_sub(self.bit_pos)
            / 16;
        if remaining_frames == 0 {
            return Ok(None);
        }
        let frames = remaining_frames.min(1024) as usize;
        let bytes_per_ch = frames * 2;
        let start_byte = self.bit_pos / 8;
        self.read_bytes_per_channel(start_byte, bytes_per_ch)?;

        let ch = self.channels as usize;
        let mut words = Vec::with_capacity(frames * ch);
        let msb_first = matches!(
            self.container,
            DsdContainer::Dff { msb_first: true, .. }
        );
        for f in 0..frames {
            let marker: i32 = if (self.frame_index_out + f as u64) % 2 == 0 {
                0x05
            } else {
                0xFA
            };
            for c in 0..ch {
                let b0 = self.channels_buf[c][f * 2];
                let b1 = self.channels_buf[c][f * 2 + 1];
                // DoP v1.1: bits [15:0] hold 16 DSD bits MSB-first in time order
                // (earliest bit at bit 15, latest at bit 0).
                // DSF is stored LSB-first on disk -> reverse each byte.
                // DFF is stored MSB-first on disk -> keep as-is.
                let payload: u16 = if msb_first {
                    ((b0 as u16) << 8) | (b1 as u16)
                } else {
                    ((reverse_bits_u8(b0) as u16) << 8) | (reverse_bits_u8(b1) as u16)
                };
                let word = (marker << 16) | payload as i32;
                words.push(word);
            }
        }

        let ts = self.frame_index_out.saturating_mul(1000) / self.output_rate_hz.max(1) as u64;
        self.frame_index_out += frames as u64;
        self.bit_pos += (frames as u64) * 16;

        Ok(Some(PcmFrame {
            buffer: PcmBuffer::Dop24(words),
            sample_rate_hz: self.output_rate_hz,
            channels: self.channels,
            frames,
            timestamp_ms: ts,
        }))
    }

    fn next_pcm_frame(&mut self) -> Result<Option<PcmFrame>, String> {
        let group_bits = self.group_bits();
        let total_groups = self.total_bits_per_channel / group_bits;
        let group_index = self.bit_pos / group_bits;
        if group_index >= total_groups {
            return Ok(None);
        }
        let groups = (total_groups - group_index).min(1024) as usize;
        let bytes_per_ch = groups * self.cic_k;
        let start_byte = self.bit_pos / 8;
        self.read_bytes_per_channel(start_byte, bytes_per_ch)?;

        let ch = self.channels as usize;
        let mut out = vec![0.0f32; groups * ch];
        // Gain +4.08 dB compensates for DSD-to-PCM decimation loss.
        const GAIN: f32 = 1.6;
        let msb_first = matches!(
            self.container,
            DsdContainer::Dff { msb_first: true, .. }
        );
        for c in 0..ch {
            let bytes = &self.channels_buf[c];
            let mut out_frame = 0usize;
            for &b in bytes.iter() {
                // Raw 1-bit DSD -> full-rate CIC low-pass, decimated by 8 to the LUT rate.
                let filtered = self.bit_cic[c].push_byte(b, msb_first);
                if let Some(v) = self.cic[c].push(filtered) {
                    if out_frame < groups {
                        out[out_frame * ch + c] = (v * GAIN).clamp(-1.0, 1.0);
                        out_frame += 1;
                    }
                }
            }
        }

        let ts = self.frame_index_out.saturating_mul(1000) / self.output_rate_hz.max(1) as u64;
        self.frame_index_out += groups as u64;
        self.bit_pos += (groups as u64) * group_bits;

        Ok(Some(PcmFrame {
            buffer: PcmBuffer::F32(out),
            sample_rate_hz: self.output_rate_hz,
            channels: self.channels,
            frames: groups,
            timestamp_ms: ts,
        }))
    }

    pub fn next_frame(&mut self) -> Result<Option<PcmFrame>, String> {
        match self.mode {
            DsdMode::Dop => self.next_dop_frame(),
            DsdMode::Pcm => self.next_pcm_frame(),
        }
    }
}

struct ParsedDsd {
    container: DsdContainer,
    dsd_rate_hz: u32,
    channels: u16,
    total_bits_per_channel: u64,
}

fn parse_dsf_header(file: &mut File, path: &Path) -> Result<ParsedDsd, String> {
    file.seek(SeekFrom::Start(0))
        .map_err(|e| format!("DSF seek failed: {e}"))?;
    let mut dsd_chunk = [0u8; 28];
    file.read_exact(&mut dsd_chunk)
        .map_err(|_| format!("Invalid DSF file (truncated DSD chunk): {}", path.display()))?;
    if &dsd_chunk[0..4] != b"DSD " {
        return Err(format!("Invalid DSF signature for {}", path.display()));
    }
    let _dsd_chunk_size = u64::from_le_bytes(dsd_chunk[4..12].try_into().unwrap());
    let _total_file_size = u64::from_le_bytes(dsd_chunk[12..20].try_into().unwrap());
    let _metadata_ptr = u64::from_le_bytes(dsd_chunk[20..28].try_into().unwrap());

    let mut dsd_rate_hz = 0u32;
    let mut channels = 0u16;
    let mut total_bits = 0u64;
    let mut block_size = 0u32;
    let mut data_offset = 0u64;
    let mut data_size = 0u64;
    let mut found_fmt = false;
    let mut found_data = false;

    const MAX_CHUNKS: usize = 64;
    for _ in 0..MAX_CHUNKS {
        let mut hdr = [0u8; 12];
        if file.read_exact(&mut hdr).is_err() {
            break;
        }
        let id = &hdr[0..4];
        let size = u64::from_le_bytes(hdr[4..12].try_into().unwrap());
        if size < 12 {
            return Err("Invalid DSF chunk size".to_string());
        }
        match id {
            b"fmt " => {
                let body_len = (size - 12).min(1024) as usize;
                let mut body = vec![0u8; body_len];
                file.read_exact(&mut body)
                    .map_err(|e| format!("DSF fmt chunk read failed: {e}"))?;
                if body.len() < 40 {
                    return Err("Truncated DSF fmt chunk".to_string());
                }
                let format_id = u32::from_le_bytes(body[4..8].try_into().unwrap());
                if format_id != 0 {
                    return Err(format!("Unsupported DSF format id: {format_id}"));
                }
                let channel_num = u32::from_le_bytes(body[12..16].try_into().unwrap());
                let sampling_freq = u32::from_le_bytes(body[16..20].try_into().unwrap());
                let bits_per_sample = u32::from_le_bytes(body[20..24].try_into().unwrap());
                let sample_count = u64::from_le_bytes(body[24..32].try_into().unwrap());
                let block_size_per_ch = u32::from_le_bytes(body[32..36].try_into().unwrap());
                if channel_num == 0 || channel_num > 16 {
                    return Err(format!("Invalid DSF channel count: {channel_num}"));
                }
                if sampling_freq == 0 || block_size_per_ch == 0 {
                    return Err("Invalid DSF sampling frequency or block size".to_string());
                }
                channels = channel_num as u16;
                dsd_rate_hz = sampling_freq;
                block_size = block_size_per_ch;
                // 1-bit DSD: sample_count is the number of 1-bit samples per channel.
                total_bits = if bits_per_sample == 8 {
                    sample_count.saturating_mul(8)
                } else {
                    sample_count
                };
                found_fmt = true;
                let skip = (size - 12).saturating_sub(body_len as u64);
                if skip > 0 {
                    file.seek(SeekFrom::Current(skip as i64))
                        .map_err(|e| format!("DSF seek failed: {e}"))?;
                }
            }
            b"data" => {
                data_offset = file
                    .stream_position()
                    .map_err(|e| format!("DSF seek failed: {e}"))?;
                data_size = size - 12;
                found_data = true;
                break;
            }
            _ => {
                let skip = size - 12;
                file.seek(SeekFrom::Current(skip as i64))
                    .map_err(|e| format!("DSF seek failed: {e}"))?;
            }
        }
    }

    if !found_fmt || !found_data {
        return Err("DSF file is missing fmt/data chunks".to_string());
    }
    let bytes_per_channel = ((total_bits + 7) / 8).min(data_size / channels.max(1) as u64);
    if bytes_per_channel == 0 {
        return Err("DSF data chunk is empty".to_string());
    }

    Ok(ParsedDsd {
        container: DsdContainer::Dsf {
            data_offset,
            block_size_per_channel: block_size as u64,
            bytes_per_channel,
            data_size,
        },
        dsd_rate_hz,
        channels,
        total_bits_per_channel: bytes_per_channel.saturating_mul(8).min(total_bits),
    })
}

fn read_u16_be_file(f: &mut File) -> Result<u16, String> {
    let mut b = [0u8; 2];
    f.read_exact(&mut b)
        .map_err(|e| format!("DFF header read failed: {e}"))?;
    Ok(u16::from_be_bytes(b))
}

fn read_u32_be_file(f: &mut File) -> Result<u32, String> {
    let mut b = [0u8; 4];
    f.read_exact(&mut b)
        .map_err(|e| format!("DFF header read failed: {e}"))?;
    Ok(u32::from_be_bytes(b))
}

fn parse_dff_header(file: &mut File, path: &Path) -> Result<ParsedDsd, String> {
    file.seek(SeekFrom::Start(0))
        .map_err(|e| format!("DFF seek failed: {e}"))?;
    let mut hdr = [0u8; 12];
    file.read_exact(&mut hdr)
        .map_err(|_| format!("Invalid DFF file (truncated FRM8 header): {}", path.display()))?;
    if &hdr[0..4] != b"FRM8" {
        return Err(format!("Invalid DFF signature for {}", path.display()));
    }
    let _frm8_size = u64::from_be_bytes(hdr[4..12].try_into().unwrap());
    let mut form = [0u8; 4];
    file.read_exact(&mut form)
        .map_err(|e| format!("DFF form type read failed: {e}"))?;
    if &form != b"DSD " {
        return Err(format!(
            "Unsupported DFF form type '{}' (only uncompressed DSD is supported)",
            String::from_utf8_lossy(&form)
        ));
    }

    let mut dsd_rate_hz = 0u32;
    let mut channels = 0u16;
    let mut data_offset = 0u64;
    let mut data_size = 0u64;
    let mut found_data = false;
    let mut compression = String::from("DSD ");

    const MAX_CHUNKS: usize = 128;
    for _ in 0..MAX_CHUNKS {
        let mut ch_hdr = [0u8; 12];
        if file.read_exact(&mut ch_hdr).is_err() {
            break;
        }
        let id = [ch_hdr[0], ch_hdr[1], ch_hdr[2], ch_hdr[3]];
        let size = u64::from_be_bytes(ch_hdr[4..12].try_into().unwrap());
        if size < 12 {
            break;
        }
        let body_len = size - 12;
        match &id {
            b"PROP" => {
                let prop_start = file
                    .stream_position()
                    .map_err(|e| format!("DFF seek failed: {e}"))?;
                let prop_end = prop_start + body_len;
                let mut prop_form = [0u8; 4];
                if file.read_exact(&mut prop_form).is_ok() && &prop_form == b"SND " {
                    loop {
                        let pos = file
                            .stream_position()
                            .map_err(|e| format!("DFF seek failed: {e}"))?;
                        if pos + 12 > prop_end {
                            break;
                        }
                        let mut sub_hdr = [0u8; 12];
                        if file.read_exact(&mut sub_hdr).is_err() {
                            break;
                        }
                        let sub_id = [
                            sub_hdr[0], sub_hdr[1], sub_hdr[2], sub_hdr[3],
                        ];
                        let sub_size = u64::from_be_bytes(sub_hdr[4..12].try_into().unwrap());
                        if sub_size < 12 {
                            break;
                        }
                        let sub_body = sub_size - 12;
                        match &sub_id {
                            b"FS  " => {
                                if sub_body < 4 {
                                    return Err("Truncated DFF FS chunk".to_string());
                                }
                                dsd_rate_hz = read_u32_be_file(file)?;
                                let skip = sub_body.saturating_sub(4);
                                if skip > 0 {
                                    file.seek(SeekFrom::Current(skip as i64))
                                        .map_err(|e| format!("DFF seek failed: {e}"))?;
                                }
                            }
                            b"CHNL" => {
                                if sub_body < 2 {
                                    return Err("Truncated DFF CHNL chunk".to_string());
                                }
                                let ch = read_u16_be_file(file)?;
                                if ch == 0 || ch > 16 {
                                    return Err(format!("Invalid DFF channel count: {ch}"));
                                }
                                channels = ch;
                                let skip = sub_body.saturating_sub(2);
                                if skip > 0 {
                                    file.seek(SeekFrom::Current(skip as i64))
                                        .map_err(|e| format!("DFF seek failed: {e}"))?;
                                }
                            }
                            b"CMPR" => {
                                if sub_body >= 4 {
                                    let mut cc = [0u8; 4];
                                    file.read_exact(&mut cc)
                                        .map_err(|e| format!("DFF CMPR read failed: {e}"))?;
                                    compression = String::from_utf8_lossy(&cc).to_string();
                                    let skip = sub_body.saturating_sub(4);
                                    if skip > 0 {
                                        file.seek(SeekFrom::Current(skip as i64))
                                            .map_err(|e| format!("DFF seek failed: {e}"))?;
                                    }
                                } else {
                                    file.seek(SeekFrom::Current(sub_body as i64))
                                        .map_err(|e| format!("DFF seek failed: {e}"))?;
                                }
                            }
                            _ => {
                                file.seek(SeekFrom::Current(sub_body as i64))
                                    .map_err(|e| format!("DFF seek failed: {e}"))?;
                            }
                        }
                    }
                }
                let _ = prop_end;
                file.seek(SeekFrom::Start(prop_start + body_len))
                    .map_err(|e| format!("DFF seek failed: {e}"))?;
            }
            b"DSD " => {
                data_offset = file
                    .stream_position()
                    .map_err(|e| format!("DFF seek failed: {e}"))?;
                data_size = body_len;
                found_data = true;
                break;
            }
            _ => {
                file.seek(SeekFrom::Current(body_len as i64))
                    .map_err(|e| format!("DFF seek failed: {e}"))?;
            }
        }
    }

    if compression != "DSD " {
        return Err(format!(
            "Unsupported DFF compression '{}' (DST is not supported; use uncompressed DSD)",
            compression
        ));
    }
    if !found_data || dsd_rate_hz == 0 || channels == 0 {
        return Err("DFF file is missing DSD/FS/CHNL chunks".to_string());
    }

    let bytes_per_channel = (data_size / channels as u64).max(0);
    if bytes_per_channel == 0 {
        return Err("DFF DSD chunk is empty".to_string());
    }

    Ok(ParsedDsd {
        container: DsdContainer::Dff {
            data_offset,
            bytes_per_channel,
            msb_first: true,
        },
        dsd_rate_hz,
        channels,
        total_bits_per_channel: bytes_per_channel.saturating_mul(8),
    })
}

/// FFmpeg subprocess fallback decoder streaming raw 32-bit signed PCM (`s32le`) over stdout.
pub struct FfmpegDecoder {
    path: PathBuf,
    child: Child,
    stdout: BufReader<ChildStdout>,
    sample_rate_hz: u32,
    channels: u16,
    bit_depth: u32,
    decoded_frames: u64,
}

impl FfmpegDecoder {
    pub fn open(
        path: &Path,
        sample_rate_hint: u32,
        channels_hint: u16,
        bit_depth_hint: u32,
        start_ms: u64,
    ) -> Result<Self, String> {
        let mut sample_rate_hz = if sample_rate_hint > 0 {
            sample_rate_hint
        } else {
            48_000
        };
        let mut channels = if channels_hint > 0 { channels_hint } else { 2 };
        let mut bit_depth = if bit_depth_hint > 0 {
            bit_depth_hint
        } else {
            32
        };

        if sample_rate_hint == 0 {
            if let Some((sr, ch, bd)) = probe_stream_with_ffprobe(path) {
                sample_rate_hz = sr;
                channels = ch;
                if bd > 0 {
                    bit_depth = bd;
                }
            }
        }

        let mut cmd = Command::new("ffmpeg");
        cmd.args(["-v", "error", "-nostdin"]);
        if start_ms > 0 {
            let secs = format!("{:.3}", start_ms as f64 / 1000.0);
            cmd.args(["-ss", &secs]);
        }
        cmd.arg("-i")
            .arg(path)
            .args([
                "-vn",
                "-sn",
                "-dn",
                "-f",
                "s32le",
                "-acodec",
                "pcm_s32le",
                "-ar",
                &sample_rate_hz.to_string(),
                "-ac",
                &channels.to_string(),
                "pipe:1",
            ])
            .stdout(Stdio::piped())
            .stderr(Stdio::piped());

        let mut child = cmd
            .spawn()
            .map_err(|e| format!("FFmpeg fallback unavailable: {e}"))?;
        let stdout = child
            .stdout
            .take()
            .ok_or_else(|| "Failed to capture FFmpeg stdout".to_string())?;

        let decoded_frames = (start_ms as u128 * sample_rate_hz as u128 / 1000) as u64;

        Ok(Self {
            path: path.to_path_buf(),
            child,
            stdout: BufReader::new(stdout),
            sample_rate_hz,
            channels,
            bit_depth,
            decoded_frames,
        })
    }

    pub fn spec(&self) -> DecoderSpec {
        DecoderSpec {
            sample_rate_hz: self.sample_rate_hz,
            channels: self.channels,
            bit_depth: self.bit_depth,
            backend: DecoderBackend::Ffmpeg,
        }
    }

    pub fn seek(&mut self, position_ms: u64) -> Result<(), String> {
        let _ = self.child.kill();
        let _ = self.child.wait();
        let reopened = Self::open(
            &self.path,
            self.sample_rate_hz,
            self.channels,
            self.bit_depth,
            position_ms,
        )?;
        *self = reopened;
        Ok(())
    }

    pub fn next_frame(&mut self) -> Result<Option<PcmFrame>, String> {
        let target_frames = (self.sample_rate_hz as usize / 50).clamp(256, 4096);
        let ch = self.channels as usize;
        let bytes_per_frame = ch * 4;
        let max_bytes = target_frames * bytes_per_frame;
        let mut raw = vec![0u8; max_bytes];
        let mut total_read = 0usize;

        while total_read < max_bytes {
            match self.stdout.read(&mut raw[total_read..]) {
                Ok(0) => break,
                Ok(n) => total_read += n,
                Err(e) if e.kind() == std::io::ErrorKind::Interrupted => continue,
                Err(e) => return Err(format!("FFmpeg stdout read failed: {e}")),
            }
        }

        let complete_frames = total_read / bytes_per_frame;
        if complete_frames == 0 {
            return Ok(None);
        }

        let sample_count = complete_frames * ch;
        let mut samples = Vec::with_capacity(sample_count);
        for chunk in raw[..sample_count * 4].chunks_exact(4) {
            samples.push(i32::from_le_bytes([chunk[0], chunk[1], chunk[2], chunk[3]]));
        }

        let timestamp_ms = if self.sample_rate_hz > 0 {
            (self.decoded_frames as u128 * 1000 / self.sample_rate_hz as u128) as u64
        } else {
            0
        };
        self.decoded_frames = self.decoded_frames.saturating_add(complete_frames as u64);

        Ok(Some(PcmFrame {
            buffer: PcmBuffer::S32(samples),
            sample_rate_hz: self.sample_rate_hz,
            channels: self.channels,
            frames: complete_frames,
            timestamp_ms,
        }))
    }
}

impl Drop for FfmpegDecoder {
    fn drop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}

fn probe_stream_with_ffprobe(path: &Path) -> Option<(u32, u16, u32)> {
    let output = Command::new("ffprobe")
        .args([
            "-v",
            "error",
            "-select_streams",
            "a:0",
            "-show_entries",
            "stream=sample_rate,channels,bits_per_raw_sample,bits_per_sample",
            "-of",
            "default=noprint_wrappers=1",
        ])
        .arg(path)
        .output()
        .ok()?;
    if !output.status.success() {
        return None;
    }
    let text = String::from_utf8_lossy(&output.stdout);
    let mut sr = 48_000u32;
    let mut ch = 2u16;
    let mut bd = 0u32;
    for line in text.lines() {
        if let Some((k, v)) = line.split_once('=') {
            match k.trim() {
                "sample_rate" => sr = v.trim().parse().unwrap_or(48_000),
                "channels" => ch = v.trim().parse().unwrap_or(2),
                "bits_per_raw_sample" | "bits_per_sample" => {
                    if bd == 0 {
                        bd = v.trim().parse().unwrap_or(0);
                    }
                }
                _ => {}
            }
        }
    }
    Some((sr.max(8_000), ch.max(1), bd))
}

/// Hybrid decoder: native DSD for `.dsf`/`.dff`, `symphonia` with automatic `ffmpeg` fallback.
pub enum AudioDecoder {
    Symphonia(SymphoniaDecoder),
    Ffmpeg(FfmpegDecoder),
    Dsd(DsdDecoder),
}

impl AudioDecoder {
    pub fn open(
        path: &Path,
        sample_rate_hint: u32,
        channels_hint: u16,
        bit_depth_hint: u32,
        start_ms: u64,
    ) -> Result<Self, String> {
        Self::open_with_dsd(
            path,
            sample_rate_hint,
            channels_hint,
            bit_depth_hint,
            start_ms,
            DsdMode::Pcm,
        )
    }

    pub fn open_with_dsd(
        path: &Path,
        sample_rate_hint: u32,
        channels_hint: u16,
        bit_depth_hint: u32,
        start_ms: u64,
        dsd_mode: DsdMode,
    ) -> Result<Self, String> {
        let ext = path
            .extension()
            .and_then(|e| e.to_str())
            .map(|s| s.to_ascii_lowercase())
            .unwrap_or_default();

        if ext == "dsf" || ext == "dff" {
            // Native pure-Rust DSD decoding. Errors are surfaced verbatim to the UI.
            let dsd = DsdDecoder::open(path, dsd_mode, start_ms)?;
            return Ok(Self::Dsd(dsd));
        }

        // Formats not natively decoded by Symphonia 0.5 go straight to FFmpeg fallback.
        let force_ffmpeg = matches!(ext.as_str(), "ape" | "opus" | "wv");

        if !force_ffmpeg {
            match SymphoniaDecoder::open(path, start_ms) {
                Ok(sym) => return Ok(Self::Symphonia(sym)),
                Err(sym_err) => {
                    // Keep the real Symphonia error if FFmpeg also cannot open the file.
                    let ff = FfmpegDecoder::open(
                        path,
                        sample_rate_hint,
                        channels_hint,
                        bit_depth_hint,
                        start_ms,
                    )
                    .map_err(|ff_err| format!("{sym_err} | {ff_err}"))?;
                    return Ok(Self::Ffmpeg(ff));
                }
            }
        }

        let ff = FfmpegDecoder::open(
            path,
            sample_rate_hint,
            channels_hint,
            bit_depth_hint,
            start_ms,
        )?;
        Ok(Self::Ffmpeg(ff))
    }

    pub fn spec(&self) -> DecoderSpec {
        match self {
            Self::Symphonia(s) => s.spec(),
            Self::Ffmpeg(f) => f.spec(),
            Self::Dsd(d) => d.spec(),
        }
    }

    pub fn next_frame(&mut self) -> Result<Option<PcmFrame>, String> {
        match self {
            Self::Symphonia(s) => s.next_frame(),
            Self::Ffmpeg(f) => f.next_frame(),
            Self::Dsd(d) => d.next_frame(),
        }
    }

    pub fn seek(&mut self, position_ms: u64) -> Result<(), String> {
        match self {
            Self::Symphonia(s) => s.seek(position_ms),
            Self::Ffmpeg(f) => f.seek(position_ms),
            Self::Dsd(d) => d.seek(position_ms),
        }
    }

    pub fn is_dop(&self) -> bool {
        matches!(self, Self::Dsd(d) if d.mode == DsdMode::Dop)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use std::io::Write;

    fn write_test_wav(path: &Path) {
        let sample_rate: u32 = 44_100;
        let channels: u16 = 2;
        let bits: u16 = 16;
        let total_frames = 4_410usize; // 100ms
        let data_bytes = (total_frames * channels as usize * (bits / 8) as usize) as u32;

        let mut f = File::create(path).unwrap();
        f.write_all(b"RIFF").unwrap();
        f.write_all(&(36 + data_bytes).to_le_bytes()).unwrap();
        f.write_all(b"WAVEfmt ").unwrap();
        f.write_all(&16u32.to_le_bytes()).unwrap();
        f.write_all(&1u16.to_le_bytes()).unwrap();
        f.write_all(&channels.to_le_bytes()).unwrap();
        f.write_all(&sample_rate.to_le_bytes()).unwrap();
        f.write_all(&(sample_rate * channels as u32 * (bits / 8) as u32).to_le_bytes())
            .unwrap();
        f.write_all(&(channels * (bits / 8)).to_le_bytes()).unwrap();
        f.write_all(&bits.to_le_bytes()).unwrap();
        f.write_all(b"data").unwrap();
        f.write_all(&data_bytes.to_le_bytes()).unwrap();
        for i in 0..total_frames {
            let sample = (((i as f32 / 44_100.0) * 440.0 * std::f32::consts::TAU).sin() * 16_000.0)
                as i16;
            f.write_all(&sample.to_le_bytes()).unwrap();
            f.write_all(&sample.to_le_bytes()).unwrap();
        }
    }

    #[test]
    fn decodes_wav_with_symphonia_and_seeks() {
        let dir = std::env::temp_dir().join("kuroaudio_decoder_test");
        let _ = fs::create_dir_all(&dir);
        let wav_path = dir.join("sine.wav");
        write_test_wav(&wav_path);

        let mut dec = AudioDecoder::open(&wav_path, 44_100, 2, 16, 0).unwrap();
        assert_eq!(dec.spec().backend, DecoderBackend::Symphonia);
        assert_eq!(dec.spec().sample_rate_hz, 44_100);
        assert_eq!(dec.spec().channels, 2);

        let mut total_frames = 0usize;
        while let Some(frame) = dec.next_frame().unwrap() {
            total_frames += frame.frames;
        }
        assert_eq!(total_frames, 4_410);

        dec.seek(50).unwrap();
        let after_seek = dec.next_frame().unwrap();
        assert!(after_seek.is_some());

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn corrupted_file_returns_error_without_panic() {
        let dir = std::env::temp_dir().join("kuroaudio_decoder_corrupt_test");
        let _ = fs::create_dir_all(&dir);
        let bad_path = dir.join("corrupt.flac");
        fs::write(&bad_path, b"corrupted-binary-junk").unwrap();

        let res = AudioDecoder::open(&bad_path, 0, 2, 0, 0);
        if let Ok(mut dec) = res {
            // Even if FFmpeg spawns, decoding corrupted data returns Ok(None) or Err, never panics.
            let _ = dec.next_frame();
        }

        let _ = fs::remove_dir_all(&dir);
    }

    fn write_test_dsf(path: &Path, dsd_rate: u32, bits_per_channel: u64) {
        let channels: u32 = 2;
        let block_size: u32 = 4096;
        let bytes_per_channel = ((bits_per_channel + 7) / 8) as usize;
        let blocks = (bytes_per_channel + block_size as usize - 1) / block_size as usize;
        let data_bytes = (blocks * channels as usize * block_size as usize) as u64;
        let total_size = 28 + 52 + 12 + data_bytes;

        let mut f = File::create(path).unwrap();
        f.write_all(b"DSD ").unwrap();
        f.write_all(&28u64.to_le_bytes()).unwrap();
        f.write_all(&total_size.to_le_bytes()).unwrap();
        f.write_all(&0u64.to_le_bytes()).unwrap();
        // fmt chunk (52 bytes: 12 header + 40 body)
        f.write_all(b"fmt ").unwrap();
        f.write_all(&52u64.to_le_bytes()).unwrap();
        f.write_all(&1u32.to_le_bytes()).unwrap(); // version
        f.write_all(&0u32.to_le_bytes()).unwrap(); // format id
        f.write_all(&2u32.to_le_bytes()).unwrap(); // channel type stereo
        f.write_all(&channels.to_le_bytes()).unwrap();
        f.write_all(&dsd_rate.to_le_bytes()).unwrap();
        f.write_all(&1u32.to_le_bytes()).unwrap(); // bits per sample
        f.write_all(&bits_per_channel.to_le_bytes()).unwrap();
        f.write_all(&block_size.to_le_bytes()).unwrap();
        f.write_all(&0u32.to_le_bytes()).unwrap(); // reserved
        // data chunk with alternating silence pattern 0xAA/0x55
        f.write_all(b"data").unwrap();
        f.write_all(&(12 + data_bytes).to_le_bytes()).unwrap();
        for _ in 0..(blocks * block_size as usize) {
            let mut blk = vec![0xAAu8; block_size as usize];
            for (i, b) in blk.iter_mut().enumerate() {
                *b = if i % 2 == 0 { 0xAA } else { 0x55 };
            }
            f.write_all(&blk).unwrap();
            f.write_all(&blk).unwrap();
        }
    }

    #[test]
    fn decodes_native_dsf_to_pcm_and_dop() {
        let dir = std::env::temp_dir().join("kuroaudio_dsd_test");
        let _ = fs::create_dir_all(&dir);
        let dsf_path = dir.join("tone.dsf");
        let dsd_rate = 2_822_400u32;
        let bits_per_channel = dsd_rate as u64; // 1 second
        write_test_dsf(&dsf_path, dsd_rate, bits_per_channel);

        let mut pcm = AudioDecoder::open(&dsf_path, dsd_rate, 2, 1, 0).unwrap();
        assert_eq!(pcm.spec().backend, DecoderBackend::DsdNative);
        assert_eq!(pcm.spec().sample_rate_hz, 88_200);
        let mut total = 0usize;
        while let Some(frame) = pcm.next_frame().unwrap() {
            total += frame.frames;
        }
        assert_eq!(total, 88_200);

        let mut dop =
            AudioDecoder::open_with_dsd(&dsf_path, dsd_rate, 2, 1, 0, DsdMode::Dop).unwrap();
        assert_eq!(dop.spec().sample_rate_hz, 176_400);
        let first = dop.next_frame().unwrap().unwrap();
        match &first.buffer {
            PcmBuffer::Dop24(words) => {
                assert_eq!(words.len(), first.frames * 2);
                assert_eq!((words[0] >> 16) & 0xFF, 0x05);
                assert_eq!((words[first.channels as usize] >> 16) & 0xFF, 0x05);
            }
            _ => panic!("expected Dop24 buffer"),
        }
        dop.seek(500).unwrap();
        let mid = dop.next_frame().unwrap().unwrap();
        // 176_400 frames per second, marker parity at frame 88_200 (even) -> 0x05
        if let PcmBuffer::Dop24(words) = &mid.buffer {
            assert_eq!((words[0] >> 16) & 0xFF, 0x05);
        }

        let _ = fs::remove_dir_all(&dir);
    }
}
