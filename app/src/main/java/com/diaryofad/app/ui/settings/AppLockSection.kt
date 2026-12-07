package com.diaryofad.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.diaryofad.app.data.AppLock
import com.diaryofad.app.data.AppLock.Result
import com.diaryofad.app.ui.AppViewModel
import com.diaryofad.app.ui.lock.PasswordField
import com.diaryofad.app.ui.lock.message
import kotlinx.coroutines.launch

/**
 * App lock controls. Everything here sits behind the master password: it is created once, must be
 * entered to open this section, and is the only way to change or reset the app password.
 */
@Composable
internal fun AppLockSection(vm: AppViewModel) {
    val lock = vm.lock
    val enabled by lock.enabled.collectAsStateWithLifecycle()
    var hasMaster by remember { mutableStateOf(lock.hasMaster) }
    var master by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) } // "enable" or "change"
    val scope = rememberCoroutineScope()

    // Leaving Settings locks this section again.
    DisposableEffect(Unit) { onDispose { vm.relockSettings() } }

    Section("App lock") {
        when {
            !hasMaster -> {
                Hint("Create a master password first. It protects the app lock settings and is the only way to reset the app password. It cannot be recovered or changed later, so keep it safe.")
                PasswordField(master, { master = it }, "Master password (min ${AppLock.MASTER_MIN} characters)")
                PasswordField(confirm, { confirm = it }, "Confirm master password")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Button(onClick = {
                    if (master != confirm) { error = "The passwords don't match."; return@Button }
                    scope.launch {
                        val r = vm.lockCall { lock.createMaster(master) }
                        if (r is Result.Ok) {
                            vm.sessionMaster = master; vm.lockSettingsOpen = true; hasMaster = true
                            master = ""; confirm = ""; error = null
                        } else error = message(r)
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Create master password") }
            }
            !vm.lockSettingsOpen -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(if (enabled) "App lock is ON" else "App lock is OFF", style = MaterialTheme.typography.titleMedium)
                }
                Hint("Enter the master password to change app lock settings.")
                PasswordField(master, { master = it }, "Master password")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Button(onClick = {
                    scope.launch {
                        val r = vm.lockCall { lock.checkMaster(master) }
                        if (r is Result.Ok) {
                            vm.sessionMaster = master; vm.lockSettingsOpen = true; master = ""; error = null
                        } else error = message(r)
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Unlock settings") }
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.LockOpen, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Lock the app", style = MaterialTheme.typography.bodyLarge)
                        Hint("Ask for the app password when the app opens or returns after 30 seconds away. Also hides previews in recent apps.")
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = enabled,
                        onCheckedChange = { on ->
                            if (on) dialog = "enable"
                            else scope.launch {
                                val r = vm.lockCall { lock.disable(vm.sessionMaster.orEmpty()) }
                                if (r !is Result.Ok) error = message(r)
                            }
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary, checkedThumbColor = MaterialTheme.colorScheme.onPrimary),
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (enabled) OutlinedButton(onClick = { dialog = "change" }) { Text("Change app password") }
                    TextButton(onClick = { vm.relockSettings() }) { Icon(Icons.Default.Lock, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Lock these settings") }
                }
            }
        }
    }

    dialog?.let { kind ->
        var a by remember { mutableStateOf("") }
        var b by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(if (kind == "enable") "Set app password" else "Change app password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PasswordField(a, { a = it }, "New app password (min ${AppLock.APP_MIN})")
                    PasswordField(b, { b = it }, "Confirm password")
                    err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (a != b) { err = "The passwords don't match."; return@TextButton }
                    scope.launch {
                        val m = vm.sessionMaster.orEmpty()
                        val r = vm.lockCall { if (kind == "enable") lock.enable(m, a) else lock.resetAppPassword(m, a) }
                        if (r is Result.Ok) { dialog = null; error = null } else err = message(r)
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
        )
    }
}
