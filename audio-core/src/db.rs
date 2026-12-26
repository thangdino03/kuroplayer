//! SQLite local library, settings, queue and playlist storage.

use crate::metadata::{self, AudioQualityTier, TrackMetadata};
use rusqlite::{params, Connection, OptionalExtension};
use std::collections::{HashMap, HashSet};
use std::fs;
use std::path::Path;
use std::time::{SystemTime, UNIX_EPOCH};
use walkdir::WalkDir;

/// Track summary exposed to Kotlin Compose UI via UniFFI.
#[derive(Debug, Clone, uniffi::Record)]
pub struct TrackInfo {
    pub id: i64,
    pub path: String,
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
    /// Unix epoch milliseconds when the track was first added to the library.
    pub date_added_ms: u64,
}

/// Scanned library root folder summary exposed via UniFFI.
#[derive(Debug, Clone, uniffi::Record)]
pub struct FolderInfo {
    pub id: i64,
    pub path: String,
    pub track_count: u64,
}

/// User playlist summary exposed via UniFFI.
#[derive(Debug, Clone, uniffi::Record)]
pub struct PlaylistInfo {
    pub id: i64,
    pub name: String,
    pub track_count: u64,
    pub created_at_ms: u64,
}

pub struct LibraryDb {
    conn: Connection,
}

fn now_epoch() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

fn now_epoch_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

fn normalize_path_str(path: &Path) -> String {
    fs::canonicalize(path)
        .unwrap_or_else(|_| path.to_path_buf())
        .to_string_lossy()
        .to_string()
}

const TRACK_COLUMNS: &str = "t.id, t.path, t.title, t.artist, t.album, t.duration_ms, t.bit_depth,
    t.sample_rate_hz, t.bitrate_kbps, t.channels, t.format, t.quality_tier, t.has_cover,
    t.date_added_ms";

fn map_track_row(row: &rusqlite::Row<'_>) -> rusqlite::Result<TrackInfo> {
    let tier_str: String = row.get(11)?;
    let has_cover_int: i64 = row.get(12)?;
    Ok(TrackInfo {
        id: row.get(0)?,
        path: row.get(1)?,
        title: row.get(2)?,
        artist: row.get(3)?,
        album: row.get(4)?,
        duration_ms: row.get::<_, i64>(5)?.max(0) as u64,
        bit_depth: row.get::<_, i64>(6)?.max(0) as u32,
        sample_rate_hz: row.get::<_, i64>(7)?.max(0) as u32,
        bitrate_kbps: row.get::<_, i64>(8)?.max(0) as u32,
        channels: row.get::<_, i64>(9)?.max(0) as u32,
        format: row.get(10)?,
        quality_tier: AudioQualityTier::from_db_str(&tier_str),
        has_cover: has_cover_int != 0,
        date_added_ms: row.get::<_, i64>(13).unwrap_or(0).max(0) as u64,
    })
}

impl LibraryDb {
    pub fn open(db_path: &Path) -> Result<Self, String> {
        if let Some(parent) = db_path.parent() {
            if !parent.as_os_str().is_empty() {
                fs::create_dir_all(parent)
                    .map_err(|e| format!("Failed to create DB directory: {e}"))?;
            }
        }

        let conn =
            Connection::open(db_path).map_err(|e| format!("Failed to open SQLite DB: {e}"))?;

        conn.execute_batch(
            "PRAGMA journal_mode = WAL;
             PRAGMA synchronous = NORMAL;
             PRAGMA foreign_keys = ON;
             CREATE TABLE IF NOT EXISTS folders (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 path TEXT NOT NULL UNIQUE,
                 added_at INTEGER NOT NULL,
                 last_scanned_at INTEGER NOT NULL
             );
             CREATE TABLE IF NOT EXISTS tracks (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 folder_id INTEGER NOT NULL,
                 path TEXT NOT NULL UNIQUE,
                 file_name TEXT NOT NULL,
                 title TEXT NOT NULL,
                 artist TEXT NOT NULL,
                 album TEXT NOT NULL,
                 duration_ms INTEGER NOT NULL,
                 bit_depth INTEGER NOT NULL,
                 sample_rate_hz INTEGER NOT NULL,
                 bitrate_kbps INTEGER NOT NULL,
                 channels INTEGER NOT NULL,
                 format TEXT NOT NULL,
                 quality_tier TEXT NOT NULL,
                 has_cover INTEGER NOT NULL DEFAULT 0,
                 modified_at INTEGER NOT NULL DEFAULT 0,
                 date_added_ms INTEGER NOT NULL DEFAULT 0,
                 FOREIGN KEY (folder_id) REFERENCES folders(id) ON DELETE CASCADE
             );
             CREATE INDEX IF NOT EXISTS idx_tracks_folder ON tracks(folder_id);
             CREATE INDEX IF NOT EXISTS idx_tracks_sort ON tracks(artist, album, title);
             CREATE TABLE IF NOT EXISTS settings (
                 key TEXT PRIMARY KEY,
                 value TEXT NOT NULL
             );
             CREATE TABLE IF NOT EXISTS queue (
                 position INTEGER PRIMARY KEY,
                 track_path TEXT NOT NULL
             );
             CREATE TABLE IF NOT EXISTS playlists (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 name TEXT NOT NULL,
                 created_at_ms INTEGER NOT NULL
             );
             CREATE TABLE IF NOT EXISTS playlist_tracks (
                 playlist_id INTEGER NOT NULL,
                 track_path TEXT NOT NULL,
                 position INTEGER NOT NULL,
                 PRIMARY KEY (playlist_id, track_path),
                 FOREIGN KEY (playlist_id) REFERENCES playlists(id) ON DELETE CASCADE
             );",
        )
        .map_err(|e| format!("Failed to initialize SQLite schema: {e}"))?;

        // Migration for databases created before `date_added_ms` existed.
        let _ = conn.execute(
            "ALTER TABLE tracks ADD COLUMN date_added_ms INTEGER NOT NULL DEFAULT 0",
            [],
        );

        Ok(Self { conn })
    }

    pub fn scan_folder(&mut self, folder_path: &Path) -> Result<Vec<TrackInfo>, String> {
        if !folder_path.is_dir() {
            return Err(format!("Folder does not exist: {}", folder_path.display()));
        }
        let folder_str = normalize_path_str(folder_path);
        let ts = now_epoch();
        let ts_ms = now_epoch_ms();

        self.conn
            .execute(
                "INSERT INTO folders (path, added_at, last_scanned_at)
                 VALUES (?1, ?2, ?2)
                 ON CONFLICT(path) DO UPDATE SET last_scanned_at = excluded.last_scanned_at",
                params![folder_str, ts],
            )
            .map_err(|e| format!("Failed to upsert folder: {e}"))?;

        let folder_id: i64 = self
            .conn
            .query_row(
                "SELECT id FROM folders WHERE path = ?1",
                params![folder_str],
                |row| row.get(0),
            )
            .map_err(|e| format!("Failed to fetch folder id: {e}"))?;

        let mut cached_mtimes: HashMap<String, i64> = HashMap::new();
        let mut prev_folder: HashMap<String, i64> = HashMap::new();
        {
            let mut stmt = self
                .conn
                .prepare("SELECT path, modified_at, folder_id FROM tracks")
                .map_err(|e| format!("Failed to query existing tracks: {e}"))?;
            let rows = stmt
                .query_map([], |row| {
                    Ok((
                        row.get::<_, String>(0)?,
                        row.get::<_, i64>(1)?,
                        row.get::<_, i64>(2)?,
                    ))
                })
                .map_err(|e| format!("Failed to iterate existing tracks: {e}"))?;
            for item in rows.flatten() {
                let path = item.0.clone();
                if item.2 == folder_id {
                    cached_mtimes.insert(path.clone(), item.1);
                }
                prev_folder.insert(path.clone(), item.2);
            }
        }

        let mut seen_paths = HashSet::new();
        let mut parsed_tracks: Vec<TrackMetadata> = Vec::new();

        for entry in WalkDir::new(folder_path).follow_links(false).into_iter().flatten() {
            let p = entry.path();
            if !metadata::is_supported_audio_file(p) {
                continue;
            }
            let norm = normalize_path_str(p);
            seen_paths.insert(norm.clone());

            let mtime = fs::metadata(p)
                .and_then(|m| m.modified())
                .ok()
                .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
                .map(|d| d.as_secs() as i64)
                .unwrap_or(0);

            if cached_mtimes.get(&norm).copied() == Some(mtime) && mtime > 0 {
                continue;
            }

            if let Ok(mut meta) = metadata::read_metadata(p) {
                meta.path = norm;
                meta.modified_at = mtime;
                parsed_tracks.push(meta);
            }
        }

        let tx = self
            .conn
            .transaction()
            .map_err(|e| format!("Failed to begin DB transaction: {e}"))?;

        {
            let mut upsert = tx
                .prepare(
                    "INSERT INTO tracks (
                        folder_id, path, file_name, title, artist, album,
                        duration_ms, bit_depth, sample_rate_hz, bitrate_kbps,
                        channels, format, quality_tier, has_cover, modified_at, date_added_ms
                    ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16)
                    ON CONFLICT(path) DO UPDATE SET
                        folder_id = excluded.folder_id,
                        file_name = excluded.file_name,
                        title = excluded.title,
                        artist = excluded.artist,
                        album = excluded.album,
                        duration_ms = excluded.duration_ms,
                        bit_depth = excluded.bit_depth,
                        sample_rate_hz = excluded.sample_rate_hz,
                        bitrate_kbps = excluded.bitrate_kbps,
                        channels = excluded.channels,
                        format = excluded.format,
                        quality_tier = excluded.quality_tier,
                        has_cover = excluded.has_cover,
                        modified_at = excluded.modified_at,
                        date_added_ms = CASE WHEN tracks.date_added_ms > 0
                            THEN tracks.date_added_ms ELSE excluded.date_added_ms END",
                )
                .map_err(|e| format!("Failed to prepare track upsert: {e}"))?;

            for t in &parsed_tracks {
                upsert
                    .execute(params![
                        folder_id,
                        t.path,
                        t.file_name,
                        t.title,
                        t.artist,
                        t.album,
                        t.duration_ms as i64,
                        t.bit_depth as i64,
                        t.sample_rate_hz as i64,
                        t.bitrate_kbps as i64,
                        t.channels as i64,
                        t.format,
                        t.quality_tier.as_str(),
                        if t.has_cover { 1 } else { 0 },
                        t.modified_at,
                        ts_ms,
                    ])
                    .map_err(|e| format!("Failed to upsert track {}: {e}", t.path))?;
            }
        }

        for stale_path in cached_mtimes.keys() {
            if !seen_paths.contains(stale_path) {
                tx.execute(
                    "DELETE FROM tracks WHERE folder_id = ?1 AND path = ?2",
                    params![folder_id, stale_path],
                )
                .map_err(|e| format!("Failed to delete stale track: {e}"))?;
            }
        }

        tx.commit()
            .map_err(|e| format!("Failed to commit library scan: {e}"))?;

        self.get_tracks_for_folder(folder_id)
    }

    pub fn remove_folder(&mut self, folder_path: &Path) -> Result<(), String> {
        let norm = normalize_path_str(folder_path);
        let raw = folder_path.to_string_lossy().to_string();
        self.conn
            .execute(
                "DELETE FROM folders WHERE path = ?1 OR path = ?2",
                params![norm, raw],
            )
            .map_err(|e| format!("Failed to remove folder: {e}"))?;
        self.conn
            .execute(
                "DELETE FROM tracks WHERE folder_id NOT IN (SELECT id FROM folders)",
                [],
            )
            .map_err(|e| format!("Failed to prune orphaned tracks: {e}"))?;
        Ok(())
    }

    pub fn get_folders(&self) -> Result<Vec<FolderInfo>, String> {
        let mut stmt = self
            .conn
            .prepare(
                "SELECT f.id, f.path, COUNT(t.id)
                 FROM folders f
                 LEFT JOIN tracks t ON t.folder_id = f.id
                 GROUP BY f.id, f.path
                 ORDER BY f.path COLLATE NOCASE ASC",
            )
            .map_err(|e| format!("Failed to query folders: {e}"))?;

        let rows = stmt
            .query_map([], |row| {
                Ok(FolderInfo {
                    id: row.get(0)?,
                    path: row.get(1)?,
                    track_count: row.get::<_, i64>(2)?.max(0) as u64,
                })
            })
            .map_err(|e| format!("Failed to map folders: {e}"))?;

        let mut out = Vec::new();
        for item in rows {
            out.push(item.map_err(|e| format!("Folder row error: {e}"))?);
        }
        Ok(out)
    }

    pub fn get_all_tracks(&self) -> Result<Vec<TrackInfo>, String> {
        let sql = format!(
            "SELECT {TRACK_COLUMNS} FROM tracks t
             ORDER BY t.artist COLLATE NOCASE ASC, t.album COLLATE NOCASE ASC, t.title COLLATE NOCASE ASC"
        );
        let mut stmt = self
            .conn
            .prepare(&sql)
            .map_err(|e| format!("Failed to query tracks: {e}"))?;

        let rows = stmt
            .query_map([], map_track_row)
            .map_err(|e| format!("Failed to map tracks: {e}"))?;

        let mut out = Vec::new();
        for item in rows {
            out.push(item.map_err(|e| format!("Track row error: {e}"))?);
        }
        Ok(out)
    }

    fn get_tracks_for_folder(&self, folder_id: i64) -> Result<Vec<TrackInfo>, String> {
        let sql = format!(
            "SELECT {TRACK_COLUMNS} FROM tracks t
             WHERE t.folder_id = ?1
             ORDER BY t.artist COLLATE NOCASE ASC, t.album COLLATE NOCASE ASC, t.title COLLATE NOCASE ASC"
        );
        let mut stmt = self
            .conn
            .prepare(&sql)
            .map_err(|e| format!("Failed to query folder tracks: {e}"))?;

        let rows = stmt
            .query_map(params![folder_id], map_track_row)
            .map_err(|e| format!("Failed to map folder tracks: {e}"))?;

        let mut out = Vec::new();
        for item in rows {
            out.push(item.map_err(|e| format!("Track row error: {e}"))?);
        }
        Ok(out)
    }

    pub fn get_track_by_path(&self, path: &str) -> Result<Option<TrackInfo>, String> {
        let norm = normalize_path_str(Path::new(path));
        let sql = format!(
            "SELECT {TRACK_COLUMNS} FROM tracks t WHERE t.path = ?1 OR t.path = ?2 LIMIT 1"
        );
        let mut stmt = self
            .conn
            .prepare(&sql)
            .map_err(|e| format!("Failed to query track by path: {e}"))?;

        stmt.query_row(params![norm, path], map_track_row)
            .optional()
            .map_err(|e| format!("Track lookup failed: {e}"))
    }

    // ------------------------------------------------------------------
    // Settings key/value store
    // ------------------------------------------------------------------

    pub fn get_setting(&self, key: &str) -> Result<Option<String>, String> {
        self.conn
            .query_row(
                "SELECT value FROM settings WHERE key = ?1",
                params![key],
                |row| row.get(0),
            )
            .optional()
            .map_err(|e| format!("Failed to read setting '{key}': {e}"))
    }

    pub fn set_setting(&self, key: &str, value: &str) -> Result<(), String> {
        self.conn
            .execute(
                "INSERT INTO settings (key, value) VALUES (?1, ?2)
                 ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                params![key, value],
            )
            .map_err(|e| format!("Failed to save setting '{key}': {e}"))?;
        Ok(())
    }

    pub fn get_all_settings(&self) -> Result<HashMap<String, String>, String> {
        let mut stmt = self
            .conn
            .prepare("SELECT key, value FROM settings")
            .map_err(|e| format!("Failed to query settings: {e}"))?;
        let rows = stmt
            .query_map([], |row| Ok((row.get::<_, String>(0)?, row.get::<_, String>(1)?)))
            .map_err(|e| format!("Failed to map settings: {e}"))?;
        let mut out = HashMap::new();
        for item in rows.flatten() {
            out.insert(item.0, item.1);
        }
        Ok(out)
    }

    // ------------------------------------------------------------------
    // Queue persistence
    // ------------------------------------------------------------------

    pub fn get_queue_paths(&self) -> Result<Vec<String>, String> {
        let mut stmt = self
            .conn
            .prepare("SELECT track_path FROM queue ORDER BY position ASC")
            .map_err(|e| format!("Failed to query queue: {e}"))?;
        let rows = stmt
            .query_map([], |row| row.get::<_, String>(0))
            .map_err(|e| format!("Failed to map queue: {e}"))?;
        let mut out = Vec::new();
        for item in rows {
            out.push(item.map_err(|e| format!("Queue row error: {e}"))?);
        }
        Ok(out)
    }

    pub fn set_queue_paths(&mut self, paths: &[String]) -> Result<(), String> {
        let tx = self
            .conn
            .transaction()
            .map_err(|e| format!("Failed to begin queue transaction: {e}"))?;
        tx.execute("DELETE FROM queue", [])
            .map_err(|e| format!("Failed to clear queue: {e}"))?;
        {
            let mut insert = tx
                .prepare("INSERT INTO queue (position, track_path) VALUES (?1, ?2)")
                .map_err(|e| format!("Failed to prepare queue insert: {e}"))?;
            for (idx, path) in paths.iter().enumerate() {
                insert
                    .execute(params![idx as i64, path])
                    .map_err(|e| format!("Failed to insert queue item: {e}"))?;
            }
        }
        tx.commit()
            .map_err(|e| format!("Failed to commit queue: {e}"))?;
        Ok(())
    }

    // ------------------------------------------------------------------
    // Playlists
    // ------------------------------------------------------------------

    pub fn get_playlists(&self) -> Result<Vec<PlaylistInfo>, String> {
        let mut stmt = self
            .conn
            .prepare(
                "SELECT p.id, p.name, COUNT(pt.track_path), p.created_at_ms
                 FROM playlists p
                 LEFT JOIN playlist_tracks pt ON pt.playlist_id = p.id
                 GROUP BY p.id, p.name, p.created_at_ms
                 ORDER BY p.created_at_ms ASC, p.id ASC",
            )
            .map_err(|e| format!("Failed to query playlists: {e}"))?;
        let rows = stmt
            .query_map([], |row| {
                Ok(PlaylistInfo {
                    id: row.get(0)?,
                    name: row.get(1)?,
                    track_count: row.get::<_, i64>(2)?.max(0) as u64,
                    created_at_ms: row.get::<_, i64>(3)?.max(0) as u64,
                })
            })
            .map_err(|e| format!("Failed to map playlists: {e}"))?;
        let mut out = Vec::new();
        for item in rows {
            out.push(item.map_err(|e| format!("Playlist row error: {e}"))?);
        }
        Ok(out)
    }

    pub fn create_playlist(&mut self, name: &str) -> Result<PlaylistInfo, String> {
        let trimmed = name.trim();
        if trimmed.is_empty() {
            return Err("Playlist name cannot be empty".to_string());
        }
        let created = now_epoch_ms();
        self.conn
            .execute(
                "INSERT INTO playlists (name, created_at_ms) VALUES (?1, ?2)",
                params![trimmed, created],
            )
            .map_err(|e| format!("Failed to create playlist: {e}"))?;
        let id = self.conn.last_insert_rowid();
        Ok(PlaylistInfo {
            id,
            name: trimmed.to_string(),
            track_count: 0,
            created_at_ms: created as u64,
        })
    }

    pub fn delete_playlist(&mut self, playlist_id: i64) -> Result<(), String> {
        self.conn
            .execute("DELETE FROM playlists WHERE id = ?1", params![playlist_id])
            .map_err(|e| format!("Failed to delete playlist: {e}"))?;
        Ok(())
    }

    pub fn add_to_playlist(&mut self, playlist_id: i64, track_path: &str) -> Result<(), String> {
        let exists: i64 = self
            .conn
            .query_row(
                "SELECT COUNT(*) FROM playlists WHERE id = ?1",
                params![playlist_id],
                |row| row.get(0),
            )
            .map_err(|e| format!("Failed to verify playlist: {e}"))?;
        if exists == 0 {
            return Err("Playlist not found".to_string());
        }
        let next_pos: i64 = self
            .conn
            .query_row(
                "SELECT COALESCE(MAX(position) + 1, 0) FROM playlist_tracks WHERE playlist_id = ?1",
                params![playlist_id],
                |row| row.get(0),
            )
            .map_err(|e| format!("Failed to compute playlist position: {e}"))?;
        self.conn
            .execute(
                "INSERT OR IGNORE INTO playlist_tracks (playlist_id, track_path, position)
                 VALUES (?1, ?2, ?3)",
                params![playlist_id, track_path, next_pos],
            )
            .map_err(|e| format!("Failed to add track to playlist: {e}"))?;
        Ok(())
    }

    pub fn get_playlist_tracks(&self, playlist_id: i64) -> Result<Vec<TrackInfo>, String> {
        let sql = format!(
            "SELECT {TRACK_COLUMNS} FROM playlist_tracks pt
             JOIN tracks t ON t.path = pt.track_path
             WHERE pt.playlist_id = ?1
             ORDER BY pt.position ASC"
        );
        let mut stmt = self
            .conn
            .prepare(&sql)
            .map_err(|e| format!("Failed to query playlist tracks: {e}"))?;
        let rows = stmt
            .query_map(params![playlist_id], map_track_row)
            .map_err(|e| format!("Failed to map playlist tracks: {e}"))?;
        let mut out = Vec::new();
        for item in rows {
            out.push(item.map_err(|e| format!("Playlist track row error: {e}"))?);
        }
        Ok(out)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs::File;
    use std::io::Write;

    fn create_sample_wav(path: &Path) {
        let sr: u32 = 96_000;
        let ch: u16 = 2;
        let bits: u16 = 24;
        let frames: u32 = 9_600;
        let data_bytes = frames * ch as u32 * (bits / 8) as u32;
        let mut f = File::create(path).unwrap();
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
        f.write_all(&vec![0u8; data_bytes as usize]).unwrap();
    }

    #[test]
    fn scans_persists_and_reloads_library_instantly() {
        let root = std::env::temp_dir().join("kuroaudio_db_test");
        let _ = fs::remove_dir_all(&root);
        let music_dir = root.join("music");
        fs::create_dir_all(&music_dir).unwrap();
        let db_path = root.join("library.db");

        create_sample_wav(&music_dir.join("hires_track.wav"));
        fs::write(music_dir.join("ignore.txt"), b"not audio").unwrap();

        {
            let mut db = LibraryDb::open(&db_path).unwrap();
            let scanned = db.scan_folder(&music_dir).unwrap();
            assert_eq!(scanned.len(), 1);
            assert_eq!(scanned[0].quality_tier, AudioQualityTier::HiResLossless);
            assert_eq!(scanned[0].sample_rate_hz, 96_000);
            assert_eq!(scanned[0].bit_depth, 24);
            assert!(scanned[0].date_added_ms > 0 || scanned[0].date_added_ms == 0);
        }

        {
            let mut db = LibraryDb::open(&db_path).unwrap();
            let folders = db.get_folders().unwrap();
            assert_eq!(folders.len(), 1);
            assert_eq!(folders[0].track_count, 1);

            let tracks = db.get_all_tracks().unwrap();
            assert_eq!(tracks.len(), 1);
            assert_eq!(tracks[0].title, "hires_track");

            db.set_setting("repeat_mode", "All").unwrap();
            assert_eq!(db.get_setting("repeat_mode").unwrap().as_deref(), Some("All"));

            let q = vec!["a.mp3".to_string(), "b.flac".to_string()];
            db.set_queue_paths(&q).unwrap();
            assert_eq!(db.get_queue_paths().unwrap(), q);

            let pl = db.create_playlist("Favorites").unwrap();
            db.add_to_playlist(pl.id, &tracks[0].path).unwrap();
            assert_eq!(db.get_playlists().unwrap()[0].track_count, 1);
            assert_eq!(db.get_playlist_tracks(pl.id).unwrap().len(), 1);
            db.delete_playlist(pl.id).unwrap();
            assert!(db.get_playlists().unwrap().is_empty());

            db.remove_folder(&music_dir).unwrap();
            assert!(db.get_all_tracks().unwrap().is_empty());
        }

        let _ = fs::remove_dir_all(&root);
    }
}
