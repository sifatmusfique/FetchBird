<div align="center">

<img src="android/app/src/main/res/drawable/ic_fetchbird_brand.png" alt="FetchBird logo" width="96" />

# FetchBird

**Open-source, privacy-first Android download manager powered by a multi-connection Rust engine, Jetpack Compose UI, SAF storage, and yt-dlp/FFmpeg.**

[![CI](https://github.com/sifatmusfique/FetchBird/actions/workflows/ci.yml/badge.svg)](https://github.com/sifatmusfique/FetchBird/actions/workflows/ci.yml)
[![Latest Release](https://img.shields.io/github/v/release/sifatmusfique/FetchBird?label=Release&color=0F766E&style=flat-square)](https://github.com/sifatmusfique/FetchBird/releases/latest)
[![GitHub Downloads](https://img.shields.io/github/downloads/sifatmusfique/FetchBird/total?label=Total%20Downloads&color=0F766E&style=flat-square)](https://github.com/sifatmusfique/FetchBird/releases)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue?style=flat-square)](LICENSE)
![Android 10+ (API 29-35)](https://img.shields.io/badge/Android-10%2B%20(API%2029--35)-3DDC84?style=flat-square)
![Rust](https://img.shields.io/badge/Engine-Rust%20%2B%20UniFFI-1F2937?style=flat-square)
![Kotlin + Jetpack Compose](https://img.shields.io/badge/UI-Kotlin%20%2B%20Jetpack%20Compose-7F52FF?style=flat-square)
[![PRs Welcome](https://img.shields.io/badge/PRs-Welcome-16A34A?style=flat-square)](CONTRIBUTING.md)

[Download APK](https://github.com/sifatmusfique/FetchBird/releases/latest) · [Screenshots](#screenshots) · [Features](#key-features) · [Build from Source](#building-from-source) · [Contribute](#contributing)

</div>

---

## Download

Grab the release-signed APK directly from GitHub Releases or track automatic updates with **Obtainium**:

- **Latest Release:** [github.com/sifatmusfique/FetchBird/releases/latest](https://github.com/sifatmusfique/FetchBird/releases/latest)
- **Android Phones (`arm64-v8a`, `63.1 MiB`, Recommended):** [`FetchBird-v0.1.6-arm64-v8a.apk`](https://github.com/sifatmusfique/FetchBird/releases/download/v0.1.6/FetchBird-v0.1.6-arm64-v8a.apk)
- **Emulators / Chromebooks (`x86_64`, `66.0 MiB`):** [`FetchBird-v0.1.6-x86_64.apk`](https://github.com/sifatmusfique/FetchBird/releases/download/v0.1.6/FetchBird-v0.1.6-x86_64.apk)
- **Obtainium & In-App Updater:** Built-in ABI-aware GitHub Releases checker in Settings or add `https://github.com/sifatmusfique/FetchBird` in [Obtainium](https://github.com/ImranR98/Obtainium)
- **Requirements:** Android 10+ (`API 29+`)
- **Verify Integrity (SHA-256):**
  ```text
  FetchBird-v0.1.6-arm64-v8a.apk  265ae93ba36e87b76e9a376cf778c2f7df5f49b9cf1ac5d6e67aa8017058286c
  FetchBird-v0.1.6-x86_64.apk     ca8a9e37236c6a65c0c1e6edc1e5b387955801f86baa258858e48b5d90779863
  ```

---

## Screenshots

| Downloads | YouTube Share & Quality | Clipboard Detection |
| :---: | :---: | :---: |
| <img src="docs/screenshots/downloads.jpg" alt="FetchBird Downloads screen" width="230" /> | <img src="docs/screenshots/youtube_share_overlay.jpg" alt="FetchBird YouTube Share Overlay and Quality Picker" width="230" /> | <img src="docs/screenshots/clipboard_detect.jpg" alt="FetchBird Clipboard Detection" width="230" /> |

| Queue | Activity | Settings |
| :---: | :---: | :---: |
| <img src="docs/screenshots/queue.jpg" alt="FetchBird Queue screen" width="230" /> | <img src="docs/screenshots/activity.jpg" alt="FetchBird Activity and Diagnostics" width="230" /> | <img src="docs/screenshots/settings.jpg" alt="FetchBird Settings screen" width="230" /> |

---

## Why FetchBird?

Most mobile download managers trade transparency for ads, opaque closed-source wrappers, or fragile HTTP clients that drop large transfers on flaky networks. FetchBird separates concerns cleanly: **Rust** handles byte-range transfers, HTTP/TLS (`rustls`), staging I/O, and hashing, while **Kotlin + Jetpack Compose** renders a responsive Material 3 interface with zero telemetry, zero trackers, and strict user-controlled Android Storage Access Framework (SAF) file commits.

## Key Features

- **Multi-Connection Rust Engine + `aria2c` Torrents** — Byte-range segmentation (`1–16` parallel connections), crash-safe SQLite WAL & staging recovery, pause/resume, expired link refreshing without losing staged progress, dynamic slow-segment balancing, configurable HTTP/SOCKS5 proxy, speed caps, and BitTorrent/magnet downloads via bundled `libaria2c.so`.
- **Social Media, Playlists & Clip Trimming** — Built-in `youtubedl-android` (`yt-dlp`) + FFmpeg extraction pipeline with playlist & channel track pickers, `mm:ss` clip trimming, embedded metadata/cover art/subtitles, YouTube SponsorBlock skipping, and one-tap WebView cookie sign-in for private media.
- **Responsive 120 Hz Material 3 UI & System Integrations** — Bundled local **Inter**, **Manrope Bold**, and **JetBrains Mono** typography (OFL), **System / Light / Dark** themes, 4-tab `HorizontalPager` navigation, Android **Share sheet** overlay, Quick Settings Tile, home screen progress widget, and live notification pause/resume/open/share controls.
- **Smart Queue, Auto-Categorization & Archive Tools** — Prioritized queue ordering (`1–4` simultaneous transfers), scheduled downloads, optional auto-categorization subfolders (`Video`, `Audio`, `APKs`, `Archives`, `Documents`), built-in ZIP archive inspector & Zip-Slip-safe extractor, and portable JSON settings/history backup & restore.
- **SAF Integrity, Auth & Diagnostics** — Scoped SAF commit gate, optional `.sha256` sidecar toggle, in-app GitHub Releases updater with SHA-256 verification, conflict resolution, isolated **Saved logins** (`AuthVaultScreen`), origin-scoped Bearer/custom headers, and redactable diagnostic logs.
- **100% Open Source & Private** — Licensed under Apache-2.0 with zero analytics, zero ads, and reproducible unit tests on both Rust and Android.

---

## Architecture & Tech Stack

```text
FetchBird/
├── android/                        # Kotlin + Jetpack Compose app (minSdk 29, targetSdk 35)
│   └── app/src/main/java/org/fetchbird/android/
│       ├── data/                   # Room database, DAOs, AppSettings preferences
│       ├── domain/                 # Transfer models and formatting utilities
│       ├── engine/                 # TransferEngine, SocialMediaExtractor, LiveTaskTelemetry
│       ├── network/                # Connectivity monitor and transport labels
│       ├── storage/                # SafManager & atomic staging commit helpers
│       └── ui/                     # Material 3 tokens, shared components, and screens
├── rust/                           # Native Rust workspace (Edition 2021)
│   └── crates/
│       ├── fetchbird-core/         # Transfer state machine & dynamic segmentation
│       ├── fetchbird-net/          # reqwest (rustls) range client & redirect/header handling
│       ├── fetchbird-storage/      # Staging I/O, preallocation, and SHA-256 verification
│       ├── fetchbird-ffi/          # UniFFI C-ABI bindings exported to Android .so targets
│       └── fetchbird-bench/        # Native transfer benchmarks
├── docs/
│   ├── DESIGN_SYSTEM.md            # Color tokens, typography scale, component inventory
│   ├── UI_UX_REDESIGN.md           # Phases 1-9 audit, implementation & verification log
│   ├── licenses/                   # OFL licenses for Inter, Manrope, and JetBrains Mono
│   └── screenshots/                # Application screenshots
└── .github/                        # CI workflows, Issue forms, and PR template
```

## Performance

- **Optimized Native & R8 Builds:** Rust release profile tuned with `opt-level = 3`, `lto = "thin"`, `codegen-units = 1`, and symbol stripping; Android `release` and `benchmark` build types run R8 minification, resource shrinking, and targeted ProGuard keep rules.
- **Smooth Compose Runtime:** Persistent mounted `MainTabsLayer` beneath an overlay `NavHost`, inactive-tab `StateFlow` freezing, deferred `WebView` initialization with lifecycle teardown, single card clipping, and offloaded main-thread JNA/`StatFs` work.
- **Measured on Hardware (`org.fetchbird.android`, Redmi Turbo 3 @ 120 Hz, AOT `speed`):** `2,868` rendered frames across tab switching, `HorizontalPager` swiping, scrolling, and Add Download with `1` janky frame (`0.03%`), UI P50 `7ms` / P90 `10ms` / P95 `10ms` / P99 `14ms`, and GPU P99 `5ms` (`0` logcat errors).

---

## Building from Source

### Requirements

- **JDK 21**
- **Android SDK 35** (`minSdk 29`, `targetSdk 35`)
- **Rust stable toolchain** *(only needed when running Rust tests or rebuilding `.so` binaries in `rust/`)*

### Commands

Run native Rust workspace tests (`rust/`):

```bash
cargo test
```

Run Android unit tests and build APKs (`android/`):

```bash
# Linux / macOS
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleBenchmark
./gradlew assembleRelease

# Windows PowerShell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat assembleBenchmark
.\gradlew.bat assembleRelease
```

---

## Contributing

FetchBird is an open-source community project — **contributions, bug reports, UI polish, and feature ideas are warmly welcomed!**

Whether you write Rust networking code, build Jetpack Compose UIs, improve media extractors, translate strings, or test edge cases on real devices, there are meaningful ways to help improve FetchBird:

- **Rust Engine & Networking:** Protocol edge cases, HTTP/2 & mirror fallback, retry/backoff resilience, `fetchbird-bench` harnesses.
- **Media Extractors:** Improving `yt-dlp`/FFmpeg format selection, subtitle handling, and WebView sniffer rules.
- **Android UI & Accessibility:** Tablet/foldable adaptive layouts, RTL/localization support, Compose Macrobenchmark suites, and UI tests.
- **Testing & Bug Reports:** Testing tricky servers, SAF storage providers, or OEM background restrictions and sharing redacted logs.

Ready to jump in? Read the [Contributing Guide](CONTRIBUTING.md), browse open [Issues](https://github.com/sifatmusfique/FetchBird/issues), join [Discussions](https://github.com/sifatmusfique/FetchBird/discussions), or open a [Pull Request](https://github.com/sifatmusfique/FetchBird/pulls)!

## Community, Security & License

- [Contributing Guide](CONTRIBUTING.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)
- [Security Policy](SECURITY.md)
- [Design System](docs/DESIGN_SYSTEM.md) · [UI/UX Redesign Tracker](docs/UI_UX_REDESIGN.md)
- **License:** Licensed under the [Apache License, Version 2.0](LICENSE). Bundled typography follows SIL OFL ([Inter](docs/licenses/INTER_OFL.txt), [Manrope](docs/licenses/MANROPE_OFL.txt), [JetBrains Mono](docs/licenses/JETBRAINS_MONO_OFL.txt)).
