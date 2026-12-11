<div align="center">

<img src="android/app/src/main/res/drawable/ic_fetchbird_brand.png" alt="FetchBird logo" width="96" />

# FetchBird

**Open-source, privacy-first Android download manager powered by a multi-connection Rust engine, Jetpack Compose UI, SAF storage, BitTorrent (`aria2c`), and `yt-dlp`/FFmpeg.**

[![CI](https://github.com/sifatmusfique/FetchBird/actions/workflows/ci.yml/badge.svg)](https://github.com/sifatmusfique/FetchBird/actions/workflows/ci.yml)
[![Latest Release](https://img.shields.io/github/v/release/sifatmusfique/FetchBird?label=Release&color=0F766E&style=flat-square)](https://github.com/sifatmusfique/FetchBird/releases/latest)
[![GitHub Downloads](https://img.shields.io/github/downloads/sifatmusfique/FetchBird/total?label=Total%20Downloads&color=0F766E&style=flat-square)](https://github.com/sifatmusfique/FetchBird/releases)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue?style=flat-square)](LICENSE)
![Android 10+ (API 29-35)](https://img.shields.io/badge/Android-10%2B%20(API%2029--35)-3DDC84?style=flat-square)
![Rust](https://img.shields.io/badge/Engine-Rust%20%2B%20UniFFI-1F2937?style=flat-square)
![Kotlin + Jetpack Compose](https://img.shields.io/badge/UI-Kotlin%20%2B%20Jetpack%20Compose-7F52FF?style=flat-square)
[![PRs Welcome](https://img.shields.io/badge/PRs-Welcome-16A34A?style=flat-square)](CONTRIBUTING.md)

[Download APK](https://github.com/sifatmusfique/FetchBird/releases/latest) · [Screenshots](#screenshots) · [Features](#key-features) · [Architecture](#architecture--tech-stack) · [Build from Source](#building-from-source) · [Contribute](#contributing)

</div>

---

## Download

Install the release-signed split APK directly from GitHub Releases or track automatic updates with **Obtainium**:

- **Latest Release (`v1.0.0`):** [github.com/sifatmusfique/FetchBird/releases/latest](https://github.com/sifatmusfique/FetchBird/releases/latest)
- **Android Phones (`arm64-v8a`, `64.6 MiB`, Recommended):** [`FetchBird-v1.0.0-arm64-v8a.apk`](https://github.com/sifatmusfique/FetchBird/releases/download/v1.0.0/FetchBird-v1.0.0-arm64-v8a.apk)
- **Emulators / Chromebooks (`x86_64`, `67.5 MiB`):** [`FetchBird-v1.0.0-x86_64.apk`](https://github.com/sifatmusfique/FetchBird/releases/download/v1.0.0/FetchBird-v1.0.0-x86_64.apk)
- **Obtainium & In-App Updater:** Built-in ABI-aware GitHub Releases checker in **Settings**, or add `https://github.com/sifatmusfique/FetchBird` in [Obtainium](https://github.com/ImranR98/Obtainium)
- **Requirements:** Android 10+ (`API 29+`)

### Verify Integrity (`SHA-256`)

Download [`SHA256SUMS.txt`](https://github.com/sifatmusfique/FetchBird/releases/download/v1.0.0/SHA256SUMS.txt) alongside your APK and verify locally:

```bash
sha256sum -c SHA256SUMS.txt
```

```text
4af38a4beb6bd33d7fd11f7ee56e27936d5c66c175f24715d9f82deedf12bc2e  FetchBird-v1.0.0-arm64-v8a.apk
fcec6af90675ca3c0a097a0b360533e4c0d0ed3e583eb3e99c9a3176bd07ac86  FetchBird-v1.0.0-x86_64.apk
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

Mobile download managers commonly trade transparency for ads, telemetry SDKs, or fragile single-socket HTTP clients that abort large transfers on fluctuating networks. FetchBird isolates responsibilities across clean native and Kotlin layers:

- **Rust** handles byte-range segmentation, HTTP/TLS transport (`rustls`), preallocation/staging I/O, and SHA-256 checksums over UniFFI C-ABI bindings.
- **Kotlin + Jetpack Compose** drives the lifecycle, Room persistence, WorkManager/service orchestration, Storage Access Framework (SAF) destination commits, and Material 3 UI with zero analytics or trackers.

---

## Key Features

- **Multi-Connection Rust Engine + `aria2c` Torrents** — Segmented byte-range transfers (`1–16` parallel connections with exact user connection-count enforcement), crash-safe SQLite WAL and staging recovery, pause/resume, expired link refreshing without discarding staged data, dynamic slow-segment balancing, HTTP/SOCKS5 proxy support, bandwidth throttling, and BitTorrent/magnet downloads via bundled `libaria2c.so`.
- **Direct YouTube Streaming, Playlists & Clip Trimming** — Fast InnerTube (`VISIONOS` with cached `visitorData`, automatic `ANDROID`/`IOS` fallback, and full-stack `yt-dlp` safety net) for low-latency startup and full 4K60 multi-chunk downloads (`1 MiB` initial probe -> `4 MiB` lock-free parallel chunks with per-chunk high-water retries), `2.5s` sliding-window EMA speed smoothing, monotonic progress tracking through FFmpeg muxing, `60fps+` format badges, fast InnerTube playlist parsing, `mm:ss` clip trimming, SponsorBlock skipping, and one-tap WebView cookie sign-in.
- **Responsive 120 Hz Material 3 UI & System Integrations** — Bundled local **Inter**, **Manrope Bold**, and **JetBrains Mono** typography (OFL), **System / Light / Dark** themes, 4-tab `HorizontalPager` navigation, Android **Share sheet** overlay, Quick Settings Tile, home screen progress widget, total completion duration display, and notification pause/resume/open/share controls.
- **Smart Queue, Auto-Categorization & Archive Tools** — Prioritized queue ordering (`1–4` simultaneous transfers), scheduled transfers, optional auto-categorization subfolders (`Video`, `Audio`, `APKs`, `Archives`, `Documents`), built-in ZIP archive inspector and Zip-Slip-safe extractor, and portable JSON settings/history backup & restore.
- **SAF Integrity, Auth & Diagnostics** — Scoped SAF commit gate, optional `.sha256.txt` sidecar verification, ABI-aware in-app GitHub Releases updater with SHA-256 verification, isolated **Saved logins** (`AuthVaultScreen`), origin-scoped Bearer/custom headers, and redactable diagnostic logs.
- **100% Open Source & Private** — Licensed under Apache-2.0 with zero tracking, zero ads, and unit tests on both the Rust workspace and Android JVM layer.

---

## Architecture & Tech Stack

```text
FetchBird/
├── android/                        # Kotlin + Jetpack Compose app (minSdk 29, targetSdk 35)
│   └── app/src/main/java/org/fetchbird/android/
│       ├── data/                   # Room database, DAOs, AppSettings preferences
│       ├── domain/                 # Transfer models, formatters, and resume state logic
│       ├── engine/                 # TransferEngine, SocialMediaExtractor, LiveTaskTelemetry
│       ├── network/                # Connectivity monitor and transport configuration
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
│   ├── specs/                      # Product, architecture, and technical design specs
│   ├── licenses/                   # OFL licenses for Inter, Manrope, and JetBrains Mono
│   └── screenshots/                # Application screenshots
├── fastlane/                       # F-Droid / Play store metadata & per-version changelogs
└── .github/                        # CI/Release workflows, Issue forms, and PR template
```

---

## Performance & Verification

- **Optimized Native & R8 Builds:** Rust release profile configured with `opt-level = 3`, `lto = "thin"`, `codegen-units = 1`, and symbol stripping; Android `release` and `benchmark` build types enable R8 minification, resource shrinking, and targeted ProGuard keep rules.
- **Smooth Compose Runtime:** Persistent mounted `MainTabsLayer` beneath an overlay `NavHost`, inactive-tab `StateFlow` freezing, deferred `WebView` initialization with lifecycle teardown, single card clipping, and offloaded main-thread JNA/`StatFs` work.
- **120 Hz Hardware UI Telemetry (`org.fetchbird.android`, Redmi Turbo 3 @ 120 Hz, AOT `speed`):** `2,868` rendered frames across tab switching, `HorizontalPager` swiping, scrolling, and Add Download with `1` janky frame (`0.03%`), UI P50 `7ms` / P90 `10ms` / P95 `10ms` / P99 `14ms`, and GPU P99 `5ms` (`0` logcat errors).
- **Large Stream Transfer Verification (`v1.0.0`, Redmi Turbo 3):** End-to-end 4K60 HDR YouTube download (`926.2 MB`, 8 parallel connections) sustained `10.8–11.0 MB/s` (`Peak 11.0 MB/s`), progressed monotonically (`0` backward jumps) through local FFmpeg muxing, and saved `926.3 MB` (`971,324,137` bytes) with its `.sha256.txt` sidecar in `1m 29s` (`0` logcat errors).

---

## Building from Source

### Prerequisites

- **JDK 21**
- **Android SDK 35** (`minSdk 29`, `targetSdk 35`)
- **Rust stable toolchain** *(required when running Rust workspace tests or rebuilding `.so` libraries under `rust/`)*

### Test & Build Commands

Run Rust workspace tests (`rust/`):

```bash
cargo test --workspace
```

Run Android JVM unit tests and assemble APKs (`android/`):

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

### Release Signing (Local & CI)

Signed split APKs (`arm64-v8a` and `x86_64`) are configured in [`android/app/build.gradle.kts`](android/app/build.gradle.kts):

- **Local signing:** Create `android/keystore.properties` (gitignored) with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`. Without it, release builds fall back to the debug keystore.
- **GitHub Actions signing ([`.github/workflows/release.yml`](.github/workflows/release.yml)):** Pushing a `v*` tag requires repository secrets `FETCHBIRD_STORE_FILE_BASE64` (or `FETCHBIRD_STORE_FILE`), `FETCHBIRD_STORE_PASSWORD`, `FETCHBIRD_KEY_ALIAS`, and `FETCHBIRD_KEY_PASSWORD`. Release builds verify split APK signatures with `apksigner` and publish `SHA256SUMS.txt`.

---

## Contributing

FetchBird is community-driven — bug reports, performance work, UI polish, extractors, translations, and tests are all welcome.

- **Rust Engine & Networking:** Segmentation heuristics, HTTP/2 & mirror fallback, retry/backoff resilience, and `fetchbird-bench` harnesses.
- **Media Extractors:** Direct InnerTube/`yt-dlp`/FFmpeg format resolution, subtitle pipelines, and WebView sniffer rules.
- **Android UI & Accessibility:** Tablet/foldable adaptive layouts, localization/RTL support, Compose Macrobenchmarks, and instrumented UI tests.
- **Testing & Diagnostics:** Real-device testing against tricky CDNs, SAF storage providers, or OEM background limits with redacted diagnostic exports.

Start by reading the [Contributing Guide](CONTRIBUTING.md), checking open [Issues](https://github.com/sifatmusfique/FetchBird/issues), joining [Discussions](https://github.com/sifatmusfique/FetchBird/discussions), or opening a [Pull Request](https://github.com/sifatmusfique/FetchBird/pulls).

## Community, Security & License

- [Contributing Guide](CONTRIBUTING.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)
- [Security Policy](SECURITY.md)
- [Design System](docs/DESIGN_SYSTEM.md) · [UI/UX Redesign Tracker](docs/UI_UX_REDESIGN.md) · [Technical Specs](docs/specs/readme.md)
- **License:** [Apache License, Version 2.0](LICENSE). Bundled fonts follow the SIL Open Font License ([Inter](docs/licenses/INTER_OFL.txt), [Manrope](docs/licenses/MANROPE_OFL.txt), [JetBrains Mono](docs/licenses/JETBRAINS_MONO_OFL.txt)).
