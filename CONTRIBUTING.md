# Contributing to FetchBird

Thank you for your interest in contributing to **FetchBird**! Contributions of all kinds — bug fixes, performance improvements, UI refinements, documentation, translations, and tests — are genuinely appreciated.

## Architecture Ownership

- **Rust Engine (`rust/crates/*`):** Segmentation logic (`fetchbird-core`), `reqwest`/`rustls` HTTP range & proxy client (`fetchbird-net`), staging I/O & SHA-256 verification (`fetchbird-storage`), UniFFI bindings (`fetchbird-ffi`), and transfer benchmarks (`fetchbird-bench`).
- **Android Engine & Storage (`android/app/src/main/java/org/fetchbird/android/`):** `TransferEngine`, `SocialMediaExtractor` (InnerTube / `yt-dlp` / FFmpeg), Room DAOs (`data/`), SAF commit helpers (`storage/`), and connectivity/proxy handling (`network/`).
- **Android UI & UX (`android/app/src/main/java/org/fetchbird/android/ui/`):** Jetpack Compose Material 3 screens, adaptive tablet/foldable layouts, localization, accessibility, and navigation performance.
- **Media Extraction & Sniffing:** Direct InnerTube/`yt-dlp`/FFmpeg format resolution, playlist extraction, and built-in WebView media detection.

## Getting Started

1. **Fork** `https://github.com/sifatmusfique/FetchBird` and clone your fork locally.
2. Create a descriptive branch from `main`:
   ```bash
   git checkout -b fix/range-resume-timeout
   ```
3. Set up prerequisites:
   - **JDK 21** and **Android SDK 35** (`minSdk 29`, `targetSdk 35`)
   - **Rust stable** *(required when editing or testing crates under `rust/`)*
4. Signing note: `android/keystore.properties` is local-only and gitignored. Without it, release builds sign with the debug keystore automatically.

## Running Tests Locally

Before opening a Pull Request, run the relevant test suites:

```bash
# Rust engine workspace (from rust/)
cargo test --workspace

# Android JVM unit tests (from android/)
./gradlew testDebugUnitTest      # Linux/macOS
.\gradlew.bat testDebugUnitTest  # Windows PowerShell
```

If you modify UI components or navigation, verify both Light and Dark themes cleanly and check [Design System](docs/DESIGN_SYSTEM.md) so spacing, color tokens, and typography (`Inter` / `Manrope` / `JetBrains Mono`) remain consistent.

## Coding & PR Guidelines

- Keep changes focused and well-scoped; avoid mixing unrelated refactors with bug fixes.
- Preserve strict offline privacy defaults (no telemetry/tracking SDKs) and Android SAF storage boundaries.
- Never hardcode secrets, tokens, or personal credentials.
- Use clear, imperative commit messages (e.g., `fix: handle missing Content-Length in range probe`).
- Fill out the [Pull Request Template](.github/PULL_REQUEST_TEMPLATE.md) and attach before/after screenshots for UI changes.

## Questions or Ideas?

- Start a thread in [GitHub Discussions](https://github.com/sifatmusfique/FetchBird/discussions) for architecture ideas or feature brainstorming.
- Open a [Bug Report](https://github.com/sifatmusfique/FetchBird/issues/new?template=bug_report.yml) or [Feature Request](https://github.com/sifatmusfique/FetchBird/issues/new?template=feature_request.yml) if you spot an issue or want to claim work.
