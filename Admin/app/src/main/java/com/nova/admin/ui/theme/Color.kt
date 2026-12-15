package com.nova.admin.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Nova Desk palette, taken from the Nova Desk design canvas. Coral leads; cobalt and volt support. */
object DeskPalette {
    val Coral = Color(0xFFA33B12)
    val CoralContainer = Color(0xFFFFDBCF)
    val OnCoralContainer = Color(0xFF3A0B00)
    val Cobalt = Color(0xFF3549D6)
    val CobaltContainer = Color(0xFFDFE0FF)
    val OnCobaltContainer = Color(0xFF0A1A7A)
    val Volt = Color(0xFF4A6400)
    val VoltContainer = Color(0xFFDDF39A)
    val OnVoltContainer = Color(0xFF1A2400)
    val VoltAccent = Color(0xFFCFF24A)
    val Error = Color(0xFFBA1A1A)
    val ErrorContainer = Color(0xFFFFDAD6)
    val OnErrorContainer = Color(0xFF410002)
    val Success = Color(0xFF1B6C3A)
    val SuccessContainer = Color(0xFFB7F1CC)
    val OnSuccessContainer = Color(0xFF00210E)
    val Caution = Color(0xFF7A4A00)
    val CautionContainer = Color(0xFFFFDDB0)
    val Surface = Color(0xFFFBF8FF)
    val OnSurface = Color(0xFF1B1B21)
    val OnSurfaceVariant = Color(0xFF464652)
    val ContainerLow = Color(0xFFF5F2FC)
    val Container = Color(0xFFF3EFF7)
    val ContainerHigh = Color(0xFFE9E7F2)
    val ContainerHighest = Color(0xFFE3E1EC)
    val Outline = Color(0xFF767680)
    val OutlineVariant = Color(0xFFC6C5D0)
    val InverseSurface = Color(0xFF313036)
}

internal val DeskColorScheme: ColorScheme = lightColorScheme(
    primary = DeskPalette.Coral,
    onPrimary = Color.White,
    primaryContainer = DeskPalette.CoralContainer,
    onPrimaryContainer = DeskPalette.OnCoralContainer,
    secondary = DeskPalette.Cobalt,
    onSecondary = Color.White,
    secondaryContainer = DeskPalette.CobaltContainer,
    onSecondaryContainer = DeskPalette.OnCobaltContainer,
    tertiary = DeskPalette.Volt,
    onTertiary = Color.White,
    tertiaryContainer = DeskPalette.VoltContainer,
    onTertiaryContainer = DeskPalette.OnVoltContainer,
    error = DeskPalette.Error,
    onError = Color.White,
    errorContainer = DeskPalette.ErrorContainer,
    onErrorContainer = DeskPalette.OnErrorContainer,
    background = DeskPalette.Surface,
    onBackground = DeskPalette.OnSurface,
    surface = DeskPalette.Surface,
    onSurface = DeskPalette.OnSurface,
    surfaceVariant = DeskPalette.ContainerHighest,
    onSurfaceVariant = DeskPalette.OnSurfaceVariant,
    outline = DeskPalette.Outline,
    outlineVariant = DeskPalette.OutlineVariant,
    inverseSurface = DeskPalette.InverseSurface,
    inverseOnSurface = Color(0xFFF3EFF7),
    inversePrimary = Color(0xFFFFB59B),
    surfaceBright = DeskPalette.Surface,
    surfaceDim = Color(0xFFDBD9E3),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = DeskPalette.ContainerLow,
    surfaceContainer = DeskPalette.Container,
    surfaceContainerHigh = DeskPalette.ContainerHigh,
    surfaceContainerHighest = DeskPalette.ContainerHighest,
    scrim = Color.Black,
)

/** Colours that Material's [ColorScheme] has no role for: success, caution and the volt accent. */
@Immutable
data class DeskExtendedColors(
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val caution: Color,
    val cautionContainer: Color,
    val voltAccent: Color,
)

internal val DeskExtended = DeskExtendedColors(
    success = DeskPalette.Success,
    successContainer = DeskPalette.SuccessContainer,
    onSuccessContainer = DeskPalette.OnSuccessContainer,
    caution = DeskPalette.Caution,
    cautionContainer = DeskPalette.CautionContainer,
    voltAccent = DeskPalette.VoltAccent,
)

val LocalDeskColors = staticCompositionLocalOf { DeskExtended }
