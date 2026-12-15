package com.nova.admin.ui.components

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Material 3 window width size classes: Compact < 600 dp (phone, bottom bar, one pane),
 * Medium 600-839 dp (foldable open, small tablet, phone landscape: navigation rail),
 * Expanded >= 840 dp (tablet, desktop window: rail + list and detail side by side).
 * Read from the app's own window, so split screen and free-form windows get the right layout.
 * See docs/admin-app/responsive.md.
 */
enum class WidthClass { Compact, Medium, Expanded }

@Composable
@ReadOnlyComposable
fun currentWidthClass(): WidthClass {
    val widthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return when {
        widthDp < 600.dp -> WidthClass.Compact
        widthDp < 840.dp -> WidthClass.Medium
        else -> WidthClass.Expanded
    }
}

val ReadableContentWidth = 640.dp

/** Keeps a page in a centred readable column on foldables and tablets. No-op on phones. */
fun Modifier.readableWidth(max: Dp = ReadableContentWidth): Modifier =
    wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = max)
