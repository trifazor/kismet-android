package app.kismet.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kismet.core.Entry
import app.kismet.core.Move
import app.kismet.core.formatDay
import app.kismet.core.formatMinute
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanSheet(state: PlanState, entries: List<Entry>, onApply: (List<Move>) -> Unit, onClose: () -> Unit, onWish: ((String) -> Unit)? = null) {
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { PlanContent(state, entries, onApply, onClose, onWish) }
}

/** Shows a plan before it touches anything. Shared by the app and the floating capture panel. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlanContent(state: PlanState, entries: List<Entry>, onApply: (List<Move>) -> Unit, onClose: () -> Unit, onWish: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val mode = when (state) { is PlanState.Working -> state.mode; is PlanState.Ready -> state.plan.mode }
    Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        Text(mode.title, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.headlineMediumEmphasized)
        AnimatedContent(state, label = "plan") { s ->
            when (s) {
                is PlanState.Working -> Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Face(92.dp, restless = true)
                                    }
                is PlanState.Ready -> Column {
                    val plan = s.plan
                    var skipped by remember(plan) { mutableStateOf(emptySet<Long>()) }
                    val byId = remember(entries) { entries.associateBy { it.item.id } }
                    val moves = plan.moves.filter { it.id in byId }.sortedWith(compareBy({ it.day ?: Long.MAX_VALUE }, { it.minute ?: -1 }))
                    Text(
                        if (moves.isEmpty()) if (mode == app.kismet.core.PlanMode.SMART) "Everything already has its time." else "Nothing needs to move." else plan.note ?: mode.explain,
                        Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 16.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        itemsIndexed(moves, key = { _, m -> m.id }) { i, move ->
                            val item = byId.getValue(move.id).item
                            val on = move.id !in skipped
                            val toggle = { skipped = if (on) skipped + move.id else skipped - move.id }
                            Surface(Modifier.fillMaxWidth().clip(groupShape(i, moves.size)).clickable(onClick = toggle), color = Color.Transparent) {
                                Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(on, { toggle() })
                                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                                        Text(item.title + when (move.priority ?: item.priority) { 2 -> " !!"; 1 -> " !"; else -> "" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (move.reason.isNotBlank()) Text(move.reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                    }
                                    Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
                                        Text(formatDay(LocalDate.ofEpochDay(move.day), today), style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
                                        move.minute?.let { Text("${formatMinute(context, it)} · ${app.kismet.core.formatDuration(move.minutes ?: item.duration)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                                    }
                                }
                            }
                        }
                    }
                    if (onWish != null) {
                        var wish by remember(plan) { mutableStateOf("") }
                        val send = { if (wish.isNotBlank()) onWish(wish.trim()) }
                        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            PlainField(wish, { wish = it }, if (moves.isEmpty()) "what do you want to get done?" else "change it…", MaterialTheme.typography.titleMedium, Modifier.weight(1f), onDone = send)
                            if (wish.isNotBlank()) TextButton(send) { Text("go") }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClose, ButtonDefaults.shapes()) { Text(if (moves.isEmpty()) "Close" else "Not now") }
                        val chosen = moves.filter { it.id !in skipped }
                        if (moves.isNotEmpty()) Button({ onApply(chosen) }, ButtonDefaults.shapes(), Modifier.padding(start = 8.dp), enabled = chosen.isNotEmpty()) {
                            Text(if (chosen.size == moves.size) "Do it" else "Do these ${chosen.size}")
                        }
                    }
                }
            }
        }
    }
}
