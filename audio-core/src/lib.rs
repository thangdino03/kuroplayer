//! KuroAudio Rust Audio Core (`audio-core`).
//!
//! Provides UniFFI exports, library management, audio decoding, and lock-free VU telemetry
//! for the Kotlin Compose Multiplatform UI.

pub mod db;
pub mod decoder;
pub mod lyrics;
pub mod metadata;
pub mod output_and;
pub mod output_win;

use crate::db::{FolderInfo, LibraryDb, TrackInfo};
use crate::decoder::{AudioDecoder, DecoderBackend, FfmpegDecoder, PcmBuffer, PcmFrame};
use crate::lyrics::LyricsResult;
use once_cell::sync::Lazy;
use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicU8, Ordering};
use std::sync::Mutex;
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};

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

/// Snapshot of current playback state for the UI.
#[derive(Debug, Clone, uniffi::Record)]
pub struct PlaybackState {
    pub status: PlaybackStatus,
    pub current_track: Option<TrackInfo>,
    pub position_ms: u64,
    pub duration_ms: u64,
    pub decoder_backend: String,
    pub bit_perfect: bool,
    pub signal_path: String,
}

/// Active audio output device capabilities used for bit-perfect verification.
#[derive(Debug, Clone)]
pub struct OutputDeviceInfo {
    pub device_name: String,
    pub is_exclusive_or_direct: bool,
    pub sample_rate_hz: u32,
    pub bit_depth: u32,
    pub is_usb_dac: bool,
}

impl Default for OutputDeviceInfo {
    fn default() -> Self {
        Self {
            device_name: "Idle".to_string(),
            is_exclusive_or_direct: false,
            sample_rate_hz: 0,
            bit_depth: 0,
            is_usb_dac: false,
        }
    }
}

/// Lock-free stereo RMS & Peak dB snapshot for the LED VU Meter.
#[derive(Debug, Clone, Copy, uniffi::Record)]
pub struct VuLevels {
    pub left_rms_db: f32,
    pub right_rms_db: f32,
    pub left_peak_db: f32,
    pub right_peak_db: f32,
}

/// Non-intrusive lock-free VU meter storing f32 dB bit patterns inside `AtomicU32`.
pub struct LockFreeVuMeter {
    left_rms_db: AtomicU32,
    right_rms_db: AtomicU32,
    left_peak_db: AtomicU32,
    right_peak_db: AtomicU32,
}

impl LockFreeVuMeter {
    pub const fn new() -> Self {
        let silence = VU_SILENCE_DB.to_bits();
        Self {
            left_rms_db: AtomicU32::new(silence),
            right_rms_db: AtomicU32::new(silence),
            left_peak_db: AtomicU32::new(silence),
            right_peak_db: AtomicU32::new(silence),
        }
    }

    pub fn reset(&self) {
        let silence = VU_SILENCE_DB.to_bits();
        self.left_rms_db.store(silence, Ordering::Relaxed);
        self.right_rms_db.store(silence, Ordering::Relaxed);
        self.left_peak_db.store(silence, Ordering::Relaxed);
        self.right_peak_db.store(silence, Ordering::Relaxed);
    }

    /// Reads L/R RMS & Peak dB from `&PcmFrame` without modifying a single bit of PCM data.
    pub fn tap_pcm(&self, frame: &PcmFrame) {
        if frame.frames == 0 || frame.channels == 0 {
            self.reset();
            return;
        }

        let ch = frame.channels as usize;
        let frames = frame.frames;
        let mut sum_sq_l = 0.0f64;
        let mut sum_sq_r = 0.0f64;
        let mut peak_l = 0.0f32;
        let mut peak_r = 0.0f32;

        let mut accumulate = |l: f32, r: f32| {
            let al = l.abs();
            let ar = r.abs();
            if al > peak_l {
                peak_l = al;
            }
            if ar > peak_r {
                peak_r = ar;
            }
            sum_sq_l += (l as f64) * (l as f64);
            sum_sq_r += (r as f64) * (r as f64);
        };

        match &frame.buffer {
            PcmBuffer::S16(samples) => {
                const SCALE: f32 = 1.0 / 32_768.0;
                for chunk in samples.chunks_exact(ch) {
                    let l = chunk[0] as f32 * SCALE;
                    let r = if ch > 1 { chunk[1] as f32 * SCALE } else { l };
                    accumulate(l, r);
                }
            }
            PcmBuffer::S24(samples) => {
                const SCALE: f32 = 1.0 / 8_388_608.0;
                for chunk in samples.chunks_exact(ch) {
                    let l = chunk[0] as f32 * SCALE;
                    let r = if ch > 1 { chunk[1] as f32 * SCALE } else { l };
                    accumulate(l, r);
                }
            }
            PcmBuffer::S32(samples) => {
                const SCALE: f32 = 1.0 / 2_147_483_648.0;
                for chunk in samples.chunks_exact(ch) {
                    let l = chunk[0] as f32 * SCALE;
                    let r = if ch > 1 { chunk[1] as f32 * SCALE } else { l };
                    accumulate(l, r);
                }
            }
            PcmBuffer::F32(samples) => {
                for chunk in samples.chunks_exact(ch) {
                    let l = chunk[0];
                    let r = if ch > 1 { chunk[1] } else { l };
                    accumulate(l, r);
                }
            }
        }

        let inv_n = 1.0 / (frames as f64);
        let rms_l = (sum_sq_l * inv_n).sqrt() as f32;
        let rms_r = (sum_sq_r * inv_n).sqrt() as f32;

        let l_rms_db = linear_to_vu_db(rms_l);
        let r_rms_db = linear_to_vu_db(rms_r);
        let l_peak_db = linear_to_vu_db(peak_l);
        let r_peak_db = linear_to_vu_db(peak_r);

        self.left_rms_db.store(l_rms_db.to_bits(), Ordering::Relaxed);
        self.right_rms_db.store(r_rms_db.to_bits(), Ordering::Relaxed);
        self.left_peak_db.store(l_peak_db.to_bits(), Ordering::Relaxed);
        self.right_peak_db.store(r_peak_db.to_bits(), Ordering::Relaxed);
    }

    pub fn snapshot(&self) -> VuLevels {
        VuLevels {
            left_rms_db: f32::from_bits(self.left_rms_db.load(Ordering::Relaxed)),
            right_rms_db: f32::from_bits(self.right_rms_db.load(Ordering::Relaxed)),
            left_peak_db: f32::from_bits(self.left_peak_db.load(Ordering::Relaxed)),
            right_peak_db: f32::from_bits(self.right_peak_db.load(Ordering::Relaxed)),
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
    eq_enabled: AtomicBool,
    replay_gain_enabled: AtomicBool,
    digital_volume_percent: AtomicU8,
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
            eq_enabled: AtomicBool::new(false),
            replay_gain_enabled: AtomicBool::new(false),
            digital_volume_percent: AtomicU8::new(100),
            current_track: Mutex::new(None),
            decoder_backend: Mutex::new("Idle".to_string()),
            output_info: Mutex::new(OutputDeviceInfo::default()),
            #[cfg(target_os = "android")]
            android_usb_dac: Mutex::new(None),
            worker: Mutex::new(None),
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
    fn open(sample_rate_hz: u32, channels: u16, bit_depth: u32) -> Self {
        #[cfg(windows)]
        {
            if let Ok(wasapi) = output_win::WasapiOutput::open(sample_rate_hz, channels, bit_depth) {
                return Self::Wasapi(wasapi);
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
                output_and::AndroidOutput::open(usb_cfg, sample_rate_hz, channels, bit_depth)
            {
                return Self::Android(and_out);
            }
        }
        let _ = (channels, bit_depth);
        Self::Null(OutputDeviceInfo {
            device_name: "Software Paced".to_string(),
            is_exclusive_or_direct: false,
            sample_rate_hz,
            bit_depth,
            is_usb_dac: false,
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

    fn write_pcm(&mut self, frame: &PcmFrame) -> bool {
        match self {
            #[cfg(windows)]
            Self::Wasapi(w) => w.write_pcm(frame).is_ok(),
            #[cfg(target_os = "android")]
            Self::Android(a) => a.write_pcm(frame).is_ok(),
            Self::Null(_) => false,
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

static LIBRARY_DB: Lazy<Mutex<Option<LibraryDb>>> = Lazy::new(|| Mutex::new(None));
static VU_METER: Lazy<LockFreeVuMeter> = Lazy::new(LockFreeVuMeter::new);
static PLAYBACK: Lazy<PlaybackShared> = Lazy::new(PlaybackShared::new);

/// Returns the current engine status string for verifying the Rust <-> Kotlin UniFFI bridge.
#[uniffi::export]
pub fn get_engine_status() -> String {
    "KuroAudio Engine Ready".to_string()
}

/// Opens/initializes the SQLite library database so cached folders & tracks load immediately.
#[uniffi::export]
pub fn init_library(db_path: String) -> Result<(), AudioEngineError> {
    let db = LibraryDb::open(Path::new(&db_path))
        .map_err(|detail| AudioEngineError::IoError { detail })?;
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    *guard = Some(db);
    Ok(())
}

/// Scans `folder_path` recursively, updates SQLite cache, and returns tracks in that folder.
#[uniffi::export]
pub fn scan_folder(folder_path: String) -> Result<Vec<TrackInfo>, AudioEngineError> {
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_mut()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.scan_folder(Path::new(&folder_path))
        .map_err(|detail| AudioEngineError::IoError { detail })
}

/// Removes a folder and all its indexed tracks from SQLite.
#[uniffi::export]
pub fn remove_folder(folder_path: String) -> Result<(), AudioEngineError> {
    let mut guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_mut()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.remove_folder(Path::new(&folder_path))
        .map_err(|detail| AudioEngineError::IoError { detail })
}

/// Returns all indexed folders with track counts.
#[uniffi::export]
pub fn get_folders() -> Result<Vec<FolderInfo>, AudioEngineError> {
    let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_ref()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.get_folders()
        .map_err(|detail| AudioEngineError::IoError { detail })
}

/// Returns all tracks currently stored in the SQLite library cache.
#[uniffi::export]
pub fn get_library_tracks() -> Result<Vec<TrackInfo>, AudioEngineError> {
    let guard = LIBRARY_DB.lock().unwrap_or_else(|e| e.into_inner());
    let db = guard
        .as_ref()
        .ok_or(AudioEngineError::LibraryNotInitialized)?;
    db.get_all_tracks()
        .map_err(|detail| AudioEngineError::IoError { detail })
}

/// Reads embedded or sidecar album cover bytes for `track_path`.
#[uniffi::export]
pub fn get_track_cover_art(track_path: String) -> Option<Vec<u8>> {
    metadata::read_cover_art(Path::new(&track_path))
}

/// Starts decoding & playback of `track_path`, feeding the lock-free VU meter in real time.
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
            }
        }
    };

    let mut decoder = AudioDecoder::open(
        path,
        track_info.sample_rate_hz,
        track_info.channels.max(1) as u16,
        track_info.bit_depth,
        0,
    )
    .map_err(|detail| AudioEngineError::DecodeError { detail })?;

    let backend_name = decoder.spec().backend.as_str().to_string();
    let track_for_thread = track_info.clone();
    let path_buf = path.to_path_buf();

    PLAYBACK.stop_requested.store(false, Ordering::SeqCst);
    PLAYBACK.paused.store(false, Ordering::SeqCst);
    PLAYBACK
        .pending_seek_ms
        .store(NO_PENDING_SEEK, Ordering::SeqCst);
    PLAYBACK.position_ms.store(0, Ordering::SeqCst);
    PLAYBACK
        .duration_ms
        .store(track_info.duration_ms, Ordering::SeqCst);
    PLAYBACK
        .status
        .store(PlaybackStatus::Playing as u8, Ordering::SeqCst);

    {
        let mut ct = PLAYBACK.current_track.lock().unwrap_or_else(|e| e.into_inner());
        *ct = Some(track_info.clone());
    }
    {
        let mut dbk = PLAYBACK.decoder_backend.lock().unwrap_or_else(|e| e.into_inner());
        *dbk = backend_name;
    }

    let (tx_out_info, rx_out_info) = std::sync::mpsc::sync_channel::<OutputDeviceInfo>(1);

    let handle = thread::spawn(move || {
        // Initialize WASAPI/Android sink inside the audio thread so non-Send COM types never cross threads.
        let mut sink = PlatformSink::open(
            track_for_thread.sample_rate_hz.max(8_000),
            track_for_thread.channels.max(1) as u16,
            track_for_thread.bit_depth,
        );
        let out_info = sink.output_info();
        {
            let mut out_guard = PLAYBACK.output_info.lock().unwrap_or_else(|e| e.into_inner());
            *out_guard = out_info.clone();
        }
        let _ = tx_out_info.send(out_info);

        let mut yielded_any = false;
        let mut clock_origin = Instant::now();
        let mut frames_since_origin = 0u64;

        loop {
            if PLAYBACK.stop_requested.load(Ordering::SeqCst) {
                break;
            }

            let seek_target = PLAYBACK
                .pending_seek_ms
                .swap(NO_PENDING_SEEK, Ordering::SeqCst);
            if seek_target != NO_PENDING_SEEK {
                if decoder.seek(seek_target).is_err() {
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
                    }
                }
                PLAYBACK.position_ms.store(seek_target, Ordering::Relaxed);
                clock_origin = Instant::now();
                frames_since_origin = 0;
            }

            if PLAYBACK.paused.load(Ordering::SeqCst) {
                VU_METER.reset();
                thread::sleep(Duration::from_millis(16));
                clock_origin = Instant::now();
                frames_since_origin = 0;
                continue;
            }

            match decoder.next_frame() {
                Ok(Some(frame)) => {
                    yielded_any = true;
                    // Non-intrusive tap: peeks PCM buffer immutably into lock-free AtomicU32s.
                    VU_METER.tap_pcm(&frame);
                    PLAYBACK
                        .position_ms
                        .store(frame.timestamp_ms, Ordering::Relaxed);

                    let wrote_hw = sink.write_pcm(&frame);
                    if !wrote_hw {
                        frames_since_origin = frames_since_origin.saturating_add(frame.frames as u64);
                        if frame.sample_rate_hz > 0 {
                            let target_elapsed = Duration::from_secs_f64(
                                frames_since_origin as f64 / frame.sample_rate_hz as f64,
                            );
                            let elapsed = clock_origin.elapsed();
                            if target_elapsed > elapsed {
                                thread::sleep(
                                    (target_elapsed - elapsed).min(Duration::from_millis(50)),
                                );
                            }
                        }
                    }
                }
                Ok(None) => {
                    break;
                }
                Err(_) => {
                    // Graceful fallback to FFmpeg if Symphonia fails mid-header before yielding audio.
                    if !yielded_any && matches!(decoder, AudioDecoder::Symphonia(_)) {
                        if let Ok(ff) = FfmpegDecoder::open(
                            &path_buf,
                            track_for_thread.sample_rate_hz,
                            track_for_thread.channels.max(1) as u16,
                            track_for_thread.bit_depth,
                            PLAYBACK.position_ms.load(Ordering::Relaxed),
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
                    break;
                }
            }
        }

        VU_METER.reset();
        if !PLAYBACK.stop_requested.load(Ordering::SeqCst) {
            PLAYBACK
                .status
                .store(PlaybackStatus::Stopped as u8, Ordering::SeqCst);
            PLAYBACK.position_ms.store(0, Ordering::Relaxed);
        }
    });

    let _ = rx_out_info.recv();

    let mut worker_guard = PLAYBACK.worker.lock().unwrap_or_else(|e| e.into_inner());
    *worker_guard = Some(handle);

    Ok(track_info)
}

/// Pauses active playback.
#[uniffi::export]
pub fn pause_playback() {
    if PLAYBACK.status.load(Ordering::SeqCst) == PlaybackStatus::Playing as u8 {
        PLAYBACK.paused.store(true, Ordering::SeqCst);
        PLAYBACK
            .status
            .store(PlaybackStatus::Paused as u8, Ordering::SeqCst);
        VU_METER.reset();
    }
}

/// Resumes paused playback.
#[uniffi::export]
pub fn resume_playback() {
    if PLAYBACK.status.load(Ordering::SeqCst) == PlaybackStatus::Paused as u8 {
        PLAYBACK.paused.store(false, Ordering::SeqCst);
        PLAYBACK
            .status
            .store(PlaybackStatus::Playing as u8, Ordering::SeqCst);
    }
}

/// Toggles between playing and paused states.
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
    PLAYBACK.position_ms.store(0, Ordering::Relaxed);
    let mut dbk = PLAYBACK.decoder_backend.lock().unwrap_or_else(|e| e.into_inner());
    *dbk = "Idle".to_string();
    let mut out = PLAYBACK.output_info.lock().unwrap_or_else(|e| e.into_inner());
    *out = OutputDeviceInfo::default();
}

/// Configures DSP bypass state for bit-perfect verification.
#[uniffi::export]
pub fn set_dsp_bypass(eq_enabled: bool, replay_gain_enabled: bool, digital_volume_percent: u8) {
    PLAYBACK.eq_enabled.store(eq_enabled, Ordering::Relaxed);
    PLAYBACK
        .replay_gain_enabled
        .store(replay_gain_enabled, Ordering::Relaxed);
    PLAYBACK
        .digital_volume_percent
        .store(digital_volume_percent.min(100), Ordering::Relaxed);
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

/// Clears the Android USB-C DAC configuration so playback falls back to AAudio.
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

/// Returns `true` ONLY when Exclusive/Direct USB Mode is active, output sample rate matches
/// the source 1:1, EQ & ReplayGain are OFF, and digital volume is locked at 100%.
#[uniffi::export]
pub fn is_bit_perfect() -> bool {
    let status = PlaybackStatus::from_u8(PLAYBACK.status.load(Ordering::Relaxed));
    if status == PlaybackStatus::Stopped {
        return false;
    }
    if PLAYBACK.eq_enabled.load(Ordering::Relaxed)
        || PLAYBACK.replay_gain_enabled.load(Ordering::Relaxed)
        || PLAYBACK.digital_volume_percent.load(Ordering::Relaxed) != 100
    {
        return false;
    }

    let track_rate = PLAYBACK
        .current_track
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .as_ref()
        .map(|t| t.sample_rate_hz)
        .unwrap_or(0);
    let out = PLAYBACK
        .output_info
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .clone();

    out.is_exclusive_or_direct && track_rate > 0 && out.sample_rate_hz == track_rate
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
            format!(
                "Source: {}{} {} -> Output: {}{} {}",
                src_bits,
                format_sample_rate_khz(t.sample_rate_hz),
                t.format,
                out_bits,
                format_sample_rate_khz(out.sample_rate_hz),
                out.device_name
            )
        }
        _ => "Idle".to_string(),
    }
}

/// Seeks active playback to `position_ms`.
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
    PLAYBACK.pending_seek_ms.store(clamped, Ordering::SeqCst);
    PLAYBACK.position_ms.store(clamped, Ordering::Relaxed);
    Ok(())
}

/// Returns current playback status, active track specs, and position.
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
    PlaybackState {
        status,
        current_track,
        position_ms: PLAYBACK.position_ms.load(Ordering::Relaxed),
        duration_ms: PLAYBACK.duration_ms.load(Ordering::Relaxed),
        decoder_backend,
        bit_perfect: is_bit_perfect(),
        signal_path: get_signal_path(),
    }
}

/// Returns the latest lock-free L/R RMS & Peak dB telemetry snapshot.
#[uniffi::export]
pub fn get_vu_levels() -> VuLevels {
    VU_METER.snapshot()
}

/// Fetches 3-tier synchronized lyrics (Local .lrc -> Embedded -> LRCLIB -> NetEase -> QQ Music)
/// with offline Pinyin/Romaji transliteration and Vietnamese translation cached to `.lrc`.
#[uniffi::export]
pub fn get_lyrics(
    track_path: String,
    title: String,
    artist: String,
    album: String,
    duration_ms: u64,
) -> LyricsResult {
    lyrics::fetch_lyrics(Path::new(&track_path), &title, &artist, &album, duration_ms)
}

/// Adjusts the `[offset:...]` tag in the sidecar `.lrc` file by `delta_ms` (e.g., ±100ms).
#[uniffi::export]
pub fn adjust_lyrics_offset(track_path: String, delta_ms: i64) -> Result<i64, AudioEngineError> {
    lyrics::adjust_offset(Path::new(&track_path), delta_ms)
        .map_err(|detail| AudioEngineError::IoError { detail })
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
