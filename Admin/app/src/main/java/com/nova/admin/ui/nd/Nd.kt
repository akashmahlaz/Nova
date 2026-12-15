package com.nova.admin.ui.nd

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.nova.admin.R

/*
 * The Nova Desk design kit. Every value here is copied from the design canvas HTML/CSS
 * (390 x 844 phone, 1 CSS px = 1 dp), so screens built from it line up with the canvas.
 */

/** The canvas colours, named by the role they play there. */
object Nd {
    val bg = Color(0xFFFBF8FF)              // page background
    val ink = Color(0xFF1B1B21)             // main text
    val inkSoft = Color(0xFF464652)         // secondary text
    val inkMute = Color(0xFF767680)         // outline / muted
    val line = Color(0xFFC6C5D0)            // hairlines, dots
    val card = Color(0xFFF5F2FC)            // list groups, sections
    val field = Color(0xFFE9E7F2)           // fields, icon buttons
    val chip = Color(0xFFE3E1EC)            // neutral chips, off switch
    val chipSoft = Color(0xFFF3EFF7)
    val chipLight = Color(0xFFEFEDF7)
    val coral = Color(0xFFA33B12)           // primary
    val coralInk = Color(0xFF3A0B00)        // on coral container
    val coralSoft = Color(0xFFFFDBCF)       // coral container
    val indigo = Color(0xFF3549D6)
    val indigoInk = Color(0xFF0A1A7A)
    val indigoSoft = Color(0xFFDFE0FF)
    val volt = Color(0xFFCFF24A)
    val voltInk = Color(0xFF1A2400)
    val voltSoft = Color(0xFFDDF39A)
    val voltSoftInk = Color(0xFF253300)
    val olive = Color(0xFF4A6400)
    val red = Color(0xFFBA1A1A)
    val redSoft = Color(0xFFFFDAD6)
    val redInk = Color(0xFF410002)
    val green = Color(0xFF1B6C3A)
    val greenSoft = Color(0xFFB7F1CC)
    val greenInk = Color(0xFF00210E)
    val amber = Color(0xFF7A4A00)
    val amberSoft = Color(0xFFFFDDB0)
    val dark = Color(0xFF313036)            // inverse surface
    val mapWater = Color(0xFFCFE0F7)
    val mapLand = Color(0xFFEEF0F3)
    val mapPark = Color(0xFFD6EBD0)
    val mint = Color(0xFF3DDC97)
    val white = Color(0xFFFFFFFF)
}

// ---------------------------------------------------------------------------------------------
// Type: Roboto Flex variable, with the browser's automatic optical size (opsz = font size) and
// the canvas' 'wdth' 125 for numbers and headlines.

private val families = HashMap<Long, FontFamily>()

/** Roboto Flex at [weight] (100..1000), width 100 or 125, optical size [size]. */
fun ndFamily(weight: Int, wide: Boolean, size: Float): FontFamily {
    val key = (weight.toLong() shl 32) or ((if (wide) 1L else 0L) shl 31) or (size * 10).toLong()
    return synchronized(families) {
        families.getOrPut(key) {
            FontFamily(
                Font(
                    R.font.roboto_flex_variable,
                    FontWeight(weight),
                    variationSettings = FontVariation.Settings(
                        FontVariation.weight(weight),
                        FontVariation.width(if (wide) 125f else 100f),
                        FontVariation.Setting("opsz", size.coerceIn(8f, 144f)),
                    ),
                ),
            )
        }
    }
}

/** A CSS-equivalent text style: font-size, font-weight, colour, line-height, letter-spacing. */
fun nd(
    size: Number,
    weight: Int,
    color: Color = Color.Unspecified,
    line: Number? = null,
    tracking: Number = 0,
    wide: Boolean = false,
    align: TextAlign = TextAlign.Unspecified,
): TextStyle = TextStyle(
    color = color,
    fontSize = size.toFloat().sp,
    fontWeight = FontWeight(weight),
    fontFamily = ndFamily(weight, wide, size.toFloat()),
    lineHeight = line?.toFloat()?.sp ?: androidx.compose.ui.unit.TextUnit.Unspecified,
    letterSpacing = tracking.toFloat().sp,
    textAlign = align,
    // CSS puts half the leading above and half below the line box.
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)

private const val ROBOTO_FLEX_HEIGHT = 2400f / 2048f // (ascender + descender) / unitsPerEm

/**
 * CSS keeps a line exactly `line-height` tall even when that is less than the font's own height
 * (negative half-leading, as in the 52/52 headlines). Compose grows the first and last lines to
 * fit the font instead, so take that extra back: same box, same baselines as the canvas.
 */
fun Modifier.cssLineBox(style: TextStyle): Modifier {
    val lh = style.lineHeight
    val fs = style.fontSize
    if (!lh.isSp || !fs.isSp) return this
    val excess = fs.value * ROBOTO_FLEX_HEIGHT - lh.value
    if (excess <= 0f) return this
    return layout { measurable, constraints ->
        val ex = excess.sp.roundToPx()
        val p = measurable.measure(constraints.copy(minHeight = 0, maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + ex else constraints.maxHeight))
        layout(p.width, (p.height - ex).coerceAtLeast(0)) { p.place(0, -ex / 2) }
    }
}

@Composable
fun T(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    ellipsis: Boolean = false,
) = Text(
    text, modifier.cssLineBox(style), style = style, maxLines = if (ellipsis) 1 else maxLines,
    overflow = if (ellipsis) TextOverflow.Ellipsis else TextOverflow.Clip, softWrap = !ellipsis,
)

@Composable
fun T(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier, ellipsis: Boolean = false) = Text(
    text, modifier.cssLineBox(style), style = style, maxLines = if (ellipsis) 1 else Int.MAX_VALUE,
    overflow = if (ellipsis) TextOverflow.Ellipsis else TextOverflow.Clip, softWrap = !ellipsis,
)

// ---------------------------------------------------------------------------------------------
// Icons: 24 x 24 line icons drawn from the canvas' own SVG path data.

class P(val d: String, val fill: Boolean = false, val stroke: Boolean = true)

class NdIconData(vararg val parts: P) {
    val paths: List<Path> by lazy { parts.map { PathParser().parsePathString(it.d).toPath() } }
}

/** An icon from [NdIcons] at [size] with the canvas' stroke-width [stroke] (in 24-unit space). */
@Composable
fun NdIcon(icon: NdIconData, size: Dp, color: Color, stroke: Float = 2f, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.width / 24f
        scale(s, s, pivot = Offset.Zero) {
            icon.parts.forEachIndexed { i, p ->
                val path = icon.paths[i]
                if (p.fill) drawPath(path, color)
                if (p.stroke) drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Expressive shapes as the canvas draws them (polygons in a -50..50 box).

class NdPolygon(val pts: FloatArray) {
    fun path(size: Size, out: Path = Path()): Path {
        out.reset()
        val sx = size.width / 100f
        val sy = size.height / 100f
        var i = 0
        while (i < pts.size) {
            val x = (pts[i] + 50f) * sx
            val y = (pts[i + 1] + 50f) * sy
            if (i == 0) out.moveTo(x, y) else out.lineTo(x, y)
            i += 2
        }
        out.close()
        return out
    }

    /** Straight-line blend of two polygons with the same number of points (the canvas' CSS d: morph). */
    fun lerp(to: NdPolygon, t: Float): NdPolygon =
        NdPolygon(FloatArray(pts.size) { pts[it] + (to.pts[it] - pts[it]) * t })
}

class NdPolygonShape(private val poly: NdPolygon) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(poly.path(size))
}

/** A filled expressive shape with content centred on it. */
@Composable
fun Blob(
    poly: NdPolygon,
    size: Dp,
    fill: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        modifier.size(size).drawBehind { drawPath(poly.path(this.size), fill) },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * A background shape bigger than its parent (the canvas' `position: absolute` svg that spills out of
 * an `overflow: hidden` box): it keeps its own size, never stretches or squeezes the parent, and is
 * pinned by [alignment] then shifted by [x], [y] like CSS left/top (or right/bottom for End/Bottom).
 */
@Composable
fun BoxScope.BackBlob(poly: NdPolygon, size: Dp, fill: Color, alignment: Alignment, x: Dp, y: Dp, alpha: Float = 1f, motion: Modifier = Modifier) =
    Blob(
        poly, size, fill,
        Modifier.matchParentSize().wrapContentSize(alignment, unbounded = true).offset(x, y).graphicsLayer { this.alpha = alpha }.then(motion),
    )

/** The canvas' "shape + icon" badge: [poly] in [fill], icon in [ink]. */
@Composable
fun BlobIcon(
    poly: NdPolygon,
    size: Dp,
    fill: Color,
    icon: NdIconData,
    iconSize: Dp,
    ink: Color,
    stroke: Float = 2f,
    modifier: Modifier = Modifier,
) = Blob(poly, size, fill, modifier) { NdIcon(icon, iconSize, ink, stroke) }

// ---------------------------------------------------------------------------------------------
// Motion copied from the canvas keyframes.

/**
 * Screenshot tests freeze motion where the design check captures the canvas (Chrome's 4 s of
 * virtual time); before an animation's delay it sits at its resting state, as CSS does.
 */
const val ND_PREVIEW_MILLIS = 4000

private fun previewFrame(millis: Int, delayMillis: Int): Float {
    val t = ND_PREVIEW_MILLIS - delayMillis
    return if (t < 0) 0f else (t % millis) / millis.toFloat()
}

/** Linear 0..1 clock repeating every [millis] ms, starting [delayMillis] late (CSS animation-delay). */
@Composable
fun rememberClock(millis: Int, delayMillis: Int = 0): Float {
    if (LocalNdPreview.current) return previewFrame(millis, delayMillis)
    val t = rememberInfiniteTransition(label = "clock")
    val p by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(millis, easing = LinearEasing), initialStartOffset = StartOffset(delayMillis)),
        label = "clock",
    )
    return p
}

/** CSS applies the timing function to each keyframe segment: 0% -> 50% and 50% -> 100%. */
private fun halves(p: Float, easing: androidx.compose.animation.core.Easing): Pair<Boolean, Float> {
    val second = p >= .5f
    return second to easing.transform(if (second) (p - .5f) * 2f else p * 2f)
}

private val Overshoot = CubicBezierEasing(.34f, 1.56f, .64f, 1f)
private val EaseInOut = CubicBezierEasing(.42f, 0f, .58f, 1f)

/** nd-spin: rotate 0 -> 180 (scale .86) -> 360, 2.4 s, cubic-bezier(.34,1.56,.64,1) per half. */
fun Modifier.ndSpin(): Modifier = composed {
    val p = rememberClock(2400)
    graphicsLayer {
        val (second, e) = halves(p, Overshoot)
        rotationZ = (if (second) 180f else 0f) + 180f * e
        val k = if (second) .86f + .14f * e else 1f - .14f * e
        scaleX = k; scaleY = k
    }
}

/** nd-float / nd-float2: translateY 0 -> -8 -> 0, 4 s ease-in-out; the second starts 2 s late. */
fun Modifier.ndFloat(second: Boolean = false): Modifier = composed {
    val p = rememberClock(4000, if (second) 2000 else 0)
    graphicsLayer {
        val (back, e) = halves(p, EaseInOut)
        translationY = -8f * (if (back) 1f - e else e) * density
    }
}

/** nd-morph / nd-morph2: the shape eases [a] -> [b] -> [a] over [millis] (5 s / 6 s), overshooting. */
@Composable
fun rememberMorph(a: NdPolygon, b: NdPolygon, millis: Int): NdPolygon {
    val p = rememberClock(millis)
    val (back, e) = halves(p, Overshoot)
    return if (back) b.lerp(a, e) else a.lerp(b, e)
}

/** nd-pulse / nd-pulse2: scale .6 -> 1.5 and fade .55 -> 0 every 1.8 s (or [millis]), ease-out; the second half a beat late. */
fun Modifier.ndPulse(second: Boolean = false, millis: Int = 1800): Modifier = composed {
    val p = rememberClock(millis, if (second) millis / 2 else 0)
    graphicsLayer {
        val e = CubicBezierEasing(0f, 0f, .58f, 1f).transform(p)
        val k = .6f + .9f * e
        scaleX = k; scaleY = k; alpha = .55f * (1f - e)
    }
}

/** nd-orbit: a full turn every 28 s, linear. Returns degrees. */
@Composable
fun rememberOrbit(millis: Int = 28_000): Float =
    // The canvas pictures catch CSS animations at their first frame, so previews start the orbit there too.
    if (LocalNdPreview.current) 0f else rememberClock(millis) * 360f

private val SlideEase = CubicBezierEasing(.65f, 0f, .35f, 1f)

/** nd-slide: slides its own width from -100% to +340% every 1.6 s (the indeterminate bar). */
fun Modifier.ndSlide(): Modifier = composed {
    val p = if (LocalNdPreview.current) SlideEase.transform(.12f) else SlideEase.transform(rememberClock(1600))
    graphicsLayer { translationX = size.width * (-1f + 4.4f * p) }
}

/** Progress (0..1) along an offset-path, repeating every [millis]. */
@Composable
fun rememberTravel(millis: Int, easing: androidx.compose.animation.core.Easing = LinearEasing, delayMillis: Int = 0): Float {
    if (LocalNdPreview.current) return easing.transform(previewFrame(millis, delayMillis))
    val t = rememberInfiniteTransition(label = "travel")
    val p by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(millis, easing = easing), initialStartOffset = StartOffset(delayMillis)),
        label = "travel",
    )
    return p
}

/** Point on an SVG path at [fraction] of its length, in path units. */
class TravelPath(d: String) {
    private val path = PathParser().parsePathString(d).toPath()
    private val measure = PathMeasure().apply { setPath(path, false) }
    fun at(fraction: Float): Offset = measure.getPosition(measure.length * fraction.coerceIn(0f, 1f))
}

// ---------------------------------------------------------------------------------------------
// Screen frame.

/** True in screenshot tests: draw the canvas' 40 dp status bar instead of the real insets. */
val LocalNdPreview = staticCompositionLocalOf { false }

/** The canvas' mock status bar (10:42, signal, battery), used only in screenshot tests. */
@Composable
fun NdStatusBar(ink: Color = Nd.ink) {
    Row(
        Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        T("10:42", nd(14, 700, ink))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(16.dp, 12.dp)) {
                val u = size.width / 16f
                listOf(floatArrayOf(1f, 9f, 2f, 2f), floatArrayOf(5f, 7f, 2f, 4f), floatArrayOf(9f, 4f, 2f, 7f), floatArrayOf(13f, 1f, 2f, 10f))
                    .forEach { (x, y, w, h) -> drawRect(ink, Offset(x * u, y * u), Size(w * u, h * u)) }
            }
            Canvas(Modifier.size(22.dp, 12.dp)) {
                val u = size.width / 22f
                drawRoundRect(ink, Offset(.5f * u, .5f * u), Size(18f * u, 11f * u), androidx.compose.ui.geometry.CornerRadius(3f * u), style = Stroke(u))
                drawRoundRect(ink, Offset(2.5f * u, 2.5f * u), Size(12f * u, 7f * u), androidx.compose.ui.geometry.CornerRadius(1.5f * u))
                drawRoundRect(ink, Offset(19.5f * u, 4f * u), Size(2f * u, 4f * u), androidx.compose.ui.geometry.CornerRadius(u))
            }
        }
    }
}

/** Space the canvas gives the status bar (40 dp) plus [extra]; real insets on a device. */
@Composable
fun Modifier.ndTop(extra: Dp): Modifier =
    if (LocalNdPreview.current) padding(top = 40.dp + extra) else windowInsetsPadding(WindowInsets.statusBars).padding(top = extra)

/** Bottom padding the canvas uses under a bottom bar (28 dp), or the gesture area plus 12 dp. */
@Composable
fun ndBottomInset(): Dp {
    if (LocalNdPreview.current) return 28.dp
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return if (nav > 0.dp) nav + 12.dp else 28.dp
}

/**
 * A canvas page: `main` starts [top] dp below the top of the phone (the canvas counts its 40 dp
 * status bar), 16 dp side padding, children [gap] dp apart, and an optional [bottomBar] pinned
 * to the bottom over the content. The column scrolls on short phones and is centred, at most
 * 560 dp wide, on tablets.
 */
@Composable
fun NdPage(
    top: Dp = 44.dp,
    gap: Dp = 14.dp,
    bottomSpace: Dp = 0.dp,
    scroll: Boolean = true,
    bottomBar: (@Composable () -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Nd.bg)) {
        if (LocalNdPreview.current) NdStatusBar()
        Column(
            Modifier.fillMaxSize().ndTop(top - 40.dp)
                .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .align(Alignment.TopCenter).widthIn(max = 560.dp)
                .padding(start = 16.dp, end = 16.dp, bottom = bottomSpace + if (bottomBar != null) 100.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) { content() }
        overlay()
        if (bottomBar != null) Box(Modifier.align(Alignment.BottomCenter)) { bottomBar() }
    }
}

/** The canvas' bottom action bar: page colour, 1 dp top hairline, 12/16/28 padding, 8 dp gap. */
@Composable
fun NdBottomBar(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .drawBehind { drawRect(Nd.line, Offset(0f, -1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
            .background(Nd.bg)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = ndBottomInset()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

enum class Btn { Filled, Text, Tonal, Field }

/**
 * The canvas' buttons: `Filled` coral/white, `Text` coral on nothing, `Tonal` coral container,
 * `Field` grey. Height, corner, font size and padding as each screen sets them.
 */
@Composable
fun NdButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: Btn = Btn.Filled,
    height: Dp = 60.dp,
    radius: Dp = 999.dp,
    fontSize: Int = 17,
    hPad: Dp = 20.dp,
    icon: NdIconData? = null,
    iconSize: Dp = 20.dp,
    iconStroke: Float = 2.4f,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    val (bg, fg) = when (kind) {
        Btn.Filled -> Nd.coral to Nd.white
        Btn.Text -> Color.Transparent to Nd.coral
        Btn.Tonal -> Nd.coralSoft to Nd.coralInk
        Btn.Field -> Nd.field to Nd.ink
    }
    val shape = RoundedCornerShape(radius)
    Row(
        modifier.height(height).clip(shape).background(bg)
            .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else .6f)
            .padding(horizontal = hPad),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) LoadingIndicator(Modifier.size(28.dp), color = fg)
        else {
            if (icon != null) NdIcon(icon, iconSize, fg, iconStroke)
            T(text, nd(fontSize, 900, fg), ellipsis = true)
        }
    }
}

/** 48 dp round grey icon button (back, search, more). */
@Composable
fun NdIconButton(icon: NdIconData, label: String, onClick: () -> Unit, size: Dp = 48.dp, iconSize: Dp = 22.dp, bg: Color = Nd.field, ink: Color = Nd.ink) {
    Box(
        Modifier.size(size).clip(CircleShape).background(bg)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { NdIcon(icon, iconSize, ink) }
}

/** Page dots: the current one is a 28 x 10 coral pill, the others 10 dp grey dots, 6 dp apart. */
@Composable
fun NdDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            Box(Modifier.size(if (i == current) 28.dp else 10.dp, 10.dp).clip(CircleShape).background(if (i == current) Nd.coral else Nd.line))
        }
    }
}

/** The canvas switch: 52 x 32; on = coral with a check thumb, off = outlined grey. */
@Composable
fun NdSwitch(checked: Boolean, modifier: Modifier = Modifier, on: Color = Nd.coral) {
    Box(
        modifier.size(52.dp, 32.dp).clip(CircleShape)
            .background(if (checked) on else Nd.chip)
            .then(if (checked) Modifier else Modifier.border(2.dp, Nd.inkMute, CircleShape)),
    ) {
        if (checked) Box(
            Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp).size(24.dp).clip(CircleShape).background(Nd.bg),
            contentAlignment = Alignment.Center,
        ) { NdIcon(NdIcons.check, 14.dp, on, 3f) }
        else Box(Modifier.padding(start = 8.dp, top = 8.dp).size(16.dp).clip(CircleShape).background(Nd.inkMute))
    }
}

/** A list group item (`li`): [top]/[bottom] corners 24 or 6 dp as the canvas joins groups. */
fun groupShape(first: Boolean, last: Boolean, big: Dp = 24.dp, small: Dp = 6.dp) = RoundedCornerShape(
    topStart = if (first) big else small, topEnd = if (first) big else small,
    bottomEnd = if (last) big else small, bottomStart = if (last) big else small,
)

/** The canvas list row: shape badge, title (15/900), supporting (13/600 ellipsis), trailing. */
@Composable
fun NdRow(
    title: String,
    supporting: String?,
    modifier: Modifier = Modifier,
    minHeight: Dp = 60.dp,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = minHeight).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            T(title, nd(15, 900, Nd.ink, 20))
            if (supporting != null) T(supporting, nd(13, 600, Nd.inkSoft, 17), ellipsis = true)
        }
        trailing?.invoke()
    }
}

/** CSS `box-shadow: 0 {y}px {blur}px rgba(27,27,33,{alpha})` behind [shape]. */
fun Modifier.ndShadow(shape: Shape, y: Dp, blur: Dp, alpha: Float): Modifier =
    dropShadow(shape, Shadow(radius = blur, color = Nd.ink.copy(alpha = alpha), offset = DpOffset(0.dp, y)))

/** A 1 dp hairline row with a centred label ("or"). */
@Composable
fun NdDivider(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f).height(1.dp).background(Nd.line))
        T(label, nd(13, 800, Nd.inkSoft))
        Box(Modifier.weight(1f).height(1.dp).background(Nd.line))
    }
}

/** The canvas' section card: #F5F2FC, 24 dp corners, 16 dp padding, 10 dp gap. */
@Composable
fun NdSection(modifier: Modifier = Modifier, bg: Color = Nd.card, radius: Dp = 24.dp, pad: PaddingValues = PaddingValues(16.dp), gap: Dp = 10.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(radius)).background(bg).padding(pad),
        verticalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

@Composable fun HSpace(w: Dp) = Spacer(Modifier.width(w))
@Composable fun VSpace(h: Dp) = Spacer(Modifier.height(h))
