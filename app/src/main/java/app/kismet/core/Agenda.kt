package app.kismet.core

import java.time.LocalDate
import java.time.LocalDateTime

/** One line on a day: something of kismet's own, or an event from another calendar. */
data class Slot(val date: LocalDate, val title: String, val minute: Int?, val duration: Int, val entry: Entry? = null, val device: DeviceEvent? = null) {
    val key: String get() = entry?.let { "i${it.item.id}" } ?: "d${device!!.id}-${device.start}"
    val event: Boolean get() = device != null || entry!!.item.event
    val done: Boolean get() = entry?.item?.done == true
    val end: Int get() = (minute ?: 0) + duration
}

object Agenda {
    fun day(date: LocalDate, entries: List<Entry>, device: List<DeviceEvent>): List<Slot> {
        val own = entries.filter { it.item.occursOn(date) }.map { Slot(date, it.item.title, it.item.minute, it.item.duration, entry = it) }
        val other = device.mapNotNull { d ->
            val span = d.minutesOn(date) ?: return@mapNotNull null
            val whole = d.allDay || span.last - span.first >= 1440
            Slot(date, d.title, if (whole) null else span.first, if (whole) 1440 else (span.last - span.first).coerceAtLeast(5), device = d)
        }
        return (own + other).sortedWith(compareBy({ it.minute ?: -1 }, { -(it.entry?.item?.priority ?: 0) }, { it.entry?.item?.id ?: 0 }))
    }

    /** What to look at next: running or upcoming today, then untimed tasks today, then the coming week. */
    fun next(now: LocalDateTime, entries: List<Entry>, device: List<DeviceEvent>): Slot? {
        val today = now.toLocalDate()
        val open = day(today, entries, device).filter { !it.done }
        return open.firstOrNull { it.minute != null && it.end > now.minuteOfDay }
            ?: open.firstOrNull { it.minute == null && it.entry != null }
            ?: (1L..7L).firstNotNullOfOrNull { n -> day(today.plusDays(n), entries, device).firstOrNull { !it.done && it.minute != null } }
    }
}
