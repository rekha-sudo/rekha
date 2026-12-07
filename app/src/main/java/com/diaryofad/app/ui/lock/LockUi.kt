package com.diaryofad.app.ui.lock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.diaryofad.app.data.AppLock
import com.diaryofad.app.data.AppLock.Result
import com.diaryofad.app.ui.fx.BenTitle
import com.diaryofad.app.ui.fx.OmnitrixDial
import com.diaryofad.app.ui.fx.omnitrixBackground
import com.diaryofad.app.ui.theme.LocalExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = modifier.fillMaxWidth(),
    )
}

fun message(r: Result): String? = when (r) {
    Result.Ok -> null
    is Result.Wrong -> "Wrong password. ${r.attemptsLeft} ${if (r.attemptsLeft == 1) "try" else "tries"} left before a timeout."
    is Result.LockedOut -> "Too many attempts. Try again in ${r.seconds}s."
    Result.TooShort -> "That password is too short."
    Result.NotSet -> "Not set up."
}

/** Full-screen gate. Forgotten app passwords can be reset here, but only with the master password. */
@Composable
fun LockScreen(lock: AppLock, onUnlocked: () -> Unit) {
    var resetting by remember { mutableStateOf(false) }
    var pw by remember { mutableStateOf("") }
    var master by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shake = remember { Animatable(0f) }
    val spin = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    val pulse = rememberInfiniteTransition(label = "lockpulse")
    val glow = pulse.animateFloat(0.25f, 0.6f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "g")
    val dark = LocalExtras.current.dark

    fun fail(m: String?) {
        error = m
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch { for (i in 0 until 4) { shake.animateTo(if (i % 2 == 0) 18f else -18f, tween(45)) }; shake.animateTo(0f, tween(45)) }
    }

    fun submit() {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            if (!resetting) {
                val r = withContext(Dispatchers.Default) { lock.unlock(pw) }
                if (r is Result.Ok) {
                    spin.animateTo(360f, tween(450, easing = FastOutSlowInEasing))
                    onUnlocked()
                } else fail(message(r))
            } else if (next != confirm) {
                fail("The new passwords don't match.")
            } else {
                val r = withContext(Dispatchers.Default) { lock.resetAppPassword(master, next) }
                if (r is Result.Ok) {
                    resetting = false; master = ""; next = ""; confirm = ""; pw = ""
                    info = "Password reset. Unlock with your new password."
                } else fail(message(r))
            }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize().omnitrixBackground(dark), contentAlignment = Alignment.Center) {
        Column(
            Modifier.statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp)
                .graphicsLayer { translationX = shake.value },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OmnitrixDial(Modifier.size(150.dp), ringRotation = { spin.value }, glow = { glow.value })
            BenTitle(sizeSp = 22)
            AnimatedContent(
                resetting, label = "lockmode",
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                modifier = Modifier.animateContentSize(),
            ) { reset ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!reset) {
                        Text("Enter your password to unlock", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        PasswordField(pw, { pw = it }, "App password")
                    } else {
                        Text(
                            "Only the master password can reset the app password.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                        )
                        PasswordField(master, { master = it }, "Master password")
                        PasswordField(next, { next = it }, "New app password")
                        PasswordField(confirm, { confirm = it }, "Confirm new password")
                    }
                }
            }
            info?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center) }
            Button(onClick = ::submit, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (resetting) "RESET PASSWORD" else "UNLOCK")
            }
            TextButton(onClick = { resetting = !resetting; error = null; info = null }) {
                Text(if (resetting) "Back to unlock" else "Forgot password?")
            }
        }
    }
}

