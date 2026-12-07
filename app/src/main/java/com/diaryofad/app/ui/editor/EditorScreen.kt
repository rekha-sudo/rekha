package com.diaryofad.app.ui.editor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.diaryofad.app.data.ImageEntity
import com.diaryofad.app.data.MediaEntity
import com.diaryofad.app.ui.EditorViewModel
import com.diaryofad.app.ui.ReminderDialog
import com.diaryofad.app.ui.formatReminder
import com.diaryofad.app.ui.theme.EditorTextStyle
import com.diaryofad.app.ui.theme.LocalExtras
import java.io.File
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun EditorScreen(
    vm: EditorViewModel,
    onBack: () -> Unit,
    onNeedNotificationPermission: () -> Unit,
) {
    val note by vm.note.collectAsState()
    val images by vm.images.collectAsState()
    val media by vm.media.collectAsState()
    val extras = LocalExtras.current
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showReminder by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    var textHeightPx by remember { mutableIntStateOf(0) }

    val close = { vm.finish(); onBack() }
    BackHandler { if (selectedId != null) selectedId = null else close() }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) vm.flush() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(vm.loaded) { if (vm.loaded && vm.text.text.isEmpty() && images.isEmpty()) focus.requestFocus() }
    LaunchedEffect(images, media) {
        images.forEach { img -> media[img.mediaId]?.let { vm.ensureMedia(it, wantOriginal = img.id == selectedId) } }
    }
    LaunchedEffect(selectedId) {
        images.firstOrNull { it.id == selectedId }?.let { img -> media[img.mediaId]?.let { vm.ensureMedia(it, true) } }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(12)) { uris ->
        if (uris.isNotEmpty()) vm.addImages(uris, with(density) { scroll.value.toDp().value })
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().imePadding(),
    ) {
        EditorTopBar(
            reminderAt = note?.reminderAt?.takeIf { it > System.currentTimeMillis() },
            onBack = close,
            onAddImage = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onReminder = { showReminder = true },
            onDelete = { confirmDelete = true },
        )
        if (vm.importing) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = MaterialTheme.colorScheme.secondary)

        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp)
                .shadow(2.dp, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(extras.page),
        ) {
            val viewportH = maxHeight
            val pageW = maxWidth
            val lineHeight = 32.dp
            val topPad = 22.dp
            val marginX = 52.dp
            val textHeightDp = with(density) { textHeightPx.toDp() }
            val imagesBottom = images.maxOfOrNull { img ->
                val m = media[img.mediaId]
                val aspect = if (m != null && m.wPx > 0) m.hPx.toFloat() / m.wPx else 0.75f
                img.y + img.w * pageW.value * aspect
            } ?: 0f
            val contentH = max(
                viewportH.value,
                max(topPad.value + textHeightDp.value + 160f, imagesBottom + 120f),
            ).dp
            val lineColor = extras.pageLine
            val marginColor = extras.marginLine

            Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(
                    Modifier.fillMaxWidth().height(contentH)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            selectedId = null
                            focus.requestFocus()
                        }
                        .drawBehind {
                            val lh = lineHeight.toPx()
                            // Rules sit just under the baseline so the text rests on each line.
                            var y = topPad.toPx() + lh - 6.dp.toPx()
                            while (y < size.height) {
                                drawLine(lineColor, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                                y += lh
                            }
                            drawLine(marginColor, Offset(marginX.toPx() - 8.dp.toPx(), 0f), Offset(marginX.toPx() - 8.dp.toPx(), size.height), 1.5f.dp.toPx())
                        },
                ) {
                    BasicTextField(
                        value = vm.text,
                        onValueChange = { vm.text = it },
                        textStyle = EditorTextStyle.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Bottom, LineHeightStyle.Trim.None),
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.secondary),
                        onTextLayout = { textHeightPx = it.size.height },
                        modifier = Modifier.fillMaxWidth().padding(start = marginX, end = 18.dp, top = topPad)
                            .focusRequester(focus)
                            .onFocusChanged { if (it.isFocused) selectedId = null },
                        decorationBox = { inner ->
                            Box {
                                if (vm.text.text.isEmpty() && vm.loaded) {
                                    Text(
                                        "Start writing…",
                                        style = EditorTextStyle.copy(fontStyle = FontStyle.Italic),
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                    )
                                }
                                inner()
                            }
                        },
                    )

                    images.forEach { img ->
                        key(img.id) {
                            PlacedImage(
                                image = img,
                                media = media[img.mediaId],
                                pageWidth = pageW,
                                selected = img.id == selectedId,
                                onSelect = {
                                    if (selectedId != img.id) { selectedId = img.id; vm.bringToFront(img.id) }
                                },
                                onCommit = { x, y, w, r -> vm.commitLayout(img.id, x, y, w, r) },
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = selectedId != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Drag to move · pinch to resize and rotate", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                IconButton(onClick = { selectedId?.let { vm.bringToFront(it) } }) { Icon(Icons.Default.FlipToFront, "Bring to front") }
                IconButton(onClick = { selectedId?.let { vm.deleteImage(it) }; selectedId = null }) {
                    Icon(Icons.Default.Delete, "Remove picture", tint = MaterialTheme.colorScheme.error)
                }
                FilledTonalButton(onClick = { selectedId = null }) { Icon(Icons.Default.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Done") }
            }
        }
    }

    if (showReminder) {
        ReminderDialog(
            existing = note?.reminderAt?.takeIf { it > System.currentTimeMillis() },
            onDismiss = { showReminder = false },
            onConfirm = { vm.setReminder(it); showReminder = false; onNeedNotificationPermission() },
            onClear = if (note?.reminderAt != null) ({ vm.setReminder(null); showReminder = false }) else null,
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this note?") },
            text = { Text("It will also be removed from your other devices.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteNote(); onBack() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EditorTopBar(
    reminderAt: Long?,
    onBack: () -> Unit,
    onAddImage: () -> Unit,
    onReminder: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Column(Modifier.weight(1f)) {
            Text("Note", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            AnimatedVisibility(visible = reminderAt != null) {
                Text(
                    "Reminder · " + formatReminder(reminderAt ?: 0L),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
        IconButton(onClick = onAddImage) { Icon(Icons.Default.AddPhotoAlternate, "Add picture") }
        IconButton(onClick = onReminder) {
            Icon(
                if (reminderAt != null) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone, "Reminder",
                tint = if (reminderAt != null) MaterialTheme.colorScheme.secondary else androidx.compose.material3.LocalContentColor.current,
            )
        }
        IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Delete note") }
    }
}



/**
 * A freely movable picture. Layout is kept in page-relative units (x, width as fractions of the
 * page width, y in dp) so it looks the same on every device; edits commit when the gesture ends.
 */
@Composable
private fun PlacedImage(
    image: ImageEntity,
    media: MediaEntity?,
    pageWidth: Dp,
    selected: Boolean,
    onSelect: () -> Unit,
    onCommit: (x: Float, y: Float, w: Float, rotation: Float) -> Unit,
) {
    val density = LocalDensity.current
    var x by remember(image.id, image.layoutVer) { mutableFloatStateOf(image.x) }
    var y by remember(image.id, image.layoutVer) { mutableFloatStateOf(image.y) }
    var w by remember(image.id, image.layoutVer) { mutableFloatStateOf(image.w) }
    var rot by remember(image.id, image.layoutVer) { mutableFloatStateOf(image.rotation) }
    val pageWPx = with(density) { pageWidth.toPx() }
    val aspect = if (media != null && media.wPx > 0 && media.hPx > 0) media.hPx.toFloat() / media.wPx else 0.75f
    val currentSelect by rememberUpdatedState(onSelect)
    val currentCommit by rememberUpdatedState(onCommit)

    val file = media?.let { m ->
        listOfNotNull(m.origPath, m.prevPath).map(::File).firstOrNull { it.exists() }
    }
    val widthDp = (w * pageWidth.value).dp
    val heightDp = (w * pageWidth.value * aspect).dp

    Box(
        Modifier
            .offset { IntOffset((x * pageWPx).roundToInt(), with(density) { y.dp.roundToPx() }) }
            .size(widthDp, heightDp)
            .graphicsLayer { rotationZ = rot }
            .shadow(if (selected) 10.dp else 3.dp, RoundedCornerShape(6.dp))
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.secondary, RoundedCornerShape(6.dp)) else Modifier)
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
                            // Gesture arrives in the rotated frame; rotate the pan back to page space.
                            val r = Math.toRadians(rot.toDouble())
                            val px = (pan.x * cos(r) - pan.y * sin(r)).toFloat()
                            val py = (pan.x * sin(r) + pan.y * cos(r)).toFloat()
                            val oldW = w
                            val newW = (w * zoom).coerceIn(0.12f, 1.2f)
                            val cx = x + oldW / 2 + px / pageWPx
                            val cy = y + (oldW * pageWidth.value * aspect) / 2 + py / density.density
                            w = newW
                            x = cx - newW / 2
                            y = cy - (newW * pageWidth.value * aspect) / 2
                            rot += turn
                            changed = true
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (changed) currentCommit(x, y.coerceAtLeast(0f), w, rot)
                }
            },
    ) {
        if (file != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(file).crossfade(180).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Default.Image, null, Modifier.align(Alignment.Center).size(32.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            )
        }
    }
}
