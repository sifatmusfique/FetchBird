# FetchBird Design System

This document defines the centralized visual tokens, typography rules, theme architecture, and accessibility standards for FetchBird. It is kept synchronized with [FetchbirdTheme.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/theme/FetchbirdTheme.kt).

---

## 1. Design Philosophy

FetchBird pairs **Material 3** behavioral and accessibility foundations with **Linear**-inspired typographic clarity and **iOS Settings**-style progressive disclosure:
- Neutral surfaces dominate; teal is reserved for primary actions, active progress, selected navigation state, and enabled controls.
- Sentence case across UI labels, minimal card nesting, and zero decorative gradients or fabricated telemetry.

---

## 2. Color Tokens

### Light Theme (`FetchbirdLightPalette`)
| Token | Hex | Role | Contrast Check |
|---|---|---|---|
| `Primary` / `TealBase` | `#0F766E` | Primary actions, active progress, enabled controls | `5.4:1` vs `#FFFFFF` |
| `OnPrimary` | `#FFFFFF` | Content on Primary | `5.4:1` vs `#0F766E` |
| `PrimaryContainer` | `#CCFBF1` | Selected filter/nav tint | — |
| `OnPrimaryContainer` | `#042F2C` | Content on PrimaryContainer | `>13:1` |
| `Background` | `#F8FAFC` | Main screen background | — |
| `Surface` | `#FFFFFF` | Card and elevated sheet surface | — |
| `SurfaceContainer` | `#F1F5F9` | Recessed inputs / subtle grouped containers | — |
| `SurfaceContainerHigh` | `#E2E8F0` | Secondary chips / subtle dividers | — |
| `OnSurface` | `#111827` | Primary text | `17.7:1` vs `#FFFFFF`, `16.9:1` vs `#F8FAFC` |
| `OnSurfaceVariant` | `#64748B` | Secondary / supporting text | `4.76:1` vs `#FFFFFF`, `4.56:1` vs `#F8FAFC` |
| `OutlineVariant` | `#E2E8F0` | Hairline dividers and card outlines | — |
| `StatusSuccess` | `#16A34A` | Verified/completed state indicators | — |
| `StatusWarning` | `#D97706` | Warnings, waiting states, conflicts | — |
| `StatusError` / `Error` | `#DC2626` | Errors and destructive controls | `4.83:1` vs `#FFFFFF` |

### Dark Theme (`FetchbirdDarkPalette`)
| Token | Hex | Role | Contrast Check |
|---|---|---|---|
| `Primary` / `TealBase` | `#2DD4BF` | Primary accent, active progress, enabled controls | `11.1:1` vs `#0F1419` |
| `OnPrimary` | `#042F2E` | Content on Primary | `10.5:1` vs `#2DD4BF` |
| `PrimaryContainer` | `#134E4A` | Selected filter/nav tint | — |
| `OnPrimaryContainer` | `#CCFBF1` | Content on PrimaryContainer | `>9:1` |
| `Background` | `#0F1419` | Main screen background | — |
| `Surface` | `#1A2229` | Card surface | — |
| `SurfaceContainerHigh` | `#222C34` | Elevated containers / interactive controls | — |
| `OnSurface` | `#F1F5F9` | Primary text | `16.4:1` vs `#0F1419`, `14.1:1` vs `#1A2229` |
| `OnSurfaceVariant` | `#94A3B8` | Secondary / supporting text | `6.8:1` vs `#0F1419`, `5.8:1` vs `#1A2229` |
| `OutlineVariant` | `#2A3642` | Hairline dividers and card outlines | — |
| `StatusSuccess` | `#22C55E` | Verified/completed state indicators | — |
| `StatusWarning` | `#F59E0B` | Warnings, waiting states, conflicts | — |
| `StatusError` / `Error` | `#F87171` | Errors and destructive controls | — |

### Theme Mode (`ThemeMode`)
- Stored in `AppSettingsState.themeMode`: `SYSTEM` (default on fresh install), `LIGHT`, or `DARK`.
- Existing installs with legacy `dark_theme` boolean migrate automatically via `ThemeMode.fromStored(...)`.

---

## 3. Typography & Bundled Local Fonts

All fonts are bundled locally in `android/app/src/main/res/font/` with zero network dependency. Android system fallback automatically handles multilingual scripts, unsupported Unicode glyphs, and emojis.

| Font Family | Bundled Files | Usage Scope | License |
|---|---|---|---|
| **Inter** | `inter_regular.ttf`, `inter_medium.ttf`, `inter_semibold.ttf`, `inter_bold.ttf` | Primary UI typography across all screens | [INTER_OFL.txt](file:///c:/FetchBird/docs/licenses/INTER_OFL.txt) |
| **Manrope** | `manrope_bold.ttf` | FetchBird wordmark branding only | [MANROPE_OFL.txt](file:///c:/FetchBird/docs/licenses/MANROPE_OFL.txt) |
| **JetBrains Mono** | `jetbrains_mono_regular.ttf`, `jetbrains_mono_semibold.ttf` | Download speeds, checksums, hashes, counts, IDs, raw diagnostic logs, file paths | [JETBRAINS_MONO_OFL.txt](file:///c:/FetchBird/docs/licenses/JETBRAINS_MONO_OFL.txt) |

| Token | Font & Weight | Size / Line Height |
|---|---|---|
| `BrandWordmark` | Manrope Bold | `22sp / 28sp` |
| `LargeTitle` (`HeadlineLgMobile`) | Inter SemiBold | `24sp / 32sp` |
| `ScreenTitle` (`HeadlineMd`) | Inter SemiBold | `22sp / 28sp` |
| `SectionHeading` (`HeadlineSm`) | Inter SemiBold | `16sp / 22sp` |
| `ItemTitle` (`BodyLg`) | Inter Medium | `15sp / 21sp` |
| `Body` (`BodyMd`) | Inter Regular | `14sp / 20sp` |
| `BodySm` | Inter Regular | `13sp / 18sp` |
| `Supporting` (`LabelSm`) | Inter Regular | `12sp / 16sp` |
| `ButtonLabel` (`LabelLg`) | Inter SemiBold | `14sp / 20sp` |
| `NavLabel` (`LabelMd`) | Inter Medium | `12sp / 16sp` |
| `MonoMetricLg` (`DisplayLg`) | JetBrains Mono SemiBold | `30sp / 36sp` |
| `MonoMetricMd` | JetBrains Mono Medium | `15sp / 20sp` |
| `MonoMetricSm` | JetBrains Mono Medium | `13sp / 18sp` |
| `MonoLog` | JetBrains Mono Regular | `12sp / 17sp` |

---

## 4. Layout, Spacing, Shape, Icon & Motion Tokens

- **Spacing (`FetchBirdSpacing`)**: `4.dp` (`Xxs`/`Xs`), `8.dp` (`Sm`), `12.dp` (`Md`), `16.dp` (`Lg` & `ScreenHorizontal`), `24.dp` (`Xl`), `32.dp` (`Xxl`).
- **Shapes (`FetchBirdShapes`)**: `Card = 16.dp`, `Button = 12.dp`, `Input = 12.dp`, `Chip = 10.dp`, `Badge = 6.dp`, `SheetTop = 24.dp`.
- **Icons (`FetchBirdIconSizes`)**: `14.dp` (`Xs`), `16.dp` (`Sm`), `20.dp` (`Md`), `24.dp` (`Lg`), `32.dp` (`Xl`).
- **Dimensions (`FetchBirdDimensions`)**: `MinTouchTarget = 48.dp`, `TopBarHeight = 64.dp`, `BottomNavHeight = 68.dp`, `ButtonHeight = 48.dp`.
- **Motion (`FetchBirdMotion`)**: `FastMs = 150`, `NormalMs = 200`, `SlowMs = 250`.

---

## 5. Shared Component Inventory (Phase 3)

Reusable UI primitives live in [FetchBirdDesignComponents.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/components/FetchBirdDesignComponents.kt) and chrome/navigation components live in [FetchbirdComponents.kt](file:///c:/FetchBird/android/app/src/main/java/org/fetchbird/android/ui/components/FetchbirdComponents.kt).

- **Surfaces & Settings**: `FetchBirdCard` (`Surface` + `16.dp` radius + `1.dp` `OutlineVariant` hairline border), `SectionHeader`, `SettingsGroup`, `SettingsDivider`, `SettingsRow`, `SettingsToggleRow` (full-row `toggleable` semantics + Material 3 `Switch`).
- **Search, Filter & Status**: `SearchField`, `FilterChipItem<T>`, `FilterChipGroup` (sentence-case chips with accessible count badges), `StatusIndicator`, `MetricCard`.
- **Feedback States & Dialogs**: `EmptyState`, `ErrorState`, `LoadingState`, `ConfirmationDialog`, `PrimaryButton` (`48.dp` min height), `SecondaryButton` (`48.dp` min height).
- **Navigation & App Chrome**:
  - `FetchbirdMainTopBar`: Shows bird icon + Manrope `"FetchBird"` wordmark on Downloads tab, Inter `ScreenTitle` on Queue/Activity/Settings, offline pill only when disconnected, and contextual actions + `MoreVert` overflow menu with `48.dp` `IconButton` targets.
  - `FetchbirdStackTopBar`: Clean secondary destination header with `48.dp` back navigation button and optional action slot.
  - `FetchbirdBottomNavBar`: Material 3 `NavigationBar` with sentence-case destinations (`Downloads`, `Queue`, `Activity`, `Settings`), Filled/Outlined icons, and `PrimaryContainer` selection indicator integrated with `HorizontalPager`.

---

## 6. Accessibility, Layout & State Rules (Phases 4–9)

- **Touch Targets & Font Scaling**: Interactive controls use a minimum `48.dp` touch target (`FetchBirdDimensions.MinTouchTarget` / `ButtonHeight`), paired with `heightIn` containers so text scales cleanly at `1.3x` Android system font scale without clipping or overlap.
- **Honest States & Semantics**: All statistics reflect live state (idle sparklines hidden when throughput is `0`, `0` verified downloads show `"No files verified yet"`, unavailable actions disabled cleanly, destructive actions guarded by `ConfirmationDialog`, and `Global connection limit` preserved strictly read-only).
- **Consistent Sentence Case**: Titles, chips, status badges, and secondary destinations (`ShareOverlayActivity`, `AddDownloadScreen`, `DownloadDetailScreen`, `BatchImportScreen`, `BrowserSnifferScreen`, `AuthVaultScreen`, `BearerHeadersScreen`, `ScheduledRulesScreen`, `OnboardingPermissionsScreen`, `StorageConflictScreen`, `IntegrityVerificationScreen`, `DiagnosticsViewerScreen`) use sentence case and progressive disclosure.
