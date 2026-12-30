package app.kismet
import app.kismet.ui.Hand
import androidx.compose.ui.unit.sp

import android.Manifest
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kismet.core.PlanMode
import app.kismet.core.Slot
import app.kismet.core.toMillis
import app.kismet.ui.AppViewModel
import app.kismet.ui.AgendaScreen
import app.kismet.ui.CaptureViewModel
import app.kismet.ui.DaysScreen
import android.media.AudioManager
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import app.kismet.ui.EditorSheet
import app.kismet.ui.KismetTheme
import app.kismet.ui.PlanSheet
import app.kismet.ui.SettingsScreen
import app.kismet.ui.Tab
import app.kismet.ui.TasksScreen
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val vm by viewModels<AppViewModel>()
    private val capture by viewModels<CaptureViewModel>()
    private val capturing = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) route(intent)
        setContent { KismetTheme { Surface(Modifier.fillMaxSize()) { val projects by vm.projects.collectAsStateWithLifecycle(); androidx.compose.runtime.CompositionLocalProvider(app.kismet.ui.LocalProjects provides projects) { App(vm, capture, capturing) } } } }
    }

    override fun onStop() {
        super.onStop()
        // Never keep the microphone open in the background.
        if (!isChangingConfigurations) capture.stopListening()
    }

    private var talking = false

    /** Hold volume down to talk and let go to send. A short press still turns the sound down. */
    @android.annotation.SuppressLint("RestrictedApi") // Activity.dispatchKeyEvent is public; only the androidx override is marked.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (!talking && event.repeatCount > 0) {
                talking = true
                window.decorView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                capture.press()
                capturing.value = true
            }
        } else if (event.action == KeyEvent.ACTION_UP) {
            if (talking) { talking = false; capture.release() }
            else if (!event.isCanceled) getSystemService(AudioManager::class.java).adjustSuggestedStreamVolume(AudioManager.ADJUST_LOWER, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI)
        }
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        route(intent)
    }

    private fun route(intent: Intent) {
        val screen = intent.getStringExtra("screen")
        if (screen != null) { vm.settingsOpen.value = screen == "settings"; vm.draft.value = null }
        when (screen) {
            "today" -> vm.goTo(null)
            "calendar" -> {
                val day = intent.getLongExtra("day", Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }?.let(LocalDate::ofEpochDay)
                if (day != null) vm.goTo(day) else vm.tab.value = Tab.DAYS
            }
            "plan" -> { vm.goTo(null); vm.requestPlan(PlanMode.SMART) }
        }
        intent.getLongExtra("item", 0).takeIf { it != 0L }?.let(vm::openId)
    }

    companion object {
        fun intent(context: Context, screen: String, item: Long = 0, day: Long = Long.MIN_VALUE): Intent =
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse("kismet://$screen/$item/$day"))
                .putExtra("screen", screen).putExtra("item", item).putExtra("day", day).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun open(context: Context, screen: String = "today", item: Long = 0): PendingIntent =
            PendingIntent.getActivity(context, 0, intent(context, screen, item), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun App(vm: AppViewModel, capture: CaptureViewModel, capturingState: MutableStateFlow<Boolean>) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val tab by vm.tab.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val settings by vm.settingsOpen.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val motion = MaterialTheme.motionScheme

    LifecycleResumeEffect(Unit) { vm.resumed(); onPauseOrDispose { } }
    LaunchedEffect(Unit) {
        vm.snacks.collect { s ->
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(s.text, if (s.undo != null) "Undo" else null, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) s.undo?.let(vm::undo)
        }
    }
    val openDevice: (Slot) -> Unit = { slot ->
        slot.device?.let { e ->
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id))
                        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, e.start.toMillis()).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, e.end.toMillis()),
                )
            }
        }
    }
    BackHandler(tab != Tab.AGENDA && !settings) { vm.goTo(null) }

    val capturing by capturingState.collectAsStateWithLifecycle()
    val openCapture = { voice: Boolean, place: app.kismet.ui.Place? -> capture.start("", place, voice); capturingState.value = true }
    app.kismet.ui.Compass(vm, openCapture) {
        val bars = WindowInsets.systemBars.asPaddingValues()
        val padding = PaddingValues(16.dp, bars.calculateTopPadding(), 16.dp, bars.calculateBottomPadding() + 52.dp)
        AnimatedContent(
            tab, label = "tab", contentAlignment = Alignment.TopCenter,
            transitionSpec = {
                val way = if (targetState > initialState) 1 else -1
                (slideInHorizontally(motion.defaultSpatialSpec()) { way * it / 5 } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                    (slideOutHorizontally(motion.defaultSpatialSpec()) { -way * it / 5 } + fadeOut(motion.fastEffectsSpec()))
            },
        ) { t ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 720.dp)) {
                    when (t) {
                        Tab.AGENDA -> AgendaScreen(vm, padding, openDevice) { SetupCard(vm) }
                        Tab.DAYS -> DaysScreen(vm, padding)
                        Tab.TASKS -> TasksScreen(vm, padding)
                        Tab.PROJECTS -> app.kismet.ui.ProjectsScreen(vm, padding) { openCapture(false, app.kismet.ui.Place(project = it.id)) }
                    }
                }
            }
        }

        // Rows fade out under the clock instead of running through it.
        val paper = MaterialTheme.colorScheme.surface
        Box(Modifier.fillMaxWidth().height(bars.calculateTopPadding() + 14.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(0.65f to paper, 1f to paper.copy(alpha = 0f))))

        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            SnackbarHost(snackbar) { Snackbar(it, shape = MaterialTheme.shapes.large, containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface, actionColor = MaterialTheme.colorScheme.surface) }
        }

        AnimatedVisibility(settings, enter = slideInHorizontally(motion.defaultSpatialSpec()) { it } + fadeIn(motion.defaultEffectsSpec()), exit = slideOutHorizontally(motion.defaultSpatialSpec()) { it } + fadeOut(motion.fastEffectsSpec())) {
            BackHandler { vm.settingsOpen.value = false }
            SettingsScreen(vm)
        }
    }

    val closeCapture = { capture.stopListening(); capture.type(); capturingState.value = false }
    app.kismet.ui.CaptureOverlay(capture, capturing, closeCapture, onOpenSettings = { closeCapture(); vm.settingsOpen.value = true }, onOpenItem = { closeCapture(); vm.openId(it) })

    draft?.let { d -> androidx.compose.runtime.key(d) { EditorSheet(vm, d) } }
    val hasKey by vm.prefs.hasKey.collectAsStateWithLifecycle()
    plan?.let { p ->
        PlanSheet(p, entries.orEmpty(), vm::applyPlan, vm::closePlan, (p as? app.kismet.ui.PlanState.Ready)?.takeIf { hasKey }?.let { r ->
            { wish: String ->
                // With nothing to plan, the words describe something new.
                if (r.plan.moves.isEmpty()) { vm.closePlan(); capture.askNow(wish); capturingState.value = true } else vm.requestPlan(r.plan.mode, wish)
            }
        })
    }
}

/** First steps, right where they matter. Goes away once handled. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SetupCard(vm: AppViewModel) {
    val app = androidx.compose.ui.platform.LocalContext.current.kismet
    var hidden by remember { mutableStateOf(vm.prefs.welcomed) }
    var notify by remember { mutableStateOf(app.notifier.allowed) }
    val hasKey by vm.prefs.hasKey.collectAsStateWithLifecycle()
    val settings by vm.prefs.settings.collectAsStateWithLifecycle()
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notify = it }
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> vm.prefs.update { it.copy(deviceCalendar = ok) } }
    if (hidden || (notify && hasKey && settings.deviceCalendar)) return
    Surface(Modifier.fillMaxWidth().padding(top = 20.dp), MaterialTheme.shapes.extraLarge, MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(20.dp)) {
            Text("Give it more oomph", fontFamily = Hand, fontSize = 30.sp)
            if (!notify) SetupRow("Reminders need notifications", "Allow") { if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }
            if (!settings.deviceCalendar) SetupRow("Show your phone's calendars", "Connect") { askCalendar.launch(Manifest.permission.READ_CALENDAR) }
            if (!hasKey) SetupRow("Voice and AI need a Mistral key", "Add key") { vm.settingsOpen.value = true }
            TextButton({ vm.prefs.welcomed = true; hidden = true }, Modifier.align(Alignment.End)) { Text("Hide this", color = MaterialTheme.colorScheme.onSurface) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SetupRow(text: String, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        FilledTonalButton(onClick, ButtonDefaults.shapes(), Modifier.padding(start = 12.dp)) { Text(action) }
    }
}
