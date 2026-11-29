<div align="center">

<img src="android/app/src/main/res/drawable/ic_fetchbird_brand.png" alt="FetchBird logo" width="96" />

# FetchBird

**Fast, privacy-first Android download manager powered by a multi-connection Rust engine, Jetpack Compose UI, SAF storage, and yt-dlp/FFmpeg media extraction.**

![Android API 29-35](https://img.shields.io/badge/Android-API%2029--35-0F766E?style=flat-square)
![Rust Edition 2021](https://img.shields.io/badge/Rust-Edition%202021-1F2937?style=flat-square)
![Kotlin Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20%2B%20M3-0F766E?style=flat-square)
![License Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue?style=flat-square)

</div>

---

## Overview

FetchBird pairs a native multi-connection Rust transfer engine (`uniffi` + JNA) with a restrained Material 3 + custom Jetpack Compose interface. It is built for reliable crash-safe resume, strict Android Storage Access Framework (SAF) file ownership, transparent real-time telemetry, and offline-first privacy.

## Key Features

- **Multi-Connection Rust Engine** — Native Rust workspace (`fetchbird-core`, `fetchbird-net`, `fetchbird-storage`, `fetchbird-ffi`, `fetchbird-bench`) bridged over UniFFI & JNA with byte-range segmentation, crash-safe SQLite/staging recovery, pause/resume, dynamic range reallocation, configurable speed limits, and optional disk preallocation.
- **Social & Web Media Extraction** — Integrated `youtubedl-android` (`yt-dlp`) + bundled FFmpeg media extractor alongside an isolated in-app WebView media sniffer (`BrowserSnifferScreen`) for direct video/audio/archive capture.
- **Modern Material 3 UI & Custom Design System** — Bundled local typography (**Inter** for UI, **Manrope Bold** for branding, **JetBrains Mono** for speeds, hashes, and diagnostic logs), adaptive **System / Light / Dark** themes, 4-tab `HorizontalPager` navigation (**Downloads**, **Queue**, **Activity**, **Settings**), slide-up **New download** sheet, and long-press multi-select batch delete.
- **Smart Queue & Storage Control** — Prioritized queue scheduling, Wi-Fi-only rules for large files, cellular and low-battery pause toggles, SAF folder commit gate, storage conflict resolution, and SHA-256 checksum verification (`IntegrityVerificationScreen`).
- **Privacy, Auth & Diagnostics** — Offline-first with zero tracking; encrypted/isolated **Saved logins** (`AuthVaultScreen`), per-origin **Bearer & custom HTTP headers** (`BearerHeadersScreen`), **Android Share sheet** overlay (`ShareOverlayActivity`), batch URL import (`BatchImportScreen`), and redactable diagnostic event viewer with ZIP export (`DiagnosticsViewerScreen`).

## Architecture & Repository Layout

```text
FetchBird/
├── android/                        # Kotlin + Jetpack Compose Android app (minSdk 29, targetSdk 35)
│   └── app/src/main/java/org/fetchbird/android/
│       ├── data/                   # Room database, DAOs, AppSettings preferences
│       ├── domain/                 # Transfer models, formatting utilities
│       ├── engine/                 # TransferEngine, SocialMediaExtractor, LiveTaskTelemetry
│       ├── network/                # Connectivity monitor & status labels
│       ├── storage/                # SafManager & staging commit helpers
│       └── ui/                     # Material 3 design tokens, components, and Compose screens
├── rust/                           # Native Rust workspace (Edition 2021)
│   └── crates/
│       ├── fetchbird-core/         # Download state machine & segmentation logic
│       ├── fetchbird-net/          # reqwest (rustls) HTTP/range client
│       ├── fetchbird-storage/      # Staging I/O, hashing, and partial file handling
│       ├── fetchbird-ffi/          # UniFFI C-ABI bindings for Android (.so targets)
│       └── fetchbird-bench/        # Engine benchmarks
└── docs/
    ├── DESIGN_SYSTEM.md            # Color tokens, typography scale, component inventory
    ├── UI_UX_REDESIGN.md           # Phases 1-9 audit, implementation & verification log
    ├── licenses/                   # Bundled font OFL licenses (Inter, Manrope, JetBrains Mono)
    └── specs/                      # Initial architecture & product specs
```

## Performance & Optimization

- **Native & R8 Release Builds** — Rust release profile tuned with `opt-level = 3`, `lto = "thin"`, `codegen-units = 1`, and stripped symbols; Android `release` and `benchmark` build types run full R8 minification, resource shrinking, and ProGuard keep rules for UniFFI/JNA/`yt-dlp`.
- **Smooth Compose Navigation** — `MainTabsLayer` remains permanently mounted beneath an overlay `NavHost` (`beyondViewportPageCount = 1`), `StateFlow` collectors freeze when tabs or child destinations are inactive, `WebView` initialization is deferred past enter transitions with explicit lifecycle cleanup, and synchronous main-thread JNA/StatFs work is offloaded cleanly.
- **Measured On-Device (`org.fetchbird.android`, Redmi Turbo 3 @ 120 Hz, AOT `speed`)** — Isolated tab-switch, `HorizontalPager` swipe, scroll, and Add Download benchmark (`dumpsys gfxinfo`): `2,868` rendered frames, `1` janky frame (`0.03%`), UI P50 `7ms` / P90 `10ms` / P95 `10ms` / P99 `14ms`, and GPU P99 `5ms` with zero runtime/logcat errors.

## Building & Testing

### Requirements

- **JDK 21**
- **Android SDK 35** (`minSdk 29`, `targetSdk 35`)
- **Rust stable toolchain** *(only required when rebuilding native `.so` libraries in `rust/`)*

### Commands

Run Rust workspace tests (`rust/`):

```bash
cargo test
```

Run Android unit tests and build APKs (`android/`):

```bash
# Windows PowerShell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat assembleBenchmark
.\gradlew.bat assembleRelease
```

```bash
# macOS / Linux
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleBenchmark
./gradlew assembleRelease
```

## Documentation & Licenses

- [Design System](docs/DESIGN_SYSTEM.md)
- [UI/UX Redesign Tracker](docs/UI_UX_REDESIGN.md)
- [Apache-2.0 License](LICENSE)
- Font Licenses: [Inter (OFL)](docs/licenses/INTER_OFL.txt) · [Manrope (OFL)](docs/licenses/MANROPE_OFL.txt) · [JetBrains Mono (OFL)](docs/licenses/JETBRAINS_MONO_OFL.txt)
