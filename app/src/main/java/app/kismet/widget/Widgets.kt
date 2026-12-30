package app.kismet.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import app.kismet.core.*
import app.kismet.kismet
import java.time.LocalDate
import java.time.LocalDateTime

data class WidgetData(val now: LocalDateTime, val entries: List<Entry>, val device: List<DeviceEvent>, val projects: Map<Long, Project> = emptyMap()) {
    val today: LocalDate get() = now.toLocalDate()
    val overdue get() = entries.filter { it.item.isOverdue(now) }.sortedBy { it.item.day }
    fun day(date: LocalDate): List<Slot> = Agenda.day(date, entries, device)
    val next: Slot? get() = Agenda.next(now, entries, device)
    val tasksToday get() = entries.count { !it.item.event && it.item.date == today }
    val leftToday get() = entries.count { !it.item.event && !it.item.done && it.item.date == today }
    fun project(slot: Slot): Project? = slot.entry?.item?.project?.let(projects::get)

    companion object {
        /** What the widgets show in the picker, where nobody's real tasks belong. */
        fun sample(): WidgetData {
            val today = LocalDate.now()
            fun e(id: Long, title: String, day: Long, at: Int?, event: Boolean = false, length: Int = 30, project: Long? = null, done: Boolean = false) =
                Entry(Item(id = id, title = title, day = today.toEpochDay() + day, minute = at, event = event, duration = length, project = project, doneAt = if (done) 1L else null))
            return WidgetData(
                today.atTime(9, 41),
                listOf(
                    e(1, "Write the essay", 0, 600, length = 90, project = 1), e(2, "Lunch with Ana", 0, 780, event = true, length = 60), e(3, "Water the plants", 0, 900), e(4, "Call the bank", 0, 540, done = true),
                    e(5, "Gym", 1, 450), e(6, "Dentist", 1, 900, event = true), e(7, "Pack for the trip", 2, null), e(8, "Train", 3, 495, event = true), e(9, "Read", 5, null),
                ),
                emptyList(), mapOf(1L to Project(1, "uni", 0)),
            )
        }
    }
}

object Widgets {
    val home = listOf(TodayReceiver(), NextReceiver(), MonthReceiver(), CaptureReceiver())
    val lock = listOf(LockNext(), LockLeft(), LockSpeak())

    suspend fun load(context: Context): WidgetData {
        val today = LocalDate.now()
        return WidgetData(LocalDateTime.now(), context.kismet.repo.all(), context.kismet.calendar.events(today.minusDays(1), today.plusDays(15)), context.kismet.repo.allProjects().associateBy { it.id })
    }

    suspend fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val used = (home + lock).map { it to manager.getAppWidgetIds(ComponentName(context, it.javaClass)) }.filter { it.second.isNotEmpty() }
        if (used.isEmpty()) return
        val data = load(context)
        used.forEach { (widget, ids) -> widget.update(context, data, ids) }
        // "Now" has to move on when something starts or ends, or the day does. It never wakes the phone for that.
        val minute = data.now.minuteOfDay
        val next = data.day(data.today).filter { !it.done && it.minute != null }.flatMap { listOf(it.minute!!, it.end) }.filter { it in minute + 1..1439 }.minOrNull() ?: 1440
        val tick = PendingIntent.getBroadcast(context, 0, Intent(context, WidgetTick::class.java).setAction("tick"), PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, data.today.atStartOfDay().plusMinutes(next.toLong()).plusSeconds(1).toMillis(), tick)
    }

    /** Hands the widget picker real drawings. Android limits how often, so only when the app or the look changed. */
    fun publishPreviews(context: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        val s = context.kismet.prefs.settings.value
        val key = "${context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime}-${s.widgetPaper}-${s.widgetInk}"
        if (context.kismet.prefs.previewKey == key) return
        val data = WidgetData.sample()
        val manager = AppWidgetManager.getInstance(context)
        val sent = runCatching {
            home.all { manager.setWidgetPreview(ComponentName(context, it.javaClass), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, it.paint(context, data, it.look(context, s), it.width, it.height)) }
        }.getOrDefault(false)
        if (sent) context.kismet.prefs.previewKey = key
    }
}
