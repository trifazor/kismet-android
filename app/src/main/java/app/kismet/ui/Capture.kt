package app.kismet.ui
import androidx.compose.ui.unit.sp

import android.Manifest
import android.app.Application
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.kismet.ai.AiException
import app.kismet.ai.Outcome
import app.kismet.ai.Recorder
import app.kismet.core.Entry
import app.kismet.core.Item
import app.kismet.core.Move
import app.kismet.core.PlanMode
import app.kismet.core.QuickParse
import app.kismet.core.Repeat
import app.kismet.core.Slot
import app.kismet.core.Voice
import app.kismet.core.formatDay
import app.kismet.core.formatDuration
import app.kismet.core.formatMinute
import app.kismet.kismet
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

sealed interface Capture {
    data object Typing : Capture
    data object Listening : Capture
    data class Thinking(val said: String?) : Capture
    data class Finished(val outcome: Outcome, val touched: List<Entry>, val undone: Boolean = false) : Capture
    data class Planning(val state: PlanState) : Capture
    data class Failed(val message: String, val needsKey: Boolean = false) : Capture
}

class CaptureViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.kismet
    private val recorder = Recorder(application)
    private var job: Job? = null
    val state = MutableStateFlow<Capture>(Capture.Typing)
    val text = MutableStateFlow("")
    val voice = MutableStateFlow(Voice())
    val wantsVoice = MutableStateFlow(false)
    val entries = MutableStateFlow<List<Entry>>(emptyList())
    val hasKey = app.prefs.hasKey
    /** Where the new thing goes when the text doesn't say. */
    private var place: Place? = null
    /** What was just said and done, so a follow-up can refer to it. */
    private var previous: String? = null
    private var recording = false
    @Volatile private var holding = false
    /** Whether the recording about to start belongs to the volume button, even if that was let go already. */
    private var pushed = false

    fun start(shared: String, place: Place?, voice: Boolean) {
        job?.cancel()
        this.place = place
        previous = null
        text.value = shared
        state.value = if (voice) Capture.Listening else Capture.Typing
        if (voice) speak()
    }

    fun speak() {
        if (!hasKey.value) state.value = Capture.Failed("Voice needs a Mistral API key. You can still type.", needsKey = true)
        else wantsVoice.value = true
    }

    fun micDenied() { state.value = Capture.Failed("kismet can't hear you without the microphone permission. You can still type.") }
    fun type() { job?.cancel(); state.value = Capture.Typing }

    /** Push to talk: records from [press] until [release], however long the pauses are. */
    fun press() { holding = true; pushed = true; start("", null, voice = true) }
    fun release() { holding = false }
    /** The permission question interrupts the hold, so what follows is an ordinary recording. */
    fun letGo() { holding = false; pushed = false }

    fun preview(input: String): Item {
        val item = QuickParse.parse(QuickParse.splitProject(input).first, LocalDateTime.now(), app.prefs.settings.value.eventLead).copy(project = place?.project)
        if (item.day != null || item.title.isBlank()) return item
        val at = place ?: return if (item.deadline == null) item.copy(day = LocalDate.now().toEpochDay()) else item
        return item.copy(day = at.day?.toEpochDay(), minute = at.minute, remind = if (at.minute != null) 0 else null)
    }

    fun addTyped(done: () -> Unit) {
        val item = preview(text.value)
        if (item.title.isBlank()) return
        viewModelScope.launch { app.repo.edit { save(QuickParse.splitProject(text.value).second?.let { item.copy(project = project(it)) } ?: item) }; done() }
    }

    fun listen() {
        job?.cancel()
        state.value = Capture.Listening
        job = viewModelScope.launch {
            val held = pushed
            pushed = false
            recording = true
            val file = try { recorder.record(if (held) ({ holding }) else null) { voice.value = it } } finally { recording = false; voice.value = Voice() }
            if (file == null) { state.value = Capture.Failed("I didn't hear anything. Try again closer to the phone."); return@launch }
            state.value = Capture.Thinking(null)
            guarded {
                val said = try { app.mistral.transcribe(file) } finally { file.delete() }
                if (said.isBlank()) throw AiException("I couldn't make out any words. Try again.")
                run(said)
            }
        }
    }

    /** Ends the recording and sends it. */
    fun finishListening() = recorder.stop()

    fun stopListening() { holding = false; if (recording) type() }

    fun ask() {
        val request = text.value.trim()
        if (request.isEmpty()) return
        if (!hasKey.value) { state.value = Capture.Failed("Asking kismet needs a Mistral API key. “Add” works without one.", needsKey = true); return }
        job?.cancel()
        job = viewModelScope.launch { guarded { run(request) } }
    }

    private suspend fun run(request: String) {
        state.value = Capture.Thinking(request)
        val outcome = app.assistant.command(request, previous)
        text.value = ""
        if (outcome.plan != null) {
            state.value = Capture.Planning(PlanState.Working(outcome.plan))
            val plan = app.assistant.plan(outcome.plan, request)
            entries.value = app.repo.all()
            state.value = Capture.Planning(PlanState.Ready(plan))
        } else {
            val touched = outcome.touched.mapNotNull { app.repo.get(it) }
            previous = "User: $request\nYou: ${outcome.reply}\nItems you touched: ${touched.joinToString { "id ${it.item.id} ${it.item.title}" }.ifEmpty { "none" }}"
            state.value = Capture.Finished(outcome, touched)
        }
    }

    fun replan(mode: PlanMode, wish: String) {
        state.value = Capture.Planning(PlanState.Working(mode))
        job?.cancel()
        job = viewModelScope.launch { val plan = app.assistant.plan(mode, wish); entries.value = app.repo.all(); state.value = Capture.Planning(PlanState.Ready(plan)) }
    }

    /** Sends [request] right away, without the typing step. */
    fun askNow(request: String) { start(request, null, voice = false); ask() }

    private suspend fun guarded(block: suspend () -> Unit) {
        try { block() } catch (e: AiException) { state.value = Capture.Failed(e.message, needsKey = e.code == 401) }
    }

    fun apply(moves: List<Move>, done: () -> Unit) { viewModelScope.launch { app.repo.edit { apply(moves) }; done() } }

    fun undo(finished: Capture.Finished) {
        viewModelScope.launch { app.repo.undo(finished.outcome.change); state.value = finished.copy(undone = true, touched = emptyList()) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CapturePanel(vm: CaptureViewModel, onClose: () -> Unit, onOpenSettings: () -> Unit, onOpenItem: (Long) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    AnimatedContent(state, contentKey = { it::class }, label = "capture") { s ->
        when (s) {
            Capture.Typing -> Typing(vm, onClose)
            Capture.Listening -> Listening(vm)
            is Capture.Thinking -> Centered {
                Face(110.dp, restless = true)
                if (s.said != null) Text("“${s.said}”", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            }
            is Capture.Planning -> { val entries by vm.entries.collectAsStateWithLifecycle(); PlanContent(s.state, entries, { vm.apply(it, onClose) }, onClose, (s.state as? PlanState.Ready)?.let { r -> { wish: String -> if (r.plan.moves.isEmpty()) vm.askNow(wish) else vm.replan(r.plan.mode, wish) } }) }
            is Capture.Finished -> Finished(vm, s, onClose, onOpenItem)
            is Capture.Failed -> Centered {
                Text(s.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(vm::type, ButtonDefaults.shapes()) { Text("Type instead") }
                    if (s.needsKey) Button(onOpenSettings, ButtonDefaults.shapes()) { Text("Open settings") } else Button(vm::speak, ButtonDefaults.shapes()) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min = 260.dp).padding(horizontal = 24.dp, vertical = 24.dp), Arrangement.Center, Alignment.CenterHorizontally) { content() }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Typing(vm: CaptureViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val text by vm.text.collectAsStateWithLifecycle()
    val item = remember(text) { vm.preview(text) }
    val today = LocalDate.now()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
        PlainField(text, { vm.text.value = it }, "what's up?", MaterialTheme.typography.headlineSmall.copy(fontFamily = Hand, fontSize = 30.sp), Modifier.focusRequester(focus).semantics { contentDescription = "New task" }, onDone = { if (vm.hasKey.value && QuickParse.isRequest(text)) { keyboard?.hide(); vm.ask() } else vm.addTyped(onClose) })
        FlowRow(Modifier.padding(top = 16.dp).heightIn(min = 36.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
            val timing = listOfNotNull(item.date?.let { formatDay(it, today) }, item.minute?.let { formatMinute(context, it) }).joinToString(" ")
            if (timing.isNotEmpty()) Tag(timing, true)
            (QuickParse.splitProject(text).second ?: item.project?.let { LocalProjects.current[it]?.name })?.let { Tag("#$it") }
            if (item.event) Tag("Event")
            if (item.minute != null || item.duration != 30) Tag(formatDuration(item.duration))
            if (item.repeat != Repeat.NONE) Tag(item.repeat.label)
            item.deadlineDate?.let { Tag("Due ${formatDay(it, today).replaceFirstChar(Char::lowercase)}") }
            if (item.priority > 0) Tag(if (item.priority == 2) "Urgent" else "Important")
            if (item.remind != null && item.remind > 0) Tag("Reminder ${remindLabel(item.remind)}")
        }
        val hasKey by vm.hasKey.collectAsStateWithLifecycle()
        val request = hasKey && remember(text) { QuickParse.isRequest(text) }
        val ask = { keyboard?.hide(); vm.ask() }
        val add = { vm.addTyped(onClose) }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            FilledTonalIconButton(vm::speak, IconButtonDefaults.shapes(), Modifier.size(48.dp)) { Icon(Icons.Rounded.Mic, "Speak instead") }
            Spacer(Modifier.weight(1f))
            if (text.isNotBlank()) TextButton(if (request) add else ask, ButtonDefaults.shapes()) { Text(if (request) "just write it down" else "ask kismet") }
            Button(if (request) ask else add, ButtonDefaults.shapes(), Modifier.heightIn(min = 48.dp), enabled = item.title.isNotBlank()) { Text(if (request) "Ask kismet" else "Add") }
        }
    }
}

@Composable
private fun Tag(text: String, strong: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = if (strong) scheme.primaryContainer else scheme.surfaceContainerHighest, contentColor = if (strong) scheme.onPrimaryContainer else scheme.onSurface) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
    }
}

/** The drawn face speaks along, in front of a picture of the voice. Tap it to send right away. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Listening(vm: CaptureViewModel) {
    val speaking = rememberSpeaking(vm.voice)
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().height(230.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Send") { vm.finishListening() }.semantics { contentDescription = "Listening. Tap to send." },
            contentAlignment = Alignment.Center,
        ) {
            VoicePrint(speaking, Modifier.fillMaxSize())
            Face(170.dp, speaking = speaking)
        }
        TextButton(vm::type, ButtonDefaults.shapes(), Modifier.padding(top = 8.dp)) { Text("Type instead") }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Finished(vm: CaptureViewModel, s: Capture.Finished, onClose: () -> Unit, onOpenItem: (Long) -> Unit) {
    val now = LocalDateTime.now()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        Text(if (s.undone) "Undone." else s.outcome.reply, Modifier.padding(horizontal = 8.dp).padding(bottom = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLargeEmphasized)
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(3.dp)) {
            s.touched.forEach { e ->
                SlotRow(Slot(e.item.date ?: now.toLocalDate(), e.item.title, e.item.minute, e.item.duration, e), now, { onOpenItem(e.item.id) }, {}, null, showDate = e.item.day != null)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            FilledTonalIconButton(vm::speak, IconButtonDefaults.shapes(), Modifier.size(48.dp)) { Icon(Icons.Rounded.Mic, "Say something else") }
            TextButton(vm::type, ButtonDefaults.shapes()) { Text("change it") }
            Spacer(Modifier.weight(1f))
            if (!s.outcome.change.isEmpty && !s.undone) TextButton({ vm.undo(s) }, ButtonDefaults.shapes()) { Text("Undo") }
            Button(onClose, ButtonDefaults.shapes()) { Text("Close", maxLines = 1, softWrap = false) }
        }
    }
}

/** Asks for the microphone when a recording is wanted, then starts it. */
@Composable
fun MicGate(vm: CaptureViewModel) {
    val context = LocalContext.current
    val wants by vm.wantsVoice.collectAsStateWithLifecycle()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) vm.listen() else vm.micDenied() }
    LaunchedEffect(wants) {
        if (!wants) return@LaunchedEffect
        vm.wantsVoice.value = false
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.listen()
        else { vm.letGo(); ask.launch(Manifest.permission.RECORD_AUDIO) }
    }
}

/**
 * The capture panel inside the app. It lives in the same window on purpose: a dialog would take the
 * key focus, and letting go of the volume button would never arrive.
 */
@Composable
fun CaptureOverlay(vm: CaptureViewModel, open: Boolean, onClose: () -> Unit, onOpenSettings: () -> Unit, onOpenItem: (Long) -> Unit) {
    val motion = MaterialTheme.motionScheme
    MicGate(vm)
    AnimatedVisibility(open, enter = fadeIn(motion.fastEffectsSpec()), exit = fadeOut(motion.fastEffectsSpec())) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = onClose))
    }
    AnimatedVisibility(open, enter = slideInVertically(motion.defaultSpatialSpec()) { it }, exit = slideOutVertically(motion.defaultEffectsSpec()) { it }) {
        BackHandler(onBack = onClose)
        Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.BottomCenter) {
            val ink = MaterialTheme.colorScheme.onSurface
            Box(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surface).pointerInput(Unit) { detectTapGestures { } }.drawBehind {
                    // The top edge is a pen line rather than a card.
                    val path = Path().apply { moveTo(0f, 4f); cubicTo(size.width * 0.3f, -7f, size.width * 0.6f, 13f, size.width, 1f) }
                    drawPath(path, ink, style = Stroke(1.8.dp.toPx()))
                }.navigationBarsPadding().padding(top = 26.dp),
            ) { CapturePanel(vm, onClose, onOpenSettings, onOpenItem) }
        }
    }
}
