package app.kismet.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kismet.core.*
import java.time.LocalDate
import kotlin.math.sin

val LocalProjects = compositionLocalOf<Map<Long, Project>> { emptyMap() }

private val LightPens = listOf(0xFF2B5FA8, 0xFF2F7548, 0xFF8A4B9C, 0xFF9A5B00, 0xFF0F7078, 0xFFAD3A6B).map(::Color)
private val DarkPens = listOf(0xFF93BDF5, 0xFF8FD3A4, 0xFFD9A5E8, 0xFFF0BE6B, 0xFF7FD0D6, 0xFFF59DBF).map(::Color)

/** Every project has its own pen. */
@Composable
fun penOf(project: Project): Color = (if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) DarkPens else LightPens).let { it[project.color.mod(it.size)] }

@Composable
fun ProjectName(id: Long?, modifier: Modifier = Modifier) {
    val project = id?.let { LocalProjects.current[it] } ?: return
    Text("#${project.name}", modifier, fontFamily = Hand, fontSize = 19.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = penOf(project), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** What the tasks add up to. A project has no time and can't be ticked off; its tasks can. */
@Composable
fun ProjectsScreen(vm: AppViewModel, padding: PaddingValues, onAdd: (Project) -> Unit) {
    val entries = vm.entries.collectAsStateWithLifecycle().value ?: return
    val now by vm.now.collectAsStateWithLifecycle()
    val today = now.toLocalDate()
    val projects = LocalProjects.current.values.sortedBy { it.name.lowercase() }
    var open by rememberSaveable { mutableLongStateOf(0L) }
    var naming by remember { mutableStateOf<Project?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        item(key = "header") { Text("Projects", Modifier.padding(start = 8.dp, top = 24.dp, bottom = 12.dp), fontFamily = Hand, fontSize = 48.sp) }
        projects.forEach { p ->
            val mine = entries.filter { it.item.project == p.id }
            val left = mine.filter { !it.item.done }.sortedWith(compareBy({ it.item.day ?: Long.MAX_VALUE }, { it.item.minute ?: -1 }))
            item(key = "p${p.id}") { ProjectRow(p, mine.size - left.size, mine.size, Modifier.animateItem()) { open = if (open == p.id) 0 else p.id } }
            if (open == p.id) {
                slotGroup(left.map { Slot(it.item.date ?: LocalDate.MAX, it.item.title, it.item.minute, it.item.duration, it) }, now, vm, "p${p.id}", showDate = true) { }
                item(key = "tools${p.id}") {
                    Row(Modifier.animateItem().padding(start = 40.dp, bottom = 12.dp)) {
                        TextButton({ onAdd(p) }) { Text("add a task") }
                        TextButton({ naming = p }) { Text("rename") }
                        TextButton({ vm.edit("Removed ${p.name}. Its tasks are still here.") { deleteProject(p.id) } }) { Text("remove") }
                    }
                }
            }
        }
        item(key = "new") { TextButton({ naming = Project(name = "") }, Modifier.padding(top = 8.dp)) { Text("+ new project", fontSize = 26.sp) } }
    }
    naming?.let { p -> NameDialog(p.name, { naming = null }) { name -> vm.edit(null) { if (p.id == 0L) project(name) else renameProject(p.id, name) } } }
}

@Composable
private fun ProjectRow(p: Project, done: Int, all: Int, modifier: Modifier, onClick: () -> Unit) {
    val pen = penOf(p)
    val faint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    Column(modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 12.dp)) {
        Row {
            Text(p.name, Modifier.weight(1f).alignByBaseline(), fontFamily = Hand, fontSize = 36.sp, fontWeight = FontWeight.Bold, color = pen, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (all == 0) "empty" else if (done == all) "all done" else "${all - done} to do", Modifier.alignByBaseline(), fontFamily = Hand, fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            // A pen line that has been drawn as far as the project is done.
            fun line(to: Float, color: Color, width: Dp) {
                var last = Offset(0f, size.height / 2)
                for (i in 1..40) {
                    val x = size.width * to * i / 40
                    val next = Offset(x, size.height / 2 + sin(x / 38f + p.id) * 2.5f)
                    drawLine(color, last, next, width.toPx(), StrokeCap.Round); last = next
                }
            }
            line(1f, faint, 1.5.dp)
            if (done > 0) line(done / all.toFloat(), pen, 4.dp)
        }
    }
}

@Composable
fun NameDialog(initial: String, onClose: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val save = { if (name.isNotBlank()) { onName(name); onClose() } }
    AlertDialog(
        onClose, { TextButton(save, enabled = name.isNotBlank()) { Text("Save") } }, dismissButton = { TextButton(onClose) { Text("Cancel") } },
        title = { Text("Project") }, text = { PlainField(name, { name = it }, "name", MaterialTheme.typography.headlineSmall, Modifier.focusRequester(focus), onDone = save) },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
