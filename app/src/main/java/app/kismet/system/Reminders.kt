package app.kismet.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.kismet.core.minuteOfDay
import app.kismet.core.toLocalDateTime
import app.kismet.core.toMillis
import app.kismet.kismet
import java.time.LocalDateTime
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps exactly one alarm set, for the next moment anything happens. Each run fires what became due
 * since the last one, so reminders survive reboots, clock changes and app updates.
 */
class Reminders(private val context: Context) {
    private val state = context.getSharedPreferences("alarm", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val mutex = Mutex()

    val exact: Boolean get() = alarms.canScheduleExactAlarms()

    suspend fun sync(woken: Boolean = false) = mutex.withLock {
        val app = context.kismet
        val now = LocalDateTime.now()
        val nowMs = now.toMillis()
        val last = state.getLong("last", nowMs)
        val planned = state.getLong("next", 0)
        val items = app.repo.all().map { it.item }
        val settings = app.prefs.settings.value

        if (last < nowMs && (woken || planned in 1..nowMs)) {
            val since = maxOf(last, nowMs - MISSED_WINDOW_MS).toLocalDateTime()
            for (item in items) {
                val at = item.reminderAfter(since)
                if (at != null && at <= now) app.notifier.remind(item, now)
            }
            val briefAt = now.toLocalDate().atStartOfDay().plusMinutes(settings.briefAt.toLong())
            if (briefAt > since && briefAt <= now) {
                WorkManager.getInstance(context).enqueueUniqueWork("brief", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<BriefWorker>().build())
            }
        }

        val today = now.toLocalDate()
        val wakeups = buildList {
            items.forEach { item -> item.reminderAfter(now)?.let(::add) }
            // Starts and ends of today's items, plus midnight, keep the widgets truthful.
            items.filter { !it.done && it.minute != null && it.occursOn(today) }.forEach {
                add(today.atStartOfDay().plusMinutes(it.minute!!.toLong()))
                add(today.atStartOfDay().plusMinutes((it.minute + it.duration).toLong()))
            }
            add(today.plusDays(1).atStartOfDay())
            val brief = today.atStartOfDay().plusMinutes(settings.briefAt.toLong())
            add(if (now.minuteOfDay < settings.briefAt) brief else brief.plusDays(1))
        }
        val next = wakeups.filter { it > now }.min().toMillis()
        state.edit(commit = true) { putLong("last", nowMs); putLong("next", next) }
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_ALARM),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
    }

    private companion object { const val MISSED_WINDOW_MS = 12 * 3600_000L }
}
