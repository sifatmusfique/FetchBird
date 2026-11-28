# FetchBird UI/UX Redesign Progress Tracker

This document tracks incremental execution and verification across Phases 1–9. Engine, UniFFI/Rust, Room schema, SAF, scheduling, auth vault, background services, `HorizontalPager`, and `globalConnectionCap` semantics remain strictly preserved.

---

## Phase Checklist

| Phase | Scope | Status | Verification Summary |
|---|---|---|---|
| **Phase 1** | Full codebase audit & implementation plan | Complete | Audited all Kotlin/Compose files, resources, FFI links, fonts, and hardcoded patterns; git baseline commit `cd58c65` |
| **Phase 2** | Fonts, centralized tokens, `ThemeMode`, `FetchBird` branding, docs | Complete (Verified) | 19/19 unit tests pass (`ThemePreferenceTest` + 4 existing suites); APK installed & Light/Dark screenshots verified on `24069RA21C` (`86595ab9`) |
| **Phase 3** | Shared components, top app bar, bottom navigation, scaffold | Complete (Verified) | 19/19 unit tests pass; installed on `24069RA21C` (`86595ab9`), Light & Dark screenshots inspected (header, overflow menu, Material 3 `NavigationBar`, empty-state FAB hiding) |
| **Phase 4** | Downloads home screen redesign | Complete (Verified) | 19/19 unit tests pass; APK installed on `24069RA21C` (`86595ab9`), Light & Dark Downloads screenshots verified (`phase4_downloads_light.png`, `phase4_downloads_dark.png`) |
| **Phase 5** | Queue screen redesign | Complete (Verified) | 19/19 unit tests pass; installed on `24069RA21C` (`86595ab9`), Light, Dark, and expanded Queue settings screenshots verified (`phase5_queue_light.png`, `phase5_queue_dark.png`, `phase5_queue_expanded_dark.png`) |
| **Phase 6** | Activity history & Diagnostics split | Complete (Verified) | 23/23 unit tests pass (`DiagnosticEventFormatterTest` added); installed on `24069RA21C` (`86595ab9`), Light & Dark Activity (History + Diagnostics) and `Diagnostic logs` viewer verified |
| **Phase 7** | Settings screen restructuring & dialogs | Complete (Verified) | 23/23 unit tests pass; installed on `24069RA21C` (`86595ab9`), Light & Dark Settings, Appearance radio dialog, and read-only `Global connection limit` verified |
| **Phase 8** | Secondary screens, Share overlay, Add download & UX polish | Complete (Verified) | 23/23 unit tests pass with zero warnings; installed on `24069RA21C` (`86595ab9`), Light & Dark Share overlay, Add download, Scheduled downloads, and Permissions & setup verified |
| **Phase 9** | Final accessibility, performance & regression sign-off | Complete (Verified) | Verified `1.3x` font scale (`phase9_*_130.png`) across all 4 tabs, `HorizontalPager` swipe navigation, Light/Dark parity, `23/23` unit tests, and zero `AndroidRuntime` errors |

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

---

## Phase 4 Notes
- **Network Status Formatting**: Added `displayLabel` to `NetworkStatus` in [NetworkConnectivityMonitor.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/network/NetworkConnectivityMonitor.kt) (`"Wi-Fi connected"`, `"Ethernet connected"`, `"Mobile data"`, `"Offline"`), keeping `transportLabel` intact.
- **Downloads Home Redesign**: Rebuilt [DownloadsHomeScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/DownloadsHomeScreen.kt) using `FetchBirdCard`, `SearchField` with sort menu (`Newest first`, `Name (A–Z)`, `Largest first`, `Fastest first`), high-contrast `FilterChipGroup` (including `Failed` alert chip), real speed/connection overview card (hiding idle sparklines), distinct library vs filtered empty states, contextual card primary actions + `MoreVert` overflow menu (`Details`, `Copy link`, `Cancel`, `Delete` with `ConfirmationDialog`).
- **Visual Verification (`86595ab9`)**: Light (`phase4_downloads_light.png`) and Dark (`phase4_downloads_dark.png`) verified clean with zero crashes (`19/19` unit tests passing), crisp `All 0` badge contrast in Light mode, clean spacing, and readable typography.

---

## Phase 5 Notes
- **Queue Layout & Task Priority**: Reordered [QueueManagementScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/QueueManagementScreen.kt) so summary metrics, disabled-aware controls (`Start queue`, `Pause all`, `Clear completed` backed by `ConfirmationDialog` matching `clearCompletedAndCanceled()` semantics), and the prioritized `Queue order` list appear above collapsible `Queue settings`.
- **Accessible Settings Controls**: Replaced legacy compact buttons and checkboxes with a 48dp `-`/`+` concurrency stepper (range 1–4 preserved) and `SettingsToggleRow` switches inside `SettingsGroup`.
- **Visual Verification (`86595ab9`)**: Light (`phase5_queue_light.png`), Dark (`phase5_queue_dark.png`), and expanded settings (`phase5_queue_expanded_dark.png`) screenshots verified with zero clipping and clean contrast.

---

## Phase 6 Notes
- **Activity Split & Event Formatting**: Added [DiagnosticEventFormatter.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/util/DiagnosticEventFormatter.kt) and [DiagnosticEventFormatterTest.kt](file:///c:/FetchBird/android/app/src/test/java/org/fetchbird/android/DiagnosticEventFormatterTest.kt) for human-readable event titles, domain names, and `Today`/`Yesterday`/`Earlier` grouping.
- **Redesigned Screens**: Rebuilt [ActivityHistoryScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/ActivityHistoryScreen.kt) with segmented **Download history** vs **Diagnostics** views, honest verification count (`"No files verified yet"` when 0), chronological sections, expandable `MonoLog` technical entries, and `ConfirmationDialog` on destructive delete/purge; aligned [DiagnosticsViewerScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/DiagnosticsViewerScreen.kt) with the design system.
- **Verification (`86595ab9`)**: 23/23 unit tests passed; Dark (`phase6_activity_history_dark.png`, `phase6_activity_diag_dark.png`, `phase6_diag_viewer_dark.png`) and Light (`phase6_activity_diag_light.png`) screenshots verified with zero runtime errors.

---

## Phase 7 Notes
- **Settings Architecture**: Rebuilt [SettingsScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/SettingsScreen.kt) into iOS-Settings-style `SettingsGroup` categories (`General`, `Downloads`, `Network & scheduling`, `Privacy & security`, `Advanced`, `About`) on `FetchbirdTokens.Background`.
- **Dialogs & Constraints**: Added radio picker dialogs for `Appearance` (`System default`, `Light`, `Dark`) and `Download speed limit` (verified bytes/sec values wired in [MainActivity.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/MainActivity.kt)), accessible 48dp `-`/`+` connection stepper (`1–16`), and kept `Global connection limit` strictly read-only.
- **Verification (`86595ab9`)**: 23/23 unit tests passed; Light (`phase7_settings_light.png`), Dark (`phase7_settings_top_dark.png`, `phase7_settings_bottom_dark.png`), and `Appearance` dialog (`phase7_appearance_dialog.png`) screenshots inspected with zero clipping or errors.

---

## Phase 8 Notes
- **Secondary Destinations Upgraded**: Refactored all 11 secondary screens to use `FetchBirdDesignComponents`, `FetchbirdStackTopBar`, sentence-case copy, 48dp touch targets, honest states, and progressive disclosure while preserving all existing callbacks and engine hooks:
  - [ShareOverlayActivity.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/ShareOverlayActivity.kt), [AddDownloadScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/AddDownloadScreen.kt), [DownloadDetailScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/DownloadDetailScreen.kt), [BatchImportScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/BatchImportScreen.kt), [BrowserSnifferScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/BrowserSnifferScreen.kt), [AuthVaultScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/AuthVaultScreen.kt), [BearerHeadersScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/BearerHeadersScreen.kt), [ScheduledRulesScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/ScheduledRulesScreen.kt), [OnboardingPermissionsScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/OnboardingPermissionsScreen.kt), [StorageConflictScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/StorageConflictScreen.kt), [IntegrityVerificationScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/IntegrityVerificationScreen.kt).
- **Compiler Cleanup**: Resolved remaining AutoMirrored icon deprecation warnings across secondary screens plus [DownloadsHomeScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/DownloadsHomeScreen.kt) and [QueueManagementScreen.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/screens/QueueManagementScreen.kt).
- **Verification (`86595ab9`)**: Zero warnings on `assembleDebug`; `23/23` unit tests passed; Light & Dark screenshots inspected across Add download (`phase8_add_light.png`, `phase8_add_dark.png`), Share overlay with YouTube intent (`phase8_share_light.png`, `phase8_share_dark.png`), Scheduled downloads (`phase8_schedule_light.png`), and Permissions & setup (`phase8_onboarding_light.png`) with zero runtime errors.

---

## Phase 9 Notes & Commit History
- **Accessibility & Font Scaling (`86595ab9`)**: Tested Android `system font_scale = 1.3` across Downloads (`phase9_downloads_130.png`), Queue (`phase9_queue_130.png`), Activity (`phase9_activity_130.png`), and Settings (`phase9_settings_130.png`) via `HorizontalPager` swiping; zero clipping, overlap, or truncated interactive controls, then restored `font_scale = 1.0`.
- **Architecture & Engine Integrity**: Preserved Rust engine (`uniffi.fetchbird`), JNI/IPC, Room database schema & DAOs, SAF storage flows, `SocialMediaExtractor`, `AuthVault`, WorkManager/JobScheduler/ForegroundService, `HorizontalPager` + inactive-page `StateFlow` freezing, and read-only `globalConnectionCap`.
- **Git Checkpoints**:
  - `cd58c65` — Baseline before UI/UX redesign (Phase 1 audit complete)
  - `9b07150` — Phase 2: centralized design system, Inter/Manrope fonts, `ThemeMode`, and docs
  - `333437f` — Phase 3: shared design components, contextual header, and Material 3 bottom navigation
  - `42f4959` — Phase 4: Downloads home screen redesign
  - `0ff9f43` — Phase 5: Queue screen redesign
  - `56fc4ba` — Phase 6: Activity history and Diagnostics split
  - `9f2e25f` — Phase 7: Settings screen restructuring and `Appearance`/`Speed limit` dialogs
  - `895f567` — Phase 8: Secondary screens and Share overlay UX polish
  - Phase 9 commit created upon finalizing these verification notes.
