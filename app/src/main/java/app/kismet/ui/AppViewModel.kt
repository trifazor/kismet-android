package app.kismet.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.kismet.core.DeviceEvent
import app.kismet.core.Entry
import app.kismet.core.Item
import app.kismet.core.Move
import app.kismet.core.PlanMode
import app.kismet.core.Step
import app.kismet.ai.Plan
import app.kismet.data.Change
import app.kismet.data.Repo
import app.kismet.kismet
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Tab { AGENDA, DAYS, TASKS, PROJECTS }

data class Jump(val day: LocalDate?, val count: Int)

data class Place(val day: LocalDate? = null, val minute: Int? = null, val project: Long? = null)

data class Snack(val text: String, val undo: Change?)

sealed interface PlanState {
    data class Working(val mode: PlanMode) : PlanState
    data class Ready(val plan: Plan) : PlanState
}

/** The item open in the editor. */
data class Draft(val item: Item, val steps: List<Step>)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.kismet
    val prefs = app.prefs
    val assistant = app.assistant

    val now: StateFlow<LocalDateTime> = flow {
        while (true) { emit(LocalDateTime.now()); delay(15_000) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), LocalDateTime.now())

    /** Null until the first load. */
    val entries: StateFlow<List<Entry>?> = app.repo.entries.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val projects: StateFlow<Map<Long, app.kismet.core.Project>> = app.repo.projects.map { all -> all.associateBy { it.id } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val month = MutableStateFlow(YearMonth.now())
    private val reload = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val device: StateFlow<List<DeviceEvent>> = combine(month, prefs.settings, reload) { m, _, _ -> m }
        .mapLatest { m ->
            val today = LocalDate.now()
            app.calendar.events(minOf(m.minusMonths(1).atDay(1), today), maxOf(m.plusMonths(2).atDay(1), today.plusDays(125)))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tab = MutableStateFlow(Tab.AGENDA)
    /** Where the agenda should scroll to. A null day means now. */
    val jump = MutableStateFlow(Jump(null, 0))
    /** The day and time drawn at a height on screen, so a double-tap can add right there. */
    var placeAt: (Float) -> Place? = { null }
    val draft = MutableStateFlow<Draft?>(null)
    val settingsOpen = MutableStateFlow(false)
    val plan = MutableStateFlow<PlanState?>(null)
    private var planJob: Job? = null

    private val _snacks = Channel<Snack>(Channel.BUFFERED)
    val snacks = _snacks.receiveAsFlow()

    fun resumed() { reload.value++ }
    fun say(text: String, undo: Change? = null) { _snacks.trySend(Snack(text, undo)) }

    fun edit(message: String?, block: suspend Repo.Edit.() -> Unit) {
        viewModelScope.launch {
            val change = app.repo.edit(block)
            if (message != null && !change.isEmpty) say(message, change)
        }
    }

    suspend fun projectNamed(name: String): Long? { var id: Long? = null; app.repo.edit { id = project(name) }; return id }

    fun undo(change: Change) { viewModelScope.launch { app.repo.undo(change) } }

    fun toggleDone(item: Item) = if (item.done) edit(null) { reopen(item.id) } else edit("Done: ${item.title}") { complete(item.id) }

    fun toTomorrow(item: Item) = edit("Moved to tomorrow") { move(item.id, LocalDate.now().plusDays(1).toEpochDay(), item.minute) }

    fun open(entry: Entry) { draft.value = Draft(entry.item, entry.orderedSteps) }
    fun openId(id: Long) { viewModelScope.launch { app.repo.get(id)?.let(::open) } }
    fun startNew(day: LocalDate?, minute: Int? = null) {
        draft.value = Draft(Item(title = "", day = day?.toEpochDay(), minute = minute, remind = if (minute != null) 0 else null), emptyList())
    }

    fun goTo(day: LocalDate?) {
        tab.value = Tab.AGENDA
        jump.value = Jump(day?.takeIf { it != LocalDate.now() }, jump.value.count + 1)
    }

    fun requestPlan(mode: PlanMode, wish: String? = null) {
        planJob?.cancel()
        plan.value = PlanState.Working(mode)
        planJob = viewModelScope.launch { plan.value = PlanState.Ready(assistant.plan(mode, wish)) }
    }

    /** True while the wand is at work. */
    val waving = MutableStateFlow(false)

    /** Gives loose tasks a time and a length in what is left of today, right away. Undo takes it back. */
    fun fillToday() {
        if (waving.value) return
        waving.value = true
        viewModelScope.launch {
            try {
                val moves = assistant.plan(PlanMode.FILL_DAY).moves
                if (moves.isEmpty()) say("No room left today")
                else edit(if (moves.size == 1) "Scheduled 1 task" else "Scheduled ${moves.size} tasks") { apply(moves) }
            } finally { waving.value = false }
        }
    }

    fun closePlan() { planJob?.cancel(); plan.value = null }

    fun applyPlan(moves: List<Move>) {
        closePlan()
        edit(if (moves.size == 1) "Planned 1 task" else "Planned ${moves.size} tasks") { apply(moves) }
    }
}
