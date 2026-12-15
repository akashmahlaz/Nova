package com.nova.admin.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.unit.dp

internal val DeskShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
    largeIncreased = RoundedCornerShape(24.dp),
    extraLargeIncreased = RoundedCornerShape(32.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)

/**
 * Nova Desk theme: Material 3 Expressive ([MaterialExpressiveTheme]) with the coral Desk colour
 * scheme, Roboto Flex, Nova shapes and the expressive spring [MotionScheme]. Dynamic colour is
 * off on purpose so the desk looks the same on every phone and tablet; the design is light only.
 */
@Composable
fun DeskTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDeskColors provides DeskExtended) {
        MaterialExpressiveTheme(
            colorScheme = DeskColorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = DeskShapes,
            typography = DeskTypography,
            content = content,
        )
    }
}

/** `Brand.colors.success` etc. */
object Brand {
    val colors: DeskExtendedColors
        @Composable @ReadOnlyComposable get() = LocalDeskColors.current
}

val scheme
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme

val type
    @Composable @ReadOnlyComposable get() = MaterialTheme.typography
