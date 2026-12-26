//! Multi-source synchronized lyrics fetcher (Local .lrc -> Embedded -> LRCLIB -> NetEase -> QQ Music)
//! with offline Pinyin/Romaji transliteration, Vietnamese translation, and 3-tier `.lrc` caching.

use lofty::file::TaggedFileExt;
use lofty::probe::Probe;
use lofty::tag::ItemKey;
use pinyin::ToPinyin;
use serde::Deserialize;
use std::collections::BTreeMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::time::Duration;
use wana_kana::ConvertJapanese;

/// A single synchronized 3-tier lyric line.
#[derive(Debug, Clone, uniffi::Record)]
pub struct LyricLine {
    pub timestamp_ms: u64,
    pub original: String,
    pub transliteration: String,
    pub translation: String,
}

/// Complete lyrics payload returned to Kotlin UI.
#[derive(Debug, Clone, uniffi::Record)]
pub struct LyricsResult {
    pub lines: Vec<LyricLine>,
    pub offset_ms: i64,
    pub source: String,
}

pub fn sidecar_lrc_path(track_path: &Path) -> PathBuf {
    track_path.with_extension("lrc")
}

/// Fetches 3-tier synchronized lyrics following priority:
/// Local `.lrc` -> Embedded tag -> LRCLIB -> NetEase -> QQ Music.
pub fn fetch_lyrics(
    track_path: &Path,
    title: &str,
    artist: &str,
    album: &str,
    duration_ms: u64,
) -> LyricsResult {
    let lrc_path = sidecar_lrc_path(track_path);

    // 1. Local `.lrc` sidecar file
    if lrc_path.is_file() {
        if let Ok(content) = fs::read_to_string(&lrc_path) {
            let (mut lines, offset_ms) = parse_lrc(&content);
            if !lines.is_empty() {
                let needs_enrichment = lines
                    .iter()
                    .any(|l| !l.original.is_empty() && l.transliteration.is_empty() && l.translation.is_empty());
                if needs_enrichment {
                    enrich_lines(&mut lines);
                    let _ = save_lrc(&lrc_path, &lines, offset_ms);
                }
                return LyricsResult {
                    lines,
                    offset_ms,
                    source: "Local .lrc".to_string(),
                };
            }
        }
    }

    // 2. Embedded lyrics tag via Lofty
    if let Some(embedded) = read_embedded_lyrics(track_path) {
        let (mut lines, offset_ms) = parse_lrc(&embedded);
        if lines.is_empty() {
            lines = parse_plain_lyrics(&embedded);
        }
        if !lines.is_empty() {
            enrich_lines(&mut lines);
            let _ = save_lrc(&lrc_path, &lines, offset_ms);
            return LyricsResult {
                lines,
                offset_ms,
                source: "Embedded".to_string(),
            };
        }
    }

    // 3. LRCLIB API
    if let Some(raw_lrc) = fetch_from_lrclib(title, artist, album, duration_ms) {
        let (mut lines, offset_ms) = parse_lrc(&raw_lrc);
        if lines.is_empty() {
            lines = parse_plain_lyrics(&raw_lrc);
        }
        if !lines.is_empty() {
            enrich_lines(&mut lines);
            let _ = save_lrc(&lrc_path, &lines, offset_ms);
            return LyricsResult {
                lines,
                offset_ms,
                source: "LRCLIB".to_string(),
            };
        }
    }

    // 4. NetEase Cloud Music API
    if let Some(raw_lrc) = fetch_from_netease(title, artist, duration_ms) {
        let (mut lines, offset_ms) = parse_lrc(&raw_lrc);
        if !lines.is_empty() {
            enrich_lines(&mut lines);
            let _ = save_lrc(&lrc_path, &lines, offset_ms);
            return LyricsResult {
                lines,
                offset_ms,
                source: "NetEase".to_string(),
            };
        }
    }

    // 5. QQ Music API
    if let Some(raw_lrc) = fetch_from_qq(title, artist, duration_ms) {
        let (mut lines, offset_ms) = parse_lrc(&raw_lrc);
        if !lines.is_empty() {
            enrich_lines(&mut lines);
            let _ = save_lrc(&lrc_path, &lines, offset_ms);
            return LyricsResult {
                lines,
                offset_ms,
                source: "QQ Music".to_string(),
            };
        }
    }

    LyricsResult {
        lines: Vec::new(),
        offset_ms: 0,
        source: "None".to_string(),
    }
}

/// Adjusts `[offset:...]` in the sidecar `.lrc` file by `delta_ms` (e.g., ±100ms) and persists it.
pub fn adjust_offset(track_path: &Path, delta_ms: i64) -> Result<i64, String> {
    let lrc_path = sidecar_lrc_path(track_path);
    if !lrc_path.is_file() {
        return Err("No local .lrc file found for this track".to_string());
    }
    let content = fs::read_to_string(&lrc_path)
        .map_err(|e| format!("Failed to read .lrc file: {e}"))?;
    let (lines, current_offset) = parse_lrc(&content);
    let new_offset = current_offset + delta_ms;
    save_lrc(&lrc_path, &lines, new_offset)?;
    Ok(new_offset)
}

fn read_embedded_lyrics(path: &Path) -> Option<String> {
    let tagged = lofty::read_from_path(path)
        .or_else(|_| Probe::open(path)?.guess_file_type()?.read())
        .ok()?;
    let tag = tagged.primary_tag().or_else(|| tagged.first_tag())?;
    tag.get_string(&ItemKey::Lyrics).map(|s| s.to_string())
}

fn parse_lrc(content: &str) -> (Vec<LyricLine>, i64) {
    let mut offset_ms = 0i64;
    let mut map: BTreeMap<u64, LyricLine> = BTreeMap::new();

    for raw_line in content.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }

        if let Some(rest) = line.strip_prefix("[offset:") {
            if let Some(val) = rest.strip_suffix(']') {
                if let Ok(parsed) = val.trim().parse::<i64>() {
                    offset_ms = parsed;
                }
            }
            continue;
        }

        let mut remaining = line;
        let mut timestamps = Vec::new();
        while remaining.starts_with('[') {
            if let Some(close_idx) = remaining.find(']') {
                let tag_inner = &remaining[1..close_idx];
                if let Some(ts) = parse_timestamp_ms(tag_inner) {
                    timestamps.push(ts);
                    remaining = &remaining[close_idx + 1..];
                    continue;
                }
            }
            break;
        }

        if timestamps.is_empty() {
            continue;
        }

        let text = remaining.trim();
        for ts in timestamps {
            let entry = map.entry(ts).or_insert_with(|| LyricLine {
                timestamp_ms: ts,
                original: String::new(),
                transliteration: String::new(),
                translation: String::new(),
            });

            if let Some(tr) = text.strip_prefix("[tr]") {
                entry.transliteration = tr.trim().to_string();
            } else if let Some(vi) = text.strip_prefix("[vi]") {
                entry.translation = vi.trim().to_string();
            } else if entry.original.is_empty() {
                entry.original = text.to_string();
            }
        }
    }

    (map.into_values().collect(), offset_ms)
}

fn parse_plain_lyrics(content: &str) -> Vec<LyricLine> {
    content
        .lines()
        .map(str::trim)
        .filter(|l| !l.is_empty())
        .enumerate()
        .map(|(i, l)| LyricLine {
            timestamp_ms: (i as u64) * 3_000,
            original: l.to_string(),
            transliteration: String::new(),
            translation: String::new(),
        })
        .collect()
}

fn parse_timestamp_ms(tag: &str) -> Option<u64> {
    let (min_str, sec_part) = tag.split_once(':')?;
    let mins: u64 = min_str.trim().parse().ok()?;
    let (sec_str, frac_ms) = if let Some((s, f)) = sec_part.split_once('.') {
        let secs: u64 = s.trim().parse().ok()?;
        let f_trim = f.trim();
        let ms = match f_trim.len() {
            1 => f_trim.parse::<u64>().ok()? * 100,
            2 => f_trim.parse::<u64>().ok()? * 10,
            _ => f_trim[..3].parse::<u64>().ok()?,
        };
        (secs, ms)
    } else {
        (sec_part.trim().parse::<u64>().ok()?, 0)
    };
    Some(mins * 60_000 + sec_str * 1_000 + frac_ms)
}

fn format_timestamp(ms: u64) -> String {
    let mins = ms / 60_000;
    let secs = (ms % 60_000) / 1_000;
    let centis = (ms % 1_000) / 10;
    format!("[{mins:02}:{secs:02}.{centis:02}]")
}

fn save_lrc(path: &Path, lines: &[LyricLine], offset_ms: i64) -> Result<(), String> {
    let mut out = String::new();
    out.push_str(&format!("[offset:{offset_ms}]\n"));
    for l in lines {
        let ts = format_timestamp(l.timestamp_ms);
        out.push_str(&format!("{ts}{}\n", l.original));
        if !l.transliteration.is_empty() {
            out.push_str(&format!("{ts}[tr]{}\n", l.transliteration));
        }
        if !l.translation.is_empty() {
            out.push_str(&format!("{ts}[vi]{}\n", l.translation));
        }
    }
    fs::write(path, out).map_err(|e| format!("Failed to write .lrc file: {e}"))
}

fn enrich_lines(lines: &mut [LyricLine]) {
    for line in lines.iter_mut() {
        if line.transliteration.is_empty() && !line.original.is_empty() {
            line.transliteration = transliterate_offline(&line.original);
        }
    }

    // Batch translate non-empty lines to Vietnamese if online.
    let originals: Vec<String> = lines.iter().map(|l| l.original.clone()).collect();
    if let Some(translated) = translate_lines_to_vi(&originals) {
        for (line, vi) in lines.iter_mut().zip(translated.into_iter()) {
            if line.translation.is_empty() {
                line.translation = vi;
            }
        }
    }
}

/// Offline transliteration: `wana_kana` for Japanese (Hiragana/Katakana -> Romaji)
/// and `pinyin` for Chinese Hanzi.
fn transliterate_offline(text: &str) -> String {
    let has_kana = text
        .chars()
        .any(|c| ('\u{3040}'..='\u{30FF}').contains(&c));
    if has_kana {
        return text.to_romaji();
    }

    let has_cjk = text
        .chars()
        .any(|c| ('\u{4E00}'..='\u{9FFF}').contains(&c));
    if has_cjk {
        let mut parts = Vec::new();
        for ch in text.chars() {
            if let Some(py) = ch.to_pinyin() {
                parts.push(py.with_tone().to_string());
            } else if !ch.is_whitespace() {
                parts.push(ch.to_string());
            }
        }
        return parts.join(" ");
    }

    String::new()
}

fn translate_lines_to_vi(lines: &[String]) -> Option<Vec<String>> {
    if lines.is_empty() {
        return Some(Vec::new());
    }
    let joined = lines.join("\n");
    if joined.trim().is_empty() {
        return None;
    }

    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(6))
        .build();
    let resp = agent
        .get("https://translate.googleapis.com/translate_a/single")
        .query("client", "gtx")
        .query("sl", "auto")
        .query("tl", "vi")
        .query("dt", "t")
        .query("q", &joined)
        .call()
        .ok()?;

    let val: serde_json::Value = resp.into_json().ok()?;
    let segments = val.get(0)?.as_array()?;
    let mut full_vi = String::new();
    for seg in segments {
        if let Some(part) = seg.get(0).and_then(|v| v.as_str()) {
            full_vi.push_str(part);
        }
    }

    let split: Vec<String> = full_vi.lines().map(|s| s.trim().to_string()).collect();
    if split.len() == lines.len() {
        Some(split)
    } else {
        None
    }
}

#[derive(Deserialize)]
struct LrclibResponse {
    #[serde(rename = "syncedLyrics")]
    synced_lyrics: Option<String>,
    #[serde(rename = "plainLyrics")]
    plain_lyrics: Option<String>,
    duration: Option<f64>,
}

fn fetch_from_lrclib(
    title: &str,
    artist: &str,
    album: &str,
    duration_ms: u64,
) -> Option<String> {
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(6))
        .build();

    let dur_sec = (duration_ms / 1000).to_string();
    if let Ok(resp) = agent
        .get("https://lrclib.net/api/get")
        .query("track_name", title)
        .query("artist_name", artist)
        .query("album_name", album)
        .query("duration", &dur_sec)
        .call()
    {
        if let Ok(item) = resp.into_json::<LrclibResponse>() {
            if let Some(lrc) = item.synced_lyrics.or(item.plain_lyrics) {
                return Some(lrc);
            }
        }
    }

    if let Ok(resp) = agent
        .get("https://lrclib.net/api/search")
        .query("track_name", title)
        .query("artist_name", artist)
        .call()
    {
        if let Ok(items) = resp.into_json::<Vec<LrclibResponse>>() {
            let target_sec = duration_ms as f64 / 1000.0;
            for item in items {
                let dur_ok = item
                    .duration
                    .map(|d| (d - target_sec).abs() <= 5.0 || target_sec == 0.0)
                    .unwrap_or(true);
                if dur_ok {
                    if let Some(lrc) = item.synced_lyrics.or(item.plain_lyrics) {
                        return Some(lrc);
                    }
                }
            }
        }
    }
    None
}

fn fetch_from_netease(title: &str, artist: &str, duration_ms: u64) -> Option<String> {
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(6))
        .build();
    let query = format!("{title} {artist}");
    let resp = agent
        .post("https://music.163.com/api/search/get/web")
        .set("Referer", "https://music.163.com/")
        .send_form(&[("s", &query), ("type", "1"), ("limit", "5")])
        .ok()?;

    let val: serde_json::Value = resp.into_json().ok()?;
    let songs = val.get("result")?.get("songs")?.as_array()?;
    let mut best_id = None::<u64>;
    for song in songs {
        let dur = song.get("duration").and_then(|d| d.as_u64()).unwrap_or(0);
        if duration_ms == 0 || (dur as i64 - duration_ms as i64).abs() <= 5_000 {
            best_id = song.get("id").and_then(|id| id.as_u64());
            if best_id.is_some() {
                break;
            }
        }
    }

    let id = best_id?;
    let lrc_resp = agent
        .get("https://music.163.com/api/song/lyric")
        .query("id", &id.to_string())
        .query("lv", "1")
        .call()
        .ok()?;
    let lrc_json: serde_json::Value = lrc_resp.into_json().ok()?;
    lrc_json
        .get("lrc")?
        .get("lyric")?
        .as_str()
        .map(|s| s.to_string())
        .filter(|s| !s.trim().is_empty())
}

fn fetch_from_qq(title: &str, artist: &str, duration_ms: u64) -> Option<String> {
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(6))
        .build();
    let query = format!("{title} {artist}");
    let resp = agent
        .get("https://c.y.qq.com/soso/fcgi-bin/client_search_cp")
        .query("w", &query)
        .query("format", "json")
        .query("n", "5")
        .call()
        .ok()?;

    let val: serde_json::Value = resp.into_json().ok()?;
    let list = val.get("data")?.get("song")?.get("list")?.as_array()?;
    let mut best_mid = None::<String>;
    for song in list {
        let interval_ms = song.get("interval").and_then(|i| i.as_u64()).unwrap_or(0) * 1000;
        if duration_ms == 0 || (interval_ms as i64 - duration_ms as i64).abs() <= 5_000 {
            best_mid = song
                .get("songmid")
                .and_then(|m| m.as_str())
                .map(|s| s.to_string());
            if best_mid.is_some() {
                break;
            }
        }
    }

    let songmid = best_mid?;
    let lrc_resp = agent
        .get("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg")
        .set("Referer", "https://y.qq.com/")
        .query("songmid", &songmid)
        .query("format", "json")
        .query("nobase64", "1")
        .call()
        .ok()?;
    let lrc_json: serde_json::Value = lrc_resp.into_json().ok()?;
    lrc_json
        .get("lyric")?
        .as_str()
        .map(|s| s.to_string())
        .filter(|s| !s.trim().is_empty())
}
