@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nova.admin.ui.nd

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.sin

/** An initials avatar: [poly] in [fill], letters at 34 % of [size] (the canvas' `font-size: 34` in a 100 box). */
@Composable
fun BlobText(poly: NdPolygon, size: Dp, fill: Color, ink: Color, text: String, modifier: Modifier = Modifier) =
    Blob(poly, size, fill, modifier.semantics { contentDescription = text }) {
        T(text, nd(size.value * .34f, 900, ink))
    }

/**
 * The set-up steps' progress line (240 x 12): a coral wave up to step [step] of 4, then a
 * coral-soft track ending in a coral dot. The wave is y = 6 + 3 sin(x / 5), sampled every 3.
 */
@Composable
fun NdStepWave(step: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.size(240.dp, 12.dp)) {
        val u = size.width / 240f
        val end = 60 * step
        clipRect {
            val wave = Path()
            var x = 0
            while (x <= end) {
                val y = 6f + 3f * sin(x / 5f)
                if (x == 0) wave.moveTo(0f, y * u) else wave.lineTo(x * u, y * u)
                x += 3
            }
            drawPath(wave, Nd.coral, style = Stroke(4f * u, cap = StrokeCap.Round, join = StrokeJoin.Miter))
            drawLine(Nd.coralSoft, Offset((end + 8) * u, 6f * u), Offset(238f * u, 6f * u), 4f * u, StrokeCap.Round)
            drawCircle(Nd.coral, 2f * u, Offset(238f * u, 6f * u))
        }
    }
}

/** Step header: the wave and "n of 4" (13 / 900, wide), 48 dp tall, 12 dp apart. */
@Composable
fun NdStepHeader(step: Int) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription = "Step $step of 4" },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NdStepWave(step)
        T("$step of 4", nd(13, 900, Nd.inkSoft, wide = true))
    }
}

/** The canvas radio: 24 dp ring (2 dp, coral or grey), 12 dp coral dot when on. */
@Composable
fun NdRadio(checked: Boolean) {
    Box(Modifier.size(24.dp).border(2.dp, if (checked) Nd.coral else Nd.inkMute, CircleShape), contentAlignment = Alignment.Center) {
        if (checked) Box(Modifier.size(12.dp).clip(CircleShape).background(Nd.coral))
    }
}

/** Filter chip: 36 dp; on = coral container, 12 dp corners and a check; off = 1 dp outline, 8 dp corners. */
@Composable
fun NdChip(text: String, selected: Boolean, onClick: () -> Unit, icon: NdIconData? = null, selBg: Color = Nd.coralSoft, selInk: Color = Nd.coralInk) {
    val shape = RoundedCornerShape(if (selected) 12.dp else 8.dp)
    Row(
        Modifier.height(36.dp).clip(shape)
            .then(if (selected) Modifier.background(selBg) else Modifier.border(1.dp, Nd.line, shape))
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (selected) selInk else Nd.ink
        if (selected) NdIcon(NdIcons.check, 16.dp, ink, 2.6f) else if (icon != null) NdIcon(icon, 16.dp, ink)
        T(text, nd(14, 800, ink), ellipsis = true)
    }
}

/** Outlined chip with a leading icon (the lock screen's "text back" chips). */
@Composable
fun NdOutlineChip(text: String, icon: NdIconData, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.height(36.dp).clip(shape).border(1.dp, Nd.line, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NdIcon(icon, 16.dp, Nd.ink)
        T(text, nd(14, 800, Nd.ink), ellipsis = true)
    }
}

/** Small uppercase section label: 12 / 16 / 900, 0.8 tracking. */
@Composable
fun NdLabel(text: String, color: Color = Nd.inkSoft, modifier: Modifier = Modifier) =
    T(text.uppercase(), nd(12, 900, color, 16, .8), modifier)

/** A list group (`ul`): items 3 dp apart; give each item [groupShape]. */
@Composable
fun NdGroup(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp), content = content)

/** One list group item: card colour, joined corners, the canvas row inside. */
@Composable
fun NdGroupRow(
    index: Int,
    count: Int,
    title: String,
    supporting: String? = null,
    minHeight: Dp = 60.dp,
    bg: Color = Nd.card,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    NdRow(
        title, supporting,
        Modifier.clip(groupShape(index == 0, index == count - 1)).background(bg),
        minHeight = minHeight, leading = leading, trailing = trailing, onClick = onClick,
    )
}

/** A grey 60 dp field with a small label over its value (the canvas' `label` fields). */
@Composable
fun NdField(
    label: String,
    modifier: Modifier = Modifier,
    leading: NdIconData? = null,
    trailing: NdIconData? = null,
    onClick: (() -> Unit)? = null,
    value: @Composable () -> Unit,
) {
    Row(
        modifier.height(60.dp).clip(RoundedCornerShape(18.dp)).background(Nd.field)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) NdIcon(leading, 22.dp, Nd.inkSoft)
        Column(Modifier.weight(1f)) {
            T(label, nd(12, 800, Nd.inkSoft, 16))
            value()
        }
        if (trailing != null) NdIcon(trailing, 20.dp, Nd.inkSoft)
    }
}

/** Big number tile (the desk's counters): 36 / 38 / 1000 wide figure, then lines of 13 / 800. */
@Composable
fun RowScope.NdStat(
    figure: String,
    label: String,
    bg: Color,
    ink: Color,
    weight: Float = 1f,
    note: String? = null,
    onClick: () -> Unit,
) {
    Column(
        Modifier.weight(weight).clip(RoundedCornerShape(24.dp)).background(bg)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        T(figure, nd(36, 1000, ink, 38, -1, wide = true))
        T(label, nd(13, 800, ink, 17))
        if (note != null) T(note, nd(12, 800, ink.copy(alpha = .8f)))
    }
}

/** A list row's square icon badge: 40 dp, 14 dp corners. */
@Composable
fun NdSquareIcon(icon: NdIconData, bg: Color, ink: Color, size: Dp = 40.dp, iconSize: Dp = 20.dp, radius: Dp = 14.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(radius)).background(bg), contentAlignment = Alignment.Center) {
        NdIcon(icon, iconSize, ink)
    }
}

/** A pill button with any colours (the canvas' small 44 dp row buttons and the like). */
@Composable
fun NdPill(
    text: String,
    bg: Color,
    ink: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    hPad: Dp = 16.dp,
    fontSize: Number = 14,
    weight: Int = 900,
    radius: Dp = 999.dp,
    icon: NdIconData? = null,
    iconSize: Dp = 20.dp,
    iconStroke: Float = 2f,
    gap: Dp = 8.dp,
    tracking: Number = 0,
) {
    Row(
        modifier.height(height).clip(RoundedCornerShape(radius)).background(bg)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = hPad),
        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) NdIcon(icon, iconSize, ink, iconStroke)
        T(text, nd(fontSize, weight, ink, tracking = tracking), ellipsis = true)
    }
}

/** Round icon-only call button (decline / answer). */
@Composable
fun NdRoundButton(icon: NdIconData, label: String, bg: Color, ink: Color, w: Dp, h: Dp, radius: Dp, iconSize: Dp, stroke: Float = 2f, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(w, h).clip(RoundedCornerShape(radius)).background(bg)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { NdIcon(icon, iconSize, ink, stroke) }
}

/** 10 dp red unread dot with a 2 dp ring in [ring]. */
@Composable
fun NdBadgeDot(ring: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(14.dp).clip(CircleShape).background(ring).padding(2.dp).clip(CircleShape).background(Nd.red))
}

/** Count pill next to a heading: 22 dp, red. */
@Composable
fun NdCount(n: Int) {
    Box(Modifier.height(22.dp).clip(CircleShape).background(Nd.red).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
        T("$n", nd(12, 1000, Nd.white))
    }
}

/** Gap helper for flowing chips. */
val ndChipGap = Arrangement.spacedBy(8.dp)
