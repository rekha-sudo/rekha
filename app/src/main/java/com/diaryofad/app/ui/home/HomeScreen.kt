package com.diaryofad.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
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
import com.diaryofad.app.ui.theme.LocalExtras
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalFoundationApi::class)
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
    var searching by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    var fabVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(250); fabVisible = true }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(6),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 96.dp, bottom = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "today-header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                SectionHeader("Today", today.size, Modifier.animateItem())
            }
            if (today.isEmpty()) {
                item(key = "today-empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                    EmptyToday(searching && vm.query.isNotBlank(), Modifier.animateItem())
                }
            }
            items(
                count = today.size,
                key = { "t-" + today[it].id },
                span = { GridItemSpan(2) },
                contentType = { "today" },
            ) { i ->
                val card = today[i]
                NoteTile(
                    card = card, compact = true, index = i,
                    onClick = { onOpenNote(card.id) },
                    onReminder = { reminderFor = card },
                    onDelete = {
                        vm.delete(card.id)
                        scope.launch {
                            val r = snackbar.showSnackbar("Note deleted", "Undo", duration = androidx.compose.material3.SnackbarDuration.Short)
                            if (r == SnackbarResult.ActionPerformed) vm.restore(card.id)
                        }
                    },
                    modifier = Modifier.animateItem(),
                )
            }
            if (earlier.itemCount > 0) {
                item(key = "earlier-header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    SectionHeader("Earlier", null, Modifier.animateItem().padding(top = 10.dp))
                }
            }
            items(
                count = earlier.itemCount,
                key = earlier.itemKey { "e-" + it.id },
                span = { GridItemSpan(3) },
                contentType = { "earlier" },
            ) { i ->
                val card = earlier[i]
                if (card != null) {
                    NoteTile(
                        card = card, compact = false, index = Int.MAX_VALUE,
                        onClick = { onOpenNote(card.id) },
                        onReminder = { reminderFor = card },
                        onDelete = {
                            vm.delete(card.id)
                            scope.launch {
                                val r = snackbar.showSnackbar("Note deleted", "Undo", duration = androidx.compose.material3.SnackbarDuration.Short)
                                if (r == SnackbarResult.ActionPerformed) vm.restore(card.id)
                            }
                        },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }

        TopBar(
            searching = searching,
            query = vm.query,
            status = status,
            signedIn = signedIn,
            onQuery = vm::updateQuery,
            onToggleSearch = { searching = !searching; if (!searching) vm.updateQuery("") },
            onSettings = onSettings,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        AnimatedVisibility(
            visible = fabVisible,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 20.dp, bottom = 20.dp),
            enter = scaleIn(spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) + fadeIn(),
            exit = scaleOut() + fadeOut(),
        ) {
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            val s by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.9f else 1f, spring(0.5f), label = "fab")
            FloatingActionButton(
                onClick = onNewNote,
                interactionSource = source,
                modifier = Modifier.size(64.dp).scale(s),
                shape = RoundedCornerShape(22.dp),
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                elevation = FloatingActionButtonDefaults.elevation(6.dp, 2.dp),
            ) { Icon(Icons.Default.Add, "New note", Modifier.size(30.dp)) }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 92.dp))
    }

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
    Box(
        modifier
            .fillMaxWidth()
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background.copy(alpha = 0f)),
                ),
            )
            .statusBarsPadding()
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 14.dp),
    ) {
        AnimatedContent(
            targetState = searching,
            transitionSpec = { (fadeIn(tween(200)) + slideInVertically { -it / 3 }) togetherWith fadeOut(tween(120)) },
            label = "topbar",
        ) { s ->
            if (!s) {
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Diary of AD", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            SyncDot(status, signedIn, onSettings)
                        }
                        Text(
                            LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM")),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.secondary),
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
private fun SyncDot(status: SyncStatus, signedIn: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val color = when {
        !signedIn -> scheme.outline
        status is SyncStatus.Error || status is SyncStatus.NeedsSignIn -> scheme.error
        status is SyncStatus.Syncing -> scheme.secondary
        else -> scheme.tertiary
    }
    val pulse = rememberInfiniteTransition(label = "pulse")
    val a by pulse.animateFloat(
        1f, 0.3f, infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse), label = "a",
    )
    Box(
        Modifier.size(22.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(9.dp).alpha(if (status is SyncStatus.Syncing && signedIn) a else 1f)
                .background(color, CircleShape),
        )
    }
}

@Composable
private fun SectionHeader(title: String, count: Int?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        if (count != null && count > 0) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) { Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer) }
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
    }
}

@Composable
private fun EmptyToday(isSearch: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(if (isSearch) "Nothing matches" else "A fresh page awaits", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            if (isSearch) "Try a different word." else "Tap the gold + to write today's first note.",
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
    val press by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.95f else 1f, spring(0.6f, Spring.StiffnessMedium), label = "press")
    val appear = remember(card.id) { Animatable(if (index < 14) 0f else 1f) }
    LaunchedEffect(card.id) {
        if (index < 14) { delay(index * 35L); appear.animateTo(1f, spring(0.7f, Spring.StiffnessLow)) }
    }
    var menu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val extras = LocalExtras.current
    val hasReminder = card.reminderAt != null && card.reminderAt > System.currentTimeMillis()

    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(if (compact) 100.dp else 126.dp)
                .graphicsLayer {
                    val s = press * (0.88f + 0.12f * appear.value)
                    scaleX = s; scaleY = s; alpha = appear.value
                }
                .clip(RoundedCornerShape(if (compact) 14.dp else 18.dp))
                .background(extras.tint(card.id))
                .combinedClickable(
                    interactionSource = source,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick,
                    onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                )
                .padding(if (compact) 9.dp else 13.dp),
        ) {
            Text(
                card.title.ifBlank { if (card.imageCount > 0) "Pictures" else "Untitled" },
                style = MaterialTheme.typography.titleMedium.copy(fontSize = if (compact) 12.sp else 15.sp, lineHeight = if (compact) 15.sp else 19.sp),
                fontWeight = FontWeight.Bold, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (card.preview.isNotEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    card.preview,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = if (compact) 10.5.sp else 12.5.sp, lineHeight = if (compact) 13.sp else 16.sp),
                    maxLines = if (compact) 3 else 3, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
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
