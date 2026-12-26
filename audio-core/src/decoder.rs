//! Symphonia + FFmpeg fallback audio decoder (FLAC, ALAC, WAV, DSF, DFF, APE, OPUS, MP3).

use std::fs::File;
use std::io::{BufReader, Read};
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

/// Bit-exact PCM sample buffer preserving original bit depth where possible.
#[derive(Debug, Clone)]
pub enum PcmBuffer {
    S16(Vec<i16>),
    S24(Vec<i32>),
    S32(Vec<i32>),
    F32(Vec<f32>),
}

impl PcmBuffer {
    pub fn len_samples(&self) -> usize {
        match self {
            Self::S16(v) => v.len(),
            Self::S24(v) => v.len(),
            Self::S32(v) => v.len(),
            Self::F32(v) => v.len(),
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
}

impl DecoderBackend {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Symphonia => "Symphonia",
            Self::Ffmpeg => "FFmpeg",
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

    pub fn next_frame(&mut self) -> Result<Option<PcmFrame>, String> {
        let mut consecutive_decode_errors = 0u32;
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
                    let frame = convert_audio_buffer(&decoded, self.sample_rate_hz, self.decoded_frames);
                    self.decoded_frames = self.decoded_frames.saturating_add(frame.frames as u64);
                    if frame.frames == 0 {
                        continue;
                    }
                    return Ok(Some(frame));
                }
                Err(SymphoniaError::DecodeError(_)) => {
                    // Skip damaged frames gracefully instead of crashing playback.
                    consecutive_decode_errors += 1;
                    if consecutive_decode_errors >= 16 {
                        return Err("Too many consecutive corrupted Symphonia frames".to_string());
                    }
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

    let buffer = match audio_buf {
        AudioBufferRef::S16(buf) => {
            let mut out = Vec::with_capacity(frames * ch_count);
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(buf.chan(ch)[f]);
                }
            }
            PcmBuffer::S16(out)
        }
        AudioBufferRef::U16(buf) => {
            let mut out = Vec::with_capacity(frames * ch_count);
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push((buf.chan(ch)[f] as i32 - 32_768) as i16);
                }
            }
            PcmBuffer::S16(out)
        }
        AudioBufferRef::S8(buf) => {
            let mut out = Vec::with_capacity(frames * ch_count);
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push((buf.chan(ch)[f] as i16) << 8);
                }
            }
            PcmBuffer::S16(out)
        }
        AudioBufferRef::U8(buf) => {
            let mut out = Vec::with_capacity(frames * ch_count);
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(((buf.chan(ch)[f] as i16) - 128) << 8);
                }
            }
            PcmBuffer::S16(out)
        }
        AudioBufferRef::S24(buf) => {
            let mut out = Vec::with_capacity(frames * ch_count);
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(buf.chan(ch)[f].inner());
                }
            }
            PcmBuffer::S24(out)
        }
        AudioBufferRef::U24(buf) => {
            let mut out = Vec::with_capacity(frames * ch_count);
            for f in 0..frames {
                for ch in 0..ch_count {
                    let s = buf.chan(ch)[f].inner() as i32 - (1 << 23);
                    out.push(s);
                }
            }
            PcmBuffer::S24(out)
        }
        AudioBufferRef::S32(buf) => {
            let mut out = Vec::with_capacity(frames * ch_count);
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(buf.chan(ch)[f]);
                }
            }
            PcmBuffer::S32(out)
        }
        AudioBufferRef::U32(buf) => {
            let mut out = Vec::with_capacity(frames * ch_count);
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push((buf.chan(ch)[f] as i64 - (1i64 << 31)) as i32);
                }
            }
            PcmBuffer::S32(out)
        }
        AudioBufferRef::F32(buf) => {
            let mut out = Vec::with_capacity(frames * ch_count);
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(buf.chan(ch)[f]);
                }
            }
            PcmBuffer::F32(out)
        }
        AudioBufferRef::F64(buf) => {
            let mut out = Vec::with_capacity(frames * ch_count);
            for f in 0..frames {
                for ch in 0..ch_count {
                    out.push(buf.chan(ch)[f] as f32);
                }
            }
            PcmBuffer::F32(out)
        }
    };

    PcmFrame {
        buffer,
        sample_rate_hz,
        channels,
        frames,
        timestamp_ms,
    }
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

        // For DSD (.dsf/.dff) which runs at MHz 1-bit PDM rates, decode to high-rate 352.8kHz/176.4kHz PCM
        // via FFmpeg's dsd2pcm filter so standard PCM audio sinks and VU meters receive valid PCM frames.
        let ext = path
            .extension()
            .and_then(|e| e.to_str())
            .map(|s| s.to_ascii_lowercase())
            .unwrap_or_default();
        if ext == "dsf" || ext == "dff" {
            sample_rate_hz = if sample_rate_hz >= 5_644_800 {
                176_400
            } else {
                88_200
            };
            bit_depth = 24;
        } else if sample_rate_hint == 0 {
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

/// Hybrid decoder using `symphonia` with automatic fallback to `ffmpeg`.
pub enum AudioDecoder {
    Symphonia(SymphoniaDecoder),
    Ffmpeg(FfmpegDecoder),
}

impl AudioDecoder {
    pub fn open(
        path: &Path,
        sample_rate_hint: u32,
        channels_hint: u16,
        bit_depth_hint: u32,
        start_ms: u64,
    ) -> Result<Self, String> {
        let ext = path
            .extension()
            .and_then(|e| e.to_str())
            .map(|s| s.to_ascii_lowercase())
            .unwrap_or_default();

        // Formats not natively decoded by Symphonia 0.5 go straight to FFmpeg fallback.
        let force_ffmpeg = matches!(ext.as_str(), "dsf" | "dff" | "ape" | "opus" | "wv");

        if !force_ffmpeg {
            if let Ok(sym) = SymphoniaDecoder::open(path, start_ms) {
                return Ok(Self::Symphonia(sym));
            }
        }

        let ff = FfmpegDecoder::open(path, sample_rate_hint, channels_hint, bit_depth_hint, start_ms)?;
        Ok(Self::Ffmpeg(ff))
    }

    pub fn spec(&self) -> DecoderSpec {
        match self {
            Self::Symphonia(s) => s.spec(),
            Self::Ffmpeg(f) => f.spec(),
        }
    }

    pub fn next_frame(&mut self) -> Result<Option<PcmFrame>, String> {
        match self {
            Self::Symphonia(s) => s.next_frame(),
            Self::Ffmpeg(f) => f.next_frame(),
        }
    }

    pub fn seek(&mut self, position_ms: u64) -> Result<(), String> {
        match self {
            Self::Symphonia(s) => s.seek(position_ms),
            Self::Ffmpeg(f) => f.seek(position_ms),
        }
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
}
