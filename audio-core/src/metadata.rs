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

/// Cleans tag text without ever cutting valid characters: strips NULs, BOMs, zero-width
/// characters and surrounding control/whitespace characters, and normalises inner NULs.
pub fn clean_tag_text(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len());
    for ch in raw.chars() {
        if ch == '\0' || ch == '\u{FEFF}' || ch == '\u{200B}' || ch == '\u{200E}' || ch == '\u{200F}'
        {
            continue;
        }
        if ch.is_control() && ch != '\n' && ch != '\t' {
            continue;
        }
        out.push(ch);
    }
    out.trim_matches(|c: char| c.is_whitespace()).to_string()
}

#[derive(Debug, Clone, Default)]
struct DsdHeaderMeta {
    format: String,
    sample_rate_hz: u32,
    channels: u32,
    bit_depth: u32,
    duration_ms: u64,
    bitrate_kbps: u32,
    title: Option<String>,
    artist: Option<String>,
}

fn parse_dsf_header_meta(path: &Path) -> Option<DsdHeaderMeta> {
    use std::io::{Read, Seek, SeekFrom};
    let mut f = File::open(path).ok()?;
    let mut head = [0u8; 28];
    f.read_exact(&mut head).ok()?;
    if &head[0..4] != b"DSD " {
        return None;
    }
    let mut meta = DsdHeaderMeta {
        format: "DSF".to_string(),
        ..Default::default()
    };
    let mut sample_count = 0u64;
    for _ in 0..64 {
        let mut hdr = [0u8; 12];
        if f.read_exact(&mut hdr).is_err() {
            break;
        }
        let size = u64::from_le_bytes(hdr[4..12].try_into().ok()?);
        if size < 12 {
            break;
        }
        match &hdr[0..4] {
            b"fmt " => {
                let body_len = (size - 12).min(1024) as usize;
                let mut body = vec![0u8; body_len];
                f.read_exact(&mut body).ok()?;
                if body.len() >= 36 {
                    meta.channels = u32::from_le_bytes(body[12..16].try_into().ok()?);
                    meta.sample_rate_hz = u32::from_le_bytes(body[16..20].try_into().ok()?);
                    let bits = u32::from_le_bytes(body[20..24].try_into().ok()?);
                    sample_count = u64::from_le_bytes(body[24..32].try_into().ok()?);
                    meta.bit_depth = if bits >= 8 { 1 } else { bits.max(1) };
                }
                let skip = (size - 12).saturating_sub(body_len as u64);
                if skip > 0 {
                    let _ = f.seek(SeekFrom::Current(skip as i64));
                }
            }
            b"data" => break,
            _ => {
                if f.seek(SeekFrom::Current((size - 12) as i64)).is_err() {
                    break;
                }
            }
        }
    }
    if meta.sample_rate_hz > 0 {
        let bits_total = if meta.bit_depth == 1 { sample_count } else { sample_count * 8 };
        meta.duration_ms = (bits_total as u128 * 1000 / meta.sample_rate_hz as u128) as u64;
        meta.bitrate_kbps = ((meta.sample_rate_hz as u64 * meta.channels.max(1) as u64) / 1000) as u32;
    }
    Some(meta)
}

fn parse_dff_header_meta(path: &Path) -> Option<DsdHeaderMeta> {
    use std::io::{Read, Seek, SeekFrom};
    let mut f = File::open(path).ok()?;
    let mut head = [0u8; 16];
    f.read_exact(&mut head).ok()?;
    if &head[0..4] != b"FRM8" || &head[12..16] != b"DSD " {
        return None;
    }
    let mut meta = DsdHeaderMeta {
        format: "DFF".to_string(),
        bit_depth: 1,
        ..Default::default()
    };
    for _ in 0..128 {
        let mut ch_hdr = [0u8; 12];
        if f.read_exact(&mut ch_hdr).is_err() {
            break;
        }
        let size = u64::from_be_bytes(ch_hdr[4..12].try_into().ok()?);
        if size < 12 {
            break;
        }
        let body_len = size - 12;
        match &ch_hdr[0..4] {
            b"PROP" => {
                let start = f.stream_position().ok()?;
                let end = start + body_len;
                let mut form = [0u8; 4];
                if f.read_exact(&mut form).is_ok() && &form == b"SND " {
                    while f.stream_position().ok()? + 12 <= end {
                        let mut sh = [0u8; 12];
                        if f.read_exact(&mut sh).is_err() {
                            break;
                        }
                        let ss = u64::from_be_bytes(sh[4..12].try_into().ok()?);
                        if ss < 12 {
                            break;
                        }
                        let sb = ss - 12;
                        match &sh[0..4] {
                            b"FS  " if sb >= 4 => {
                                let mut b = [0u8; 4];
                                f.read_exact(&mut b).ok()?;
                                meta.sample_rate_hz = u32::from_be_bytes(b);
                                let skip = sb - 4;
                                if skip > 0 {
                                    f.seek(SeekFrom::Current(skip as i64)).ok()?;
                                }
                            }
                            b"CHNL" if sb >= 2 => {
                                let mut b = [0u8; 2];
                                f.read_exact(&mut b).ok()?;
                                meta.channels = u16::from_be_bytes(b) as u32;
                                let skip = sb - 2;
                                if skip > 0 {
                                    f.seek(SeekFrom::Current(skip as i64)).ok()?;
                                }
                            }
                            _ => {
                                if f.seek(SeekFrom::Current(sb as i64)).is_err() {
                                    break;
                                }
                            }
                        }
                    }
                }
                f.seek(SeekFrom::Start(start + body_len)).ok()?;
            }
            b"DSD " => {
                let bytes = body_len;
                let ch = meta.channels.max(1) as u64;
                let bits_per_ch = (bytes / ch).saturating_mul(8);
                if meta.sample_rate_hz > 0 {
                    meta.duration_ms = (bits_per_ch as u128 * 1000 / meta.sample_rate_hz as u128) as u64;
                    meta.bitrate_kbps = ((meta.sample_rate_hz as u64 * ch) / 1000) as u32;
                }
                break;
            }
            b"DIIN" => {
                let mut body = vec![0u8; body_len.min(4096) as usize];
                f.read_exact(&mut body).ok()?;
                let mut pos = 0usize;
                while pos + 12 <= body.len() {
                    let cid = &body[pos..pos + 4];
                    let csz = u32::from_be_bytes(body[pos + 4..pos + 8].try_into().ok()?) as usize;
                    if csz < 4 || pos + csz > body.len() {
                        break;
                    }
                    let val = String::from_utf8_lossy(&body[pos + 4..pos + csz]).to_string();
                    let val = clean_tag_text(&val);
                    if cid == b"FTXT" && !val.is_empty() && meta.title.is_none() {
                        meta.title = Some(val);
                    } else if cid == b"FART" && !val.is_empty() && meta.artist.is_none() {
                        meta.artist = Some(val);
                    }
                    pos += csz + (csz & 1);
                }
                let skip = body_len.saturating_sub(body.len() as u64);
                if skip > 0 {
                    f.seek(SeekFrom::Current(skip as i64)).ok()?;
                }
            }
            _ => {
                if f.seek(SeekFrom::Current(body_len as i64)).is_err() {
                    break;
                }
            }
        }
    }
    Some(meta)
}

fn read_dsd_header_meta(path: &Path) -> Option<DsdHeaderMeta> {
    let ext = path
        .extension()
        .and_then(|e| e.to_str())
        .map(|s| s.to_ascii_lowercase())
        .unwrap_or_default();
    if ext == "dsf" {
        parse_dsf_header_meta(path)
    } else if ext == "dff" {
        parse_dff_header_meta(path)
    } else {
        None
    }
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
                .and_then(|t| t.title().map(|s| clean_tag_text(&s)))
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| stem.clone());
            let artist = tag
                .and_then(|t| t.artist().map(|s| clean_tag_text(&s)))
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "Unknown Artist".to_string());
            let album = tag
                .and_then(|t| t.album().map(|s| clean_tag_text(&s)))
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "Unknown Album".to_string());
            let has_cover = tag.map(|t| !t.pictures().is_empty()).unwrap_or(false);

            let props = tagged_file.properties();
            let mut duration_ms = props.duration().as_millis() as u64;
            let mut sample_rate_hz = props.sample_rate().unwrap_or(0);
            let mut channels = props.channels().unwrap_or(2) as u32;
            let format = detect_format_name(&tagged_file, path);
            let mut bit_depth = props.bit_depth().map(|b| b as u32).unwrap_or_else(|| {
                if format == "DSF" || format == "DFF" {
                    1
                } else {
                    0
                }
            });
            let mut bitrate_kbps = props
                .audio_bitrate()
                .or_else(|| props.overall_bitrate())
                .unwrap_or_else(|| {
                    if sample_rate_hz > 0 && bit_depth > 0 && channels > 0 {
                        ((sample_rate_hz as u64 * bit_depth as u64 * channels as u64) / 1000) as u32
                    } else {
                        0
                    }
                });
            // For DSF/DFF headers Lofty may report missing/incorrect properties; the native
            // header parser fills in the real 1-bit DSD rate, channel count and duration.
            if format == "DSF" || format == "DFF" {
                if let Some(dsd) = read_dsd_header_meta(path) {
                    if dsd.sample_rate_hz > 0 {
                        sample_rate_hz = dsd.sample_rate_hz;
                    }
                    if dsd.channels > 0 {
                        channels = dsd.channels;
                    }
                    if dsd.duration_ms > 0 {
                        duration_ms = dsd.duration_ms;
                    }
                    if bit_depth == 0 || dsd.bit_depth > 0 {
                        bit_depth = 1;
                    }
                    if bitrate_kbps == 0 {
                        bitrate_kbps = dsd.bitrate_kbps;
                    }
                }
            }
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
            if let Some(dsd) = read_dsd_header_meta(path) {
                let quality_tier = classify_quality_tier(&dsd.format, dsd.sample_rate_hz, dsd.bit_depth);
                return Ok(TrackMetadata {
                    path: path_str,
                    file_name,
                    title: dsd.title.unwrap_or(stem),
                    artist: dsd.artist.unwrap_or_else(|| "Unknown Artist".to_string()),
                    album: "Unknown Album".to_string(),
                    duration_ms: dsd.duration_ms,
                    bit_depth: dsd.bit_depth.max(1),
                    sample_rate_hz: dsd.sample_rate_hz,
                    bitrate_kbps: dsd.bitrate_kbps,
                    channels: dsd.channels.max(1),
                    format: dsd.format,
                    quality_tier,
                    has_cover: false,
                    modified_at,
                });
            }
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
