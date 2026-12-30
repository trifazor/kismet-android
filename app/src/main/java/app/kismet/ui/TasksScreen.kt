package app.kismet.ui
import androidx.compose.ui.unit.sp

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kismet.core.Entry
import app.kismet.core.Slot
import app.kismet.core.toLocalDateTime
import java.time.LocalDate

private enum class Filter(val label: String) { PLANNED("Planned"), SOMEDAY("Someday"), DONE("Done") }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TasksScreen(vm: AppViewModel, padding: PaddingValues) {
    val entries = vm.entries.collectAsStateWithLifecycle().value ?: return
    val now by vm.now.collectAsStateWithLifecycle()
    val today = now.toLocalDate()
    var filter by rememberSaveable { mutableStateOf(Filter.PLANNED) }
    var query by rememberSaveable { mutableStateOf("") }

    fun slot(e: Entry) = Slot(if (e.item.done) e.item.doneAt!!.toLocalDateTime().toLocalDate() else e.item.date ?: today, e.item.title, e.item.minute, e.item.duration, e)
    // Searching looks everywhere, whatever the filter says.
    val groups: List<Pair<String, List<Slot>>> = if (query.isNotBlank()) {
        val hits = entries.filter { e -> e.item.title.contains(query.trim(), true) || e.item.notes.contains(query.trim(), true) || e.steps.any { it.title.contains(query.trim(), true) } }
        listOf((if (hits.size == 1) "1 match" else "${hits.size} matches") to hits.sortedWith(compareBy({ it.item.done }, { it.item.day ?: Long.MAX_VALUE })).map(::slot))
    } else when (filter) {
        Filter.PLANNED -> {
            fun bucket(d: LocalDate) = when {
                d < today -> 0
                d == today -> 1
                d == today.plusDays(1) -> 2
                d < today.plusDays(7) -> 3
                else -> 4
            }
            val names = listOf("Slipped", "Today", "Tomorrow", "This week", "Later")
            entries.filter { !it.item.event && !it.item.done && it.item.date != null }.sortedWith(compareBy({ it.item.day }, { it.item.minute ?: -1 }))
                .groupBy { bucket(it.item.date!!) }.toSortedMap().map { (b, list) -> names[b] to list.map(::slot) }
        }
        Filter.SOMEDAY -> listOf("No date yet" to entries.filter { !it.item.done && it.item.day == null }.sortedWith(compareByDescending<Entry> { it.item.priority }.thenByDescending { it.item.createdAt }).map(::slot))
        Filter.DONE -> entries.filter { it.item.done }.sortedByDescending { it.item.doneAt }.take(200).map(::slot).groupBy { it.date }.map { (d, list) -> app.kismet.core.formatDay(d, today) to list }
    }.filter { it.second.isNotEmpty() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        item(key = "header") { Text("Tasks", Modifier.padding(start = 8.dp, top = 24.dp, bottom = 16.dp), fontFamily = Hand, fontSize = 48.sp) }
        item(key = "search") {
            TextField(
                query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search everything") }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear search") } },
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            )
        }
        if (query.isBlank()) item(key = "filter") { Choice(Filter.entries, filter, { filter = it }, { it.label }, Modifier.fillMaxWidth().padding(top = 12.dp)) }
        groups.forEach { (title, slots) ->
            item(key = "t$title") { SectionTitle(title, Modifier.animateItem()) }
            slotGroup(slots, now, vm, title, showDate = query.isNotBlank() || title in listOf("Slipped", "This week", "Later")) { }
        }
        if (groups.isEmpty()) item(key = "empty") {
            Text(
                when {
                    query.isNotBlank() -> "Nothing matches “${query.trim()}”."
                    filter == Filter.PLANNED -> "Nothing planned."
                    filter == Filter.SOMEDAY -> "Nothing waiting."
                    else -> "Nothing finished yet."
                },
                Modifier.fillMaxWidth().padding(top = 64.dp, start = 24.dp, end = 24.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }
}
