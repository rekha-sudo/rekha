package com.diaryofad.app.ui.fx

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.diaryofad.app.ui.theme.Ben
import com.diaryofad.app.ui.theme.LocalExtras

private val Bezel = Color(0xFF080B09)

/** Original Omnitrix-style dial: segmented ring, green face, hourglass core. Draw-phase only. */
@Composable
fun OmnitrixDial(
    modifier: Modifier = Modifier,
    ringRotation: () -> Float = { 0f },
    glow: () -> Float = { 0.3f },
    face: Color = LocalExtras.current.glow,
    plus: Boolean = false,
) {
    Canvas(modifier) { drawDial(face, ringRotation(), glow(), plus) }
}

fun DrawScope.drawDial(face: Color, ringDeg: Float, glow: Float, plus: Boolean = false) {
    val r = size.minDimension / 2f
    val c = center
    val body = r * 0.74f
    if (glow > 0f) {
        drawCircle(
            Brush.radialGradient(listOf(face.copy(alpha = glow * 0.85f), Color.Transparent), c, r),
            radius = r, center = c,
        )
    }
    drawCircle(Bezel, body, c)
    val ringR = body * 0.9f
    rotate(ringDeg, c) {
        for (i in 0 until 8) {
            drawArc(
                face, startAngle = i * 45f + 5f, sweepAngle = 28f, useCenter = false,
                topLeft = Offset(c.x - ringR, c.y - ringR), size = Size(ringR * 2, ringR * 2),
                style = Stroke(body * 0.075f, cap = StrokeCap.Butt),
            )
        }
    }
    val faceR = body * 0.68f
    drawCircle(face, faceR, c)
    drawCircle(Color.Black.copy(alpha = 0.35f), faceR, c, style = Stroke(body * 0.035f))
    if (plus) {
        val arm = faceR * 0.52f
        val th = faceR * 0.2f
        drawRoundRect(Bezel, Offset(c.x - arm, c.y - th / 2), Size(arm * 2, th), androidx.compose.ui.geometry.CornerRadius(th / 2))
        drawRoundRect(Bezel, Offset(c.x - th / 2, c.y - arm), Size(th, arm * 2), androidx.compose.ui.geometry.CornerRadius(th / 2))
        return
    }
    val a = faceR * 0.46f
    val b = faceR * 0.58f
    val gap = faceR * 0.035f
    val top = Path().apply {
        moveTo(c.x - a, c.y - b); lineTo(c.x + a, c.y - b); lineTo(c.x, c.y - gap); close()
    }
    val bottom = Path().apply {
        moveTo(c.x - a, c.y + b); lineTo(c.x + a, c.y + b); lineTo(c.x, c.y + gap); close()
    }
    drawPath(top, Bezel)
    drawPath(bottom, Bezel)
}

/** Small hourglass used as the sync indicator; turns while [spinning]. */
@Composable
fun HourglassSpinner(spinning: Boolean, color: Color, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "hourglass")
    val turn = t.animateFloat(
        0f, 180f,
        infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "turn",
    )
    Canvas(modifier.graphicsLayer { rotationZ = if (spinning) turn.value else 0f }) {
        val w = size.width * 0.34f
        val h = size.height * 0.42f
        val path = Path().apply {
            moveTo(center.x - w, center.y - h); lineTo(center.x + w, center.y - h); lineTo(center.x, center.y); close()
            moveTo(center.x - w, center.y + h); lineTo(center.x + w, center.y + h); lineTo(center.x, center.y); close()
        }
        drawPath(path, color)
    }
}

/** Expanding green shockwave, like an Omnitrix transformation flash. */
@Composable
fun GreenBurst(progress: () -> Float, originX: Float, originY: Float, modifier: Modifier = Modifier) {
    val color = Ben.Green
    Canvas(modifier.fillMaxSize()) {
        val p = progress()
        if (p <= 0f || p >= 1f) return@Canvas
        val o = Offset(size.width * originX, size.height * originY)
        val maxR = kotlin.math.hypot(size.width, size.height)
        val r = maxR * FastOutSlowInEasing.transform(p)
        val a = (1f - p)
        drawCircle(
            Brush.radialGradient(
                0f to Color.Transparent, 0.72f to Color.Transparent,
                0.9f to color.copy(alpha = 0.55f * a), 1f to Color.Transparent,
                center = o, radius = r.coerceAtLeast(1f),
            ),
            radius = r, center = o,
        )
    }
}

/** Soft green corner glows behind the lists; static so scrolling never repaints it. */
fun Modifier.omnitrixBackground(dark: Boolean): Modifier = drawBehind {
    val base = if (dark) Ben.Black else Color(0xFFEEF5EE)
    drawRect(base)
    val g = if (dark) Ben.Green else Color(0xFF1FB10A)
    val a = if (dark) 0.13f else 0.10f
    drawRect(Brush.radialGradient(listOf(g.copy(alpha = a), Color.Transparent), Offset(size.width, 0f), size.width * 0.9f))
    drawRect(Brush.radialGradient(listOf(g.copy(alpha = a * 0.7f), Color.Transparent), Offset(0f, size.height), size.width * 0.8f))
}

@Composable
fun BenTitle(modifier: Modifier = Modifier, sizeSp: Int = 20) {
    val primary = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onBackground
    Text(
        buildAnnotatedString {
            withStyle(androidx.compose.ui.text.SpanStyle(color = ink)) { append("DIARY OF ") }
            withStyle(androidx.compose.ui.text.SpanStyle(color = primary)) { append("AD") }
        },
        modifier, fontSize = sizeSp.sp, fontWeight = FontWeight.Black, letterSpacing = 1.6.sp,
    )
}

/** Cold-start intro: dial spins in, flashes, then expands away to reveal the app. */
@Composable
fun IntroOverlay(onDone: () -> Unit) {
    val scale = remember { Animatable(0.35f) }
    val spin = remember { Animatable(-240f) }
    val glow = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        val s = scale; val sp = spin; val g = glow
        coroutineScope {
            launch { s.animateTo(1f, spring(0.5f, Spring.StiffnessLow)) }
            launch { sp.animateTo(0f, tween(900, easing = FastOutSlowInEasing)) }
            launch { g.animateTo(1f, tween(700)); g.animateTo(0.5f, tween(250)) }
        }
        exit.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
        onDone()
    }
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = 1f - exit.value; scaleX = 1f + exit.value * 1.2f; scaleY = 1f + exit.value * 1.2f }
            .background(Ben.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            OmnitrixDial(
                Modifier.size(220.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value },
                ringRotation = { spin.value }, glow = { glow.value }, face = Ben.Green,
            )
            Spacer(Modifier.height(8.dp))
            Box(Modifier.graphicsLayer { alpha = glow.value.coerceIn(0f, 1f) }) { BenTitle(sizeSp = 24) }
        }
    }
}

