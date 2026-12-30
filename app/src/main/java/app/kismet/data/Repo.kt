package app.kismet.data

import androidx.room.withTransaction
import app.kismet.core.Entry
import app.kismet.core.Item
import app.kismet.core.Move
import app.kismet.core.QuickParse
import app.kismet.core.Project
import app.kismet.core.Repeat
import app.kismet.core.Step
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** Everything needed to take an edit back. */
@Serializable
data class Change(val before: List<Entry>, val created: List<Long>, val oldProjects: List<Project> = emptyList(), val newProjects: List<Long> = emptyList()) {
    val isEmpty get() = before.isEmpty() && created.isEmpty() && oldProjects.isEmpty() && newProjects.isEmpty()
}

class Repo(private val db: Db, private val onChanged: suspend () -> Unit) {
    private val dao = db.items()
    val entries: Flow<List<Entry>> = dao.watch()

    val projects: Flow<List<Project>> = dao.watchProjects()
    suspend fun allProjects(): List<Project> = dao.projects()

    suspend fun all(): List<Entry> = dao.all()
    suspend fun get(id: Long): Entry? = dao.get(id)

    inner class Edit {
        private val before = LinkedHashMap<Long, Entry>()
        private val created = mutableListOf<Long>()
        internal fun change() = Change(before.values.toList(), created.toList(), oldProjects.values.toList(), newProjects.toList())
        private val oldProjects = LinkedHashMap<Long, Project>()
        private val newProjects = mutableListOf<Long>()

        /** The id of the project called [name], which is started if there is none yet. */
        suspend fun project(name: String): Long? {
            val clean = QuickParse.projectName(name).ifEmpty { return null }
            val all = dao.projects()
            return all.find { it.name.equals(clean, true) }?.id ?: dao.insertProject(Project(name = clean, color = (all.maxOfOrNull { it.color } ?: -1) + 1)).also { newProjects += it }
        }

        suspend fun renameProject(id: Long, name: String) {
            val old = dao.projects().find { it.id == id } ?: return
            oldProjects.putIfAbsent(id, old)
            dao.upsertProject(old.copy(name = name.trim().ifEmpty { return }))
        }

        /** The tasks stay; they just no longer belong anywhere. */
        suspend fun deleteProject(id: Long) {
            oldProjects.putIfAbsent(id, dao.projects().find { it.id == id } ?: return)
            dao.all().filter { it.item.project == id }.forEach { save(it.item.copy(project = null)) }
            dao.deleteProject(id)
        }

        suspend fun find(id: Long) = dao.get(id)

        /** Saves [item], and its steps too when [steps] is given. Returns the id. */
        suspend fun save(item: Item, steps: List<Step>? = null): Long {
            val old = if (item.id == 0L) null else dao.get(item.id)
            val ready = tidy(item, old?.item)
            val id = if (old == null) dao.insert(ready.copy(id = 0)).also { created += it } else {
                if (item.id !in created) before.putIfAbsent(old.item.id, old)
                dao.upsert(ready)
                item.id
            }
            if (steps != null) {
                dao.clearSteps(id)
                dao.insertSteps(steps.filter { it.title.isNotBlank() }.mapIndexed { i, s -> s.copy(id = 0, itemId = id, position = i) })
            }
            return id
        }

        suspend fun delete(id: Long) {
            val old = dao.get(id) ?: return
            if (id !in created) before.putIfAbsent(id, old)
            created -= id
            dao.delete(id)
        }

        suspend fun complete(id: Long) {
            val entry = dao.get(id) ?: return
            val item = entry.item
            if (item.event || item.done) return
            val now = System.currentTimeMillis()
            val today = LocalDate.now()
            val next = item.date?.let { d -> item.repeat.nextAfter(item.anchorDate ?: d, maxOf(d, today)) }
            if (next == null) {
                save(item.copy(doneAt = now, snoozeUntil = null))
                return
            }
            // The finished occurrence stays behind as history, and the task moves on to its next date.
            save(item.copy(id = 0, day = today.toEpochDay(), repeat = Repeat.NONE, anchor = null, remind = null, snoozeUntil = null, doneAt = now), entry.steps.map { it.copy(done = true) })
            save(item.copy(day = next.toEpochDay(), snoozeUntil = null, moved = 0), entry.orderedSteps.map { it.copy(done = false) })
        }

        suspend fun reopen(id: Long) {
            dao.get(id)?.let { save(it.item.copy(doneAt = null)) }
        }

        suspend fun move(id: Long, day: Long?, minute: Int?) {
            val item = dao.get(id)?.item ?: return
            save(item.copy(day = day, minute = minute, snoozeUntil = null, remind = item.remind ?: if (minute != null && item.minute == null) 0 else null))
        }

        suspend fun apply(moves: List<Move>) = moves.forEach { m ->
            val item = dao.get(m.id)?.item?.takeIf { !it.done } ?: return@forEach
            move(m.id, m.day, m.minute)
            dao.get(m.id)?.let { dao.upsert(it.item.copy(moved = item.moved + if (item.day == null) 0 else 1, priority = m.priority?.coerceIn(0, 2) ?: item.priority, duration = m.minutes ?: item.duration)) }
        }

        private fun tidy(item: Item, old: Item?): Item {
            var it = item.copy(title = item.title.trim().ifEmpty { "Untitled" }, duration = item.duration.coerceIn(5, 1440))
            if (it.day == null) it = it.copy(minute = null, repeat = Repeat.NONE, anchor = null)
            if (it.repeat == Repeat.NONE) it = it.copy(anchor = null)
            else if (it.anchor == null || old?.repeat != it.repeat || (it.event && old?.day != it.day)) it = it.copy(anchor = it.day)
            val now = LocalDateTime.now()
            val retimed = old == null || old.day != it.day || old.minute != it.minute || old.remind != it.remind
            if (retimed && it.date != null && it.minute != null && (it.remind ?: 0) > 0) {
                val start = it.date!!.atStartOfDay().plusMinutes(it.minute!!.toLong())
                // Too late for the early warning, so remind at the start instead of never.
                if (start > now && start.minusMinutes(it.remind!!.toLong()) <= now) it = it.copy(remind = 0)
            }
            return it
        }
    }

    suspend fun edit(block: suspend Edit.() -> Unit): Change {
        val change = db.withTransaction { Edit().also { it.block() }.change() }
        onChanged()
        return change
    }

    suspend fun undo(change: Change) {
        db.withTransaction {
            change.oldProjects.forEach { dao.upsertProject(it) }
            change.created.forEach { dao.delete(it) }
            change.before.forEach { e ->
                dao.upsert(e.item)
                dao.clearSteps(e.item.id)
                dao.insertSteps(e.steps)
            }
            // A project that got other tasks in the meantime is worth keeping.
            val used = dao.all().mapNotNull { it.item.project }.toSet()
            change.newProjects.filter { it !in used }.forEach { dao.deleteProject(it) }
        }
        onChanged()
    }
}
