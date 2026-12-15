package com.nova.admin.ui.nd

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** CSS `margin: 0 -[by]`: lets a block run past the page's side padding. */
fun Modifier.bleed(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = (by * 2).roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = (constraints.minWidth + extra).coerceAtLeast(0),
            maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth,
        ),
    )
    layout(placeable.width - extra, placeable.height) { placeable.place(-by.roundToPx(), 0) }
}

/**
 * A fixed-size illustration area from the canvas ([w] x [h] dp), centred in the available width.
 * Children are placed with [at] / [atRight] exactly as the canvas' `position: absolute` does.
 */
@Composable
fun Stage(w: Dp, h: Dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxWidth().height(h), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.size(w, h), content = content)
    }
}

/** CSS `left: x; top: y`. */
fun Modifier.at(x: Dp, y: Dp): Modifier = offset(x, y)

/** CSS `right: r; top: y` inside a [Stage]. */
fun BoxScope.atRight(r: Dp, y: Dp): Modifier = Modifier.align(Alignment.TopEnd).offset(-r, y)

/** Draw an SVG path string given in dp units (the canvas' inline `<svg>` artwork). */
fun DrawScope.svgPath(
    d: String,
    color: Color,
    stroke: Float? = null,
    dash: FloatArray? = null,
    round: Boolean = false,
    alpha: Float = 1f,
) {
    val path = PathParser().parsePathString(d).toPath()
    val s = density
    scaleUnits(s) {
        if (stroke == null) drawPath(path, color, alpha = alpha)
        else drawPath(
            path, color, alpha = alpha,
            style = Stroke(
                width = stroke,
                cap = if (round) StrokeCap.Round else StrokeCap.Butt,
                pathEffect = dash?.let { PathEffect.dashPathEffect(it) },
            ),
        )
    }
}

private inline fun DrawScope.scaleUnits(s: Float, block: DrawScope.() -> Unit) {
    drawContext.transform.scale(s, s, androidx.compose.ui.geometry.Offset.Zero)
    block()
    drawContext.transform.scale(1f / s, 1f / s, androidx.compose.ui.geometry.Offset.Zero)
}

/** Dashed guide circle used behind the hero art (stroke 1.5, dash 2 8, #C6C5D0). */
fun DrawScope.guideCircle(cx: Float, cy: Float, r: Float) {
    val s = density
    drawCircle(
        Nd.line, radius = r * s, center = androidx.compose.ui.geometry.Offset(cx * s, cy * s),
        style = Stroke(width = 1.5f * s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f * s, 8f * s))),
    )
}

/** A full-size canvas for a [Stage]'s inline SVG art. */
@Composable
fun BoxScope.Art(draw: DrawScope.() -> Unit) = Canvas(Modifier.matchParentSize(), onDraw = draw)
