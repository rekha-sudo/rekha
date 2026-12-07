package com.diaryofad.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.diaryofad.app.reminders.ReminderScheduler
import com.diaryofad.app.ui.AppViewModel
import com.diaryofad.app.ui.EditorViewModel
import com.diaryofad.app.ui.HomeViewModel
import com.diaryofad.app.ui.editor.EditorScreen
import com.diaryofad.app.ui.factory
import com.diaryofad.app.ui.fx.IntroOverlay
import com.diaryofad.app.ui.home.HomeScreen
import com.diaryofad.app.ui.lock.LockScreen
import com.diaryofad.app.ui.settings.SettingsScreen
import com.diaryofad.app.ui.theme.DiaryTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var openNote by mutableStateOf<String?>(null)
    private var locked by mutableStateOf(false)
    private var backgroundedAt = 0L

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        openNote = intent?.getStringExtra(ReminderScheduler.EXTRA_NOTE)
        val container = container
        locked = container.lock.enabled.value
        // While the lock is on, recent-apps previews and screenshots are blanked.
        lifecycleScope.launch {
            container.lock.enabled.collect { on ->
                if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE); locked = false }
            }
        }

        setContent {
            val mode by container.settings.themeMode.collectAsStateWithLifecycle()
            val dark = when (mode) { 0 -> true; 1 -> false; else -> isSystemInDarkTheme() }
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            val reduce = android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            androidx.compose.runtime.CompositionLocalProvider(com.diaryofad.app.ui.theme.LocalReduceMotion provides reduce) {
            DiaryTheme(dark) {
                val app: AppViewModel = viewModel(factory = factory { AppViewModel(container) })
                val home: HomeViewModel = viewModel(factory = factory { HomeViewModel(container) })
                val signedIn by app.signedIn.collectAsStateWithLifecycle()
                val ctx = LocalContext.current
                val snack = remember { SnackbarHostState() }
                var showIntro by remember { mutableStateOf(!introShown) }

                val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
                    app.onConsentResult(it.data)
                }
                LaunchedEffect(Unit) {
                    app.consentRequests.collect { consent.launch(IntentSenderRequest.Builder(it).build()) }
                }
                LaunchedEffect(Unit) { app.messages.collect { snack.showSnackbar(it) } }

                // route: "home", "settings" or "note:<id>"
                var route by rememberSaveable { mutableStateOf("home") }
                LaunchedEffect(locked) { if (locked) route = "home" }
                LaunchedEffect(openNote) {
                    openNote?.let { route = "note:$it"; openNote = null }
                }
                BackHandler(enabled = route == "settings") { route = "home" }

                val askNotif = {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                val exactSettings = {
                    if (Build.VERSION.SDK_INT >= 31) {
                        container.skipRelockOnce = true
                        ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")))
                    }
                }
                val notifSettings = {
                    container.skipRelockOnce = true
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                }

                Box {
                    AnimatedContent(
                        targetState = route,
                        transitionSpec = {
                            val toEditor = targetState.startsWith("note:")
                            val fromEditor = initialState.startsWith("note:")
                            when {
                                toEditor -> (fadeIn(tween(260)) + scaleIn(tween(320), initialScale = 0.9f)) togetherWith fadeOut(tween(160))
                                fromEditor -> fadeIn(tween(220)) togetherWith (fadeOut(tween(200)) + scaleOut(tween(240), targetScale = 1.06f))
                                targetState == "settings" -> (slideInHorizontally(tween(300)) { it / 3 } + fadeIn(tween(260))) togetherWith
                                    (slideOutHorizontally(tween(300)) { -it / 5 } + fadeOut(tween(200)))
                                else -> (slideInHorizontally(tween(300)) { -it / 5 } + fadeIn(tween(260))) togetherWith
                                    (slideOutHorizontally(tween(300)) { it / 3 } + fadeOut(tween(200)))
                            }
                        },
                        label = "route",
                    ) { r ->
                        when {
                            r == "settings" -> SettingsScreen(
                                vm = app, onBack = { route = "home" },
                                onOpenExactAlarmSettings = exactSettings, onOpenNotificationSettings = notifSettings,
                            )
                            r.startsWith("note:") -> {
                                val id = r.removePrefix("note:")
                                val editor: EditorViewModel = viewModel(key = id, factory = factory { EditorViewModel(container, id) })
                                EditorScreen(editor, onBack = { route = "home" }, onNeedNotificationPermission = askNotif)
                            }
                            else -> HomeScreen(
                                vm = home, signedIn = signedIn,
                                onOpenNote = { route = "note:$it" },
                                onNewNote = { route = "note:${home.newNoteId()}" },
                                onSettings = { route = "settings" },
                                onNeedNotificationPermission = askNotif,
                                onOpenExactAlarmSettings = exactSettings,
                            )
                        }
                    }
                    SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))

                    if (locked) LockScreen(container.lock, onUnlocked = { locked = false })
                    if (showIntro) IntroOverlay(onDone = { introShown = true; showIntro = false })
                }
            }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        backgroundedAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        val c = container
        val skip = c.skipRelockOnce
        c.skipRelockOnce = false
        if (c.lock.enabled.value && backgroundedAt != 0L && !skip &&
            SystemClock.elapsedRealtime() - backgroundedAt > RELOCK_AFTER_MS
        ) locked = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(ReminderScheduler.EXTRA_NOTE)?.let { openNote = it }
    }

    companion object {
        private const val RELOCK_AFTER_MS = 30_000L
        private var introShown = false
    }
}
