package com.livenews.phone.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

/**
 * Channel logo from its URL, falling back to a monogram. Drawn on a light tile because most
 * broadcaster logos are designed for white backgrounds.
 */
@Composable
fun ChannelLogo(model: String?, name: String, modifier: Modifier = Modifier, padding: Dp = 4.dp) {
    var failed by remember(model) { mutableStateOf(false) }
    Box(
        modifier
            .background(Palette.LogoTile, RoundedCornerShape(5.dp))
            .padding(padding),
        contentAlignment = Alignment.Center,
    ) {
        if (model == null || failed) {
            Text(
                text = name.split(' ').take(2).joinToString("") { it.take(1) }.uppercase(),
                color = Palette.OnHighlight,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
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
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text("LIVE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

/** A 48dp touch target with a 24dp icon. */
@Composable
fun IconAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Palette.Text,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(48.dp)
            .clickable(
                enabled = enabled,
                onClick = onClick,
                interactionSource = null,
                indication = ripple(bounded = false, radius = 24.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = if (enabled) tint else Palette.Hint, modifier = Modifier.size(24.dp))
    }
}

/** Small round tick for picked multi-view channels: the tile number, or an empty ring. */
@Composable
fun PickBadge(number: Int?, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(26.dp)
            .background(if (number != null) Palette.Highlight else Palette.Block, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (number != null) {
            Text("$number", color = Palette.OnHighlight, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Loading spinner. The arc is drawn once and its layer is rotated, so each animation frame only
 * changes a layer property and nothing is redrawn.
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

/** Small broadcast-tower glyph, as in the TV app: a mast topped by a dot, with signal arcs. */
@Composable
fun BroadcastIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 12.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.09f
        val top = Offset(w / 2, h * 0.34f)
        drawLine(color, top.copy(y = top.y + w * 0.08f), Offset(w * 0.30f, h), stroke, StrokeCap.Round)
        drawLine(color, top.copy(y = top.y + w * 0.08f), Offset(w * 0.70f, h), stroke, StrokeCap.Round)
        drawCircle(color, radius = w * 0.11f, center = top)
        for (r in listOf(w * 0.25f, w * 0.43f)) {
            val topLeft = Offset(top.x - r, top.y - r)
            val arcSize = Size(r * 2, r * 2)
            val style = Stroke(width = stroke, cap = StrokeCap.Round)
            drawArc(color, 140f, 80f, false, topLeft, arcSize, style = style)
            drawArc(color, -40f, 80f, false, topLeft, arcSize, style = style)
        }
    }
}

/** Where a channel is from and its language, each with its icon. A long place name is cut short. */
@Composable
fun PlaceAndLanguage(place: String, language: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BroadcastIcon(Palette.TextDim, size = 12.dp)
        Spacer(Modifier.width(5.dp))
        Text(
            place,
            color = Palette.TextDim,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        language?.let {
            Text("  ·  ", color = Palette.TextDim, fontSize = 13.sp, maxLines = 1)
            Icon(AppIcons.Translate, null, tint = Palette.TextDim, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(5.dp))
            Text(it, color = Palette.TextDim, fontSize = 13.sp, maxLines = 1)
        }
    }
}
