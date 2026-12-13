# Project Architecture: KuroAudio Cross-Platform Bit-Perfect Audio Player

## 1. Core Stack & Philosophy
- **Project Name:** KuroAudio (`app.kuroaudio.player`)
- **Repository:** `kuroplayer`
- **Architecture:** Hybrid (Rust Audio Engine + Kotlin Compose Multiplatform UI).
- **Design Goal:** Ultra-lightweight (< 90 MB RAM), 120Hz+ zero-lag UI, hardware-direct bit-perfect audio playback.
- **UI Style:** Flat Dark Minimalist (Material 3). **STRICTLY NO** glassmorphism, liquid glass, or real-time backdrop blur shaders. Use solid dark surfaces (`#0E0E10`), crisp `1dp` borders (`#242429`), and a single dynamic accent color extracted from album art.
- **Git Hygiene:** Always maintain a strict `.gitignore` excluding Rust `target/`, Gradle `.gradle/`, `build/`, `.idea/`, `*.apk`, `*.exe`, and local audio files.

## 2. Directory Structure
```text
KuroAudio/
├── ARCHITECTURE.md          # Single source of truth
├── .gitignore               # Ignore Rust target/, Gradle build/, IDE caches
├── audio-core/              # Rust library (.dll for Windows, .so for Android)
│   ├── Cargo.toml
│   └── src/
│       ├── lib.rs           # UniFFI exports & lock-free VU telemetry
│       ├── decoder.rs       # Symphonia + FFmpeg fallback (FLAC, ALAC, WAV, DSF, APE, OPUS)
│       ├── metadata.rs      # Lofty tag & audio spec reader (Bit depth, kHz, Bitrate)
│       ├── output_win.rs    # WASAPI Exclusive Mode + Auto Sample-Rate Switching
│       ├── output_and.rs    # Android AAudio + Direct USB Host DAC PCM stream
│       ├── db.rs            # SQLite local library & cache index
│       └── lyrics.rs        # Multi-source fetcher (LRCLIB, NetEase, QQ) + Pinyin/Romaji + Translation
└── compose-ui/              # Kotlin Compose Multiplatform (Android + Windows Desktop JVM)
    ├── shared/              # 90% shared UI, ViewModels, LED VU Meter Canvas, Folder & Library views
    ├── androidApp/          # Android entry point, UsbManager DAC permission handler, MediaSession
    └── desktopApp/          # Windows entry point
```

## 3. Technical Specifications
1. **Audio Decoding & Specs (`audio-core`):**
   - Use `lofty` to extract exact bit depth (`16/24/32-bit`), sample rate (`44.1kHz–384kHz`), bitrate (`kbps`), and embedded cover art.
   - Classify badges: `Lossless` (16–24bit / <=48kHz), `Hi-Res Lossless` (>48kHz lossless), `DSD` (`.dsf`/`.dff`).
   - Decode via `symphonia` with graceful fallback to `ffmpeg` so corrupted headers or rare codecs never crash the app.
2. **Bit-Perfect Verification Logic:**
   - The `BIT-PERFECT` badge turns active ONLY when:
     1. Exclusive mode (Windows WASAPI) or Direct USB Host mode (Android USB DAC) is active.
     2. Output DAC hardware sample rate matches the source file sample rate 1:1 (no resampling).
     3. Software EQ, ReplayGain, and digital volume attenuation are bypassed (100% digital volume).
   - UI must display exact signal path: e.g., `Source: 24-bit/96kHz FLAC -> Output: 24-bit/96kHz USB DAC`.
3. **Classic Horizontal Stereo LED VU Meter (Toggleable):**
   - **Non-intrusive Tap:** Rust audio callback peeks L/R RMS and Peak dB values into lock-free `AtomicU32` variables without altering a single bit of the output PCM buffer.
   - **Visual Layout (Compose Canvas on `#000000` background):**
     - Top row: `L` label + 13 discrete rectangular LED blocks + thin top horizontal peak bar.
     - Middle row: 13 aligned scale labels: `dB`, `-20`, `-18`, `-15`, `-12`, `-9`, `-6`, `-3`, `0`, `+3`, `+6`, `+9`, `+12`.
     - Bottom row: `R` label + 13 discrete rectangular LED blocks + thin bottom horizontal peak bar.
     - Colors: Columns `dB` to `0` use neon green (`#10E856` lit / `#092618` unlit); columns `+3` to `+12` use bright red (`#FF2A2A` lit / `#2B0909` unlit).
   - **Toggle Control:** User can toggle VU Meter ON/OFF from the Now Playing screen or Settings (persisted locally). When OFF, stop UI polling and rendering to save GPU/battery.
4. **3-Tier Synchronized Lyrics:**
   - Lookup priority: Local `.lrc` sidecar file -> Embedded tags -> `LRCLIB` API -> `NetEase` / `QQ Music` APIs.
   - Offline transliteration (`pinyin` for Chinese, `wana_kana` for Japanese) + Vietnamese translation cached into local `.lrc` files for offline playback.
   - UI displays 3 toggleable stacked lines per lyric timestamp: **Original / Transliteration / Translation**, plus a `±0.1s` sync offset adjuster.