package com.nova.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Raw Nova palette. Values are taken 1:1 from the Nova design canvas. */
object NovaPalette {
    // Brand — cobalt (rider primary)
    val Cobalt = Color(0xFF3549D6)
    val CobaltContainer = Color(0xFFDFE0FF)
    val OnCobaltContainer = Color(0xFF0A1A7A)
    val Periwinkle = Color(0xFFE0E0F9)
    val OnPeriwinkle = Color(0xFF191A2C)

    // Coral (tertiary)
    val Coral = Color(0xFFA33B12)
    val CoralContainer = Color(0xFFFFDBCF)
    val OnCoralContainer = Color(0xFF3A0B00)
    val CoralBright = Color(0xFFFFB59E)

    // Volt (driver primary, also used as an accent in rider)
    val Volt = Color(0xFFCFF24A)
    val OnVolt = Color(0xFF1A2400)
    val Olive = Color(0xFF4A6400)

    // Success
    val Mint = Color(0xFFB7F1CC)
    val OnMint = Color(0xFF00210E)
    val Green = Color(0xFF1B6C3A)
    val GreenOnboarding = Color(0xFF0B7A4B)

    // Neutrals (M3 tonal surfaces)
    val Surface = Color(0xFFFBF8FF)
    val SurfaceContainerLow = Color(0xFFF5F2FC)
    val SurfaceContainer = Color(0xFFEFEDF7)
    val SurfaceContainerHigh = Color(0xFFE9E7F2)
    val SurfaceContainerHighest = Color(0xFFE3E1EC)
    val NavBar = Color(0xFFF2F0FA)
    val OnSurface = Color(0xFF1B1B21)
    val OnSurfaceVariant = Color(0xFF464652)
    val Outline = Color(0xFF767680)
    val OutlineVariant = Color(0xFFC6C5D0)
    val Ink = Color(0xFF1B1B21)

    // Error
    val Error = Color(0xFFBA1A1A)
    val ErrorContainer = Color(0xFFFFDAD6)
    val OnErrorContainer = Color(0xFF410002)

    // Map
    val MapLand = Color(0xFFEEF0F3)
    val MapWater = Color(0xFFCFE0F7)
    val MapPark = Color(0xFFD6EBD0)
    val MapRoad = Color(0xFFFFFFFF)

    // Plate
    val PlateYellow = Color(0xFFFFF6CC)

    // Night (dark scheme). Neutral greys with a faint violet cast matching the day surfaces.
    val NightSurface = Color(0xFF121316)
    val NightSurfaceDim = Color(0xFF121316)
    val NightSurfaceBright = Color(0xFF38393F)
    val NightContainerLowest = Color(0xFF0D0E11)
    val NightContainerLow = Color(0xFF1A1B1F)
    val NightContainer = Color(0xFF1E1F24)
    val NightContainerHigh = Color(0xFF292A2F)
    val NightContainerHighest = Color(0xFF34353A)
    val NightOnSurface = Color(0xFFE4E2EA)
    val NightOnSurfaceVariant = Color(0xFFC6C5D0)
    val NightOutline = Color(0xFF90909A)
    val NightOutlineVariant = Color(0xFF46464F)
    val NightCobalt = Color(0xFFB8C3FF)
    val NightOnCobalt = Color(0xFF0A1A7A)
    val NightCobaltContainer = Color(0xFF1D30A6)
    val NightPeriwinkle = Color(0xFFC4C5DD)
    val NightOnPeriwinkle = Color(0xFF2E2F42)
    val NightPeriwinkleContainer = Color(0xFF444559)
    val NightCoral = Color(0xFFFFB59E)
    val NightOnCoral = Color(0xFF5E1700)
    val NightCoralContainer = Color(0xFF822800)
    val NightError = Color(0xFFFFB4AB)
    val NightOnError = Color(0xFF690005)
    val NightErrorContainer = Color(0xFF93000A)
    val NightGreen = Color(0xFF8FD8A6)
    val NightMintContainer = Color(0xFF0B5229)
    val NightNavBar = Color(0xFF1A1B1F)
    val NightMapLand = Color(0xFF1B1D22)
    val NightMapWater = Color(0xFF0E2236)
    val NightMapPark = Color(0xFF1A2A1D)
    val NightMapRoad = Color(0xFF2D3038)
}

internal val RiderLightColorScheme: ColorScheme = lightColorScheme(
    primary = NovaPalette.Cobalt,
    onPrimary = Color.White,
    primaryContainer = NovaPalette.CobaltContainer,
    onPrimaryContainer = NovaPalette.OnCobaltContainer,
    secondary = Color(0xFF5B5D72),
    onSecondary = Color.White,
    secondaryContainer = NovaPalette.Periwinkle,
    onSecondaryContainer = NovaPalette.OnPeriwinkle,
    tertiary = NovaPalette.Coral,
    onTertiary = Color.White,
    tertiaryContainer = NovaPalette.CoralContainer,
    onTertiaryContainer = NovaPalette.OnCoralContainer,
    error = NovaPalette.Error,
    onError = Color.White,
    errorContainer = NovaPalette.ErrorContainer,
    onErrorContainer = NovaPalette.OnErrorContainer,
    background = NovaPalette.Surface,
    onBackground = NovaPalette.OnSurface,
    surface = NovaPalette.Surface,
    onSurface = NovaPalette.OnSurface,
    surfaceVariant = NovaPalette.SurfaceContainerHighest,
    onSurfaceVariant = NovaPalette.OnSurfaceVariant,
    outline = NovaPalette.Outline,
    outlineVariant = NovaPalette.OutlineVariant,
    inverseSurface = Color(0xFF313036),
    inverseOnSurface = Color(0xFFF3EFF7),
    inversePrimary = Color(0xFFB8C3FF),
    surfaceBright = NovaPalette.Surface,
    surfaceDim = Color(0xFFDBD9E3),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = NovaPalette.SurfaceContainerLow,
    surfaceContainer = NovaPalette.SurfaceContainer,
    surfaceContainerHigh = NovaPalette.SurfaceContainerHigh,
    surfaceContainerHighest = NovaPalette.SurfaceContainerHighest,
    scrim = Color.Black,
)

internal val RiderDarkColorScheme: ColorScheme = darkColorScheme(
    primary = NovaPalette.NightCobalt,
    onPrimary = NovaPalette.NightOnCobalt,
    primaryContainer = NovaPalette.NightCobaltContainer,
    onPrimaryContainer = NovaPalette.CobaltContainer,
    secondary = NovaPalette.NightPeriwinkle,
    onSecondary = NovaPalette.NightOnPeriwinkle,
    secondaryContainer = NovaPalette.NightPeriwinkleContainer,
    onSecondaryContainer = NovaPalette.Periwinkle,
    tertiary = NovaPalette.NightCoral,
    onTertiary = NovaPalette.NightOnCoral,
    tertiaryContainer = NovaPalette.NightCoralContainer,
    onTertiaryContainer = NovaPalette.CoralContainer,
    error = NovaPalette.NightError,
    onError = NovaPalette.NightOnError,
    errorContainer = NovaPalette.NightErrorContainer,
    onErrorContainer = NovaPalette.ErrorContainer,
    background = NovaPalette.NightSurface,
    onBackground = NovaPalette.NightOnSurface,
    surface = NovaPalette.NightSurface,
    onSurface = NovaPalette.NightOnSurface,
    surfaceVariant = NovaPalette.NightContainerHighest,
    onSurfaceVariant = NovaPalette.NightOnSurfaceVariant,
    outline = NovaPalette.NightOutline,
    outlineVariant = NovaPalette.NightOutlineVariant,
    inverseSurface = NovaPalette.NightOnSurface,
    inverseOnSurface = Color(0xFF2F3036),
    inversePrimary = NovaPalette.Cobalt,
    surfaceBright = NovaPalette.NightSurfaceBright,
    surfaceDim = NovaPalette.NightSurfaceDim,
    surfaceContainerLowest = NovaPalette.NightContainerLowest,
    surfaceContainerLow = NovaPalette.NightContainerLow,
    surfaceContainer = NovaPalette.NightContainer,
    surfaceContainerHigh = NovaPalette.NightContainerHigh,
    surfaceContainerHighest = NovaPalette.NightContainerHighest,
    scrim = Color.Black,
)

/** Brand colours that Material's [ColorScheme] has no role for. */
@Immutable
data class NovaExtendedColors(
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val volt: Color,
    val onVolt: Color,
    val coralBright: Color,
    val navBar: Color,
    val plate: Color,
    val mapLand: Color,
    val mapWater: Color,
    val mapPark: Color,
    val mapRoad: Color,
    val onboardingGreen: Color,
)

internal val RiderExtendedColors = NovaExtendedColors(
    success = NovaPalette.Green,
    successContainer = NovaPalette.Mint,
    onSuccessContainer = NovaPalette.OnMint,
    volt = NovaPalette.Volt,
    onVolt = NovaPalette.OnVolt,
    coralBright = NovaPalette.CoralBright,
    navBar = NovaPalette.NavBar,
    plate = NovaPalette.PlateYellow,
    mapLand = NovaPalette.MapLand,
    mapWater = NovaPalette.MapWater,
    mapPark = NovaPalette.MapPark,
    mapRoad = NovaPalette.MapRoad,
    onboardingGreen = NovaPalette.GreenOnboarding,
)

internal val RiderDarkExtendedColors = NovaExtendedColors(
    success = NovaPalette.NightGreen,
    successContainer = NovaPalette.NightMintContainer,
    onSuccessContainer = NovaPalette.Mint,
    volt = NovaPalette.Volt,
    onVolt = NovaPalette.OnVolt,
    coralBright = NovaPalette.CoralBright,
    navBar = NovaPalette.NightNavBar,
    plate = NovaPalette.PlateYellow,
    mapLand = NovaPalette.NightMapLand,
    mapWater = NovaPalette.NightMapWater,
    mapPark = NovaPalette.NightMapPark,
    mapRoad = NovaPalette.NightMapRoad,
    onboardingGreen = NovaPalette.NightGreen,
)

val LocalNovaColors = staticCompositionLocalOf { RiderExtendedColors }

