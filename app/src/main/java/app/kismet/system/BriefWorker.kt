package app.kismet.system

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.kismet.core.AutoMode
import app.kismet.core.PlanMode
import app.kismet.core.formatDay
import app.kismet.core.formatMinute
import app.kismet.kismet
import java.time.LocalDate
import java.time.LocalDateTime

/** Runs once each morning: reschedules what slipped, if allowed, and says what today looks like. */
class BriefWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.kismet
        val settings = app.prefs.settings.value
        val today = LocalDate.now()
        val now = LocalDateTime.now()
        val overdue = app.repo.all().count { it.item.isOverdue(now) }
        val lines = mutableListOf<String>()
        var moved = 0

        if (overdue > 0 && settings.auto == AutoMode.AUTO) {
            val plan = app.assistant.plan(PlanMode.CATCH_UP)
            if (plan.moves.isNotEmpty()) {
                val titles = app.repo.all().associate { it.item.id to it.item.title }
                app.prefs.lastAuto = app.repo.edit { apply(plan.moves) }
                moved = plan.moves.size
                plan.moves.take(5).forEach { m ->
                    val time = m.minute?.let { " " + formatMinute(applicationContext, it) }.orEmpty()
                    lines += "${titles[m.id]} → ${formatDay(LocalDate.ofEpochDay(m.day), today)}$time"
                }
            }
        }
        val todays = app.repo.all().map { it.item }.filter { !it.done && it.occursOn(today) }.sortedBy { it.minute ?: 1441 }
        val review = overdue > 0 && settings.auto == AutoMode.SUGGEST
        if (review) lines += if (overdue == 1) "1 task slipped. Want a new time for it?" else "$overdue tasks slipped. Want new times for them?"
        if (settings.brief || moved > 0 || review) {
            todays.take(5).forEach { i -> lines += listOfNotNull(i.minute?.let { formatMinute(applicationContext, it) }, i.title).joinToString("  ") }
            val title = when {
                moved > 0 -> if (moved == 1) "Moved 1 task that slipped" else "Moved $moved tasks that slipped"
                todays.isEmpty() -> "Nothing planned today"
                todays.size == 1 -> "One thing today"
                else -> "${todays.size} things today"
            }
            app.notifier.brief(title, lines.ifEmpty { listOf("Enjoy the space.") }, undo = moved > 0, review = review)
        }
        return Result.success()
    }
}
