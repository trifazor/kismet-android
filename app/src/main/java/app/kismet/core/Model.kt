package app.kismet.core

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.serialization.Serializable

enum class Repeat(val label: String) {
    NONE("Never"), DAILY("Daily"), WEEKDAYS("Weekdays"), WEEKLY("Weekly"), MONTHLY("Monthly"), YEARLY("Yearly");

    /** Whether a series that started on [anchor] has an occurrence on [date]. */
    fun occursOn(anchor: LocalDate, date: LocalDate): Boolean {
        if (date < anchor) return false
        // The 31st falls on the last day of shorter months.
        fun sameDayOfMonth() = date.dayOfMonth == minOf(anchor.dayOfMonth, date.lengthOfMonth())
        return when (this) {
            NONE -> date == anchor
            DAILY -> true
            WEEKDAYS -> date.dayOfWeek < DayOfWeek.SATURDAY
            WEEKLY -> date.dayOfWeek == anchor.dayOfWeek
            MONTHLY -> sameDayOfMonth()
            YEARLY -> date.month == anchor.month && sameDayOfMonth()
        }
    }

    fun nextAfter(anchor: LocalDate, after: LocalDate): LocalDate? {
        if (this == NONE) return null
        var d = maxOf(after.plusDays(1), anchor)
        repeat(367) {
            if (occursOn(anchor, d)) return d
            d = d.plusDays(1)
        }
        return null
    }
}

/**
 * A task or an event. Days and minutes are "floating" local time on purpose: 9:00 stays 9:00
 * through DST changes and travel.
 */
@Serializable
@Entity(tableName = "items")
data class Item(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String = "",
    val event: Boolean = false,
    /** Epoch day, or null for "someday". */
    val day: Long? = null,
    /** Minute of the day, or null for "any time that day". */
    val minute: Int? = null,
    val duration: Int = 30,
    /** 0 normal, 1 important, 2 urgent. */
    val priority: Int = 0,
    val deadline: Long? = null,
    val repeat: Repeat = Repeat.NONE,
    /** First day of the series. Rescheduling one occurrence leaves the series alone. */
    val anchor: Long? = null,
    /** Minutes before the start, or null for no reminder. */
    val remind: Int? = null,
    val snoozeUntil: Long? = null,
    /** Whether auto-reschedule may move it. */
    val flexible: Boolean = true,
    /** The [Project] this belongs to. */
    val project: Long? = null,
    val moved: Int = 0,
    val doneAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val date: LocalDate? get() = day?.let(LocalDate::ofEpochDay)
    val deadlineDate: LocalDate? get() = deadline?.let(LocalDate::ofEpochDay)
    val anchorDate: LocalDate? get() = (anchor ?: day)?.let(LocalDate::ofEpochDay)
    val done: Boolean get() = doneAt != null

    fun isOverdue(now: LocalDateTime): Boolean {
        val d = date ?: return false
        if (event || done) return false
        val today = now.toLocalDate()
        return d < today || (d == today && minute != null && minute + duration <= now.minuteOfDay)
    }

    /** Events repeat in place; a repeating task only ever exists as its current occurrence. */
    fun occursOn(date: LocalDate): Boolean {
        val d = this.date ?: return false
        return if (event && repeat != Repeat.NONE) repeat.occursOn(anchorDate ?: d, date) else d == date
    }

    /** First reminder strictly after [after]. */
    fun reminderAfter(after: LocalDateTime): LocalDateTime? {
        if (done) return null
        val snooze = snoozeUntil?.toLocalDateTime()?.takeIf { it > after }
        val d = date
        if (remind == null || minute == null || d == null) return snooze
        fun trigger(on: LocalDate) = on.atStartOfDay().plusMinutes((minute - remind).toLong())
        val regular = if (event && repeat != Repeat.NONE) {
            val anchor = anchorDate ?: d
            var next: LocalDate? = if (repeat.occursOn(anchor, after.toLocalDate())) after.toLocalDate()
            else repeat.nextAfter(anchor, after.toLocalDate())
            while (next != null && trigger(next) <= after) next = repeat.nextAfter(anchor, next)
            next?.let(::trigger)
        } else trigger(d).takeIf { it > after }
        return listOfNotNull(snooze, regular).minOrNull()
    }
}

/** A name that tasks and events can belong to. It has no date, no time and no checkbox of its own. */
@Serializable
@Entity(tableName = "projects")
data class Project(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Which pen it is drawn with. */
    val color: Int = 0,
)

@Serializable
@Entity(
    tableName = "steps",
    foreignKeys = [ForeignKey(Item::class, ["id"], ["itemId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("itemId")],
)
data class Step(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long = 0,
    val title: String,
    val done: Boolean = false,
    val position: Int = 0,
)

@Serializable
data class Entry(
    @Embedded val item: Item,
    @Relation(parentColumn = "id", entityColumn = "itemId") val steps: List<Step> = emptyList(),
) {
    val orderedSteps get() = steps.sortedBy { it.position }
}

/** Read-only event from Google, Samsung or any other calendar synced to the phone. */
data class DeviceEvent(
    val id: Long,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val color: Int,
    val calendar: String,
) {
    fun occursOn(date: LocalDate): Boolean =
        start < date.plusDays(1).atStartOfDay() && (end > date.atStartOfDay() || start == date.atStartOfDay())

    /** The minutes of [date] this covers. */
    fun minutesOn(date: LocalDate): IntRange? {
        if (!occursOn(date)) return null
        val from = if (start.toLocalDate() < date) 0 else start.minuteOfDay
        val to = if (end.toLocalDate() > date) 1440 else end.minuteOfDay
        return from..maxOf(to, from)
    }
}

@Serializable
enum class AutoMode(val label: String) { OFF("Off"), SUGGEST("Suggest"), AUTO("Automatic") }

@Serializable
enum class WidgetInk(val label: String) { AUTO("Auto"), WHITE("White"), BLACK("Black") }

@Serializable
data class Settings(
    val dayStart: Int = 9 * 60,
    val dayEnd: Int = 20 * 60,
    val capacity: Int = 6,
    val auto: AutoMode = AutoMode.SUGGEST,
    val brief: Boolean = true,
    val briefAt: Int = 8 * 60,
    val eventLead: Int = 10,
    val deviceCalendar: Boolean = false,
    /** How solid the paper behind the widgets is, in percent. */
    val widgetPaper: Int = 100,
    val widgetInk: WidgetInk = WidgetInk.AUTO,
    val lockPaper: Int = 0,
    val fastModel: String = "mistral-5-nano",
    val smartModel: String = "mistral-5-flash",
    val voiceModel: String = "voxtral-mini-transcribe-3-1",
)

val LocalDateTime.minuteOfDay: Int get() = hour * 60 + minute
