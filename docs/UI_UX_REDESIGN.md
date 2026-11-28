# FetchBird UI/UX Redesign Progress Tracker

This document tracks incremental execution and verification across Phases 1–9. Engine, UniFFI/Rust, Room schema, SAF, scheduling, auth vault, background services, `HorizontalPager`, and `globalConnectionCap` semantics remain strictly preserved.

---

## Phase Checklist

| Phase | Scope | Status | Verification Summary |
|---|---|---|---|
| **Phase 1** | Full codebase audit & implementation plan | Complete | Audited all Kotlin/Compose files, resources, FFI links, fonts, and hardcoded patterns; git baseline commit `cd58c65` |
| **Phase 2** | Fonts, centralized tokens, `ThemeMode`, `FetchBird` branding, docs | Complete (Verified) | 19/19 unit tests pass (`ThemePreferenceTest` + 4 existing suites); APK installed & Light/Dark screenshots verified on `24069RA21C` (`86595ab9`) |
| **Phase 3** | Shared components, top app bar, bottom navigation, scaffold | Complete (Verified) | 19/19 unit tests pass; installed on `24069RA21C` (`86595ab9`), Light & Dark screenshots inspected (header, overflow menu, Material 3 `NavigationBar`, empty-state FAB hiding) |
| **Phase 4** | Downloads home screen redesign | Pending | — |
| **Phase 5** | Queue screen redesign | Pending | — |
| **Phase 6** | Activity history & Diagnostics split | Pending | — |
| **Phase 7** | Settings screen restructuring & dialogs | Pending | — |
| **Phase 8** | Secondary screens, Share overlay, Add download & UX polish | Pending | — |
| **Phase 9** | Final accessibility, performance & regression sign-off | Pending | — |

---

## Phase 2 Notes
- **Bundled Fonts (`res/font/`)**: `inter_regular.ttf`, `inter_medium.ttf`, `inter_semibold.ttf`, `inter_bold.ttf`, `manrope_bold.ttf`, alongside existing `jetbrains_mono_regular.ttf` and `jetbrains_mono_semibold.ttf`.
- **OFL Licenses (`docs/licenses/`)**: `INTER_OFL.txt`, `MANROPE_OFL.txt`, `JETBRAINS_MONO_OFL.txt`.
- **Engine Preservation**: Zero unintended changes to engine lifecycles (`TransferEngine.kt`, Room `Entities.kt`/`Daos.kt`, `uniffi.fetchbird`, or `globalConnectionCap`). Restored `org.json.JSONObject` parsing in `SocialMediaExtractor.kt` to clear a pre-existing Jackson classpath compilation error.
- **Visual Verification Findings (`86595ab9`)**:
  - Verified crisp Light (`#F8FAFC` / `#FFFFFF` / `#0F766E`) and Dark (`#0F1419` / `#1A2229` / `#2DD4BF`) theme rendering, Manrope Bold on `FetchBird` wordmark, Inter UI typography, JetBrains Mono speed metric, and zero runtime/font logcat errors.
  - Noted for Phase 4: the selected `All` filter chip's numeric count pill in `DownloadsHomeScreen.kt` currently uses `PrimaryFixed` (`#99F6E4`) over a light translucent pill in Light mode, yielding low contrast; will be fixed cleanly during the Phase 4 Downloads redesign.

---

## Phase 3 Notes
- **New Component Library**: Created [FetchBirdDesignComponents.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/components/FetchBirdDesignComponents.kt) with reusable cards, settings containers/rows, search field, filter chips, status indicators, empty/error/loading states, metrics, confirmation dialogs, and 48dp buttons.
- **Chrome & Navigation Refactor**: Refactored `FetchbirdMainTopBar`, `FetchbirdStackTopBar`, `FetchbirdBottomNavBar`, `FetchbirdAddFab`, and `FetchbirdToggleRow` in [FetchbirdComponents.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/components/FetchbirdComponents.kt) and wired contextual top-bar actions + empty-state FAB suppression into [MainActivity.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/MainActivity.kt) while preserving `HorizontalPager` swiping and inactive-page `StateFlow` freezing.
- **Visual Verification (`86595ab9`)**: Inspected Light (`phase3_downloads_true_light.png`, `phase3_downloads_overflow_light.png`) and Dark (`phase3_downloads_overflow.png`, `phase3_queue_nav.png`, `phase3_settings_dark.png`) screenshots; confirmed clean contrast, 48dp icon/overflow spacing, and Material 3 bottom bar alignment.
