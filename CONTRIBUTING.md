# Contributing to FetchBird

Thank you for your interest in contributing to **FetchBird**! Contributions of all kinds — bug fixes, performance improvements, UI refinements, documentation, translations, and tests — are genuinely appreciated.

## Ways to Contribute

- **Rust Engine (`rust/crates/*`):** Segmentation logic, HTTP/range edge cases, `reqwest`/`rustls` reliability, retry strategies, storage commit safety, and benchmarks.
- **Android UI & UX (`android/app/src/main/java/org/fetchbird/android/ui/`):** Jetpack Compose polish, tablet/adaptive layouts, localization, accessibility, and navigation responsiveness.
- **Media Extraction & Sniffing:** `youtubedl-android` (`yt-dlp`) / FFmpeg format handling, extractor resilience, and `BrowserSnifferScreen` URL classification.
- **Testing & Benchmarking:** Rust unit/integration tests (`cargo test`), Android unit tests, Macrobenchmark startup/scroll profiles, and device compatibility reports.

## Getting Started

1. **Fork** `https://github.com/sifatmusfique/FetchBird` and clone your fork locally.
2. Create a descriptive branch from `main`:
   ```bash
   git checkout -b fix/range-resume-timeout
   ```
3. Set up prerequisites:
   - **JDK 21** and **Android SDK 35** (`minSdk 29`)
   - **Rust stable** (required if editing crates under `rust/`)

## Running Tests Locally

Before opening a Pull Request, run the relevant test suites:

```bash
# Rust engine workspace (from rust/)
cargo test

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
