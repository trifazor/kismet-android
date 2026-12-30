package app.kismet.ui
import androidx.compose.ui.unit.sp

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kismet.ai.AiException
import app.kismet.core.Item
import app.kismet.core.Repeat
import app.kismet.core.Step
import app.kismet.core.formatDay
import app.kismet.core.formatDuration
import app.kismet.core.formatMinute
import java.time.LocalDate
import kotlinx.coroutines.launch

fun remindLabel(minutes: Int?): String = when (minutes) {
    null -> "None"
    0 -> "At the start"
    1440 -> "1 day before"
    else -> "${formatDuration(minutes)} before"
}

/** Closing the sheet saves, so nothing typed here is ever lost. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun EditorSheet(vm: AppViewModel, original: Draft) {
    var item by remember { mutableStateOf(original.item) }
    var steps by remember { mutableStateOf(original.steps) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var pickDeadline by remember { mutableStateOf(false) }
    var newProject by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val hasKey by vm.prefs.hasKey.collectAsStateWithLifecycle()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val today = LocalDate.now()
    val isNew = original.item.id == 0L

    fun close(save: Boolean) {
        val changed = item != original.item || steps != original.steps
        if (save && item.title.isNotBlank() && changed) {
            val i = item
            val s = steps
            vm.edit(if (isNew) "Added" else "Saved") { save(i, s) }
        }
        scope.launch { sheet.hide() }.invokeOnCompletion { vm.draft.value = null }
    }

    fun ai(block: suspend () -> Unit) {
        if (!hasKey) { Toast.makeText(context, "Add your Mistral API key in Settings first.", Toast.LENGTH_LONG).show(); return }
        busy = true
        scope.launch {
            try { block() } catch (e: AiException) { Toast.makeText(context, e.message, Toast.LENGTH_LONG).show() } finally { busy = false }
        }
    }

    ModalBottomSheet({ close(save = true) }, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (isNew && item.title.isEmpty()) runCatching { focus.requestFocus() } }
            PlainField(item.title, { item = item.copy(title = it) }, if (item.event) "Event name" else "What needs doing?", MaterialTheme.typography.headlineSmall.copy(fontFamily = Hand, fontSize = 30.sp), Modifier.padding(horizontal = 8.dp).focusRequester(focus))
            PlainField(item.notes, { item = item.copy(notes = it) }, "Notes", MaterialTheme.typography.bodyLarge, Modifier.padding(horizontal = 8.dp, vertical = 12.dp), singleParagraph = false)
            Choice(listOf(false, true), item.event, { e ->
                item = item.copy(event = e, day = if (e) item.day ?: today.toEpochDay() else item.day, duration = if (e && item.duration == 30) 60 else item.duration)
            }, { if (it) "Event" else "Task" }, Modifier.fillMaxWidth())

            Spacer(Modifier.size(12.dp))
            val projects = LocalProjects.current
            val rows = buildList<@Composable (Shape) -> Unit> {
                add { shape ->
                    // -1 stands for "make a new one".
                    MenuSetting(Icons.Rounded.Tag, "Project", item.project?.let { projects[it]?.name } ?: "None", shape, listOf<Long?>(null) + projects.values.sortedBy { it.name.lowercase() }.map { it.id } + -1L, { id -> if (id == null) "None" else projects[id]?.name ?: "New project…" }) { if (it == -1L) newProject = true else item = item.copy(project = it) }
                }
                add { shape ->
                    Setting(Icons.Rounded.CalendarToday, "Date", item.date?.let { formatDay(it, today) } ?: "Someday", shape, { pickDate = true }, onClear = if (item.day != null && !item.event) ({ item = item.copy(day = null, minute = null, repeat = Repeat.NONE, remind = null) }) else null)
                }
                add { shape ->
                    Setting(Icons.Rounded.Schedule, "Time", item.minute?.let { formatMinute(context, it) } ?: if (item.event) "All day" else "Any time", shape, { pickTime = true }, onClear = if (item.minute != null) ({ item = item.copy(minute = null, remind = null) }) else null)
                }
                if (item.minute != null || !item.event) add { shape ->
                    MenuSetting(Icons.Rounded.Timelapse, "Length", formatDuration(item.duration), shape, listOf(5, 10, 15, 30, 45, 60, 90, 120, 180, 240, 480), ::formatDuration) { item = item.copy(duration = it) }
                }
                if (item.minute != null) add { shape ->
                    MenuSetting(Icons.Rounded.Notifications, "Reminder", remindLabel(item.remind), shape, listOf(null, 0, 5, 10, 15, 30, 60, 120, 1440), ::remindLabel) { item = item.copy(remind = it) }
                }
                if (item.day != null) add { shape ->
                    MenuSetting(Icons.Rounded.Repeat, "Repeat", item.repeat.label, shape, Repeat.entries, { it.label }) { item = item.copy(repeat = it) }
                }
                if (!item.event) {
                    add { shape ->
                        MenuSetting(Icons.Rounded.Flag, "Priority", listOf("Normal", "Important", "Urgent")[item.priority], shape, listOf(0, 1, 2), { listOf("Normal", "Important", "Urgent")[it] }) { item = item.copy(priority = it) }
                    }
                    add { shape ->
                        Setting(Icons.Rounded.EventBusy, "Deadline", item.deadlineDate?.let { formatDay(it, today) } ?: "None", shape, { pickDeadline = true }, onClear = if (item.deadline != null) ({ item = item.copy(deadline = null) }) else null)
                    }
                    add { shape ->
                        SettingFrame(Icons.Rounded.SwapHoriz, "kismet may move it", shape, { item = item.copy(flexible = !item.flexible) }) { Switch(item.flexible, { item = item.copy(flexible = it) }) }
                    }
                }
            }
            rows.forEachIndexed { i, row -> row(groupShape(i, rows.size)); Spacer(Modifier.size(3.dp)) }

            if (!item.event) {
                SectionTitle("Steps")
                Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) {
                    steps.forEachIndexed { i, step ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DoneToggle(step.done, step.title, { steps = steps.toMutableList().also { it[i] = step.copy(done = !step.done) } }, mark = 22.dp)
                            PlainField(step.title, { t -> steps = steps.toMutableList().also { it[i] = step.copy(title = t) } }, "Step", MaterialTheme.typography.bodyLarge, Modifier.weight(1f))
                            IconButton({ steps = steps.toMutableList().also { it.removeAt(i) } }) { Icon(Icons.Rounded.Close, "Remove step", Modifier.size(20.dp)) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable { steps = steps + Step(title = "") }.heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary)
                        Text("Add step", Modifier.padding(start = 14.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    }
                }
                AnimatedVisibility(item.title.isNotBlank()) {
                    if (busy) Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        LoadingIndicator()
                        Text("Making it smaller…", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                    } else Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton({
                            ai { val made = vm.assistant.breakDown(item.title, item.notes, item.duration); steps = steps.filter { it.done } + made.map { Step(title = it) } }
                        }, ButtonDefaults.shapes(), Modifier.weight(1f)) {
                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp)); Text("Break down", Modifier.padding(start = 8.dp), maxLines = 1)
                        }
                        FilledTonalButton({
                            ai {
                                val small = vm.assistant.shrink(item.title, item.notes, item.duration)
                                val rest = small.later.ifBlank { null }?.let { "Left out: $it" }
                                item = item.copy(title = small.title, duration = small.minutes, notes = listOfNotNull(item.notes.ifBlank { null }, "Was: ${item.title}", rest).joinToString("\n"))
                            }
                        }, ButtonDefaults.shapes(), Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Compress, null, Modifier.size(18.dp)); Text("Shrink", Modifier.padding(start = 8.dp), maxLines = 1)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isNew) TextButton({ vm.edit("Deleted") { delete(original.item.id) }; close(save = false) }, shapes = ButtonDefaults.shapes(), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp)); Text("Delete", Modifier.padding(start = 8.dp))
                }
                Spacer(Modifier.weight(1f))
                Button({ close(save = true) }, ButtonDefaults.shapes(), enabled = item.title.isNotBlank()) { Text(if (isNew) "Add" else "Save") }
            }
        }
    }

    if (newProject) NameDialog("", { newProject = false }) { name -> scope.launch { vm.projectNamed(name)?.let { item = item.copy(project = it) } } }
    if (pickDate) DateDialog(item.date ?: today, { pickDate = false }) { item = item.copy(day = it.toEpochDay()) }
    if (pickDeadline) DateDialog(item.deadlineDate ?: item.date ?: today, { pickDeadline = false }) { item = item.copy(deadline = it.toEpochDay()) }
    if (pickTime) TimeDialog(item.minute ?: (9 * 60), { pickTime = false }) {
        val fresh = item.minute == null
        item = item.copy(minute = it, day = item.day ?: today.toEpochDay(), remind = if (fresh && item.remind == null) (if (item.event) vm.prefs.settings.value.eventLead else 0) else item.remind)
    }
}

@Composable
fun PlainField(value: String, onChange: (String) -> Unit, hint: String, style: TextStyle, modifier: Modifier = Modifier, singleParagraph: Boolean = true, onDone: (() -> Unit)? = null) {
    BasicTextField(
        value, { onChange(if (singleParagraph) it.replace("\n", "") else it) }, modifier.fillMaxWidth(),
        textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = if (singleParagraph) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() ?: defaultKeyboardAction(ImeAction.Done) }),
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)); inner() } },
    )
}

@Composable
fun SettingFrame(icon: ImageVector?, title: String, shape: Shape, onClick: (() -> Unit)?, about: String? = null, trailing: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth().clip(shape).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier), shape, MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.heightIn(min = 56.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(16.dp)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (about != null) Text(about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun Setting(icon: ImageVector?, title: String, value: String, shape: Shape, onClick: () -> Unit, about: String? = null, onClear: (() -> Unit)? = null) {
    SettingFrame(icon, title, shape, onClick, about) {
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
        if (onClear != null) IconButton(onClear, Modifier.size(40.dp)) { Icon(Icons.Rounded.Close, "Clear ${title.lowercase()}", Modifier.size(18.dp)) }
    }
}

@Composable
fun <T> MenuSetting(icon: ImageVector?, title: String, value: String, shape: Shape, options: List<T>, label: (T) -> String, about: String? = null, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingFrame(icon, title, shape, { open = true }, about) {
        Box {
            Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
            DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
                options.forEach { o -> DropdownMenuItem({ Text(label(o)) }, { open = false; onPick(o) }) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(initial: LocalDate, onClose: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.toEpochDay() * 86_400_000L)
    DatePickerDialog(onClose, { TextButton({ state.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(Math.floorDiv(it, 86_400_000L))) }; onClose() }) { Text("OK") } }, dismissButton = { TextButton(onClose) { Text("Cancel") } }) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(initial: Int, onClose: () -> Unit, onPick: (Int) -> Unit) {
    val state = rememberTimePickerState(initial / 60 % 24, initial % 60, android.text.format.DateFormat.is24HourFormat(LocalContext.current))
    TimePickerDialog(onClose, { TextButton({ onPick(state.hour * 60 + state.minute); onClose() }) { Text("OK") } }, { TimePickerDialogDefaults.Title(androidx.compose.material3.TimePickerDisplayMode.Picker) }, dismissButton = { TextButton(onClose) { Text("Cancel") } }) { TimePicker(state) }
}
