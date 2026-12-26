//! Lofty tag and audio spec reader (bit depth, sample rate, bitrate, embedded cover art).

use lofty::config::ParseOptions;
use lofty::file::{AudioFile, FileType, TaggedFile, TaggedFileExt};
use lofty::mp4::{Mp4Codec, Mp4File};
use lofty::probe::Probe;
use lofty::tag::Accessor;
use std::fs::{self, File};
use std::path::Path;
use std::process::Command;
use std::time::UNIX_EPOCH;

/// Audio quality tier badge classification matching `ARCHITECTURE.md`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum AudioQualityTier {
    /// 16-24bit / <= 48kHz lossless (FLAC, ALAC, WAV, AIFF, APE, WavPack)
    Lossless,
    /// > 48kHz lossless
    HiResLossless,
    /// Direct Stream Digital (.dsf / .dff)
    Dsd,
    /// Lossy compressed audio (MP3, OPUS, AAC, Vorbis, etc.)
    Lossy,
    /// Unable to determine format properties
    Unknown,
}

impl AudioQualityTier {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Lossless => "Lossless",
            Self::HiResLossless => "Hi-Res Lossless",
            Self::Dsd => "DSD",
            Self::Lossy => "Lossy",
            Self::Unknown => "Unknown",
        }
    }

    pub fn from_db_str(s: &str) -> Self {
        match s {
            "Lossless" => Self::Lossless,
            "Hi-Res Lossless" => Self::HiResLossless,
            "DSD" => Self::Dsd,
            "Lossy" => Self::Lossy,
            _ => Self::Unknown,
        }
    }
}

/// Extracted track metadata and technical audio specifications.
#[derive(Debug, Clone)]
pub struct TrackMetadata {
    pub path: String,
    pub file_name: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
    pub bit_depth: u32,
    pub sample_rate_hz: u32,
    pub bitrate_kbps: u32,
    pub channels: u32,
    pub format: String,
    pub quality_tier: AudioQualityTier,
    pub has_cover: bool,
    pub modified_at: i64,
}

const SUPPORTED_EXTENSIONS: &[&str] = &[
    "flac", "alac", "m4a", "mp4", "wav", "wave", "dsf", "dff", "ape", "opus", "mp3", "ogg", "aac",
    "aiff", "aif", "wv",
];

/// Returns true if the file has a supported audio extension.
pub fn is_supported_audio_file(path: &Path) -> bool {
    path.is_file()
        && path
            .extension()
            .and_then(|e| e.to_str())
            .map(|e| SUPPORTED_EXTENSIONS.contains(&e.to_ascii_lowercase().as_str()))
            .unwrap_or(false)
}

/// Classifies the audio quality badge per `ARCHITECTURE.md` section 3.1.
pub fn classify_quality_tier(
    format: &str,
    sample_rate_hz: u32,
    bit_depth: u32,
) -> AudioQualityTier {
    let fmt = format.to_ascii_uppercase();
    if fmt == "DSF" || fmt == "DFF" || fmt == "DSD" {
        return AudioQualityTier::Dsd;
    }

    let is_lossless = matches!(
        fmt.as_str(),
        "FLAC" | "ALAC" | "WAV" | "AIFF" | "APE" | "WAVPACK" | "WV" | "PCM"
    );
    if is_lossless {
        if sample_rate_hz > 48_000 {
            return AudioQualityTier::HiResLossless;
        }
        // 16-24bit / <=48kHz lossless (or >24-bit <=48kHz PCM)
        let _ = bit_depth;
        return AudioQualityTier::Lossless;
    }

    if matches!(
        fmt.as_str(),
        "MP3" | "OPUS" | "AAC" | "VORBIS" | "OGG" | "MPC" | "SPEEX" | "M4A"
    ) {
        return AudioQualityTier::Lossy;
    }

    AudioQualityTier::Unknown
}

fn format_from_extension(path: &Path) -> String {
    match path
        .extension()
        .and_then(|e| e.to_str())
        .map(|s| s.to_ascii_lowercase())
        .as_deref()
    {
        Some("flac") => "FLAC".to_string(),
        Some("alac") => "ALAC".to_string(),
        Some("wav" | "wave") => "WAV".to_string(),
        Some("dsf") => "DSF".to_string(),
        Some("dff") => "DFF".to_string(),
        Some("ape") => "APE".to_string(),
        Some("opus") => "OPUS".to_string(),
        Some("mp3") => "MP3".to_string(),
        Some("ogg") => "VORBIS".to_string(),
        Some("aac") => "AAC".to_string(),
        Some("aiff" | "aif") => "AIFF".to_string(),
        Some("wv") => "WAVPACK".to_string(),
        Some("m4a" | "mp4") => "M4A".to_string(),
        Some(ext) => ext.to_ascii_uppercase(),
        None => "UNKNOWN".to_string(),
    }
}

fn detect_mp4_codec(path: &Path) -> Option<String> {
    let mut file = File::open(path).ok()?;
    let mp4 = Mp4File::read_from(&mut file, ParseOptions::new()).ok()?;
    let codec = match mp4.properties().codec() {
        Some(Mp4Codec::ALAC) => "ALAC",
        Some(Mp4Codec::AAC) => "AAC",
        Some(Mp4Codec::MP3) => "MP3",
        Some(Mp4Codec::FLAC) => "FLAC",
        _ => return None,
    };
    Some(codec.to_string())
}

fn detect_format_name(tagged_file: &TaggedFile, path: &Path) -> String {
    match tagged_file.file_type() {
        FileType::Flac => "FLAC".to_string(),
        FileType::Wav => "WAV".to_string(),
        FileType::Dsf => "DSF".to_string(),
        FileType::Dff => "DFF".to_string(),
        FileType::Ape => "APE".to_string(),
        FileType::Opus => "OPUS".to_string(),
        FileType::Mpeg => "MP3".to_string(),
        FileType::Aac => "AAC".to_string(),
        FileType::Aiff => "AIFF".to_string(),
        FileType::Vorbis => "VORBIS".to_string(),
        FileType::WavPack => "WAVPACK".to_string(),
        FileType::Mpc => "MPC".to_string(),
        FileType::Speex => "SPEEX".to_string(),
        FileType::Mp4 => detect_mp4_codec(path).unwrap_or_else(|| {
            if tagged_file.properties().bit_depth().is_some() {
                "ALAC".to_string()
            } else {
                "AAC".to_string()
            }
        }),
        _ => format_from_extension(path),
    }
}

fn file_modified_epoch(path: &Path) -> i64 {
    fs::metadata(path)
        .and_then(|m| m.modified())
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

fn fallback_stem(path: &Path) -> (String, String) {
    let file_name = path
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("Unknown")
        .to_string();
    let stem = path
        .file_stem()
        .and_then(|s| s.to_str())
        .filter(|s| !s.trim().is_empty())
        .unwrap_or("Unknown Track")
        .to_string();
    (file_name, stem)
}

/// Optional `ffprobe` fallback for files whose headers fail Lofty parsing.
fn read_with_ffprobe_fallback(path: &Path) -> Option<(u64, u32, u32, u32, u32, String)> {
    let output = Command::new("ffprobe")
        .args([
            "-v",
            "error",
            "-select_streams",
            "a:0",
            "-show_entries",
            "stream=codec_name,sample_rate,channels,bits_per_raw_sample,bits_per_sample,bit_rate:format=duration,bit_rate",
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
    let mut codec_name = None::<String>;
    let mut sample_rate = 0u32;
    let mut channels = 0u32;
    let mut bit_depth = 0u32;
    let mut bitrate_bps = 0u64;
    let mut duration_sec = 0.0f64;

    for line in text.lines() {
        if let Some((k, v)) = line.split_once('=') {
            let v = v.trim();
            if v.is_empty() || v == "N/A" {
                continue;
            }
            match k.trim() {
                "codec_name" => codec_name = Some(v.to_ascii_uppercase()),
                "sample_rate" => sample_rate = v.parse().unwrap_or(0),
                "channels" => channels = v.parse().unwrap_or(0),
                "bits_per_raw_sample" | "bits_per_sample" => {
                    if bit_depth == 0 {
                        bit_depth = v.parse().unwrap_or(0);
                    }
                }
                "bit_rate" => {
                    if bitrate_bps == 0 {
                        bitrate_bps = v.parse().unwrap_or(0);
                    }
                }
                "duration" => duration_sec = v.parse().unwrap_or(0.0),
                _ => {}
            }
        }
    }

    let format = codec_name
        .map(|c| {
            if c.starts_with("PCM_") {
                format_from_extension(path)
            } else if c.starts_with("DSD_") {
                format_from_extension(path)
            } else {
                c
            }
        })
        .unwrap_or_else(|| format_from_extension(path));

    let duration_ms = if duration_sec.is_finite() && duration_sec > 0.0 {
        (duration_sec * 1000.0).round() as u64
    } else {
        0
    };
    let bitrate_kbps = (bitrate_bps / 1000) as u32;
    Some((
        duration_ms,
        bit_depth,
        sample_rate,
        bitrate_kbps,
        channels,
        format,
    ))
}

/// Reads metadata and audio specifications from `path` using `lofty`, with graceful fallback
/// if headers are corrupted or unrecognized.
pub fn read_metadata(path: &Path) -> Result<TrackMetadata, String> {
    if !path.is_file() {
        return Err(format!("Audio file does not exist: {}", path.display()));
    }

    let path_str = path.to_string_lossy().to_string();
    let (file_name, stem) = fallback_stem(path);
    let modified_at = file_modified_epoch(path);

    let parsed = lofty::read_from_path(path).or_else(|_| {
        Probe::open(path)?
            .guess_file_type()?
            .read()
    });

    match parsed {
        Ok(tagged_file) => {
            let tag = tagged_file
                .primary_tag()
                .or_else(|| tagged_file.first_tag());

            let title = tag
                .and_then(|t| t.title().map(|s| s.trim().to_string()))
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| stem.clone());
            let artist = tag
                .and_then(|t| t.artist().map(|s| s.trim().to_string()))
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "Unknown Artist".to_string());
            let album = tag
                .and_then(|t| t.album().map(|s| s.trim().to_string()))
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "Unknown Album".to_string());
            let has_cover = tag.map(|t| !t.pictures().is_empty()).unwrap_or(false);

            let props = tagged_file.properties();
            let duration_ms = props.duration().as_millis() as u64;
            let sample_rate_hz = props.sample_rate().unwrap_or(0);
            let channels = props.channels().unwrap_or(2) as u32;
            let format = detect_format_name(&tagged_file, path);
            let bit_depth = props.bit_depth().map(|b| b as u32).unwrap_or_else(|| {
                if format == "DSF" || format == "DFF" {
                    1
                } else {
                    0
                }
            });
            let bitrate_kbps = props
                .audio_bitrate()
                .or_else(|| props.overall_bitrate())
                .unwrap_or_else(|| {
                    if sample_rate_hz > 0 && bit_depth > 0 && channels > 0 {
                        ((sample_rate_hz as u64 * bit_depth as u64 * channels as u64) / 1000) as u32
                    } else {
                        0
                    }
                });
            let quality_tier = classify_quality_tier(&format, sample_rate_hz, bit_depth);

            Ok(TrackMetadata {
                path: path_str,
                file_name,
                title,
                artist,
                album,
                duration_ms,
                bit_depth,
                sample_rate_hz,
                bitrate_kbps,
                channels,
                format,
                quality_tier,
                has_cover,
                modified_at,
            })
        }
        Err(_) => {
            // Corrupted header or unsupported tag container: degrade gracefully without crashing.
            let (duration_ms, bit_depth, sample_rate_hz, bitrate_kbps, channels, format) =
                read_with_ffprobe_fallback(path)
                    .unwrap_or_else(|| (0, 0, 0, 0, 2, format_from_extension(path)));
            let quality_tier = classify_quality_tier(&format, sample_rate_hz, bit_depth);

            Ok(TrackMetadata {
                path: path_str,
                file_name,
                title: stem,
                artist: "Unknown Artist".to_string(),
                album: "Unknown Album".to_string(),
                duration_ms,
                bit_depth,
                sample_rate_hz,
                bitrate_kbps,
                channels,
                format,
                quality_tier,
                has_cover: false,
                modified_at,
            })
        }
    }
}

/// Extracts embedded cover art bytes via `lofty`, falling back to common sidecar art files.
pub fn read_cover_art(path: &Path) -> Option<Vec<u8>> {
    if let Ok(tagged_file) = lofty::read_from_path(path)
        .or_else(|_| Probe::open(path)?.guess_file_type()?.read())
    {
        if let Some(tag) = tagged_file
            .primary_tag()
            .or_else(|| tagged_file.first_tag())
        {
            if let Some(pic) = tag.pictures().first() {
                return Some(pic.data().to_vec());
            }
        }
    }

    let parent = path.parent()?;
    for name in [
        "cover.jpg",
        "cover.jpeg",
        "cover.png",
        "folder.jpg",
        "folder.jpeg",
        "folder.png",
        "front.jpg",
        "front.png",
    ] {
        let candidate = parent.join(name);
        if candidate.is_file() {
            if let Ok(bytes) = fs::read(candidate) {
                return Some(bytes);
            }
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    #[test]
    fn classifies_audio_quality_tiers() {
        assert_eq!(
            classify_quality_tier("FLAC", 44_100, 16),
            AudioQualityTier::Lossless
        );
        assert_eq!(
            classify_quality_tier("WAV", 48_000, 24),
            AudioQualityTier::Lossless
        );
        assert_eq!(
            classify_quality_tier("FLAC", 96_000, 24),
            AudioQualityTier::HiResLossless
        );
        assert_eq!(
            classify_quality_tier("ALAC", 192_000, 24),
            AudioQualityTier::HiResLossless
        );
        assert_eq!(
            classify_quality_tier("DSF", 2_822_400, 1),
            AudioQualityTier::Dsd
        );
        assert_eq!(
            classify_quality_tier("DFF", 5_644_800, 1),
            AudioQualityTier::Dsd
        );
        assert_eq!(
            classify_quality_tier("OPUS", 48_000, 0),
            AudioQualityTier::Lossy
        );
        assert_eq!(
            classify_quality_tier("MP3", 44_100, 0),
            AudioQualityTier::Lossy
        );
    }

    #[test]
    fn reads_valid_wav_and_survives_corrupted_header() {
        let dir = std::env::temp_dir().join("kuroaudio_meta_test");
        let _ = fs::create_dir_all(&dir);

        // Minimal 16-bit 48kHz stereo PCM WAV (0.1s = 4800 frames)
        let wav_path = dir.join("test_tone.wav");
        let sample_rate: u32 = 48_000;
        let channels: u16 = 2;
        let bits: u16 = 16;
        let data_bytes: u32 = 4_800 * (channels as u32) * ((bits / 8) as u32);
        let mut f = File::create(&wav_path).unwrap();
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
        f.write_all(&vec![0u8; data_bytes as usize]).unwrap();

        let meta = read_metadata(&wav_path).unwrap();
        assert_eq!(meta.format, "WAV");
        assert_eq!(meta.sample_rate_hz, 48_000);
        assert_eq!(meta.bit_depth, 16);
        assert_eq!(meta.channels, 2);
        assert_eq!(meta.quality_tier, AudioQualityTier::Lossless);
        assert!(meta.duration_ms >= 90 && meta.duration_ms <= 110);

        // Corrupted FLAC header must not crash
        let corrupt_path = dir.join("broken_header.flac");
        fs::write(&corrupt_path, b"NOT_A_VALID_FLAC_HEADER_123456").unwrap();
        let corrupt_meta = read_metadata(&corrupt_path).unwrap();
        assert_eq!(corrupt_meta.title, "broken_header");
        assert_eq!(corrupt_meta.format, "FLAC");
        assert_eq!(corrupt_meta.quality_tier, AudioQualityTier::Lossless);

        let _ = fs::remove_dir_all(&dir);
    }
}
