package com.diaryofad.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.diaryofad.app.sync.SyncStatus
import com.diaryofad.app.ui.AppViewModel
import com.diaryofad.app.ui.formatReminder

@Composable
fun SettingsScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
) {
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
    val account by vm.account.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val last by vm.lastSyncAt.collectAsStateWithLifecycle()
    val pending by vm.pendingChanges.collectAsStateWithLifecycle()
    val chunk by vm.settings.chunkBytes.collectAsStateWithLifecycle()
    val buffer by vm.settings.bufferBytes.collectAsStateWithLifecycle()
    val previewPx by vm.settings.previewPx.collectAsStateWithLifecycle()
    val cacheMib by vm.settings.previewCacheMib.collectAsStateWithLifecycle()
    val mobile by vm.settings.allowMobileData.collectAsStateWithLifecycle()
    val keep by vm.settings.keepOriginals.collectAsStateWithLifecycle()
    val themeMode by vm.settings.themeMode.collectAsStateWithLifecycle()
    val previewBytes by vm.previewBytes.collectAsStateWithLifecycle()
    val originalBytes by vm.originalBytes.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshStorage() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Settings", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("Cloud sync") {
                if (!signedIn) {
                    Text(
                        "Sign in with Google to back up and sync your diary through your own Google Drive. Notes are saved on this phone first and sync quietly in the background.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = vm::signIn, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    ) { Text("Continue with Google") }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(42.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text((account?.firstOrNull() ?: 'G').uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(account ?: "Google account", style = MaterialTheme.typography.titleMedium)
                            Text(statusLine(status, pending), style = MaterialTheme.typography.bodySmall, color = statusColor(status))
                        }
                    }
                    Text(
                        "Last synced: " + (last?.let { formatReminder(it) } ?: "not yet"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = vm::syncNow) {
                            Icon(Icons.Default.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Sync now")
                        }
                        OutlinedButton(onClick = vm::signOut) { Text("Sign out") }
                    }
                }
                CloudIdentity(vm)
            }

            AppLockSection(vm)

            Section("Appearance") {
                ChoiceRow("Theme", listOf(0 to "Omnitrix dark", 1 to "Light", 2 to "System"), themeMode) { vm.settings.setThemeMode(it) }
            }

            Section("Astra Sync tuning") {
                Hint("Starting points from the Astra Sync notes. They are test values, not measured limits.")
                ChoiceRow("Upload chunk", listOf(256, 512, 1024, 2048, 4096).map { it to sizeLabel(it) }, chunk / 1024) { vm.setChunk(it * 1024) }
                ChoiceRow("Streaming buffer", listOf(32, 64, 128).map { it to "$it KiB" }, buffer / 1024) { vm.setBuffer(it * 1024) }
                ChoiceRow("Preview size", listOf(128, 256, 384).map { it to "$it px" }, previewPx) { vm.setPreviewPx(it) }
                ChoiceRow("Preview cache", listOf(16, 32, 64, 128).map { it to "$it MiB" }, cacheMib) { vm.setCacheMib(it) }
                SwitchRow(
                    "Use mobile data for originals",
                    "Previews and notes always sync. Full-size pictures wait for Wi-Fi unless this is on.",
                    mobile, vm::setMobile,
                )
                SwitchRow(
                    "Keep originals on this phone",
                    "Off: synced originals are re-downloaded on demand when space is needed. Unsynced originals are never removed.",
                    keep, vm::setKeepOriginals,
                )
                Text(
                    "On device: previews ${mib(previewBytes)} · originals ${mib(originalBytes)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::clearPreviewCache) { Text("Clear preview cache") }
                    TextButton(onClick = { vm.resetAstraDefaults() }) { Text("Astra defaults") }
                }
            }

            Section("Reminders") {
                val exact = vm.canExactAlarms
                Text(
                    if (exact) "Exact alarms are allowed. Reminders fire on the minute." else "Exact alarms are off, so reminders may arrive a few minutes late.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!exact) OutlinedButton(onClick = onOpenExactAlarmSettings) { Text("Allow exact alarms") }
                    OutlinedButton(onClick = onOpenNotificationSettings) { Text("Notification settings") }
                }
            }

            Section("About") {
                Text("Diary of AD 1.0.0", style = MaterialTheme.typography.titleMedium)
                Hint("Local-first notes. Everything is stored in a private database on this phone, then synced to a hidden app folder in your Google Drive. No Firebase involved.")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CloudIdentity(vm: AppViewModel) {
    var open by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        TextButton(onClick = { open = !open }) { Text(if (open) "Hide app identity" else "Show app identity for Google Cloud") }
        AnimatedVisibility(open) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Hint("Create an Android OAuth client in Google Cloud Console with these two values and enable the Google Drive API. No Firebase project is needed.")
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Package name", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(vm.packageName, style = MaterialTheme.typography.bodyMedium)
                        Text("SHA-1 fingerprint", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(vm.sha1 ?: "unavailable", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                TextButton(onClick = { clip.setText(AnnotatedString(vm.sha1 ?: "")) }) {
                    Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Copy SHA-1")
                }
            }
        }
    }
}

@Composable
private fun statusColor(s: SyncStatus) = when (s) {
    is SyncStatus.Error, SyncStatus.NeedsSignIn -> MaterialTheme.colorScheme.error
    SyncStatus.Syncing -> MaterialTheme.colorScheme.secondary
    SyncStatus.Idle -> MaterialTheme.colorScheme.tertiary
}

private fun statusLine(s: SyncStatus, pending: Int): String = when (s) {
    SyncStatus.Syncing -> "Syncing…"
    SyncStatus.NeedsSignIn -> "Sign in again to continue syncing"
    is SyncStatus.Error -> "Sync problem: ${s.message.take(80)}"
    SyncStatus.Idle -> if (pending > 0) "$pending change${if (pending == 1) "" else "s"} waiting to upload" else "Up to date"
}

private fun sizeLabel(kib: Int) = if (kib >= 1024) "${kib / 1024} MiB" else "$kib KiB"
private fun mib(b: Long) = "%.1f MiB".format(b / 1048576.0)

@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

@Composable
internal fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceRow(label: String, options: List<Pair<Int, String>>, selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (v, text) ->
                FilterChip(
                    selected = v == selected, onClick = { onSelect(v) }, label = { Text(text) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Hint(subtitle)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.secondary, checkedThumbColor = MaterialTheme.colorScheme.onSecondary),
        )
    }
}

