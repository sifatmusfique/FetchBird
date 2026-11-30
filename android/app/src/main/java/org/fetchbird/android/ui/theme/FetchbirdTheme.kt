package org.fetchbird.android.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.fetchbird.android.R

@Immutable
data class FetchbirdColorPalette(
    val background: Color,
    val surface: Color,
    val surfaceDim: Color,
    val surfaceBright: Color,
    val surfaceContainerLowest: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val primaryFixed: Color,
    val primaryFixedDim: Color,
    val tealBase: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val secondaryFixed: Color,
    val skyAccent: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val statusSuccess: Color,
    val statusWarning: Color,
    val statusError: Color
)

private val FetchbirdDarkPalette = FetchbirdColorPalette(
    background = Color(0xFF0F1419),
    surface = Color(0xFF1A2229),
    surfaceDim = Color(0xFF0F1419),
    surfaceBright = Color(0xFF2C3842),
    surfaceContainerLowest = Color(0xFF0B1015),
    surfaceContainerLow = Color(0xFF141B22),
    surfaceContainer = Color(0xFF1A2229),
    surfaceContainerHigh = Color(0xFF222C34),
    surfaceContainerHighest = Color(0xFF2B3741),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFF2A3642),
    primary = Color(0xFF2DD4BF),
    onPrimary = Color(0xFF042F2E),
    primaryContainer = Color(0xFF134E4A),
    onPrimaryContainer = Color(0xFFCCFBF1),
    primaryFixed = Color(0xFF99F6E4),
    primaryFixedDim = Color(0xFF2DD4BF),
    tealBase = Color(0xFF2DD4BF),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFE0F2FE),
    secondaryFixed = Color(0xFFBAE6FD),
    skyAccent = Color(0xFF38BDF8),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF451A03),
    tertiaryContainer = Color(0xFF78350F),
    onTertiaryContainer = Color(0xFFFEF3C7),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
    statusSuccess = Color(0xFF22C55E),
    statusWarning = Color(0xFFF59E0B),
    statusError = Color(0xFFF87171)
)

private val FetchbirdLightPalette = FetchbirdColorPalette(
    background = Color(0xFFF8FAFC),
    surface = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFF8FAFC),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFF1F5F9),
    surfaceContainerHigh = Color(0xFFE2E8F0),
    surfaceContainerHighest = Color(0xFFCBD5E1),
    onSurface = Color(0xFF111827),
    onSurfaceVariant = Color(0xFF64748B),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFFE2E8F0),
    primary = Color(0xFF0F766E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2C),
    primaryFixed = Color(0xFF99F6E4),
    primaryFixedDim = Color(0xFF2DD4BF),
    tealBase = Color(0xFF0F766E),
    secondary = Color(0xFF0369A1),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF0C4A6E),
    secondaryFixed = Color(0xFFBAE6FD),
    skyAccent = Color(0xFF0284C7),
    tertiary = Color(0xFFD97706),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B),
    statusSuccess = Color(0xFF16A34A),
    statusWarning = Color(0xFFD97706),
    statusError = Color(0xFFDC2626)
)

val LocalFetchbirdColors = staticCompositionLocalOf { FetchbirdDarkPalette }

/**
 * Centralized spacing tokens (4dp grid: 4, 8, 12, 16, 24, 32dp).
 */
object FetchBirdSpacing {
    val Xxs = 4.dp
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
    val Xxl = 32.dp
    val ScreenHorizontal = 16.dp
}

/**
 * Centralized shape tokens aligned with Linear / Material 3 balance.
 */
object FetchBirdShapes {
    val Card = RoundedCornerShape(16.dp)
    val Button = RoundedCornerShape(12.dp)
    val Input = RoundedCornerShape(12.dp)
    val Chip = RoundedCornerShape(10.dp)
    val Badge = RoundedCornerShape(6.dp)
    val SheetTop = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
}

/**
 * Centralized icon size tokens.
 */
object FetchBirdIconSizes {
    val Xs = 14.dp
    val Sm = 16.dp
    val Md = 20.dp
    val Lg = 24.dp
    val Xl = 32.dp
}

/**
 * Centralized component dimensions and accessibility constraints.
 */
object FetchBirdDimensions {
    val MinTouchTarget = 48.dp
    val TopBarHeight = 64.dp
    val BottomNavHeight = 68.dp
    val ButtonHeight = 48.dp
    val ProgressHeight = 6.dp
}

/**
 * Centralized motion durations (restrained 150-250ms range).
 */
object FetchBirdMotion {
    const val FastMs = 150
    const val NormalMs = 200
    const val SlowMs = 250
    const val NavEnterMs = 260
    const val NavExitMs = 200
    const val TabSwitchMs = 220

    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val StandardEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
}

/**
 * Dynamic semantic color and token accessors synced with ThemeMode (System / Light / Dark).
 */
object FetchbirdTokens {
    val Background: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.background
    val Surface: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.surface
    val SurfaceDim: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.surfaceDim
    val SurfaceBright: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.surfaceBright
    val SurfaceContainerLowest: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.surfaceContainerLowest
    val SurfaceContainerLow: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.surfaceContainerLow
    val SurfaceContainer: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.surfaceContainer
    val SurfaceContainerHigh: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.surfaceContainerHigh
    val SurfaceContainerHighest: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.surfaceContainerHighest
    val OnSurface: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.onSurface
    val OnSurfaceVariant: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.onSurfaceVariant
    val Outline: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.outline
    val OutlineVariant: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.outlineVariant

    val Primary: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.primary
    val OnPrimary: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.onPrimary
    val PrimaryContainer: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.primaryContainer
    val OnPrimaryContainer: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.onPrimaryContainer
    val PrimaryFixed: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.primaryFixed
    val PrimaryFixedDim: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.primaryFixedDim
    val TealBase: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.tealBase

    val Secondary: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.secondary
    val OnSecondary: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.onSecondary
    val SecondaryContainer: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.secondaryContainer
    val OnSecondaryContainer: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.onSecondaryContainer
    val SecondaryFixed: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.secondaryFixed
    val SkyAccent: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.skyAccent

    val Tertiary: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.tertiary
    val OnTertiary: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.onTertiary
    val TertiaryContainer: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.tertiaryContainer
    val OnTertiaryContainer: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.onTertiaryContainer

    val Error: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.error
    val OnError: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.onError
    val ErrorContainer: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.errorContainer
    val OnErrorContainer: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.onErrorContainer

    val StatusSuccess: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.statusSuccess
    val StatusWarning: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.statusWarning
    val StatusError: Color @Composable @ReadOnlyComposable get() = LocalFetchbirdColors.current.statusError

    val RadiusCard = 16.dp
    val RadiusButton = 12.dp
    val RadiusPill = 8.dp
    val MinTouchTarget = FetchBirdDimensions.MinTouchTarget
    val SpaceXs = FetchBirdSpacing.Xs
    val SpaceSm = FetchBirdSpacing.Sm
    val SpaceMd = FetchBirdSpacing.Lg
    val SpaceLg = FetchBirdSpacing.Xl
    val SpaceXl = FetchBirdSpacing.Xxl
}

private val FetchbirdDarkColorScheme = darkColorScheme(
    primary = FetchbirdDarkPalette.primary,
    onPrimary = FetchbirdDarkPalette.onPrimary,
    primaryContainer = FetchbirdDarkPalette.primaryContainer,
    onPrimaryContainer = FetchbirdDarkPalette.onPrimaryContainer,
    secondary = FetchbirdDarkPalette.secondary,
    onSecondary = FetchbirdDarkPalette.onSecondary,
    secondaryContainer = FetchbirdDarkPalette.secondaryContainer,
    onSecondaryContainer = FetchbirdDarkPalette.onSecondaryContainer,
    tertiary = FetchbirdDarkPalette.tertiary,
    onTertiary = FetchbirdDarkPalette.onTertiary,
    tertiaryContainer = FetchbirdDarkPalette.tertiaryContainer,
    onTertiaryContainer = FetchbirdDarkPalette.onTertiaryContainer,
    background = FetchbirdDarkPalette.background,
    onBackground = FetchbirdDarkPalette.onSurface,
    surface = FetchbirdDarkPalette.surface,
    onSurface = FetchbirdDarkPalette.onSurface,
    surfaceVariant = FetchbirdDarkPalette.surfaceContainerHigh,
    onSurfaceVariant = FetchbirdDarkPalette.onSurfaceVariant,
    surfaceContainerLowest = FetchbirdDarkPalette.surfaceContainerLowest,
    surfaceContainerLow = FetchbirdDarkPalette.surfaceContainerLow,
    surfaceContainer = FetchbirdDarkPalette.surfaceContainer,
    surfaceContainerHigh = FetchbirdDarkPalette.surfaceContainerHigh,
    surfaceContainerHighest = FetchbirdDarkPalette.surfaceContainerHighest,
    outline = FetchbirdDarkPalette.outline,
    outlineVariant = FetchbirdDarkPalette.outlineVariant,
    error = FetchbirdDarkPalette.error,
    onError = FetchbirdDarkPalette.onError,
    errorContainer = FetchbirdDarkPalette.errorContainer,
    onErrorContainer = FetchbirdDarkPalette.onErrorContainer
)

private val FetchbirdLightColorScheme = lightColorScheme(
    primary = FetchbirdLightPalette.primary,
    onPrimary = FetchbirdLightPalette.onPrimary,
    primaryContainer = FetchbirdLightPalette.primaryContainer,
    onPrimaryContainer = FetchbirdLightPalette.onPrimaryContainer,
    secondary = FetchbirdLightPalette.secondary,
    onSecondary = FetchbirdLightPalette.onSecondary,
    secondaryContainer = FetchbirdLightPalette.secondaryContainer,
    onSecondaryContainer = FetchbirdLightPalette.onSecondaryContainer,
    tertiary = FetchbirdLightPalette.tertiary,
    onTertiary = FetchbirdLightPalette.onTertiary,
    tertiaryContainer = FetchbirdLightPalette.tertiaryContainer,
    onTertiaryContainer = FetchbirdLightPalette.onTertiaryContainer,
    background = FetchbirdLightPalette.background,
    onBackground = FetchbirdLightPalette.onSurface,
    surface = FetchbirdLightPalette.surface,
    onSurface = FetchbirdLightPalette.onSurface,
    surfaceVariant = FetchbirdLightPalette.surfaceContainer,
    onSurfaceVariant = FetchbirdLightPalette.onSurfaceVariant,
    surfaceContainerLowest = FetchbirdLightPalette.surfaceContainerLowest,
    surfaceContainerLow = FetchbirdLightPalette.surfaceContainerLow,
    surfaceContainer = FetchbirdLightPalette.surfaceContainer,
    surfaceContainerHigh = FetchbirdLightPalette.surfaceContainerHigh,
    surfaceContainerHighest = FetchbirdLightPalette.surfaceContainerHighest,
    outline = FetchbirdLightPalette.outline,
    outlineVariant = FetchbirdLightPalette.outlineVariant,
    error = FetchbirdLightPalette.error,
    onError = FetchbirdLightPalette.onError,
    errorContainer = FetchbirdLightPalette.errorContainer,
    onErrorContainer = FetchbirdLightPalette.onErrorContainer
)

private val FetchBirdMaterialShapes = Shapes(
    extraSmall = FetchBirdShapes.Badge,
    small = FetchBirdShapes.Chip,
    medium = FetchBirdShapes.Card,
    large = FetchBirdShapes.Card,
    extraLarge = RoundedCornerShape(24.dp)
)

object FetchbirdType {
    val InterFont = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
        Font(R.font.inter_bold, FontWeight.Bold)
    )
    val ManropeFont = FontFamily(
        Font(R.font.manrope_bold, FontWeight.Bold)
    )
    val MonoFont = FontFamily(
        Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
        Font(R.font.jetbrains_mono_regular, FontWeight.Medium),
        Font(R.font.jetbrains_mono_semibold, FontWeight.SemiBold),
        Font(R.font.jetbrains_mono_semibold, FontWeight.Bold)
    )

    // Semantic FetchBird Typography Scale
    val BrandWordmark = TextStyle(
        fontFamily = ManropeFont,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    )
    val LargeTitle = TextStyle(
        fontFamily = InterFont,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    )
    val ScreenTitle = TextStyle(
        fontFamily = InterFont,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.15).sp
    )
    val SectionHeading = TextStyle(
        fontFamily = InterFont,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    )
    val ItemTitle = TextStyle(
        fontFamily = InterFont,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Medium
    )
    val Body = TextStyle(
        fontFamily = InterFont,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    )
    val Supporting = TextStyle(
        fontFamily = InterFont,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    )
    val ButtonLabel = TextStyle(
        fontFamily = InterFont,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    )
    val NavLabel = TextStyle(
        fontFamily = InterFont,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    )

    // Technical & Diagnostic Monospace Styles (restricted to metrics, hashes, URLs, logs)
    val MonoMetricLg = TextStyle(
        fontFamily = MonoFont,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.5).sp
    )
    val MonoMetricMd = TextStyle(
        fontFamily = MonoFont,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium
    )
    val MonoMetricSm = TextStyle(
        fontFamily = MonoFont,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium
    )
    val MonoLog = TextStyle(
        fontFamily = MonoFont,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Normal
    )

    // Backwards-compatible token aliases mapping existing call sites onto the new typography scale
    val DisplayLg = MonoMetricLg
    val HeadlineLgMobile = LargeTitle
    val HeadlineMd = ScreenTitle
    val HeadlineSm = SectionHeading
    val BodyLg = ItemTitle
    val BodyMd = Body
    val BodySm = TextStyle(
        fontFamily = InterFont,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
    )
    val LabelLg = ButtonLabel
    val LabelMd = NavLabel
    val LabelSm = Supporting
}

private val FetchbirdTypography = Typography(
    displayLarge = FetchbirdType.MonoMetricLg,
    headlineLarge = FetchbirdType.LargeTitle,
    headlineMedium = FetchbirdType.ScreenTitle,
    headlineSmall = FetchbirdType.SectionHeading,
    titleMedium = FetchbirdType.ItemTitle,
    bodyLarge = FetchbirdType.ItemTitle,
    bodyMedium = FetchbirdType.Body,
    bodySmall = FetchbirdType.Supporting,
    labelLarge = FetchbirdType.ButtonLabel,
    labelMedium = FetchbirdType.NavLabel,
    labelSmall = FetchbirdType.Supporting
)

@Composable
fun FetchbirdTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) FetchbirdDarkPalette else FetchbirdLightPalette
    CompositionLocalProvider(LocalFetchbirdColors provides palette) {
        MaterialTheme(
            colorScheme = if (darkTheme) FetchbirdDarkColorScheme else FetchbirdLightColorScheme,
            typography = FetchbirdTypography,
            shapes = FetchBirdMaterialShapes,
            content = content
        )
    }
}
