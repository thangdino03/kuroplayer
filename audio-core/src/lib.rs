//! KuroAudio Rust Audio Core (`audio-core`).
//!
//! Provides UniFFI exports and lock-free VU telemetry for the Kotlin Compose Multiplatform UI.

pub mod db;
pub mod decoder;
pub mod lyrics;
pub mod metadata;
pub mod output_and;
pub mod output_win;

uniffi::setup_scaffolding!();

/// Returns the current engine status string for verifying the Rust <-> Kotlin UniFFI bridge.
#[uniffi::export]
pub fn get_engine_status() -> String {
    "KuroAudio Engine Ready".to_string()
}
