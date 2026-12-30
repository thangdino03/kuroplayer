//! KuroAudio Rust Audio Core (`audio-core`).
//!
//! Provides UniFFI exports, library management, audio decoding, bit-perfect classification,
//! EQ, queue/playlist persistence and lock-free VU telemetry for the Kotlin UI.

pub mod db;
pub mod decoder;
pub mod eq;
pub mod lyrics;
pub mod metadata;
pub mod output_and;
pub mod output_win;

use crate::db::{FolderInfo, LibraryDb, PlaylistInfo, TrackInfo};
use crate::decoder::{AudioDecoder, DecoderBackend, DsdMode, FfmpegDecoder, PcmBuffer, PcmFrame};
use crate::eq::EqController;
use crate::lyrics::{LyricLine, LyricsResult};
use once_cell::sync::Lazy;
use std::collections::VecDeque;
use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicU8, Ordering};
use std::sync::Mutex;
use std::thread::{self, JoinHandle};
use std::time::Duration;

uniffi::setup_scaffolding!();

const VU_SILENCE_DB: f32 = -60.0;
const VU_ZERO_DBFS_OFFSET: f32 = 12.0; // 0 VU = -12 dBFS so 0 dBFS peaks hit +12 dB
const NO_PENDING_SEEK: u64 = u64::MAX;

/// Error type exported over UniFFI to Kotlin.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum AudioEngineError {
    #[error("Library database not initialized")]
    LibraryNotInitialized,
    #[error("I/O error: {detail}")]
    IoError { detail: String },
    #[error("Decode error: {detail}")]
    DecodeError { detail: String },
    #[error("Invalid argument: {detail}")]
    InvalidArgument { detail: String },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum PlaybackStatus {
    Stopped = 0,
    Playing = 1,
    Paused = 2,
}

impl PlaybackStatus {
    fn from_u8(v: u8) -> Self {
        match v {
            1 => Self::Playing,
            2 => Self::Paused,
            _ => Self::Stopped,
        }
    }
}

/// Four-level Bit-Perfect badge state exposed to the UI.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum BitPerfectLevel {
    /// Red: Hi-Res (>=24-bit & >=88.2 kHz) or native DSD/DoP over Exclusive/Direct USB,
    /// volume locked at 100%, EQ/DSP bypassed.
    Max,
    /// Green: 16-bit or 24-bit 44.1-48 kHz lossless, exclusive matched rate, unmodified.
    Normal,
    /// Blue: lossless/Hi-Res/DSD via Shared mixer, DSD-to-PCM, resampled, EQ enabled, volume < 100%.
    Low,
    /// Gray: lossy codec, stopped, or error.
    None,
}

/// Output device descriptor (Windows render endpoints, Android AAudio/USB DAC).
#[derive(Debug, Clone, uniffi::Record)]
pub struct OutputDeviceDescriptor {
    pub id: String,
    pub name: String,
    pub is_default: bool,
    pub is_usb_dac: bool,
    pub is_exclusive_capable: bool,
}

/// Runtime output configuration shared with the platform sinks.
#[derive(Debug, Clone)]
pub struct OutputConfig {
    pub device_id: String,
    pub exclusive: bool,
    pub buffer_preset: String,
}

/// Output settings exposed to the Settings screen.
#[derive(Debug, Clone, uniffi::Record)]
pub struct OutputSettings {
    pub device_id: String,
    pub exclusive: bool,
    pub buffer_preset: String,
    pub dsd_mode: String,
    pub lock_volume_100: bool,
}

/// EQ state exposed to the Settings / EQ panels.
#[derive(Debug, Clone, uniffi::Record)]
pub struct EqState {
    pub enabled: bool,
    pub preset: String,
    pub gains: Vec<f32>,
    pub presets: Vec<String>,
    pub band_freqs: Vec<f32>,
}

/// Snapshot of current playback state for the UI.
#[derive(Debug, Clone, uniffi::Record)]
pub struct PlaybackState {
    pub status: PlaybackStatus,
    pub current_track: Option<TrackInfo>,
    pub position_ms: u64,
    pub duration_ms: u64,
    pub decoder_backend: String,
    pub bit_perfect: bool,
    pub bit_perfect_level: BitPerfectLevel,
    pub signal_path: String,
    /// True when the track reached its natural end (for auto-advance).
    pub ended: bool,
}

/// Active audio output device capabilities used for bit-perfect verification.
#[derive(Debug, Clone)]
pub struct OutputDeviceInfo {
    pub device_name: String,
    pub is_exclusive_or_direct: bool,
    pub sample_rate_hz: u32,
    pub bit_depth: u32,
    pub is_usb_dac: bool,
    pub is_dop: bool,
}

impl Default for OutputDeviceInfo {
    fn default() -> Self {
        Self {
            device_name: "Idle".to_string(),
            is_exclusive_or_direct: false,
            sample_rate_hz: 0,
            bit_depth: 0,
            is_usb_dac: false,
            is_dop: false,
        }
    }
}

/// Lock-free stereo Peak dB snapshot for the LED VU Meter.
///
/// `left_peak_db` / `right_peak_db` are the only values the UI consumes (VU dB,
/// 0 VU = -12 dBFS so 0 dBFS peaks reach +12 dB). The legacy `*_rms_db` fields
/// mirror the peak values so the UniFFI signature stays unchanged.
#[derive(Debug, Clone, Copy, uniffi::Record)]
pub struct VuLevels {
    pub left_rms_db: f32,
    pub right_rms_db: f32,
    pub left_peak_db: f32,
    pub right_peak_db: f32,
}

/// Non-intrusive lock-free VU meter.
///
/// The audio thread folds the absolute peak of each stereo channel per short
/// sub-block (~10 ms) into `pending_*_peak` (linear amplitude bits, merged with
/// an atomic max). Every UI poll (`snapshot`) atomically swaps those accumulators
/// back to zero, so a returned level only reflects audio written since the
/// previous poll: no Rust-side smoothing, no held/stale value and no swallowed
/// transient.
pub struct LockFreeVuMeter {
    pending_left_peak: AtomicU32,
    pending_right_peak: AtomicU32,
    left_rms_db: AtomicU32,
    right_rms_db: AtomicU32,
    left_peak_db: AtomicU32,
    right_peak_db: AtomicU32,
}

impl LockFreeVuMeter {
    /// ~10 ms of audio at 44.1 kHz; each channel peak is folded per sub-block.
    const SUB_BLOCK_FRAMES: usize = 441;
    const ZERO_AMP_BITS: u32 = 0;

    pub const fn new() -> Self {
        let silence = VU_SILENCE_DB.to_bits();
        Self {
            pending_left_peak: AtomicU32::new(Self::ZERO_AMP_BITS),
            pending_right_peak: AtomicU32::new(Self::ZERO_AMP_BITS),
            left_rms_db: AtomicU32::new(silence),
            right_rms_db: AtomicU32::new(silence),
            left_peak_db: AtomicU32::new(silence),
            right_peak_db: AtomicU32::new(silence),
        }
    }

    pub fn reset(&self) {
        let silence = VU_SILENCE_DB.to_bits();
        self.pending_left_peak.store(Self::ZERO_AMP_BITS, Ordering::Relaxed);
        self.pending_right_peak.store(Self::ZERO_AMP_BITS, Ordering::Relaxed);
        self.left_rms_db.store(silence, Ordering::Relaxed);
        self.right_rms_db.store(silence, Ordering::Relaxed);
        self.left_peak_db.store(silence, Ordering::Relaxed);
        self.right_peak_db.store(silence, Ordering::Relaxed);
    }

    /// Non-negative finite f32 amplitudes keep the same order as their IEEE-754
    /// bit patterns, so an unsigned atomic max is a numeric max.
    fn fold_peak(slot: &AtomicU32, amplitude: f32) {
        if amplitude.is_finite() && amplitude > 0.0 {
            slot.fetch_max(amplitude.to_bits(), Ordering::Relaxed);
        }
    }

    /// Takes the peak accumulated since the previous poll and resets the slot.
    fn take_pending(slot: &AtomicU32) -> f32 {
        let bits = slot.swap(Self::ZERO_AMP_BITS, Ordering::AcqRel);
        let amp = f32::from_bits(bits);
        if amp.is_finite() && amp > 0.0 {
            amp
        } else {
            0.0
        }
    }

    /// Reads L/R Peak dB from `&PcmFrame` without modifying a single bit of PCM data.
    pub fn tap_pcm(&self, frame: &PcmFrame) {
        if frame.frames == 0 || frame.channels == 0 {
            self.reset();
            return;
        }
        let ch = frame.channels as usize;
        match &frame.buffer {
            PcmBuffer::F32(samples) => self.tap_f32(samples, ch, frame.frames),
            PcmBuffer::S16(samples) => {
                let converted: Vec<f32> = samples.iter().map(|s| *s as f32 / 32_768.0).collect();
                self.tap_f32(&converted, ch, frame.frames);
            }
            PcmBuffer::S24(samples) => {
                let converted: Vec<f32> = samples.iter().map(|s| *s as f32 / 8_388_608.0).collect();
                self.tap_f32(&converted, ch, frame.frames);
            }
            PcmBuffer::S32(samples) => {
                let converted: Vec<f32> =
                    samples.iter().map(|s| *s as f32 / 2_147_483_648.0).collect();
                self.tap_f32(&converted, ch, frame.frames);
            }
            PcmBuffer::Dop24(_) => self.reset(),
        }
    }

    /// Folds stereo `f32` frames into lock-free peak atomics in ~10 ms sub-blocks.
    pub fn tap_f32(&self, samples: &[f32], channels: usize, frames: usize) {
        if frames == 0 || channels == 0 || samples.len() < frames * channels {
            return;
        }
        let ch = channels;
        let mut start = 0usize;
        while start < frames {
            let end = (start + Self::SUB_BLOCK_FRAMES).min(frames);
            let mut peak_l = 0.0f32;
            let mut peak_r = 0.0f32;
            for f in start..end {
                let base = f * ch;
                let al = samples[base].abs();
                let ar = if ch > 1 { samples[base + 1].abs() } else { al };
                if al > peak_l {
                    peak_l = al;
                }
                if ar > peak_r {
                    peak_r = ar;
                }
            }
            Self::fold_peak(&self.pending_left_peak, peak_l);
            Self::fold_peak(&self.pending_right_peak, peak_r);
            start = end;
        }
    }

    /// Folds DoP frames (low 16 bits = DSD payload centered on 32768) into the same
    /// peak atomics so the VU meter also reacts to native DSD/DoP playback.
    pub fn tap_dop(&self, words: &[i32], channels: usize, frames: usize) {
        if frames == 0 || channels == 0 || words.len() < frames * channels {
            return;
        }
        let ch = channels;
        let mut start = 0usize;
        while start < frames {
            let end = (start + Self::SUB_BLOCK_FRAMES).min(frames);
            let mut peak_l = 0.0f32;
            let mut peak_r = 0.0f32;
            for f in start..end {
                let base = f * ch;
                let al = (((words[base] & 0xFFFF) as f32) - 32_768.0).abs() / 32_768.0;
                let ar = if ch > 1 {
                    (((words[base + 1] & 0xFFFF) as f32) - 32_768.0).abs() / 32_768.0
                } else {
                    al
                };
                if al > peak_l {
                    peak_l = al;
                }
                if ar > peak_r {
                    peak_r = ar;
                }
            }
            Self::fold_peak(&self.pending_left_peak, peak_l);
            Self::fold_peak(&self.pending_right_peak, peak_r);
            start = end;
        }
    }

    /// Drains and resets the pending peaks on every UI poll (one call ~ one frame).
    pub fn snapshot(&self) -> VuLevels {
        let left_peak = Self::take_pending(&self.pending_left_peak);
        let right_peak = Self::take_pending(&self.pending_right_peak);
        let left_db = linear_to_vu_db(left_peak).clamp(-30.0, 12.0);
        let right_db = linear_to_vu_db(right_peak).clamp(-30.0, 12.0);
        let l_bits = left_db.to_bits();
        let r_bits = right_db.to_bits();
        // Peak fields are authoritative; legacy RMS fields mirror them.
        self.left_peak_db.store(l_bits, Ordering::Relaxed);
        self.right_peak_db.store(r_bits, Ordering::Relaxed);
        self.left_rms_db.store(l_bits, Ordering::Relaxed);
        self.right_rms_db.store(r_bits, Ordering::Relaxed);
        VuLevels {
            left_rms_db: left_db,
            right_rms_db: right_db,
            left_peak_db: left_db,
            right_peak_db: right_db,
        }
    }
}

fn linear_to_vu_db(amplitude: f32) -> f32 {
    if !amplitude.is_finite() || amplitude <= 1e-6 {
        return VU_SILENCE_DB;
    }
    let dbfs = 20.0 * amplitude.log10();
    (dbfs + VU_ZERO_DBFS_OFFSET).clamp(VU_SILENCE_DB, 12.0)
}

struct PlaybackShared {
    status: AtomicU8,
    position_ms: AtomicU64,
    duration_ms: AtomicU64,
    stop_requested: AtomicBool,
    paused: AtomicBool,
    pending_seek_ms: AtomicU64,
    ended: AtomicBool,
    eq_enabled: AtomicBool,
    replay_gain_enabled: AtomicBool,
    digital_volume_percent: AtomicU8,
    prefer_exclusive: AtomicBool,
    dsd_dop: AtomicBool,
    lock_volume_100: AtomicBool,
    output_device_id: Mutex<String>,
    buffer_preset: Mutex<String>,
    eq: Mutex<EqController>,
    current_track: Mutex<Option<TrackInfo>>,
    decoder_backend: Mutex<String>,
    output_info: Mutex<OutputDeviceInfo>,
    #[cfg(target_os = "android")]
    android_usb_dac: Mutex<Option<output_and::UsbDacConfig>>,
    worker: Mutex<Option<JoinHandle<()>>>,
}

impl PlaybackShared {
    fn new() -> Self {
        Self {
            status: AtomicU8::new(PlaybackStatus::Stopped as u8),
            position_ms: AtomicU64::new(0),
            duration_ms: AtomicU64::new(0),
            stop_requested: AtomicBool::new(false),
            paused: AtomicBool::new(false),
            pending_seek_ms: AtomicU64::new(NO_PENDING_SEEK),
            ended: AtomicBool::new(false),
            eq_enabled: AtomicBool::new(false),
            replay_gain_enabled: AtomicBool::new(false),
            digital_volume_percent: AtomicU8::new(100),
            prefer_exclusive: AtomicBool::new(true),
            dsd_dop: AtomicBool::new(false),
            lock_volume_100: AtomicBool::new(false),
            output_device_id: Mutex::new(String::new()),
            buffer_preset: Mutex::new("Medium".to_string()),
            eq: Mutex::new(EqController::new()),
            current_track: Mutex::new(None),
            decoder_backend: Mutex::new("Idle".to_string()),
            output_info: Mutex::new(OutputDeviceInfo::default()),
            #[cfg(target_os = "android")]
            android_usb_dac: Mutex::new(None),
            worker: Mutex::new(None),
        }
    }

    fn output_config(&self) -> OutputConfig {
        OutputConfig {
            device_id: self
                .output_device_id
                .lock()
                .unwrap_or_else(|e| e.into_inner())
                .clone(),
            exclusive: self.prefer_exclusive.load(Ordering::Relaxed),
            buffer_preset: self
                .buffer_preset
                .lock()
                .unwrap_or_else(|e| e.into_inner())
                .clone(),
        }
    }

    fn effective_volume(&self) -> u8 {
        if self.lock_volume_100.load(Ordering::Relaxed) {
            100
        } else {
            self.digital_volume_percent.load(Ordering::Relaxed)
        }
    }
}

enum PlatformSink {
    #[cfg(windows)]
    Wasapi(output_win::WasapiOutput),
    #[cfg(target_os = "android")]
    Android(output_and::AndroidOutput),
    Null(OutputDeviceInfo),
}

impl PlatformSink {
    fn open(config: &OutputConfig, sample_rate_hz: u32, _channels: u16, bit_depth: u32) -> Self {
        #[cfg(windows)]
        {
            if let Ok(wasapi) =
                output_win::WasapiOutput::open(config, sample_rate_hz, _channels, bit_depth, config.exclusive)
            {
                return Self::Wasapi(wasapi);
            }
            if config.exclusive {
                let mut shared_cfg = config.clone();
                shared_cfg.exclusive = false;
                if let Ok(wasapi) = output_win::WasapiOutput::open(
                    &shared_cfg,
                    sample_rate_hz,
                    _channels,
                    bit_depth,
                    false,
                ) {
                    return Self::Wasapi(wasapi);
                }
            }
        }
        #[cfg(target_os = "android")]
        {
            let usb_cfg = PLAYBACK
                .android_usb_dac
                .lock()
                .unwrap_or_else(|e| e.into_inner())
                .clone();
            if let Ok(and_out) =
                output_and::AndroidOutput::open(usb_cfg, config, sample_rate_hz, _channels, bit_depth)
            {
                return Self::Android(and_out);
            }
        }
        let _ = config;
        Self::Null(OutputDeviceInfo {
            device_name: "Software Paced".to_string(),
            is_exclusive_or_direct: false,
            sample_rate_hz,
            bit_depth,
            is_usb_dac: false,
            is_dop: false,
        })
    }

    fn output_info(&self) -> OutputDeviceInfo {
        match self {
            #[cfg(windows)]
            Self::Wasapi(w) => w.output_info(),
            #[cfg(target_os = "android")]
            Self::Android(a) => a.output_info(),
            Self::Null(info) => info.clone(),
        }
    }

    fn supports_dop(&self) -> bool {
        match self {
            #[cfg(windows)]
            Self::Wasapi(w) => w.supports_dop(),
            #[cfg(target_os = "android")]
            Self::Android(a) => a.supports_dop(),
            Self::Null(_) => false,
        }
    }

    fn write_pcm_f32(
        &mut self,
        _samples: &[f32],
        _channels: u16,
        _rate: u32,
        frames: usize,
    ) -> Result<usize, String> {
        match self {
            #[cfg(windows)]
            Self::Wasapi(w) => w.write_pcm_f32(_samples, _channels, _rate, frames),
            #[cfg(target_os = "android")]
            Self::Android(a) => a.write_pcm_f32(_samples, _channels, _rate, frames),
            Self::Null(info) => {
                let ms = ((frames as u64 * 1000) / info.sample_rate_hz.max(1) as u64).clamp(1, 30);
                thread::sleep(Duration::from_millis(ms));
                Ok(frames)
            }
        }
    }

    fn write_dop(&mut self, _words: &[i32], _channels: u16, frames: usize) -> Result<usize, String> {
        match self {
            #[cfg(windows)]
            Self::Wasapi(w) => w.write_dop(_words, _channels, frames),
            #[cfg(target_os = "android")]
            Self::Android(a) => a.write_dop(_words, _channels, frames),
            Self::Null(_) => Ok(frames),
        }
    }

    fn outstanding_frames(&self, _src_rate: u32) -> f64 {
        match self {
            #[cfg(windows)]
            Self::Wasapi(w) => w.outstanding_frames(_src_rate),
            #[cfg(target_os = "android")]
            Self::Android(a) => a.outstanding_frames(_src_rate),
            Self::Null(_) => 0.0,
        }
    }

    fn flush(&mut self) {
        match self {
            #[cfg(windows)]
            Self::Wasapi(w) => w.flush(),
            #[cfg(target_os = "android")]
            Self::Android(a) => a.flush(),
            Self::Null(_) => {}
        }
    }

    fn stop(&mut self) {
        match self {
            #[cfg(windows)]
            Self::Wasapi(w) => w.stop(),
            #[cfg(target_os = "android")]
            Self::Android(a) => a.stop(),
            Self::Null(_) => {}
        }
    }
}

fn format_sample_rate_khz(hz: u32) -> String {
    if hz == 0 {
        return "?kHz".to_string();
    }
    if hz % 1000 == 0 {
        format!("{}kHz", hz / 1000)
    } else {
        format!("{:.1}kHz", hz as f64 / 1000.0)
    }
}

fn pcm_buffer_to_f32(buffer: &PcmBuffer) -> Vec<f32> {
    match buffer {
        PcmBuffer::F32(v) => v.iter().map(|s| s.clamp(-1.0, 1.0)).collect(),
        PcmBuffer::S16(v) => v.iter().map(|s| (*s as f32 / 32_768.0).clamp(-1.0, 1.0)).collect(),
        PcmBuffer::S24(v) => v
            .iter()
            .map(|s| (*s as f32 / 8_388_608.0).clamp(-1.0, 1.0))
            .collect(),
        PcmBuffer::S32(v) => v
            .iter()
            .map(|s| (*s as f32 / 2_147_483_648.0).clamp(-1.0, 1.0))
            .collect(),
        PcmBuffer::Dop24(_) => Vec::new(),
    }
}

fn advance_fade(mut g: f32, target: f32, step: f32, frames: usize) -> f32 {
    for _ in 0..frames {
        if g < target {
            g = (g + step).min(target);
        } else if g > target {
            g = (g - step).max(target);
        }
    }
    g
}

fn write_faded(
    sink: &mut PlatformSink,
    samples: &[f32],
    channels: usize,
    rate: u32,
    gain: &mut f32,
    target: f32,
    step: f32,
) -> Result<usize, String> {
    let mut faded = Vec::with_capacity(samples.len());
    let mut g = *gain;
    let frames = samples.len() / channels.max(1);
    for f in 0..frames {
        for c in 0..channels {
            faded.push(samples[f * channels + c] * g);
        }
        if g < target {
            g = (g + step).min(target);
        } else if g > target {
            g = (g - step).max(target);
        }
    }
    let consumed = sink.write_pcm_f32(&faded, channels as u16, rate, frames)?;
    *gain = advance_fade(*gain, target, step, consumed);
    Ok(consumed)
}

/// Writes a short fade-out block from the ring buffer (5-10 ms ramp), used on Pause/Stop/Seek.
fn fade_out_ring(
    sink: &mut PlatformSink,
    ring: &mut VecDeque<f32>,
    channels: usize,
    rate: u32,
    gain: &mut f32,
    ramp_ms: u32,
) {
    if *gain <= 0.0 {
        return;
    }
    let ramp_frames = ((rate as u64 * ramp_ms as u64) / 1000).max(16) as usize;
    let step = 1.0 / ramp_frames as f32;
    let mut remaining = ramp_frames;
    while remaining > 0 && *gain > 0.0 {
        let avail = ring.len() / channels;
        if avail == 0 {
            break;
        }
        let chunk = avail.min(remaining).min(512);
        ring.make_contiguous();
        let slice = &ring.as_slices().0[..chunk * channels];
        match write_faded(sink, slice, channels, rate, gain, 0.0, step) {
            Ok(0) => break,
            Ok(n) => {
                ring.drain(..n * channels);
                remaining -= n;
            }
            Err(_) => break,
        }
    }
    *gain = 0.0;
}

static LIBRARY_DB: Lazy<Mutex<Option<LibraryDb>>> = Lazy::new(|| Mutex::new(None));
static VU_METER: Lazy<LockFreeVuMeter> = Lazy::new(LockFreeVuMeter::new);
static PLAYBACK: Lazy<PlaybackShared> = Lazy::new(PlaybackShared::new);
static RUST_LOG_PATH: Lazy<Mutex<Option<std::path::PathBuf>>> = Lazy::new(|| Mutex::new(None));
static PANIC_HOOK_INIT: std::sync::Once = std::sync::Once::new();

fn install_rust_panic_hook(db_path: &Path) {
    let log_path = db_path
        .parent()
        .unwrap_or_else(|| Path::new("."))
        .join("kuroaudio_rust.log");
    {
        let mut guard = RUST_LOG_PATH.lock().unwrap_or_else(|e| e.into_inner());
        *guard = Some(log_path);
    }
    PANIC_HOOK_INIT.call_once(|| {
        std::panic::set_hook(Box::new(|info| {
            let msg = format!("[RUST PANIC] {info}\n");
            if let Some(path) = RUST_LOG_PATH
                .lock()
                .ok()
                .and_then(|g| g.clone())
            {
                let _ = std::fs::OpenOptions::new()
                    .create(true)
                    .append(true)
                    .open(path)
                    .and_then(|mut f| std::io::Write::write_all(&mut f, msg.as_bytes()));
            }
        }));
    });
}

/// Returns the current engine status string for verifying the Rust <-> Kotlin UniFFI bridge.
#[uniffi::export]
pub fn get_engine_status() -> String {
    "KuroAudio Engine Ready".to_string()
}

/// Opens/initializes the SQLite library database so cached folders & tracks load immediately.
#[uniffi::export]
pub fn init_library(db_path: String) -> Result<(), AudioEngineError> {
    let path = Path::new(&db_path);
    install_rust_panic_hook(path);
    let db = LibraryDb::open(path)
        .map_err(|detail| AudioEngineError::IoError { detail })?;
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    *guard = Some(db);
    Ok(())
}

#[uniffi::export]
pub fn scan_folder(folder_path: String) -> Result<Vec<TrackInfo>, AudioEngineError> {
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_mut()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.scan_folder(Path::new(&folder_path))
        .map_err(|detail| AudioEngineError::IoError { detail })
}

#[uniffi::export]
pub fn remove_folder(folder_path: String) -> Result<(), AudioEngineError> {
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_mut()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.remove_folder(Path::new(&folder_path))
        .map_err(|detail| AudioEngineError::IoError { detail })
}

#[uniffi::export]
pub fn get_folders() -> Result<Vec<FolderInfo>, AudioEngineError> {
    let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_ref()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.get_folders()
        .map_err(|detail| AudioEngineError::IoError { detail })
}

#[uniffi::export]
pub fn get_library_tracks() -> Result<Vec<TrackInfo>, AudioEngineError> {
    let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_ref()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.get_all_tracks()
        .map_err(|detail| AudioEngineError::IoError { detail })
}

#[uniffi::export]
pub fn get_track_cover_art(track_path: String) -> Option<Vec<u8>> {
    metadata::read_cover_art(Path::new(&track_path))
}

// ---------------------------------------------------------------------------
// Settings key/value persistence
// ---------------------------------------------------------------------------

#[uniffi::export]
pub fn get_setting(key: String) -> Result<Option<String>, AudioEngineError> {
    let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_ref()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.get_setting(&key)
        .map_err(|detail| AudioEngineError::IoError { detail })
}

#[uniffi::export]
pub fn set_setting(key: String, value: String) -> Result<(), AudioEngineError> {
    let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_ref()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.set_setting(&key, &value)
        .map_err(|detail| AudioEngineError::IoError { detail })
}

// ---------------------------------------------------------------------------
// Queue & Playlist persistence
// ---------------------------------------------------------------------------

fn resolve_queue_tracks(db: &LibraryDb, paths: &[String]) -> Vec<TrackInfo> {
    let mut out = Vec::with_capacity(paths.len());
    for p in paths {
        if let Ok(Some(track)) = db.get_track_by_path(p) {
            out.push(track);
        } else if Path::new(p).is_file() {
            if let Ok(meta) = metadata::read_metadata(Path::new(p)) {
                out.push(TrackInfo {
                    id: 0,
                    path: meta.path,
                    title: meta.title,
                    artist: meta.artist,
                    album: meta.album,
                    duration_ms: meta.duration_ms,
                    bit_depth: meta.bit_depth,
                    sample_rate_hz: meta.sample_rate_hz,
                    bitrate_kbps: meta.bitrate_kbps,
                    channels: meta.channels,
                    format: meta.format,
                    quality_tier: meta.quality_tier,
                    has_cover: meta.has_cover,
                    date_added_ms: 0,
                });
            }
        }
    }
    out
}

#[uniffi::export]
pub fn get_queue() -> Result<Vec<TrackInfo>, AudioEngineError> {
    let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_ref()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    let paths = db
        .get_queue_paths()
        .map_err(|detail| AudioEngineError::IoError { detail })?;
    Ok(resolve_queue_tracks(db, &paths))
}

#[uniffi::export]
pub fn set_queue(track_paths: Vec<String>) -> Result<(), AudioEngineError> {
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_mut()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.set_queue_paths(&track_paths)
        .map_err(|detail| AudioEngineError::IoError { detail })
}

#[uniffi::export]
pub fn add_to_queue(track_path: String) -> Result<(), AudioEngineError> {
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_mut()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    let mut paths = db
        .get_queue_paths()
        .map_err(|detail| AudioEngineError::IoError { detail })?;
    paths.push(track_path);
    db.set_queue_paths(&paths)
        .map_err(|detail| AudioEngineError::IoError { detail })
}

#[uniffi::export]
pub fn remove_from_queue(track_path: String) -> Result<(), AudioEngineError> {
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_mut()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    let mut paths = db
        .get_queue_paths()
        .map_err(|detail| AudioEngineError::IoError { detail })?;
    if let Some(pos) = paths.iter().position(|p| p == &track_path) {
        paths.remove(pos);
    }
    db.set_queue_paths(&paths)
        .map_err(|detail| AudioEngineError::IoError { detail })
}

#[uniffi::export]
pub fn get_playlists() -> Result<Vec<PlaylistInfo>, AudioEngineError> {
    let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_ref()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.get_playlists()
        .map_err(|detail| AudioEngineError::IoError { detail })
}

#[uniffi::export]
pub fn create_playlist(name: String) -> Result<PlaylistInfo, AudioEngineError> {
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_mut()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.create_playlist(&name)
        .map_err(|detail| AudioEngineError::InvalidArgument { detail })
}

#[uniffi::export]
pub fn delete_playlist(playlist_id: i64) -> Result<(), AudioEngineError> {
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_mut()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.delete_playlist(playlist_id)
        .map_err(|detail| AudioEngineError::IoError { detail })
}

#[uniffi::export]
pub fn add_to_playlist(playlist_id: i64, track_path: String) -> Result<(), AudioEngineError> {
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_mut()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.add_to_playlist(playlist_id, &track_path)
        .map_err(|detail| AudioEngineError::InvalidArgument { detail })
}

#[uniffi::export]
pub fn get_playlist_tracks(playlist_id: i64) -> Result<Vec<TrackInfo>, AudioEngineError> {
    let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_ref()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.get_playlist_tracks(playlist_id)
        .map_err(|detail| AudioEngineError::IoError { detail })
}

// ---------------------------------------------------------------------------
// Output / EQ configuration
// ---------------------------------------------------------------------------

#[uniffi::export]
pub fn get_output_devices() -> Vec<OutputDeviceDescriptor> {
    #[cfg(windows)]
    {
        output_win::list_output_devices()
    }
    #[cfg(target_os = "android")]
    {
        let name = PLAYBACK
            .android_usb_dac
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .as_ref()
            .map(|c| c.device_name.clone());
        output_and::list_output_devices(name.as_deref())
    }
    #[cfg(not(any(windows, target_os = "android")))]
    {
        Vec::new()
    }
}

#[uniffi::export]
pub fn get_output_settings() -> OutputSettings {
    let config = PLAYBACK.output_config();
    OutputSettings {
        device_id: config.device_id,
        exclusive: config.exclusive,
        buffer_preset: config.buffer_preset,
        dsd_mode: if PLAYBACK.dsd_dop.load(Ordering::Relaxed) {
            "DoP".to_string()
        } else {
            "PCM".to_string()
        },
        lock_volume_100: PLAYBACK.lock_volume_100.load(Ordering::Relaxed),
    }
}

#[uniffi::export]
pub fn set_output_device(device_id: String) {
    let mut guard = PLAYBACK
        .output_device_id
        .lock()
        .unwrap_or_else(|e| e.into_inner());
    *guard = device_id;
}

#[uniffi::export]
pub fn set_output_settings(
    device_id: String,
    exclusive: bool,
    buffer_preset: String,
    dsd_mode: String,
    lock_volume_100: bool,
) {
    {
        let mut guard = PLAYBACK
            .output_device_id
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        *guard = device_id;
    }
    PLAYBACK.prefer_exclusive.store(exclusive, Ordering::Relaxed);
    {
        let mut guard = PLAYBACK
            .buffer_preset
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        *guard = match buffer_preset.as_str() {
            "Low" => "Low",
            "High" => "High",
            _ => "Medium",
        }
        .to_string();
    }
    PLAYBACK
        .dsd_dop
        .store(dsd_mode.eq_ignore_ascii_case("dop"), Ordering::Relaxed);
    PLAYBACK
        .lock_volume_100
        .store(lock_volume_100, Ordering::Relaxed);
    if lock_volume_100 {
        PLAYBACK
            .digital_volume_percent
            .store(100, Ordering::Relaxed);
    }
}

#[uniffi::export]
pub fn get_eq_state() -> EqState {
    let eq = PLAYBACK.eq.lock().unwrap_or_else(|e| e.into_inner());
    EqState {
        enabled: eq.enabled,
        preset: eq.preset.clone(),
        gains: eq.gains.to_vec(),
        presets: vec![
            "Flat".to_string(),
            "Bass Boost".to_string(),
            "Vocal".to_string(),
            "Harman Target (JBL-inspired)".to_string(),
        ],
        band_freqs: eq::BAND_FREQS.to_vec(),
    }
}

#[uniffi::export]
pub fn set_eq_enabled(enabled: bool) {
    {
        let mut eq = PLAYBACK.eq.lock().unwrap_or_else(|e| e.into_inner());
        eq.enabled = enabled;
    }
    PLAYBACK.eq_enabled.store(enabled, Ordering::Relaxed);
}

#[uniffi::export]
pub fn set_eq_preset(preset: String) {
    {
        let mut eq = PLAYBACK.eq.lock().unwrap_or_else(|e| e.into_inner());
        eq.set_preset(&preset);
    }
}

#[uniffi::export]
pub fn set_eq_band_gains(gains: Vec<f32>) {
    {
        let mut eq = PLAYBACK.eq.lock().unwrap_or_else(|e| e.into_inner());
        eq.set_gains(&gains);
    }
}

#[uniffi::export]
pub fn pick_folder() -> Option<String> {
    #[cfg(windows)]
    {
        rfd::FileDialog::new()
            .pick_folder()
            .map(|p| p.to_string_lossy().to_string())
    }
    #[cfg(not(windows))]
    {
        None
    }
}

// ---------------------------------------------------------------------------
// Playback engine
// ---------------------------------------------------------------------------

fn open_decoder_for(
    path: &Path,
    track: &TrackInfo,
    start_ms: u64,
    dop: bool,
) -> Result<AudioDecoder, String> {
    AudioDecoder::open_with_dsd(
        path,
        track.sample_rate_hz,
        track.channels.max(1) as u16,
        track.bit_depth,
        start_ms,
        if dop { DsdMode::Dop } else { DsdMode::Pcm },
    )
}

#[uniffi::export]
pub fn play_track(track_path: String) -> Result<TrackInfo, AudioEngineError> {
    stop_playback();

    let path = Path::new(&track_path);
    if !path.is_file() {
        return Err(AudioEngineError::InvalidArgument {
            detail: format!("Track file not found: {track_path}"),
        });
    }

    let cached = {
        let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
        guard
            .as_ref()
            .and_then(|db| db.get_track_by_path(&track_path).ok().flatten())
    };

    let track_info = match cached {
        Some(t) => t,
        None => {
            let meta = metadata::read_metadata(path)
                .map_err(|detail| AudioEngineError::DecodeError { detail })?;
            TrackInfo {
                id: 0,
                path: meta.path,
                title: meta.title,
                artist: meta.artist,
                album: meta.album,
                duration_ms: meta.duration_ms,
                bit_depth: meta.bit_depth,
                sample_rate_hz: meta.sample_rate_hz,
                bitrate_kbps: meta.bitrate_kbps,
                channels: meta.channels,
                format: meta.format,
                quality_tier: meta.quality_tier,
                has_cover: meta.has_cover,
                date_added_ms: 0,
            }
        }
    };

    let is_dsd_track = track_info.format.eq_ignore_ascii_case("DSF")
        || track_info.format.eq_ignore_ascii_case("DFF")
        || path
            .extension()
            .and_then(|e| e.to_str())
            .map(|e| e.eq_ignore_ascii_case("dsf") || e.eq_ignore_ascii_case("dff"))
            .unwrap_or(false);
    let eq_active = PLAYBACK.eq_enabled.load(Ordering::Relaxed);
    let want_dop = is_dsd_track
        && PLAYBACK.dsd_dop.load(Ordering::Relaxed)
        && PLAYBACK.prefer_exclusive.load(Ordering::Relaxed)
        && !eq_active;

    let mut decoder = if want_dop {
        match open_decoder_for(path, &track_info, 0, true) {
            Ok(d) => d,
            // DoP unavailable (e.g. non-stereo DSD): fall back to DSD-to-PCM transparently.
            Err(_) => open_decoder_for(path, &track_info, 0, false)
                .map_err(|detail| AudioEngineError::DecodeError { detail })?,
        }
    } else {
        open_decoder_for(path, &track_info, 0, false)
            .map_err(|detail| AudioEngineError::DecodeError { detail })?
    };

    // DSD in DoP mode only when an exclusive/Direct USB sink can carry it.
    let mut dop_mode = want_dop && decoder.is_dop();
    let out_config = PLAYBACK.output_config();

    PLAYBACK.stop_requested.store(false, Ordering::SeqCst);
    PLAYBACK.paused.store(false, Ordering::SeqCst);
    PLAYBACK
        .pending_seek_ms
        .store(NO_PENDING_SEEK, Ordering::SeqCst);
    PLAYBACK.ended.store(false, Ordering::SeqCst);
    PLAYBACK.position_ms.store(0, Ordering::SeqCst);
    PLAYBACK
        .duration_ms
        .store(track_info.duration_ms, Ordering::SeqCst);
    PLAYBACK
        .status
        .store(PlaybackStatus::Playing as u8, Ordering::SeqCst);

    {
        let mut ct = PLAYBACK
            .current_track
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        *ct = Some(track_info.clone());
    }
    {
        let mut dbk = PLAYBACK
            .decoder_backend
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        *dbk = decoder.spec().backend.as_str().to_string();
    }

    let (tx_out_info, rx_out_info) = std::sync::mpsc::sync_channel::<OutputDeviceInfo>(1);
    let track_for_thread = track_info.clone();
    let path_buf = path.to_path_buf();
    let path_for_thread = path_buf.clone();

    let handle = thread::spawn(move || {
        // Initialize WASAPI/AAudio sink inside the audio thread so non-Send COM types never cross threads.
        let mut spec = decoder.spec();
        let mut sink = PlatformSink::open(
            &out_config,
            spec.sample_rate_hz.max(8_000),
            spec.channels.max(1),
            spec.bit_depth,
        );
        if dop_mode && !sink.supports_dop() {
            // Exclusive DoP unavailable: reopen decoder in DSD-to-PCM mode with a matching sink.
            if let Ok(pcm_decoder) = open_decoder_for(&path_for_thread, &track_for_thread, 0, false)
            {
                decoder = pcm_decoder;
                dop_mode = false;
                spec = decoder.spec();
                sink = PlatformSink::open(
                    &out_config,
                    spec.sample_rate_hz.max(8_000),
                    spec.channels.max(1),
                    spec.bit_depth,
                );
                let backend_name = decoder.spec().backend.as_str().to_string();
                let mut dbk = PLAYBACK
                    .decoder_backend
                    .lock()
                    .unwrap_or_else(|e| e.into_inner());
                *dbk = backend_name;
            } else {
                dop_mode = false;
            }
        }

        let mut out_info = sink.output_info();
        if dop_mode {
            out_info.is_dop = true;
        }
        {
            let mut out_guard = PLAYBACK
                .output_info
                .lock()
                .unwrap_or_else(|e| e.into_inner());
            *out_guard = out_info.clone();
        }
        let _ = tx_out_info.send(out_info);

        let rate = spec.sample_rate_hz.max(8_000);
        let channels = spec.channels.max(1) as usize;
        let ch_u16 = channels as u16;
        let ring_target_frames = ((rate as usize) / 2).clamp(4_096, 65_536);
        let low_water_frames = (ring_target_frames / 4).max(1_024);
        let mut ring: VecDeque<f32> = VecDeque::with_capacity(ring_target_frames * channels);
        let mut dop_pending: VecDeque<i32> = VecDeque::new();
        let mut decoder_eof = false;
        let mut yielded_any = false;
        let mut natural_end = false;
        let mut device_error: Option<String> = None;
        let mut seek_base_ms: u64 = 0;
        let mut frames_written: u64 = 0;
        let fade_step_in = 1.0 / (0.008 * rate as f32);
        let mut fade_gain = 0.0f32; // short 8 ms fade-in at start of playback
        let mut fade_target = 1.0f32;
        let mut fade_step = fade_step_in;
        let mut was_paused = false;
        let duration_ms = track_for_thread.duration_ms;

        loop {
            if PLAYBACK.stop_requested.load(Ordering::SeqCst) {
                if !dop_mode && fade_gain > 0.0 && !was_paused {
                    fade_out_ring(&mut sink, &mut ring, channels, rate, &mut fade_gain, 8);
                    // Let the device render the short fade-out ramp before stopping.
                    thread::sleep(Duration::from_millis(10));
                }
                break;
            }

            // Race-safe seek handling: fade out, flush device, reset ring, seek decoder.
            let seek_target = PLAYBACK
                .pending_seek_ms
                .swap(NO_PENDING_SEEK, Ordering::SeqCst);
            if seek_target != NO_PENDING_SEEK {
                if !dop_mode && !was_paused && fade_gain > 0.0 {
                    fade_out_ring(&mut sink, &mut ring, channels, rate, &mut fade_gain, 6);
                    thread::sleep(Duration::from_millis(8));
                }
                sink.flush();
                ring.clear();
                dop_pending.clear();
                frames_written = 0;
                seek_base_ms = seek_target;
                VU_METER.reset();
                let seek_res = decoder.seek(seek_target);
                decoder_eof = false;
                if let Err(seek_err) = seek_res {
                    let mut recovered = false;
                    if !matches!(decoder, AudioDecoder::Dsd(_)) {
                        if let Ok(ff) = FfmpegDecoder::open(
                            &path_buf,
                            track_for_thread.sample_rate_hz,
                            track_for_thread.channels.max(1) as u16,
                            track_for_thread.bit_depth,
                            seek_target,
                        ) {
                            decoder = AudioDecoder::Ffmpeg(ff);
                            let mut dbk = PLAYBACK
                                .decoder_backend
                                .lock()
                                .unwrap_or_else(|e| e.into_inner());
                            *dbk = DecoderBackend::Ffmpeg.as_str().to_string();
                            recovered = true;
                        }
                    }
                    if !recovered {
                        device_error = Some(seek_err);
                        decoder_eof = true;
                    }
                }
                PLAYBACK
                    .position_ms
                    .store(seek_target, Ordering::Relaxed);
                fade_gain = 0.0;
                fade_target = 1.0;
                fade_step = fade_step_in;
                continue;
            }

            if PLAYBACK.paused.load(Ordering::SeqCst) {
                if !was_paused {
                    // Position = frames actually rendered by the device (written - padding).
                    let outstanding = sink.outstanding_frames(rate).max(0.0) as u64;
                    let heard_frames = frames_written.saturating_sub(outstanding);
                    if !dop_mode {
                        fade_out_ring(&mut sink, &mut ring, channels, rate, &mut fade_gain, 8);
                        thread::sleep(Duration::from_millis(10));
                    }
                    sink.flush();
                    frames_written = heard_frames;
                    let pos = seek_base_ms + (heard_frames * 1000 / rate.max(1) as u64);
                    let clamped = if duration_ms > 0 {
                        pos.min(duration_ms)
                    } else {
                        pos
                    };
                    PLAYBACK.position_ms.store(clamped, Ordering::Relaxed);
                    VU_METER.reset();
                    was_paused = true;
                }
                thread::sleep(Duration::from_millis(5));
                continue;
            } else if was_paused {
                was_paused = false;
                fade_gain = 0.0;
                fade_target = 1.0;
                fade_step = fade_step_in;
            }

            // Refill the f32 ring buffer (never drops leftovers).
            if !decoder_eof && !dop_mode {
                let ring_frames = ring.len() / channels;
                if ring_frames < low_water_frames {
                    // DSD-to-PCM decoding is far heavier per frame than PCM codecs. Limiting
                    // each pass to a couple of frames keeps the sink write loop, pause/seek/stop
                    // handling and the UI position responsive instead of blocking for a whole
                    // 0.3-0.5 s ring refill burst (which starved the device on DSD files).
                    let decode_budget = if matches!(decoder, AudioDecoder::Dsd(_)) {
                        2usize
                    } else {
                        usize::MAX
                    };
                    let mut decoded_this_pass = 0usize;
                    while ring.len() / channels < ring_target_frames {
                        if decoded_this_pass >= decode_budget {
                            break;
                        }
                        match decoder.next_frame() {
                            Ok(Some(frame)) => {
                                yielded_any = true;
                                decoded_this_pass += 1;
                                if let PcmBuffer::Dop24(_) = frame.buffer {
                                    decoder_eof = true;
                                    break;
                                }
                                let mut samples = pcm_buffer_to_f32(&frame.buffer);
                                if !samples.is_empty() {
                                    let frame_ch = frame.channels.max(1) as usize;
                                    let frame_rate = frame.sample_rate_hz.max(8_000);
                                    if PLAYBACK.eq_enabled.load(Ordering::Relaxed) {
                                        let mut eq_guard = PLAYBACK
                                            .eq
                                            .lock()
                                            .unwrap_or_else(|e| e.into_inner());
                                        eq_guard.process(&mut samples, frame_ch, frame_rate);
                                    }
                                    ring.extend(samples.iter().copied());
                                }
                            }
                            Ok(None) => {
                                decoder_eof = true;
                                break;
                            }
                            Err(err) => {
                                if !yielded_any && matches!(decoder, AudioDecoder::Symphonia(_)) {
                                    if let Ok(ff) = FfmpegDecoder::open(
                                        &path_buf,
                                        track_for_thread.sample_rate_hz,
                                        track_for_thread.channels.max(1) as u16,
                                        track_for_thread.bit_depth,
                                        seek_base_ms,
                                    ) {
                                        decoder = AudioDecoder::Ffmpeg(ff);
                                        let mut dbk = PLAYBACK
                                            .decoder_backend
                                            .lock()
                                            .unwrap_or_else(|e| e.into_inner());
                                        *dbk = DecoderBackend::Ffmpeg.as_str().to_string();
                                        yielded_any = true;
                                        continue;
                                    }
                                }
                                device_error = Some(err);
                                decoder_eof = true;
                                break;
                            }
                        }
                    }
                }
            }

            // DoP write path (no fade / no DSP, bit-perfect).
            if dop_mode {
                if dop_pending.is_empty() {
                    match decoder.next_frame() {
                        Ok(Some(frame)) => {
                            yielded_any = true;
                            match frame.buffer {
                                PcmBuffer::Dop24(words) => {
                                    dop_pending.extend(words);
                                }
                                _ => {}
                            }
                        }
                        Ok(None) => {
                            decoder_eof = true;
                        }
                        Err(err) => {
                            device_error = Some(err);
                            decoder_eof = true;
                        }
                    }
                }
                if dop_pending.is_empty() {
                    if decoder_eof {
                        natural_end = true;
                        break;
                    }
                    thread::sleep(Duration::from_millis(1));
                    continue;
                }
                let avail_frames = dop_pending.len() / channels;
                let chunk = avail_frames.min(1_024).max(1);
                let words: Vec<i32> = dop_pending.drain(..chunk * channels).collect();
                match sink.write_dop(&words, ch_u16, chunk) {
                    Ok(0) => {
                        for w in words.into_iter().rev() {
                            dop_pending.push_front(w);
                        }
                        thread::sleep(Duration::from_millis(2));
                    }
                    Ok(written) => {
                        let written = written.min(chunk);
                        if written > 0 {
                            // Tap DoP words actually accepted by the output sink.
                            VU_METER.tap_dop(&words[..written * channels], channels, written);
                        }
                        if written < chunk {
                            for w in words.into_iter().skip(written * channels).rev() {
                                dop_pending.push_front(w);
                            }
                        }
                        frames_written = frames_written.saturating_add(written as u64);
                        let played = (frames_written as f64
                            - sink.outstanding_frames(rate).max(0.0))
                        .max(0.0);
                        let pos = seek_base_ms
                            + (played * 1000.0 / rate.max(1) as f64) as u64;
                        let clamped = if duration_ms > 0 {
                            pos.min(duration_ms)
                        } else {
                            pos
                        };
                        PLAYBACK.position_ms.store(clamped, Ordering::Relaxed);
                    }
                    Err(err) => {
                        device_error = Some(err);
                        break;
                    }
                }
                continue;
            }

            // PCM write path: keep leftover samples in the ring when the sink is full.
            let ring_frames = ring.len() / channels;
            if ring_frames == 0 {
                if decoder_eof {
                    natural_end = true;
                    break;
                }
                thread::sleep(Duration::from_millis(1));
                continue;
            }
            let chunk = ring_frames.min(1_024);
            ring.make_contiguous();
            let write_res = {
                let slice = &ring.as_slices().0[..chunk * channels];
                let needs_fade = (fade_gain - fade_target).abs() > f32::EPSILON;
                if needs_fade {
                    write_faded(
                        &mut sink,
                        slice,
                        channels,
                        rate,
                        &mut fade_gain,
                        fade_target,
                        fade_step,
                    )
                } else {
                    sink.write_pcm_f32(slice, ch_u16, rate, chunk)
                }
            };
            match write_res {
                Ok(0) => {
                    thread::sleep(Duration::from_millis(2));
                }
                Ok(consumed) => {
                    let consumed = consumed.min(chunk);
                    if consumed > 0 {
                        // Tap exactly the PCM frames accepted by the output sink, so the
                        // meter follows what is being pushed out rather than decoder look-ahead.
                        ring.make_contiguous();
                        VU_METER.tap_f32(&ring.as_slices().0[..consumed * channels], channels, consumed);
                    }
                    ring.drain(..consumed * channels);
                    frames_written = frames_written.saturating_add(consumed as u64);
                    let played = (frames_written as f64
                        - sink.outstanding_frames(rate).max(0.0))
                    .max(0.0);
                    let pos = seek_base_ms + (played * 1000.0 / rate.max(1) as f64) as u64;
                    let clamped = if duration_ms > 0 {
                        pos.min(duration_ms)
                    } else {
                        pos
                    };
                    PLAYBACK.position_ms.store(clamped, Ordering::Relaxed);
                }
                Err(err) => {
                    device_error = Some(err);
                    break;
                }
            }
        }

        // Let the device render whatever is still queued before declaring natural end.
        if natural_end {
            let lag = sink.outstanding_frames(rate);
            if lag > 0.0 && lag.is_finite() {
                let wait_ms = ((lag * 1000.0 / rate.max(1) as f64) as u64).min(350);
                if wait_ms > 0 {
                    thread::sleep(Duration::from_millis(wait_ms));
                }
            }
        } else {
            sink.stop();
        }
        VU_METER.reset();

        if natural_end && !PLAYBACK.stop_requested.load(Ordering::SeqCst) {
            PLAYBACK
                .status
                .store(PlaybackStatus::Stopped as u8, Ordering::SeqCst);
            PLAYBACK.ended.store(true, Ordering::SeqCst);
            let final_pos = if duration_ms > 0 {
                duration_ms
            } else {
                PLAYBACK.position_ms.load(Ordering::Relaxed)
            };
            PLAYBACK.position_ms.store(final_pos, Ordering::Relaxed);
        } else if device_error.is_some() && !PLAYBACK.stop_requested.load(Ordering::SeqCst) {
            PLAYBACK
                .status
                .store(PlaybackStatus::Stopped as u8, Ordering::SeqCst);
            PLAYBACK.ended.store(false, Ordering::SeqCst);
        }
    });

    let _ = rx_out_info.recv();

    let mut worker_guard = PLAYBACK.worker.lock().unwrap_or_else(|e| e.into_inner());
    *worker_guard = Some(handle);

    Ok(track_info)
}

/// Pauses active playback (the worker applies a short 8 ms fade-out ramp).
#[uniffi::export]
pub fn pause_playback() {
    if PLAYBACK.status.load(Ordering::SeqCst) == PlaybackStatus::Playing as u8 {
        PLAYBACK.paused.store(true, Ordering::SeqCst);
        PLAYBACK
            .status
            .store(PlaybackStatus::Paused as u8, Ordering::SeqCst);
    }
}

/// Resumes paused playback (short 8 ms fade-in ramp).
#[uniffi::export]
pub fn resume_playback() {
    if PLAYBACK.status.load(Ordering::SeqCst) == PlaybackStatus::Paused as u8 {
        PLAYBACK.paused.store(false, Ordering::SeqCst);
        PLAYBACK
            .status
            .store(PlaybackStatus::Playing as u8, Ordering::SeqCst);
    }
}

#[uniffi::export]
pub fn toggle_play_pause() {
    match PlaybackStatus::from_u8(PLAYBACK.status.load(Ordering::SeqCst)) {
        PlaybackStatus::Playing => pause_playback(),
        PlaybackStatus::Paused => resume_playback(),
        PlaybackStatus::Stopped => {}
    }
}

/// Stops playback and joins the decoder worker thread cleanly.
#[uniffi::export]
pub fn stop_playback() {
    PLAYBACK.stop_requested.store(true, Ordering::SeqCst);
    PLAYBACK.paused.store(false, Ordering::SeqCst);
    let handle = {
        let mut worker_guard = PLAYBACK.worker.lock().unwrap_or_else(|e| e.into_inner());
        worker_guard.take()
    };
    if let Some(h) = handle {
        let _ = h.join();
    }
    VU_METER.reset();
    PLAYBACK
        .status
        .store(PlaybackStatus::Stopped as u8, Ordering::SeqCst);
    PLAYBACK.ended.store(false, Ordering::SeqCst);
    PLAYBACK.position_ms.store(0, Ordering::Relaxed);
    let mut dbk = PLAYBACK
        .decoder_backend
        .lock()
        .unwrap_or_else(|e| e.into_inner());
    *dbk = "Idle".to_string();
    let mut out = PLAYBACK
        .output_info
        .lock()
        .unwrap_or_else(|e| e.into_inner());
    *out = OutputDeviceInfo::default();
}

/// Configures DSP state for bit-perfect verification.
#[uniffi::export]
pub fn set_dsp_bypass(eq_enabled: bool, replay_gain_enabled: bool, digital_volume_percent: u8) {
    {
        let mut eq_guard = PLAYBACK.eq.lock().unwrap_or_else(|e| e.into_inner());
        eq_guard.enabled = eq_enabled;
    }
    PLAYBACK.eq_enabled.store(eq_enabled, Ordering::Relaxed);
    PLAYBACK
        .replay_gain_enabled
        .store(replay_gain_enabled, Ordering::Relaxed);
    let vol = if PLAYBACK.lock_volume_100.load(Ordering::Relaxed) {
        100
    } else {
        digital_volume_percent.min(100)
    };
    PLAYBACK
        .digital_volume_percent
        .store(vol, Ordering::Relaxed);
}

/// Registers an attached Android USB-C DAC file descriptor for direct USB Host PCM streaming.
#[uniffi::export]
pub fn set_android_usb_dac(
    fd: i32,
    endpoint_out: u8,
    max_packet_size: u32,
    device_name: String,
    sample_rate_hz: u32,
    bit_depth: u32,
) {
    #[cfg(target_os = "android")]
    {
        let mut guard = PLAYBACK
            .android_usb_dac
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        *guard = Some(output_and::UsbDacConfig {
            fd,
            endpoint_out,
            max_packet_size,
            device_name,
            sample_rate_hz,
            bit_depth,
        });
    }
    #[cfg(not(target_os = "android"))]
    {
        let _ = (
            fd,
            endpoint_out,
            max_packet_size,
            device_name,
            sample_rate_hz,
            bit_depth,
        );
    }
}

#[uniffi::export]
pub fn clear_android_usb_dac() {
    #[cfg(target_os = "android")]
    {
        let mut guard = PLAYBACK
            .android_usb_dac
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        *guard = None;
    }
}

/// Computes the 4-level Bit-Perfect badge state.
pub fn compute_bit_perfect_level() -> BitPerfectLevel {
    let status = PlaybackStatus::from_u8(PLAYBACK.status.load(Ordering::Relaxed));
    if status == PlaybackStatus::Stopped {
        return BitPerfectLevel::None;
    }
    let track = PLAYBACK
        .current_track
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .clone();
    let Some(track) = track else {
        return BitPerfectLevel::None;
    };
    let fmt_upper = track.format.to_ascii_uppercase();
    if matches!(
        fmt_upper.as_str(),
        "MP3" | "AAC" | "OPUS" | "VORBIS" | "OGG" | "M4A" | "MPC" | "SPEEX"
    ) || track.quality_tier == metadata::AudioQualityTier::Lossy
        || track.quality_tier == metadata::AudioQualityTier::Unknown
    {
        return BitPerfectLevel::None;
    }

    let out = PLAYBACK
        .output_info
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .clone();
    if out.sample_rate_hz == 0 {
        return BitPerfectLevel::None;
    }
    let eq_enabled = PLAYBACK.eq_enabled.load(Ordering::Relaxed);
    let replay_gain = PLAYBACK.replay_gain_enabled.load(Ordering::Relaxed);
    let vol = PLAYBACK.effective_volume();

    // Any DSP (EQ / ReplayGain / digital attenuation) caps the level at LOW.
    if eq_enabled || replay_gain || vol < 100 {
        return BitPerfectLevel::Low;
    }

    let is_dsd = track.quality_tier == metadata::AudioQualityTier::Dsd
        || matches!(fmt_upper.as_str(), "DSF" | "DFF" | "DSD");
    let exclusive = out.is_exclusive_or_direct;
    let rate_matched = out.sample_rate_hz == track.sample_rate_hz;

    if is_dsd {
        // Native DSD/DoP only via Exclusive / Direct USB; DSD-to-PCM or Shared is LOW.
        if exclusive && out.is_dop {
            return BitPerfectLevel::Max;
        }
        return BitPerfectLevel::Low;
    }

    let is_hires = track.bit_depth >= 24 && track.sample_rate_hz >= 88_200;
    let is_normal_tier = track.bit_depth == 16
        || (track.bit_depth == 24 && track.sample_rate_hz >= 44_100 && track.sample_rate_hz <= 48_000);

    if !exclusive || !rate_matched {
        return BitPerfectLevel::Low;
    }
    if is_hires {
        return BitPerfectLevel::Max;
    }
    if is_normal_tier {
        return BitPerfectLevel::Normal;
    }
    BitPerfectLevel::Low
}

#[uniffi::export]
pub fn get_bit_perfect_level() -> BitPerfectLevel {
    compute_bit_perfect_level()
}

/// Returns `true` ONLY when the MAX (red) bit-perfect level is active.
#[uniffi::export]
pub fn is_bit_perfect() -> bool {
    compute_bit_perfect_level() == BitPerfectLevel::Max
}

/// Returns the detailed signal path string, e.g.:
/// `Source: 24-bit/96kHz FLAC -> Output: 24-bit/96kHz USB DAC`.
#[uniffi::export]
pub fn get_signal_path() -> String {
    let track = PLAYBACK
        .current_track
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .clone();
    let out = PLAYBACK
        .output_info
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .clone();

    match track {
        Some(t) if out.sample_rate_hz > 0 => {
            let src_bits = if t.bit_depth > 0 {
                format!("{}-bit/", t.bit_depth)
            } else {
                String::new()
            };
            let out_bits = if out.bit_depth > 0 {
                format!("{}-bit/", out.bit_depth)
            } else {
                String::new()
            };
            let dsp = {
                let eq_on = PLAYBACK.eq_enabled.load(Ordering::Relaxed);
                let vol = PLAYBACK.effective_volume();
                let mut parts = Vec::new();
                if eq_on {
                    parts.push("EQ".to_string());
                }
                if vol < 100 {
                    parts.push(format!("Vol {}%", vol));
                }
                if parts.is_empty() {
                    String::new()
                } else {
                    format!(" [{}]", parts.join(" + "))
                }
            };
            format!(
                "Source: {}{} {} -> Output: {}{} {}{}",
                src_bits,
                format_sample_rate_khz(t.sample_rate_hz),
                t.format,
                out_bits,
                format_sample_rate_khz(out.sample_rate_hz),
                out.device_name,
                dsp
            )
        }
        _ => "Idle".to_string(),
    }
}

#[uniffi::export]
pub fn seek_to(position_ms: u64) -> Result<(), AudioEngineError> {
    let status = PlaybackStatus::from_u8(PLAYBACK.status.load(Ordering::SeqCst));
    if status == PlaybackStatus::Stopped {
        return Err(AudioEngineError::InvalidArgument {
            detail: "Cannot seek when playback is stopped".to_string(),
        });
    }
    let duration = PLAYBACK.duration_ms.load(Ordering::Relaxed);
    let clamped = if duration > 0 {
        position_ms.min(duration)
    } else {
        position_ms
    };
    PLAYBACK.ended.store(false, Ordering::SeqCst);
    PLAYBACK.pending_seek_ms.store(clamped, Ordering::SeqCst);
    PLAYBACK.position_ms.store(clamped, Ordering::Relaxed);
    Ok(())
}

#[uniffi::export]
pub fn get_playback_state() -> PlaybackState {
    let status = PlaybackStatus::from_u8(PLAYBACK.status.load(Ordering::Relaxed));
    let current_track = PLAYBACK
        .current_track
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .clone();
    let decoder_backend = PLAYBACK
        .decoder_backend
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .clone();
    let level = compute_bit_perfect_level();
    PlaybackState {
        status,
        current_track,
        position_ms: PLAYBACK.position_ms.load(Ordering::Relaxed),
        duration_ms: PLAYBACK.duration_ms.load(Ordering::Relaxed),
        decoder_backend,
        bit_perfect: level == BitPerfectLevel::Max,
        bit_perfect_level: level,
        signal_path: get_signal_path(),
        ended: PLAYBACK.ended.load(Ordering::Relaxed),
    }
}

#[uniffi::export]
pub fn get_vu_levels() -> VuLevels {
    VU_METER.snapshot()
}

/// Fetches 3-tier synchronized lyrics (Local .lrc -> Embedded -> LRCLIB -> NetEase -> QQ Music)
/// with language detection, offline/online transliteration and optional translation.
#[uniffi::export]
pub fn get_lyrics(
    track_path: String,
    title: String,
    artist: String,
    album: String,
    duration_ms: u64,
    target_lang: String,
    auto_translate: bool,
) -> LyricsResult {
    lyrics::fetch_lyrics(
        Path::new(&track_path),
        &title,
        &artist,
        &album,
        duration_ms,
        &target_lang,
        auto_translate,
    )
}

pub use lyrics::LyricsSourceInfo;

#[uniffi::export]
pub fn get_lyrics_sources() -> Vec<LyricsSourceInfo> {
    lyrics::supported_sources()
}

#[uniffi::export]
pub fn get_lyrics_for_source(
    track_path: String,
    title: String,
    artist: String,
    album: String,
    duration_ms: u64,
    target_lang: String,
    auto_translate: bool,
    source_id: String,
) -> LyricsResult {
    lyrics::fetch_lyrics_from_source(
        Path::new(&track_path),
        &title,
        &artist,
        &album,
        duration_ms,
        &target_lang,
        auto_translate,
        &source_id,
    )
}

/// Translates/transliterates existing lyrics lines on demand and caches a clean `.lrc`.
#[uniffi::export]
pub fn translate_existing_lyrics(
    track_path: String,
    lines: Vec<LyricLine>,
    offset_ms: i64,
    target_lang: String,
) -> Vec<LyricLine> {
    lyrics::translate_existing_lyrics(Path::new(&track_path), lines, offset_ms, &target_lang)
}

/// Adjusts the `[offset:...]` tag in the sidecar `.lrc` file by `delta_ms`.
#[uniffi::export]
pub fn adjust_lyrics_offset(track_path: String, delta_ms: i64) -> Result<i64, AudioEngineError> {
    lyrics::adjust_offset(Path::new(&track_path), delta_ms)
        .map_err(|detail| AudioEngineError::IoError { detail })
}

/// Removes cached `.lrc` sidecars. When `track_path` is empty, clears cache for the whole library.
#[uniffi::export]
pub fn clear_lyrics_cache(track_path: String) -> Result<(), AudioEngineError> {
    if !track_path.trim().is_empty() {
        return lyrics::clear_cache_file(Path::new(&track_path))
            .map_err(|detail| AudioEngineError::IoError { detail });
    }
    let paths: Vec<String> = {
        let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
        match guard.as_ref() {
            Some(db) => db
                .get_all_tracks()
                .map(|tracks| tracks.into_iter().map(|t| t.path).collect())
                .unwrap_or_default(),
            None => Vec::new(),
        }
    };
    for p in paths {
        let _ = lyrics::clear_cache_file(Path::new(&p));
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs::{self, File};
    use std::io::Write;

    #[test]
    fn vu_meter_reads_pcm_without_mutating_buffer() {
        let meter = LockFreeVuMeter::new();
        let original = vec![16_384i16, -8_192i16, 16_384i16, -8_192i16];
        let snapshot_before = original.clone();
        let frame = PcmFrame {
            buffer: PcmBuffer::S16(original),
            sample_rate_hz: 48_000,
            channels: 2,
            frames: 2,
            timestamp_ms: 0,
        };

        meter.tap_pcm(&frame);
        let levels = meter.snapshot();
        // Left is 0.5 full-scale (-6.02 dBFS -> +5.98 VU dB)
        assert!(levels.left_peak_db > 5.0 && levels.left_peak_db < 7.0);
        // Right is 0.25 full-scale (-12.04 dBFS -> -0.04 VU dB)
        assert!(levels.right_peak_db > -1.0 && levels.right_peak_db < 1.0);
        assert!((levels.left_rms_db - levels.left_peak_db).abs() < 0.05);

        if let PcmBuffer::S16(after) = &frame.buffer {
            assert_eq!(after, &snapshot_before);
        } else {
            panic!("Unexpected buffer variant");
        }
    }

    #[test]
    fn end_to_end_library_playback_and_vu_telemetry() {
        let root = std::env::temp_dir().join("kuroaudio_engine_e2e_test");
        let _ = fs::remove_dir_all(&root);
        let music_dir = root.join("music");
        fs::create_dir_all(&music_dir).unwrap();
        let wav_path = music_dir.join("tone.wav");

        let sr: u32 = 44_100;
        let ch: u16 = 2;
        let bits: u16 = 16;
        let frames: u32 = 22_050; // 500ms
        let data_bytes = frames * ch as u32 * (bits / 8) as u32;
        {
            let mut f = File::create(&wav_path).unwrap();
            f.write_all(b"RIFF").unwrap();
            f.write_all(&(36 + data_bytes).to_le_bytes()).unwrap();
            f.write_all(b"WAVEfmt ").unwrap();
            f.write_all(&16u32.to_le_bytes()).unwrap();
            f.write_all(&1u16.to_le_bytes()).unwrap();
            f.write_all(&ch.to_le_bytes()).unwrap();
            f.write_all(&sr.to_le_bytes()).unwrap();
            f.write_all(&(sr * ch as u32 * (bits / 8) as u32).to_le_bytes())
                .unwrap();
            f.write_all(&(ch * (bits / 8)).to_le_bytes()).unwrap();
            f.write_all(&bits.to_le_bytes()).unwrap();
            f.write_all(b"data").unwrap();
            f.write_all(&data_bytes.to_le_bytes()).unwrap();
            for i in 0..frames {
                let s = (((i as f32 / sr as f32) * 440.0 * std::f32::consts::TAU).sin()
                    * 16_384.0) as i16;
                f.write_all(&s.to_le_bytes()).unwrap();
                f.write_all(&s.to_le_bytes()).unwrap();
            }
        }

        let db_path = root.join("kuro.db");
        init_library(db_path.to_string_lossy().to_string()).unwrap();
        let scanned = scan_folder(music_dir.to_string_lossy().to_string()).unwrap();
        assert_eq!(scanned.len(), 1);

        let playing = play_track(scanned[0].path.clone()).unwrap();
        assert_eq!(playing.format, "WAV");
        assert!(playing.date_added_ms > 0);

        thread::sleep(Duration::from_millis(80));
        let vu = get_vu_levels();
        assert!(vu.left_peak_db > -20.0);

        pause_playback();
        assert_eq!(get_playback_state().status, PlaybackStatus::Paused);
        resume_playback();
        assert_eq!(get_playback_state().status, PlaybackStatus::Playing);
        seek_to(250).unwrap();
        stop_playback();
        assert_eq!(get_playback_state().status, PlaybackStatus::Stopped);

        let _ = fs::remove_dir_all(&root);
    }
}
