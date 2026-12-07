package com.diaryofad.app.ui.editor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import com.diaryofad.app.data.ImageEntity
import com.diaryofad.app.data.MediaEntity
import com.diaryofad.app.ui.theme.Ben
import java.io.File
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A freely movable picture.
 *
 * Smoothness comes from keeping a gesture entirely in the draw phase: the layout box and the decoded
 * bitmap stay fixed while the live center, width and rotation drive a graphicsLayer (GPU transform).
 * Nothing recomposes, re-measures or reloads the image per touch event; the layout is committed once
 * when the fingers lift. Positions are page-relative (x, width as page fractions, y in dp) so a note
 * looks the same on every device.
 */
@Composable
internal fun PlacedImage(
    image: ImageEntity,
    media: MediaEntity?,
    pageWidth: Dp,
    selected: Boolean,
    onSelect: () -> Unit,
    onCommit: (x: Float, y: Float, w: Float, rotation: Float) -> Unit,
) {
    val density = LocalDensity.current
    val pageWPx = with(density) { pageWidth.toPx() }
    val aspect = if (media != null && media.wPx > 0 && media.hPx > 0) media.hPx.toFloat() / media.wPx else 0.75f
    val pageWdp = pageWidth.value
    val committedHdp = image.w * pageWdp * aspect

    // Live state, re-synced from the stored layout only when that layout changes.
    var cx by remember(image.id, image.layoutVer) { mutableFloatStateOf(image.x + image.w / 2) }
    var cy by remember(image.id, image.layoutVer) { mutableFloatStateOf(image.y + committedHdp / 2) }
    var lw by remember(image.id, image.layoutVer) { mutableFloatStateOf(image.w) }
    var rot by remember(image.id, image.layoutVer) { mutableFloatStateOf(image.rotation) }

    val currentSelect by rememberUpdatedState(onSelect)
    val currentCommit by rememberUpdatedState(onCommit)
    val dens = density.density

    // Newly added pictures "materialize" with a scale-in, spin and green flash.
    val fresh = remember(image.id) { System.currentTimeMillis() - image.createdAt < 3_000 }
    val appear = remember(image.id) { Animatable(if (fresh) 0f else 1f) }
    LaunchedEffect(image.id) { if (fresh) appear.animateTo(1f, spring(0.55f, Spring.StiffnessLow)) }

    val file = media?.let { m -> listOfNotNull(m.origPath, m.prevPath).map(::File).firstOrNull { it.exists() } }
    val shape = RoundedCornerShape(6.dp)

    Box(
        Modifier
            .offset { IntOffset((image.x * pageWPx).roundToInt(), (image.y * dens).roundToInt()) }
            .size(width = (image.w * pageWdp).dp, height = committedHdp.dp)
            .graphicsLayer {
                val a = appear.value
                val sc = (lw / image.w) * (0.4f + 0.6f * a)
                scaleX = sc; scaleY = sc
                translationX = (cx - (image.x + image.w / 2)) * pageWPx
                translationY = (cy - (image.y + committedHdp / 2)) * dens
                rotationZ = rot + (1f - a) * -30f
                alpha = a.coerceIn(0f, 1f)
                shadowElevation = 5f * dens
                this.shape = shape
                clip = true
            }
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .drawWithContent {
                drawContent()
                val flash = (1f - appear.value).coerceIn(0f, 1f)
                if (flash > 0f) drawRect(Ben.Green.copy(alpha = flash * 0.55f))
                if (selected) {
                    drawRoundRect(
                        Ben.Green, topLeft = Offset.Zero, size = size, cornerRadius = CornerRadius(6.dp.toPx()),
                        style = Stroke(2.5f.dp.toPx() / (lw / image.w)),
                    )
                }
            }
            .pointerInput(image.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    currentSelect()
                    var changed = false
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        val turn = event.calculateRotation()
                        if (zoom != 1f || pan != Offset.Zero || turn != 0f) {
                            // Events arrive in the layer's own scaled and rotated frame; map pan back to the page.
                            val r = Math.toRadians(rot.toDouble())
                            val k = lw / image.w
                            cx += ((pan.x * cos(r) - pan.y * sin(r)).toFloat() * k) / pageWPx
                            cy += ((pan.x * sin(r) + pan.y * cos(r)).toFloat() * k) / dens
                            lw = (lw * zoom).coerceIn(0.1f, 1.3f)
                            rot += turn
                            changed = true
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (changed) {
                        val hdp = lw * pageWdp * aspect
                        currentCommit(cx - lw / 2, (cy - hdp / 2).coerceAtLeast(0f), lw, rot)
                    }
                }
            },
    ) {
        if (file != null) {
            // Decoded once at a fixed size; later scaling is done by the GPU, never by reloading.
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(file).size(Size(1024, 1024)).crossfade(false).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = (image.w * pageWdp).dp, height = committedHdp.dp),
            )
        } else {
            Icon(
                Icons.Default.Image, null, Modifier.align(Alignment.Center).size(32.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            )
        }
    }
}

