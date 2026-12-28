package com.livenews.tv.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

object Palette {
    val Background = Color(0xFF0B0F17)
    val Panel = Color(0xFF151B26)
    val Block = Color(0xFF1C2433)
    val Highlight = Color(0xFFE8ECF2)
    val OnHighlight = Color(0xFF0B0F17)
    val Text = Color(0xFFE8ECF2)
    val TextDim = Color(0xFF9AA4B5)
    val Live = Color(0xFFE53935)
    val LogoTile = Color(0xFFF2F4F7)
    /** Solid stand-ins for the old faded text colors. */
    val Hint = Color(0xFF6E7787)
    val SubOnHighlight = Color(0xFF4A5262)
}

/** TV-safe insets (5% horizontal / vertical overscan margin at 960x540dp). */
val SafeH: Dp = 48.dp
val SafeV: Dp = 27.dp

@Composable
fun LiveNewsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Live,
            background = Palette.Background,
            surface = Palette.Panel,
            onSurface = Palette.Text,
            onBackground = Palette.Text,
        ),
        content = content,
    )
}

/**
 * Channel logo from a bundled asset or URL, falling back to a monogram. Drawn on a light
 * tile because most broadcaster logos are designed for white backgrounds.
 */
@Composable
fun ChannelLogo(
    model: String?,
    name: String,
    modifier: Modifier = Modifier,
    padding: Dp = 6.dp,
) {
    var failed by remember(model) { mutableStateOf(false) }
    Box(
        modifier
            .background(Palette.LogoTile, RoundedCornerShape(6.dp))
            .padding(padding),
        contentAlignment = Alignment.Center,
    ) {
        if (model == null || failed) {
            Text(
                text = name.split(' ').take(2).joinToString("") { it.take(1) }.uppercase(),
                color = Palette.OnHighlight,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
            )
        } else {
            AsyncImage(
                model = model,
                contentDescription = name,
                contentScale = ContentScale.Fit,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun LiveBadge(modifier: Modifier = Modifier) {
    Box(
        modifier
            .background(Palette.Live, RoundedCornerShape(3.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp)
    ) {
        Text("LIVE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

/**
 * Loading spinner. The arc is drawn once and its layer is rotated, so each animation frame only
 * updates a layer property: nothing is recomposed or redrawn (without its own layer, every frame
 * re-recorded the whole screen, which was costly on TV hardware while a stream was loading).
 */
@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 40.dp, color: Color = Palette.Highlight) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val angle = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "angle",
    )
    Canvas(modifier.size(size).graphicsLayer { rotationZ = angle.value }) {
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 270f,
            useCenter = false,
            style = Stroke(width = size.toPx() / 10f, cap = StrokeCap.Round),
        )
    }
}

/** Small broadcast-tower glyph: a mast topped by a dot, with signal arcs either side. */
@Composable
fun BroadcastIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 13.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.09f
        val top = androidx.compose.ui.geometry.Offset(w / 2, h * 0.34f)
        // Mast legs
        drawLine(color, top.copy(y = top.y + w * 0.08f), androidx.compose.ui.geometry.Offset(w * 0.30f, h), stroke, StrokeCap.Round)
        drawLine(color, top.copy(y = top.y + w * 0.08f), androidx.compose.ui.geometry.Offset(w * 0.70f, h), stroke, StrokeCap.Round)
        // Transmitter
        drawCircle(color, radius = w * 0.11f, center = top)
        // Signal arcs, left and right
        for (r in listOf(w * 0.25f, w * 0.43f)) {
            val topLeft = androidx.compose.ui.geometry.Offset(top.x - r, top.y - r)
            val arcSize = androidx.compose.ui.geometry.Size(r * 2, r * 2)
            val style = Stroke(width = stroke, cap = StrokeCap.Round)
            drawArc(color, 140f, 80f, false, topLeft, arcSize, style = style)
            drawArc(color, -40f, 80f, false, topLeft, arcSize, style = style)
        }
    }
}

/** The Material "translate" shape, inlined so the icon library isn't pulled in. */
private val TranslateVector: ImageVector =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            pathData = addPathNodes("M12.87,15.07l-2.54,-2.51 0.03,-0.03c1.74,-1.94 2.98,-4.17 3.71,-6.53H17V4h-7V2H8v2H1v1.99h11.17C11.5,7.92 10.44,9.75 9,11.35 8.07,10.32 7.3,9.19 6.69,8h-2c0.73,1.63 1.73,3.17 2.98,4.56l-5.09,5.02L4,19l5,-5 3.11,3.11 0.76,-2.04zM18.5,10h-2L12,22h2l1.12,-3h4.75L21,22h2l-4.5,-12zM15.88,17l1.62,-4.33L19.12,17h-3.24z"),
            fill = SolidColor(Color.White),
        )
        .build()

/** Small translate glyph, shown beside a channel's language. */
@Composable
fun LanguageIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 13.dp) {
    Icon(TranslateVector, contentDescription = null, tint = color, modifier = modifier.size(size))
}

/** Buttons on the remote's directional pad. */
enum class DPad { Up, Down, Left, Right, Center }

/**
 * A small remote D-pad: four ring segments around a centre button, with the buttons in
 * [active] drawn in [highlight] so the hint shows which one to press.
 */
@Composable
fun DPadIcon(
    active: Set<DPad>,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    idle: Color = Palette.SubOnHighlight,
    highlight: Color = Palette.Text,
) {
    Canvas(modifier.size(size)) {
        val c = center
        val rOut = this.size.minDimension / 2
        val rIn = rOut * 0.60f
        val rCenter = rOut * 0.40f
        val gap = 14f
        val outer = Rect(c, rOut)
        val inner = Rect(c, rIn)
        for ((key, mid) in listOf(DPad.Right to 0f, DPad.Down to 90f, DPad.Left to 180f, DPad.Up to 270f)) {
            val path = Path().apply {
                arcTo(outer, mid - 45f + gap / 2, 90f - gap, forceMoveTo = true)
                arcTo(inner, mid + 45f - gap / 2, -(90f - gap), forceMoveTo = false)
                close()
            }
            drawPath(path, if (key in active) highlight else idle)
        }
        drawCircle(if (DPad.Center in active) highlight else idle, rCenter, c)
    }
}

/** One remote hint: an optional word ("Hold"), the D-pad with [keys] lit, then the action. */
@Composable
fun KeyHint(
    keys: Set<DPad>,
    label: String,
    modifier: Modifier = Modifier,
    prefix: String? = null,
    color: Color = Palette.Hint,
    fontSize: TextUnit = 12.sp,
    fontWeight: FontWeight? = null,
    iconSize: Dp = 20.dp,
    idle: Color = Palette.SubOnHighlight,
    highlight: Color = Palette.Text,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (prefix != null) {
            Text(prefix, color = color, fontSize = fontSize, fontWeight = fontWeight)
            Spacer(Modifier.width(5.dp))
        }
        DPadIcon(keys, size = iconSize, idle = idle, highlight = highlight)
        Spacer(Modifier.width(6.dp))
        Text(label, color = color, fontSize = fontSize, fontWeight = fontWeight)
    }
}

/** Current wall-clock time, refreshed every [intervalMs]. */
@Composable
fun rememberNow(intervalMs: Long = 15_000L): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(intervalMs)
            value = System.currentTimeMillis()
        }
    }
    return now
}

/** Formats a time honoring the device's 12/24-hour setting. */
@Composable
fun formatTime(millis: Long): String {
    val context = LocalContext.current
    val format = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    return format.format(java.util.Date(millis))
}
