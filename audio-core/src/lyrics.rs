//! Multi-source synchronized lyrics fetcher (Local .lrc -> Embedded -> LRCLIB -> NetEase -> QQ Music)
//! with robust markup stripping, language detection, offline/online transliteration,
//! target-language-aware translation and clean `.lrc` caching.

use lofty::file::TaggedFileExt;
use lofty::probe::Probe;
use lofty::tag::ItemKey;
use pinyin::ToPinyin;
use serde::{Deserialize, Serialize};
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
    /// Language detected from the original lyric text (ISO-639-1, e.g. `vi`, `en`, `zh`, `ja`).
    pub detected_language: String,
    /// Target translation language requested by the UI/settings.
    pub target_language: String,
    /// True when at least one line has a non-empty translation different from the original.
    pub has_translation: bool,
}

/// Metadata for a supported lyrics provider.
#[derive(Debug, Clone, uniffi::Record)]
pub struct LyricsSourceInfo {
    pub id: String,
    pub label: String,
}

/// Returns all supported lyrics sources in priority order.
pub fn supported_sources() -> Vec<LyricsSourceInfo> {
    vec![
        LyricsSourceInfo { id: "auto".to_string(), label: "Tự động".to_string() },
        LyricsSourceInfo { id: "local_lrc".to_string(), label: "Local .lrc".to_string() },
        LyricsSourceInfo { id: "embedded".to_string(), label: "Embedded".to_string() },
        LyricsSourceInfo { id: "lrclib".to_string(), label: "LRCLIB".to_string() },
        LyricsSourceInfo { id: "netease".to_string(), label: "NetEase".to_string() },
        LyricsSourceInfo { id: "qq".to_string(), label: "QQ Music".to_string() },
        LyricsSourceInfo { id: "kugou".to_string(), label: "KuGou".to_string() },
        LyricsSourceInfo { id: "lyrics_ovh".to_string(), label: "Lyrics.ovh".to_string() },
    ]
}

fn source_label(source_id: &str) -> &'static str {
    match source_id {
        "local_lrc" => "Local .lrc",
        "embedded" => "Embedded",
        "lrclib" => "LRCLIB",
        "netease" => "NetEase",
        "qq" => "QQ Music",
        "kugou" => "KuGou",
        "lyrics_ovh" => "Lyrics.ovh",
        _ => "Tự động",
    }
}

fn fnv1a_hash(bytes: &[u8]) -> u64 {
    let mut hash: u64 = 0xcbf29ce484222325;
    for &b in bytes {
        hash ^= b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    hash
}

fn compute_lines_hash(lines: &[LyricLine]) -> u64 {
    let mut h: u64 = 0xcbf29ce484222325;
    for l in lines {
        for &b in l.original.as_bytes() {
            h ^= b as u64;
            h = h.wrapping_mul(0x100000001b3);
        }
        h ^= b'\n' as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    h
}

fn lyrics_cache_dir() -> PathBuf {
    std::env::temp_dir().join("kuroaudio_lyrics_cache")
}

fn source_cache_path(track_path: &Path, source_id: &str) -> PathBuf {
    let path_hash = fnv1a_hash(track_path.to_string_lossy().as_bytes());
    let safe_id: String = source_id
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '_' { c } else { '_' })
        .collect();
    lyrics_cache_dir().join(format!("{path_hash:016x}_{safe_id}.json"))
}

#[derive(Serialize, Deserialize)]
struct CachedLyricLine {
    timestamp_ms: u64,
    original: String,
    transliteration: String,
    translation: String,
}

#[derive(Serialize, Deserialize)]
struct CachedSourceLyrics {
    source: String,
    offset_ms: i64,
    content_hash: u64,
    target_language: String,
    lines: Vec<CachedLyricLine>,
}

fn load_source_cache(track_path: &Path, source_id: &str, target: &str, auto_translate: bool) -> Option<LyricsResult> {
    let cache_file = source_cache_path(track_path, source_id);
    let raw = fs::read_to_string(cache_file).ok()?;
    let cached: CachedSourceLyrics = serde_json::from_str(&raw).ok()?;
    let mut lines: Vec<LyricLine> = cached
        .lines
        .into_iter()
        .map(|l| LyricLine {
            timestamp_ms: l.timestamp_ms,
            original: l.original,
            transliteration: l.transliteration,
            translation: l.translation,
        })
        .collect();
    if lines.is_empty() {
        return None;
    }
    clean_all(&mut lines);
    let current_hash = compute_lines_hash(&lines);
    if current_hash != cached.content_hash {
        for l in &mut lines {
            l.transliteration.clear();
            l.translation.clear();
        }
    }
    let detected = detect_language(&lines);
    let need_tr = lines.iter().any(|l| !l.original.is_empty() && l.transliteration.is_empty());
    let need_translation = auto_translate
        && detected != target
        && (cached.target_language != target
            || lines.iter().any(|l| !l.original.is_empty() && l.translation.is_empty()));
    if need_tr || need_translation {
        enrich_lines(&mut lines, target, need_tr, need_translation);
        save_source_cache(track_path, source_id, &cached.source, cached.offset_ms, target, &lines);
    }
    Some(finalize_result(lines, cached.offset_ms, &cached.source, target))
}

fn save_source_cache(
    track_path: &Path,
    source_id: &str,
    source_label_str: &str,
    offset_ms: i64,
    target_lang: &str,
    lines: &[LyricLine],
) {
    let dir = lyrics_cache_dir();
    let _ = fs::create_dir_all(&dir);
    let payload = CachedSourceLyrics {
        source: source_label_str.to_string(),
        offset_ms,
        content_hash: compute_lines_hash(lines),
        target_language: target_lang.to_string(),
        lines: lines
            .iter()
            .map(|l| CachedLyricLine {
                timestamp_ms: l.timestamp_ms,
                original: l.original.clone(),
                transliteration: l.transliteration.clone(),
                translation: l.translation.clone(),
            })
            .collect(),
    };
    if let Ok(json) = serde_json::to_string(&payload) {
        let _ = fs::write(source_cache_path(track_path, source_id), json);
    }
}

pub fn sidecar_lrc_path(track_path: &Path) -> PathBuf {
    track_path.with_extension("lrc")
}

fn is_timestamp_inner(s: &str) -> bool {
    let trimmed = s.trim();
    let Some((m, rest)) = trimmed.split_once(':') else {
        return false;
    };
    let m_ok = !m.is_empty() && m.len() <= 3 && m.chars().all(|c| c.is_ascii_digit());
    if !m_ok {
        return false;
    }
    if let Some((sec, frac)) = rest.split_once('.') {
        return !sec.is_empty()
            && sec.len() <= 2
            && sec.chars().all(|c| c.is_ascii_digit())
            && !frac.is_empty()
            && frac.len() <= 4
            && frac.chars().all(|c| c.is_ascii_digit());
    }
    !rest.is_empty() && rest.len() <= 2 && rest.chars().all(|c| c.is_ascii_digit())
}

/// Removes karaoke/word tags `<mm:ss.xx>` and inline timestamps `[mm:ss.xx]` (including spaced ones) anywhere in text.
pub fn strip_inline_timestamps(input: &str) -> String {
    let chars: Vec<char> = input.chars().collect();
    let mut out = String::with_capacity(input.len());
    let mut i = 0usize;
    while i < chars.len() {
        let ch = chars[i];
        if ch == '<' || ch == '[' {
            let close = if ch == '<' { '>' } else { ']' };
            if let Some(rel_end) = chars[i + 1..].iter().position(|&c| c == close) {
                let inner: String = chars[i + 1..i + 1 + rel_end].iter().filter(|c| !c.is_whitespace()).collect();
                if is_timestamp_inner(&inner) {
                    i += rel_end + 2;
                    continue;
                }
            }
        }
        out.push(ch);
        i += 1;
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn has_cjk(text: &str) -> bool {
    text.chars().any(|c| ('\u{4E00}'..='\u{9FFF}').contains(&c))
}

fn has_kana(text: &str) -> bool {
    text.chars().any(|c| ('\u{3040}'..='\u{30FF}').contains(&c))
}

fn has_hangul(text: &str) -> bool {
    text.chars().any(|c| ('\u{AC00}'..='\u{D7A3}').contains(&c))
}

fn has_thai(text: &str) -> bool {
    text.chars().any(|c| ('\u{0E00}'..='\u{0E7F}').contains(&c))
}

fn has_cyrillic(text: &str) -> bool {
    text.chars().any(|c| ('\u{0400}'..='\u{04FF}').contains(&c))
}

fn has_arabic(text: &str) -> bool {
    text.chars().any(|c| ('\u{0600}'..='\u{06FF}').contains(&c))
}

fn has_greek(text: &str) -> bool {
    text.chars().any(|c| ('\u{0370}'..='\u{03FF}').contains(&c))
}

fn has_vietnamese_chars(text: &str) -> bool {
    text.chars().any(|c| {
        ('\u{1EA0}'..='\u{1EF9}').contains(&c)
            || matches!(c, 'ă' | 'Ă' | 'â' | 'Â' | 'đ' | 'Đ' | 'ê' | 'Ê' | 'ô' | 'Ô' | 'ơ' | 'Ơ' | 'ư' | 'Ư')
    })
}

fn latin_word_score(text_lower: &str, words: &[&str]) -> usize {
    text_lower
        .split(|c: char| !c.is_alphabetic())
        .filter(|w| words.contains(w))
        .count()
}

/// Lightweight language detection based on dominant script and Latin stopwords.
pub fn detect_language(lines: &[LyricLine]) -> String {
    let sample: String = lines
        .iter()
        .filter(|l| !l.original.is_empty())
        .take(24)
        .map(|l| l.original.as_str())
        .collect::<Vec<_>>()
        .join(" ");
    if sample.trim().is_empty() {
        return "und".to_string();
    }
    if has_hangul(&sample) && !has_cjk(&sample) {
        return "ko".to_string();
    }
    if has_kana(&sample) {
        return "ja".to_string();
    }
    if has_cjk(&sample) {
        return "zh".to_string();
    }
    if has_thai(&sample) {
        return "th".to_string();
    }
    if has_cyrillic(&sample) {
        return "ru".to_string();
    }
    if has_arabic(&sample) {
        return "ar".to_string();
    }
    if has_greek(&sample) {
        return "el".to_string();
    }
    if has_vietnamese_chars(&sample) {
        return "vi".to_string();
    }
    let lower = sample.to_lowercase();
    let vi_stop = [
        "và", "của", "không", "người", "tôi", "anh", "em", "yêu", "được", "trong", "đã", "là",
        "có", "cho", "một", "này", "đến", "với", "những", "khi", "lòng", "tim", "đời", "nhau",
    ];
    let en_stop = [
        "the", "and", "you", "that", "with", "have", "this", "from", "they", "know", "love",
        "your", "i'm", "don't", "it's", "we're", "want", "never", "all", "are", "was", "for",
    ];
    let es_stop = ["que", "los", "las", "por", "para", "con", "una", "como", "pero", "más"];
    let fr_stop = ["les", "des", "une", "dans", "pour", "pas", "vous", "nous", "avec", "sur"];
    let pt_stop = ["não", "uma", "com", "para", "você", "meu", "minha", "coração", "amor"];
    let scores = [
        ("vi", latin_word_score(&lower, &vi_stop)),
        ("en", latin_word_score(&lower, &en_stop)),
        ("es", latin_word_score(&lower, &es_stop)),
        ("fr", latin_word_score(&lower, &fr_stop)),
        ("pt", latin_word_score(&lower, &pt_stop)),
    ];
    let (best, best_score) = scores
        .iter()
        .copied()
        .max_by_key(|(_, s)| *s)
        .unwrap_or(("en", 0));
    if best_score >= 2 {
        best.to_string()
    } else {
        "en".to_string()
    }
}

fn normalize_target_lang(lang: &str) -> String {
    let trimmed = lang.trim().to_ascii_lowercase();
    if trimmed.is_empty() {
        "vi".to_string()
    } else {
        trimmed
    }
}

fn clean_line(mut line: LyricLine) -> LyricLine {
    line.original = strip_inline_timestamps(&line.original);
    line.transliteration = strip_inline_timestamps(&line.transliteration);
    line.translation = strip_inline_timestamps(&line.translation);
    if line.transliteration == line.original {
        line.transliteration.clear();
    }
    if line.translation == line.original {
        line.translation.clear();
    }
    line
}

fn clean_all(lines: &mut [LyricLine]) -> bool {
    let mut dirty = false;
    for l in lines.iter_mut() {
        let before = (
            l.original.clone(),
            l.transliteration.clone(),
            l.translation.clone(),
        );
        let cleaned = clean_line(l.clone());
        l.original = cleaned.original;
        l.transliteration = cleaned.transliteration;
        l.translation = cleaned.translation;
        if (l.original.clone(), l.transliteration.clone(), l.translation.clone()) != before {
            dirty = true;
        }
    }
    dirty
}

fn has_translation(lines: &[LyricLine]) -> bool {
    lines
        .iter()
        .any(|l| !l.translation.is_empty() && l.translation != l.original)
}

fn finalize_result(
    mut lines: Vec<LyricLine>,
    offset_ms: i64,
    source: &str,
    target_lang: &str,
) -> LyricsResult {
    clean_all(&mut lines);
    let target = normalize_target_lang(target_lang);
    let detected = detect_language(&lines);
    if detected == target {
        // Source and target languages match: never show a duplicate translation.
        for l in lines.iter_mut() {
            l.translation.clear();
        }
    }
    LyricsResult {
        has_translation: has_translation(&lines),
        lines,
        offset_ms,
        source: source.to_string(),
        detected_language: detected,
        target_language: target,
    }
}

/// Fetches 3-tier synchronized lyrics following priority:
/// Local `.lrc` -> Embedded tag -> LRCLIB -> NetEase -> QQ Music.
pub fn fetch_lyrics(
    track_path: &Path,
    title: &str,
    artist: &str,
    album: &str,
    duration_ms: u64,
    target_lang: &str,
    auto_translate: bool,
) -> LyricsResult {
    fetch_lyrics_from_source(
        track_path,
        title,
        artist,
        album,
        duration_ms,
        target_lang,
        auto_translate,
        "auto",
    )
}

/// Fetches lyrics from either `"auto"` (priority fallback) or an explicit `source_id`
/// (`local_lrc`, `embedded`, `lrclib`, `netease`, `qq`, `kugou`, `lyrics_ovh`).
/// `local_lrc` is 100% read-only; other sources are cached per `(track_path, source_id)` in JSON.
pub fn fetch_lyrics_from_source(
    track_path: &Path,
    title: &str,
    artist: &str,
    album: &str,
    duration_ms: u64,
    target_lang: &str,
    auto_translate: bool,
    source_id: &str,
) -> LyricsResult {
    let target = normalize_target_lang(target_lang);
    let sid = if source_id.trim().is_empty() { "auto" } else { source_id.trim() };

    if sid != "auto" {
        if let Some(res) = fetch_single_source(
            track_path,
            title,
            artist,
            album,
            duration_ms,
            &target,
            auto_translate,
            sid,
        ) {
            return res;
        }
        return LyricsResult {
            lines: Vec::new(),
            offset_ms: 0,
            source: source_label(sid).to_string(),
            detected_language: "und".to_string(),
            target_language: target,
            has_translation: false,
        };
    }

    for candidate in [
        "local_lrc",
        "embedded",
        "lrclib",
        "netease",
        "qq",
        "kugou",
        "lyrics_ovh",
    ] {
        if let Some(res) = fetch_single_source(
            track_path,
            title,
            artist,
            album,
            duration_ms,
            &target,
            auto_translate,
            candidate,
        ) {
            return res;
        }
    }

    LyricsResult {
        lines: Vec::new(),
        offset_ms: 0,
        source: "None".to_string(),
        detected_language: "und".to_string(),
        target_language: target,
        has_translation: false,
    }
}

fn fetch_single_source(
    track_path: &Path,
    title: &str,
    artist: &str,
    album: &str,
    duration_ms: u64,
    target: &str,
    auto_translate: bool,
    source_id: &str,
) -> Option<LyricsResult> {
    if source_id == "local_lrc" {
        let lrc_path = sidecar_lrc_path(track_path);
        if lrc_path.is_file() {
            if let Ok(content) = fs::read_to_string(&lrc_path) {
                let (mut lines, offset_ms) = parse_lrc(&content);
                if !lines.is_empty() {
                    clean_all(&mut lines);
                    let detected = detect_language(&lines);
                    let need_tr = lines
                        .iter()
                        .any(|l| !l.original.is_empty() && l.transliteration.is_empty());
                    let need_translation = auto_translate
                        && detected != target
                        && lines
                            .iter()
                            .any(|l| !l.original.is_empty() && l.translation.is_empty());
                    if need_tr || need_translation {
                        enrich_lines(&mut lines, target, need_tr, need_translation);
                    }
                    // local_lrc is 100% read-only: never overwrite the user's .lrc file
                    return Some(finalize_result(lines, offset_ms, "Local .lrc", target));
                }
            }
        }
        return None;
    }

    if let Some(cached) = load_source_cache(track_path, source_id, target, auto_translate) {
        return Some(cached);
    }

    let raw_text = match source_id {
        "embedded" => read_embedded_lyrics(track_path),
        "lrclib" => fetch_from_lrclib(title, artist, album, duration_ms),
        "netease" => fetch_from_netease(title, artist, duration_ms),
        "qq" => fetch_from_qq(title, artist, duration_ms),
        "kugou" => fetch_from_kugou(title, artist, duration_ms),
        "lyrics_ovh" => fetch_from_lyrics_ovh(title, artist),
        _ => None,
    }?;

    let (mut lines, offset_ms) = parse_lrc(&raw_text);
    if lines.is_empty() {
        lines = parse_plain_lyrics(&raw_text);
    }
    if lines.is_empty() {
        return None;
    }
    clean_all(&mut lines);
    let detected = detect_language(&lines);
    let do_translate = auto_translate && detected != target;
    enrich_lines(&mut lines, target, true, do_translate);
    let label = source_label(source_id);
    save_source_cache(track_path, source_id, label, offset_ms, target, &lines);
    Some(finalize_result(lines, offset_ms, label, target))
}

/// Translates & transliterates existing lines on demand (e.g. when user toggles `Dịch`)
/// and persists a clean cache. Only clean plain text is sent to translation services.
pub fn translate_existing_lyrics(
    track_path: &Path,
    mut lines: Vec<LyricLine>,
    offset_ms: i64,
    target_lang: &str,
) -> Vec<LyricLine> {
    if lines.is_empty() {
        return lines;
    }
    let target = normalize_target_lang(target_lang);
    clean_all(&mut lines);
    let detected = detect_language(&lines);
    let need_tr = lines
        .iter()
        .any(|l| !l.original.is_empty() && l.transliteration.is_empty());
    let need_translation = detected != target
        && lines
            .iter()
            .any(|l| !l.original.is_empty() && l.translation.is_empty());
    if detected == target {
        for l in lines.iter_mut() {
            l.translation.clear();
        }
    }
    if need_tr || need_translation {
        enrich_lines(&mut lines, &target, need_tr, need_translation);
        let _ = save_lrc(&sidecar_lrc_path(track_path), &lines, offset_ms);
    }
    lines
}

/// Adjusts `[offset:...]` in the sidecar `.lrc` file by `delta_ms` and persists it.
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

/// Removes the sidecar `.lrc` cache for a single track.
pub fn clear_cache_file(track_path: &Path) -> Result<(), String> {
    let lrc_path = sidecar_lrc_path(track_path);
    if lrc_path.is_file() {
        fs::remove_file(&lrc_path).map_err(|e| format!("Failed to remove .lrc cache: {e}"))?;
    }
    Ok(())
}

fn read_embedded_lyrics(path: &Path) -> Option<String> {
    let tagged = lofty::read_from_path(path)
        .or_else(|_| Probe::open(path)?.guess_file_type()?.read())
        .ok()?;
    let tag = tagged.primary_tag().or_else(|| tagged.first_tag())?;
    tag.get_string(ItemKey::Lyrics).map(|s| s.to_string())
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

        let raw_text = remaining.trim();
        for ts in timestamps {
            let entry = map.entry(ts).or_insert_with(|| LyricLine {
                timestamp_ms: ts,
                original: String::new(),
                transliteration: String::new(),
                translation: String::new(),
            });

            if let Some(tr) = raw_text.strip_prefix("[tr]") {
                let cleaned = strip_inline_timestamps(tr);
                if !cleaned.is_empty() {
                    entry.transliteration = cleaned;
                }
            } else if let Some(vi) = raw_text.strip_prefix("[vi]") {
                let cleaned = strip_inline_timestamps(vi);
                if !cleaned.is_empty() {
                    entry.translation = cleaned;
                }
            } else if entry.original.is_empty() {
                entry.original = strip_inline_timestamps(raw_text);
            }
        }
    }

    let mut lines: Vec<LyricLine> = map
        .into_values()
        .map(clean_line)
        .filter(|l| !l.original.is_empty() || !l.transliteration.is_empty() || !l.translation.is_empty())
        .collect();
    // Drop metadata-only header lines such as "作词 : ..." left by providers? Keep them; they are
    // legitimate timed lines in many LRC files.
    for l in lines.iter_mut() {
        if l.translation == l.original {
            l.translation.clear();
        }
        if l.transliteration == l.original {
            l.transliteration.clear();
        }
    }
    (lines, offset_ms)
}

fn parse_plain_lyrics(content: &str) -> Vec<LyricLine> {
    content
        .lines()
        .map(|l| strip_inline_timestamps(l.trim()))
        .filter(|l| !l.is_empty())
        .enumerate()
        .map(|(i, l)| LyricLine {
            timestamp_ms: (i as u64) * 3_000,
            original: l,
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
            0 => 0,
            1 => f_trim.parse::<u64>().ok()? * 100,
            2 => f_trim.parse::<u64>().ok()? * 10,
            _ => f_trim.get(..3)?.parse::<u64>().ok()?,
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
    for raw in lines {
        let l = clean_line(raw.clone());
        let ts = format_timestamp(l.timestamp_ms);
        out.push_str(&format!("{ts}{}\n", l.original));
        if !l.transliteration.is_empty() && l.transliteration != l.original {
            out.push_str(&format!("{ts}[tr]{}\n", l.transliteration));
        }
        if !l.translation.is_empty() && l.translation != l.original {
            out.push_str(&format!("{ts}[vi]{}\n", l.translation));
        }
    }
    fs::write(path, out).map_err(|e| format!("Failed to write .lrc file: {e}"))
}

fn enrich_lines(lines: &mut [LyricLine], target_lang: &str, do_transliteration: bool, do_translation: bool) {
    clean_all(lines);

    if do_transliteration {
        let mut need_online_romanize: Vec<usize> = Vec::new();
        for (idx, line) in lines.iter_mut().enumerate() {
            if !line.transliteration.is_empty() || line.original.is_empty() {
                continue;
            }
            if let Some(offline) = transliterate_offline(&line.original) {
                if offline != line.original {
                    line.transliteration = offline;
                }
            } else if has_non_latin_script(&line.original) {
                need_online_romanize.push(idx);
            }
        }

        if !need_online_romanize.is_empty() {
            let subset: Vec<String> = need_online_romanize
                .iter()
                .map(|&i| strip_inline_timestamps(&lines[i].original))
                .collect();
            if let Some(romans) = romanize_online(&subset) {
                for (&idx, rom) in need_online_romanize.iter().zip(romans.into_iter()) {
                    let cleaned = strip_inline_timestamps(&rom);
                    if !cleaned.is_empty() && cleaned != lines[idx].original {
                        lines[idx].transliteration = cleaned;
                    }
                }
            }
        }
    }

    if !do_translation {
        return;
    }
    let target = normalize_target_lang(target_lang);
    let detected = detect_language(lines);
    if detected == target {
        for l in lines.iter_mut() {
            l.translation.clear();
        }
        return;
    }

    let non_empty_indices: Vec<usize> = lines
        .iter()
        .enumerate()
        .filter(|(_, l)| !l.original.is_empty() && l.translation.is_empty())
        .map(|(i, _)| i)
        .collect();
    if non_empty_indices.is_empty() {
        return;
    }
    let originals: Vec<String> = non_empty_indices
        .iter()
        .map(|&i| strip_inline_timestamps(&lines[i].original))
        .collect();
    if let Some(translated) = translate_lines(&originals, &detected, &target) {
        for (&idx, tr) in non_empty_indices.iter().zip(translated.into_iter()) {
            let cleaned = strip_inline_timestamps(&tr);
            if !cleaned.is_empty() && cleaned != lines[idx].original {
                lines[idx].translation = cleaned;
            }
        }
    }
}

fn has_non_latin_script(text: &str) -> bool {
    text.chars().any(|c| {
        c.is_alphabetic() && !matches!(c, '\u{0000}'..='\u{024F}' | '\u{1E00}'..='\u{1EFF}')
    })
}

/// Offline transliteration:
/// - Korean Hangul (`0xAC00..=0xD7A3`) -> Revised Romanization
/// - Japanese Kana only -> `wana_kana` Romaji
/// - Chinese Hanzi only -> `pinyin` with tone marks
/// Returns `None` for Kanji/Thai/Cyrillic/Arabic/Greek (handled online via `dt=rm`).
fn transliterate_offline(text: &str) -> Option<String> {
    if has_hangul(text) && !has_cjk(text) {
        let rom = hangul_to_roman(text);
        return if rom != text { Some(rom) } else { None };
    }

    if has_kana(text) && !has_cjk(text) {
        let rom = text.to_romaji();
        return if rom != text && !rom.trim().is_empty() {
            Some(rom)
        } else {
            None
        };
    }

    if has_cjk(text) && !has_kana(text) && !has_hangul(text) {
        let mut parts = Vec::new();
        for ch in text.chars() {
            if let Some(py) = ch.to_pinyin() {
                parts.push(py.with_tone().to_string());
            } else if !ch.is_whitespace() {
                parts.push(ch.to_string());
            }
        }
        let joined = parts.join(" ");
        return if !joined.is_empty() && joined != text {
            Some(joined)
        } else {
            None
        };
    }

    None
}

/// Lightweight offline Korean Hangul (`0xAC00..=0xD7A3`) Revised Romanization.
fn hangul_to_roman(text: &str) -> String {
    const INITIALS: [&str; 19] = [
        "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t",
        "p", "h",
    ];
    const MEDIALS: [&str; 21] = [
        "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo",
        "we", "wi", "yu", "eu", "ui", "i",
    ];
    const FINALS: [&str; 28] = [
        "", "k", "k", "k", "n", "n", "n", "t", "l", "l", "l", "l", "l", "l", "l", "l", "m", "p",
        "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t",
    ];

    let mut out = String::with_capacity(text.len() * 2);
    for ch in text.chars() {
        let code = ch as u32;
        if (0xAC00..=0xD7A3).contains(&code) {
            let idx = code - 0xAC00;
            let initial = (idx / (21 * 28)) as usize;
            let medial = ((idx % (21 * 28)) / 28) as usize;
            let final_c = (idx % 28) as usize;
            out.push_str(INITIALS[initial]);
            out.push_str(MEDIALS[medial]);
            out.push_str(FINALS[final_c]);
        } else {
            out.push(ch);
        }
    }
    out
}

fn romanize_online(lines: &[String]) -> Option<Vec<String>> {
    if lines.is_empty() {
        return Some(Vec::new());
    }
    let joined = lines.join("\n");
    let agent = build_ureq_agent();
    let resp = agent
        .get("https://translate.googleapis.com/translate_a/single")
        .query("client", "gtx")
        .query("sl", "auto")
        .query("tl", "en")
        .query("dt", "rm")
        .query("q", &joined)
        .call()
        .ok()?;

    let val: serde_json::Value = resp.into_json().ok()?;
    let segments = val.get(0)?.as_array()?;
    let mut full_rom = String::new();
    for seg in segments {
        if let Some(rom) = seg.get(3).and_then(|v| v.as_str()) {
            full_rom.push_str(rom);
            full_rom.push('\n');
        }
    }
    let split: Vec<String> = full_rom.lines().map(|s| s.trim().to_string()).collect();
    if split.len() == lines.len() {
        Some(split)
    } else {
        // Fallback: translate each line individually so indices always align.
        let mut out = Vec::with_capacity(lines.len());
        for line in lines {
            let resp = agent
                .get("https://translate.googleapis.com/translate_a/single")
                .query("client", "gtx")
                .query("sl", "auto")
                .query("tl", "en")
                .query("dt", "rm")
                .query("q", line)
                .call()
                .ok()?;
            let v: serde_json::Value = resp.into_json().ok()?;
            let mut rom = String::new();
            for seg in v.get(0)?.as_array()? {
                if let Some(part) = seg.get(3).and_then(|x| x.as_str()) {
                    rom.push_str(part);
                }
            }
            out.push(rom.trim().to_string());
        }
        Some(out)
    }
}

fn translate_lines(lines: &[String], source_lang: &str, target_lang: &str) -> Option<Vec<String>> {
    if lines.is_empty() {
        return Some(Vec::new());
    }
    let clean: Vec<String> = lines
        .iter()
        .map(|l| strip_inline_timestamps(l))
        .collect();
    if clean.iter().all(|l| l.trim().is_empty()) {
        return None;
    }

    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(12))
        .build();

    let request_batch = |input: &str| -> Option<String> {
        let resp = agent
            .get("https://translate.googleapis.com/translate_a/single")
            .query("client", "gtx")
            .query("sl", source_lang)
            .query("tl", target_lang)
            .query("dt", "t")
            .query("q", input)
            .call()
            .ok()?;
        let val: serde_json::Value = resp.into_json().ok()?;
        let segments = val.get(0)?.as_array()?;
        let mut full = String::new();
        for seg in segments {
            if let Some(part) = seg.get(0).and_then(|v| v.as_str()) {
                full.push_str(part);
            }
        }
        Some(full)
    };

    // Prefer a single newline-joined batch (fast, preserves line mapping).
    let joined = clean.join("\n");
    if let Some(full) = request_batch(&joined) {
        let split: Vec<String> = full
            .split('\n')
            .map(|s| s.trim().to_string())
            .collect();
        if split.len() == clean.len() {
            return Some(split);
        }
    }

    // Fallback: translate each line individually and align by exact index.
    let mut out = Vec::with_capacity(clean.len());
    for line in &clean {
        if line.trim().is_empty() {
            out.push(String::new());
            continue;
        }
        let translated = request_batch(line)?;
        out.push(translated.trim().to_string());
    }
    Some(out)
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
        .timeout(Duration::from_secs(8))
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
        .timeout(Duration::from_secs(8))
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
        .timeout(Duration::from_secs(8))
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

fn fetch_from_kugou(title: &str, artist: &str, duration_ms: u64) -> Option<String> {
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(5))
        .build();
    let keyword = format!("{title} {artist}");
    let dur_str = duration_ms.to_string();
    let resp = agent
        .get("https://krcs.kugou.com/search")
        .query("ver", "1")
        .query("man", "yes")
        .query("client", "mobi")
        .query("keyword", &keyword)
        .query("duration", &dur_str)
        .call()
        .ok()?;
    let val: serde_json::Value = resp.into_json().ok()?;
    let first = val.get("candidates")?.as_array()?.first()?;
    let id = first.get("id")?.as_str()?;
    let accesskey = first.get("accesskey")?.as_str()?;

    let dl_resp = agent
        .get("https://krcs.kugou.com/download")
        .query("ver", "1")
        .query("client", "pc")
        .query("id", id)
        .query("accesskey", accesskey)
        .query("fmt", "lrc")
        .query("charset", "utf8")
        .call()
        .ok()?;
    let dl_val: serde_json::Value = dl_resp.into_json().ok()?;
    let b64 = dl_val.get("content")?.as_str()?;
    let bytes = decode_base64(b64)?;
    let text = String::from_utf8(bytes).ok()?;
    if text.trim().is_empty() {
        None
    } else {
        Some(text)
    }
}

fn fetch_from_lyrics_ovh(title: &str, artist: &str) -> Option<String> {
    if title.trim().is_empty() || artist.trim().is_empty() {
        return None;
    }
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(5))
        .build();
    let enc_artist = url_encode_component(artist.trim());
    let enc_title = url_encode_component(title.trim());
    let url = format!("https://api.lyrics.ovh/v1/{enc_artist}/{enc_title}");
    let resp = agent.get(&url).call().ok()?;
    let val: serde_json::Value = resp.into_json().ok()?;
    val.get("lyrics")?
        .as_str()
        .map(|s| s.to_string())
        .filter(|s| !s.trim().is_empty())
}

fn url_encode_component(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for &b in s.as_bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{:02X}", b));
        }
    }
    out
}

fn decode_base64(input: &str) -> Option<Vec<u8>> {
    let mut out = Vec::with_capacity(input.len() * 3 / 4);
    let mut buf: u32 = 0;
    let mut bits: u8 = 0;
    for b in input.bytes() {
        if b.is_ascii_whitespace() || b == b'=' {
            continue;
        }
        let val = match b {
            b'A'..=b'Z' => b - b'A',
            b'a'..=b'z' => b - b'a' + 26,
            b'0'..=b'9' => b - b'0' + 52,
            b'+' => 62,
            b'/' => 63,
            _ => return None,
        } as u32;
        buf = (buf << 6) | val;
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push(((buf >> bits) & 0xFF) as u8);
        }
    }
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strips_karaoke_and_line_timestamps() {
        let s = "Hello <00:12.34>world <00:14.500>again";
        assert_eq!(strip_inline_timestamps(s), "Hello world again");
        let s2 = "[00:10.50]Line one <00:11.20>two [00:01.000]three";
        assert_eq!(strip_inline_timestamps(s2), "Line one two three");
    }

    #[test]
    fn detects_script_and_skips_same_language_translation() {
        let vi = vec![LyricLine {
            timestamp_ms: 0,
            original: "Anh yêu em nhiều lắm".to_string(),
            transliteration: String::new(),
            translation: String::new(),
        }];
        assert_eq!(detect_language(&vi), "vi");
        let zh = vec![LyricLine {
            timestamp_ms: 0,
            original: "我爱你".to_string(),
            transliteration: String::new(),
            translation: String::new(),
        }];
        assert_eq!(detect_language(&zh), "zh");
        assert_eq!(transliterate_offline("我爱你").as_deref(), Some("wǒ ài nǐ"));
    }
}

/// Build a ureq HTTP client with TLS enabled (uses ureq's built-in `tls` feature).
pub fn build_ureq_agent() -> ureq::Agent {
    ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(10))
        .timeout_read(Duration::from_secs(60))
        .build()
}
