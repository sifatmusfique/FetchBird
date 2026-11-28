package org.fetchbird.android.ui.theme

import androidx.compose.material3.MaterialTheme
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
    surface = Color(0xFF101414),
    surfaceDim = Color(0xFF101414),
    surfaceBright = Color(0xFF363A39),
    surfaceContainerLowest = Color(0xFF0B0F0E),
    surfaceContainerLow = Color(0xFF181C1C),
    surfaceContainer = Color(0xFF1C2020),
    surfaceContainerHigh = Color(0xFF262B2A),
    surfaceContainerHighest = Color(0xFF313635),
    onSurface = Color(0xFFE0E3E1),
    onSurfaceVariant = Color(0xFFBDC9C6),
    outline = Color(0xFF889391),
    outlineVariant = Color(0xFF3E4947),
    primary = Color(0xFF80D5CB),
    onPrimary = Color(0xFF003733),
    primaryContainer = Color(0xFF0F766E),
    onPrimaryContainer = Color(0xFFA3FAEF),
    primaryFixed = Color(0xFF9CF2E8),
    primaryFixedDim = Color(0xFF80D5CB),
    tealBase = Color(0xFF0D9488),
    secondary = Color(0xFF7BD0FF),
    onSecondary = Color(0xFF00354A),
    secondaryContainer = Color(0xFF00A6E0),
    onSecondaryContainer = Color(0xFF00374D),
    secondaryFixed = Color(0xFFC4E7FF),
    skyAccent = Color(0xFF38BDF8),
    tertiary = Color(0xFFFFB598),
    onTertiary = Color(0xFF552007),
    tertiaryContainer = Color(0xFF9C573A),
    onTertiaryContainer = Color(0xFFFFE5DB),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    statusSuccess = Color(0xFF16A34A),
    statusWarning = Color(0xFFF59E0B),
    statusError = Color(0xFFDC2626)
)

private val FetchbirdLightPalette = FetchbirdColorPalette(
    surface = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFF2F6F6),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F8F8),
    surfaceContainer = Color(0xFFECF2F2),
    surfaceContainerHigh = Color(0xFFE1EAEA),
    surfaceContainerHighest = Color(0xFFD5E1E1),
    onSurface = Color(0xFF0E1717),
    onSurfaceVariant = Color(0xFF475755),
    outline = Color(0xFF6B7C7A),
    outlineVariant = Color(0xFFCBD8D6),
    primary = Color(0xFF0F766E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2C),
    primaryFixed = Color(0xFF99F6E4),
    primaryFixedDim = Color(0xFF5EEAD4),
    tealBase = Color(0xFF0D9488),
    secondary = Color(0xFF0284C7),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF082F49),
    secondaryFixed = Color(0xFFBAE6FD),
    skyAccent = Color(0xFF0284C7),
    tertiary = Color(0xFFC2410C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFEDD5),
    onTertiaryContainer = Color(0xFF431407),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    statusSuccess = Color(0xFF15803D),
    statusWarning = Color(0xFFD97706),
    statusError = Color(0xFFDC2626)
)

val LocalFetchbirdColors = staticCompositionLocalOf { FetchbirdDarkPalette }

/**
 * Dynamic design tokens synced with Dark & White Mode.
 */
object FetchbirdTokens {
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

    val RadiusCard = 12.dp
    val RadiusPill = 8.dp
    val MinTouchTarget = 48.dp
    val SpaceXs = 4.dp
    val SpaceSm = 8.dp
    val SpaceMd = 16.dp
    val SpaceLg = 24.dp
    val SpaceXl = 32.dp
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
    background = FetchbirdDarkPalette.surface,
    onBackground = FetchbirdDarkPalette.onSurface,
    surface = FetchbirdDarkPalette.surface,
    onSurface = FetchbirdDarkPalette.onSurface,
    surfaceVariant = FetchbirdDarkPalette.surfaceContainerHighest,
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
    background = FetchbirdLightPalette.surface,
    onBackground = FetchbirdLightPalette.onSurface,
    surface = FetchbirdLightPalette.surface,
    onSurface = FetchbirdLightPalette.onSurface,
    surfaceVariant = FetchbirdLightPalette.surfaceContainerHigh,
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

object FetchbirdType {
    val HeadlineFont = FontFamily(
        Font(R.font.space_grotesk, FontWeight.Normal),
        Font(R.font.space_grotesk, FontWeight.Medium),
        Font(R.font.space_grotesk, FontWeight.SemiBold),
        Font(R.font.space_grotesk, FontWeight.Bold)
    )
    val MonoFont = FontFamily(
        Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
        Font(R.font.jetbrains_mono_regular, FontWeight.Medium),
        Font(R.font.jetbrains_mono_semibold, FontWeight.SemiBold),
        Font(R.font.jetbrains_mono_semibold, FontWeight.Bold)
    )

    val DisplayLg = TextStyle(
        fontFamily = HeadlineFont,
        fontSize = 38.sp,
        lineHeight = 44.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    )
    val HeadlineLgMobile = TextStyle(
        fontFamily = HeadlineFont,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold
    )
    val HeadlineMd = TextStyle(
        fontFamily = HeadlineFont,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold
    )
    val HeadlineSm = TextStyle(
        fontFamily = HeadlineFont,
        fontSize = 18.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold
    )
    val BodyLg = TextStyle(
        fontFamily = MonoFont,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium
    )
    val BodyMd = TextStyle(
        fontFamily = MonoFont,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
    )
    val BodySm = TextStyle(
        fontFamily = MonoFont,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Normal
    )
    val LabelLg = TextStyle(
        fontFamily = MonoFont,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp
    )
    val LabelMd = TextStyle(
        fontFamily = MonoFont,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.25.sp
    )
    val LabelSm = TextStyle(
        fontFamily = MonoFont,
        fontSize = 9.5.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.25.sp
    )
}

private val FetchbirdTypography = Typography(
    displayLarge = FetchbirdType.DisplayLg,
    headlineLarge = FetchbirdType.HeadlineLgMobile,
    headlineMedium = FetchbirdType.HeadlineMd,
    headlineSmall = FetchbirdType.HeadlineSm,
    bodyLarge = FetchbirdType.BodyLg,
    bodyMedium = FetchbirdType.BodyMd,
    bodySmall = FetchbirdType.BodySm,
    labelLarge = FetchbirdType.LabelLg,
    labelMedium = FetchbirdType.LabelMd,
    labelSmall = FetchbirdType.LabelSm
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
            content = content
        )
    }
}
