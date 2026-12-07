package com.diaryofad.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.diaryofad.app.data.NoteCard
import com.diaryofad.app.sync.SyncStatus
import com.diaryofad.app.ui.HomeViewModel
import com.diaryofad.app.ui.ReminderDialog
import com.diaryofad.app.ui.formatDay
import com.diaryofad.app.ui.formatReminder
import com.diaryofad.app.ui.formatTime
import com.diaryofad.app.ui.fx.BenTitle
import com.diaryofad.app.ui.fx.GreenBurst
import com.diaryofad.app.ui.fx.HourglassSpinner
import com.diaryofad.app.ui.fx.OmnitrixDial
import com.diaryofad.app.ui.fx.omnitrixBackground
import com.diaryofad.app.ui.theme.LocalExtras
import com.diaryofad.app.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(
    vm: HomeViewModel,
    signedIn: Boolean,
    onOpenNote: (String) -> Unit,
    onNewNote: () -> Unit,
    onSettings: () -> Unit,
    onNeedNotificationPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
) {
    val today by vm.today.collectAsStateWithLifecycle()
    val earlier = vm.earlier.collectAsLazyPagingItems()
    val status by vm.status.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var reminderFor by remember { mutableStateOf<NoteCard?>(null) }

    HomeContent(
        today = today, earlierCount = earlier.itemCount, earlierAt = { earlier[it] }, earlierKey = earlier.itemKey { "e-" + it.id },
        query = vm.query, status = status, signedIn = signedIn, snackbar = snackbar,
        onQuery = vm::updateQuery, onOpenNote = onOpenNote, onNewNote = onNewNote, onSettings = onSettings,
        onReminder = { reminderFor = it },
        onDelete = { card ->
            vm.delete(card.id)
            scope.launch {
                val r = snackbar.showSnackbar("Note deleted", "Undo", duration = SnackbarDuration.Short)
                if (r == SnackbarResult.ActionPerformed) vm.restore(card.id)
            }
        },
    )

    reminderFor?.let { card ->
        ReminderDialog(
            existing = card.reminderAt?.takeIf { it > System.currentTimeMillis() },
            onDismiss = { reminderFor = null },
            onConfirm = { at ->
                vm.setReminder(card.id, at)
                reminderFor = null
                onNeedNotificationPermission()
                scope.launch {
                    val msg = "Reminder set for ${formatReminder(at)}"
                    if (!vm.canExactAlarms) {
                        val r = snackbar.showSnackbar("$msg. Allow exact alarms for on-time delivery.", "Allow")
                        if (r == SnackbarResult.ActionPerformed) onOpenExactAlarmSettings()
                    } else snackbar.showSnackbar(msg)
                }
            },
            onClear = if (card.reminderAt != null) ({ vm.setReminder(card.id, null); reminderFor = null }) else null,
        )
    }
}

@Composable
fun HomeContent(
    today: List<NoteCard>,
    earlierCount: Int,
    earlierAt: (Int) -> NoteCard?,
    earlierKey: (Int) -> Any,
    query: String,
    status: SyncStatus,
    signedIn: Boolean,
    snackbar: SnackbarHostState,
    onQuery: (String) -> Unit,
    onOpenNote: (String) -> Unit,
    onNewNote: () -> Unit,
    onSettings: () -> Unit,
    onReminder: (NoteCard) -> Unit,
    onDelete: (NoteCard) -> Unit,
) {
    var searching by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val burst = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val dark = LocalExtras.current.dark

    Box(Modifier.fillMaxSize().omnitrixBackground(dark)) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(6),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 100.dp, bottom = 130.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "today-header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                SectionHeader("TODAY", today.size, Modifier.animateItem())
            }
            if (today.isEmpty()) {
                item(key = "today-empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                    EmptyToday(searching && query.isNotBlank(), Modifier.animateItem())
                }
            }
            items(count = today.size, key = { "t-" + today[it].id }, span = { GridItemSpan(2) }, contentType = { "today" }) { i ->
                val card = today[i]
                NoteTile(card, compact = true, index = i, onClick = { onOpenNote(card.id) }, onReminder = { onReminder(card) }, onDelete = { onDelete(card) }, modifier = Modifier.animateItem())
            }
            if (earlierCount > 0) {
                item(key = "earlier-header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    SectionHeader("EARLIER", null, Modifier.animateItem().padding(top = 10.dp))
                }
            }
            items(count = earlierCount, key = earlierKey, span = { GridItemSpan(3) }, contentType = { "earlier" }) { i ->
                val card = earlierAt(i)
                if (card != null) {
                    NoteTile(card, compact = false, index = Int.MAX_VALUE, onClick = { onOpenNote(card.id) }, onReminder = { onReminder(card) }, onDelete = { onDelete(card) }, modifier = Modifier.animateItem())
                }
            }
        }

        TopBar(searching, query, status, signedIn, onQuery, { searching = !searching; if (!searching) onQuery("") }, onSettings, Modifier.align(Alignment.TopCenter))

        GreenBurst({ burst.value }, 0.87f, 0.9f)

        val reduceMotion = LocalReduceMotion.current
        var fabIn by remember { mutableStateOf(reduceMotion) }
        LaunchedEffect(Unit) { if (!reduceMotion) delay(250); fabIn = true }
        val fabScale by animateFloatAsState(if (fabIn) 1f else 0f, spring(0.42f, Spring.StiffnessLow), label = "fabIn")
        OmnitrixFab(
            onClick = {
                scope.launch {
                    launch { burst.snapTo(0.001f); burst.animateTo(1f, tween(620)); burst.snapTo(0f) }
                    delay(170)
                    onNewNote()
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = 16.dp)
                .graphicsLayer { scaleX = fabScale; scaleY = fabScale },
        )

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 100.dp))
    }
}

/** The "+" is an Omnitrix dial: it pulses at rest, squeezes when pressed and spins when tapped. */
@Composable
private fun OmnitrixFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.88f else 1f, spring(0.5f), label = "fabPress")
    val spin = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val pulse = rememberInfiniteTransition(label = "fabPulse")
    val glow = pulse.animateFloat(0.25f, 0.65f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "glow")
    Box(
        modifier.size(88.dp).graphicsLayer { scaleX = press; scaleY = press }
            .clickable(interactionSource = source, indication = null) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch { spin.snapTo(0f); spin.animateTo(360f, tween(560, easing = FastOutSlowInEasing)) }
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        OmnitrixDial(Modifier.fillMaxSize(), ringRotation = { spin.value }, glow = { glow.value }, plus = true)
    }
}

@Composable
private fun TopBar(
    searching: Boolean,
    query: String,
    status: SyncStatus,
    signedIn: Boolean,
    onQuery: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = MaterialTheme.colorScheme.background
    Box(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(bg, bg, bg.copy(alpha = 0f))))
            .statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 14.dp),
    ) {
        AnimatedContent(
            targetState = searching,
            transitionSpec = { (fadeIn(tween(200)) + slideInVertically { -it / 3 }) togetherWith fadeOut(tween(120)) },
            label = "topbar",
        ) { s ->
            if (!s) {
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    OmnitrixDial(Modifier.size(42.dp), glow = { 0.2f })
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BenTitle(sizeSp = 19)
                            Spacer(Modifier.width(8.dp))
                            SyncIndicator(status, signedIn, onSettings)
                        }
                        Text(
                            LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM")).uppercase(),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onToggleSearch) { Icon(Icons.Default.Search, "Search") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings") }
                }
            } else {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Row(
                    Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onToggleSearch) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search") }
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("Search your notes", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BasicTextField(
                            value = query, onValueChange = onQuery, singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    }
                    if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Close, "Clear") }
                }
            }
        }
    }
}

@Composable
private fun SyncIndicator(status: SyncStatus, signedIn: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val color = when {
        !signedIn -> scheme.outline
        status is SyncStatus.Error || status is SyncStatus.NeedsSignIn -> scheme.error
        status is SyncStatus.Syncing -> scheme.secondary
        else -> scheme.primary
    }
    Box(Modifier.size(26.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        HourglassSpinner(spinning = signedIn && status is SyncStatus.Syncing, color = color, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SectionHeader(title: String, count: Int?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(20.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 2.sp, fontWeight = FontWeight.Black), color = MaterialTheme.colorScheme.onBackground)
        if (count != null && count > 0) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
    }
}

@Composable
private fun EmptyToday(isSearch: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!isSearch) OmnitrixDial(Modifier.size(84.dp), glow = { 0.12f })
        Text(if (isSearch) "Nothing matches" else "No notes yet today", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            if (isSearch) "Try a different word." else "Hit the Omnitrix to write your first note.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LazyGridItemScope.NoteTile(
    card: NoteCard,
    compact: Boolean,
    index: Int,
    onClick: () -> Unit,
    onReminder: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press = animateFloatAsState(if (pressed) 1f else 0f, spring(0.6f, Spring.StiffnessMedium), label = "press")
    val reduce = LocalReduceMotion.current
    val animate = index < 14 && !reduce
    val appear = remember(card.id) { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(card.id) {
        if (animate) { delay(index * 40L); appear.animateTo(1f, spring(0.62f, Spring.StiffnessLow)) }
    }
    var menu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val extras = LocalExtras.current
    val accent = extras.accent(card.id)
    val outline = MaterialTheme.colorScheme.outlineVariant
    val hasReminder = card.reminderAt != null && card.reminderAt > System.currentTimeMillis()
    val radius = if (compact) 14.dp else 18.dp

    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(if (compact) 100.dp else 126.dp)
                .graphicsLayer {
                    val a = appear.value
                    val s = (1f - 0.12f * press.value) * (0.7f + 0.3f * a)
                    scaleX = s; scaleY = s; alpha = a.coerceIn(0f, 1f)
                    rotationZ = (1f - a) * -8f
                }
                .clip(RoundedCornerShape(radius))
                .background(extras.cardBg(card.id))
                .drawWithContent {
                    drawContent()
                    // Transformation flash when a card first appears, and a glowing rim on press.
                    val flash = (1f - appear.value).coerceIn(0f, 1f)
                    if (flash > 0f) drawRect(accent.copy(alpha = flash * 0.5f))
                    val rim = lerp(outline, accent, press.value)
                    drawRoundRect(rim, cornerRadius = CornerRadius(radius.toPx()), style = Stroke((1f + press.value * 1.5f).dp.toPx()))
                }
                .combinedClickable(
                    interactionSource = source,
                    indication = androidx.compose.material3.ripple(color = accent),
                    onClick = onClick,
                    onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                ),
        ) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
            Column(Modifier.weight(1f).padding(if (compact) 8.dp else 12.dp)) {
                Text(
                    card.title.ifBlank { if (card.imageCount > 0) "Pictures" else "Untitled" },
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = if (compact) 12.sp else 15.sp, lineHeight = if (compact) 15.sp else 19.sp),
                    maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface,
                )
                if (card.preview.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        card.preview,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = if (compact) 10.5.sp else 12.5.sp, lineHeight = if (compact) 13.sp else 16.sp),
                        maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                    )
                }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (compact) formatTime(card.updatedAt) else formatDay(card.updatedAt),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = if (compact) 9.sp else 11.sp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    )
                    Spacer(Modifier.weight(1f))
                    if (card.imageCount > 0) Icon(Icons.Default.Image, null, Modifier.size(if (compact) 12.dp else 15.dp), tint = LocalContentColor.current.copy(alpha = 0.55f))
                    if (hasReminder) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.NotificationsActive, null, Modifier.size(if (compact) 12.dp else 15.dp), tint = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(16.dp)) {
            DropdownMenuItem(
                text = { Text(if (hasReminder) "Change reminder" else "Set reminder") },
                leadingIcon = { Icon(Icons.Default.Notifications, null, tint = MaterialTheme.colorScheme.secondary) },
                onClick = { menu = false; onReminder() },
            )
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { menu = false; onDelete() },
            )
        }
    }
}
