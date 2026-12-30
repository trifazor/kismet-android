package app.kismet.core

import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.serialization.Serializable

@Serializable
data class Move(val id: Long, val day: Long, val minute: Int?, val reason: String, val priority: Int? = null, val minutes: Int? = null)

enum class PlanMode(val title: String, val explain: String) {
    SMART("The plan", "Everything without a time, most important first."),
    CATCH_UP("Catch up", "Finds new places for everything that slipped."),
    LIGHTEN("Lighten today", "Keeps what matters most today and moves the rest."),
    FILL_DAY("The rest of today", "Fills what is left of today.");

    /** Whether every task in the plan has to end up with a clock time. */
    val timed get() = this == SMART || this == FILL_DAY
}

/**
 * Deterministic scheduler. It works offline, and it is also the referee for AI plans: a move the
 * model proposes is only used if it lands in a slot that is really free.
 */
class Planner(
    private val items: List<Item>,
    private val device: List<DeviceEvent>,
    private val settings: Settings,
    private val now: LocalDateTime,
) {
    private val today: LocalDate = now.toLocalDate()

    fun candidates(mode: PlanMode): List<Item> {
        val open = items.filter { !it.event && !it.done && it.flexible }
        val list = when (mode) {
            // What slipped, what today still lacks a time for, and what never got a date.
            PlanMode.SMART -> open.filter { it.isOverdue(now) || (it.day == null) || (it.date == today && it.minute == null) }.sortedWith(byImportance).take(15)
            PlanMode.CATCH_UP -> open.filter { it.isOverdue(now) }
            PlanMode.LIGHTEN -> open.filter { it.date == today && it.repeat != Repeat.DAILY }
            // Today's own tasks, then as many loose ones as make a reasonable day.
            PlanMode.FILL_DAY -> {
                val mine = open.filter { it.date == today && it.minute == null }
                val loose = open.filter { it.day == null || it.isOverdue(now) }.filter { it !in mine }.sortedWith(byImportance)
                val already = items.count { !it.event && !it.done && it.date == today && it !in loose }
                mine + loose.take(maxOf(2, settings.capacity - already))
            }
        }
        return list.sortedWith(byImportance)
    }

    fun plan(mode: PlanMode): List<Move> = complete(mode, emptyList())

    /**
     * Keeps the valid [proposed] moves and finds a place for the others itself. Without [fillRest],
     * tasks the model chose to leave out stay where they are.
     */
    fun complete(mode: PlanMode, proposed: List<Move>, fillRest: Boolean = true): List<Move> {
        val all = candidates(mode)
        val moving = all.toMutableList()
        if (mode == PlanMode.LIGHTEN) {
            val mustStay = all.filter { it.priority == 2 || (it.deadlineDate ?: LocalDate.MAX) <= today }
            // A model that proposed moves has already chosen what stays.
            val keep = if (proposed.isNotEmpty()) all.filter { c -> proposed.none { it.id == c.id } } else all.take(KEEP)
            moving.removeAll((mustStay + keep).toSet())
        }
        val board = Board(moving.map { it.id }.toSet(), mode)
        val first = if (mode == PlanMode.LIGHTEN) today.plusDays(1) else today
        val result = mutableMapOf<Long, Move>()
        for (raw in proposed.distinctBy { it.id }) {
            val item = moving.find { it.id == raw.id } ?: continue
            // 30 minutes is what a task gets when nobody chose a length, so only then may the model estimate one.
            val length = if (item.duration == 30) (raw.minutes ?: 30).coerceIn(5, 240) else item.duration
            val move = raw.copy(minutes = length)
            val date = LocalDate.ofEpochDay(move.day)
            if (date < first || date > today.plusDays(HORIZON) || (mode == PlanMode.FILL_DAY && date != today)) continue
            if (item.deadlineDate?.let { date > it && it >= today } == true) continue
            if (mode.timed && move.minute == null) continue
            if (move.minute != null && !board.isFree(date, move.minute, length)) continue
            if (move.minute == null && date == today && now.minuteOfDay >= settings.dayEnd) continue
            board.take(date, move.minute, length)
            result[item.id] = move
        }
        for (item in moving) {
            if (item.id in result) continue
            if (!fillRest && proposed.none { it.id == item.id }) continue
            val move = place(item, mode, first, board) ?: continue
            board.take(LocalDate.ofEpochDay(move.day), move.minute, item.duration + if (mode == PlanMode.FILL_DAY) 10 else 0)
            result[item.id] = move
        }
        return moving.mapNotNull { result[it.id] }
    }

    private fun place(item: Item, mode: PlanMode, first: LocalDate, board: Board): Move? {
        val timed = item.minute != null || mode.timed
        val last = when {
            mode == PlanMode.FILL_DAY -> today
            item.deadlineDate != null && item.deadlineDate!! >= first -> item.deadlineDate!!
            else -> today.plusDays(HORIZON)
        }
        // Second pass ignores the daily limit: a deadline beats a comfortable day.
        for (respectLimit in listOf(true, false)) {
            var date = first
            while (date <= last) {
                val dayOver = date == today && now.minuteOfDay >= board.end(date)
                if (dayOver && last > today) { date = date.plusDays(1); continue }
                if (!respectLimit || board.count(date) < settings.capacity || mode == PlanMode.FILL_DAY) {
                    val reason = when {
                        item.deadlineDate == date -> "Due that day"
                        date == today && mode == PlanMode.CATCH_UP -> "There's room today"
                        mode == PlanMode.FILL_DAY -> "First free slot"
                        else -> "Next day with room"
                    }
                    if (!timed) return Move(item.id, date.toEpochDay(), null, reason)
                    val usual = item.minute?.takeIf { board.isFree(date, it, item.duration) }
                    if (usual != null) return Move(item.id, date.toEpochDay(), usual, "Same time, $reason".lowerAfterComma())
                    board.firstFit(date, item.duration)?.let { return Move(item.id, date.toEpochDay(), it, reason) }
                }
                date = date.plusDays(1)
            }
        }
        return null
    }

    private fun String.lowerAfterComma() = substringBefore(", ") + ", " + substringAfter(", ").replaceFirstChar(Char::lowercase)

    /** Free time per day, for the AI prompt. */
    fun freeSlots(mode: PlanMode, days: Int): Map<LocalDate, List<IntRange>> {
        val board = Board(candidates(mode).map { it.id }.toSet(), mode)
        return (0L until days).associate { today.plusDays(it).let { d -> d to board.free(d) } }
    }

    private inner class Board(private val moving: Set<Long>, private val mode: PlanMode) {
        /** Someone who asks to fill the day when it is nearly over means the evening. */
        fun end(date: LocalDate): Int =
            if (mode == PlanMode.FILL_DAY && date == today && now.minuteOfDay > settings.dayEnd - 60) maxOf(settings.dayEnd, 23 * 60) else settings.dayEnd

        private val busy = mutableMapOf<LocalDate, MutableList<IntRange>>()
        private val counts = mutableMapOf<LocalDate, Int>()

        private fun busyOn(date: LocalDate) = busy.getOrPut(date) {
            val own = items.filter { !it.done && it.id !in moving && it.minute != null && it.occursOn(date) }
                .map { it.minute!!..(it.minute + it.duration) }
            val other = device.filter { !it.allDay }.mapNotNull { it.minutesOn(date) }
            (own + other).toMutableList()
        }

        fun count(date: LocalDate) = counts.getOrPut(date) {
            items.count { !it.event && !it.done && it.id !in moving && it.date == date }
        }

        private fun windowStart(date: LocalDate): Int =
            if (date == today) maxOf(settings.dayStart, (now.minuteOfDay + 14) / 15 * 15) else settings.dayStart

        fun isFree(date: LocalDate, start: Int, duration: Int): Boolean =
            start >= windowStart(date) && start + duration <= end(date) &&
                busyOn(date).none { start < it.last && it.first < start + duration }

        fun firstFit(date: LocalDate, duration: Int): Int? =
            (windowStart(date)..end(date) - duration step 15).firstOrNull { isFree(date, it, duration) }

        fun free(date: LocalDate): List<IntRange> {
            val out = mutableListOf<IntRange>()
            var cursor = windowStart(date)
            for (b in busyOn(date).sortedBy { it.first }) {
                if (b.first - cursor >= 15) out += cursor..minOf(b.first, end(date))
                cursor = maxOf(cursor, b.last)
            }
            if (end(date) - cursor >= 15) out += cursor..end(date)
            return out
        }

        fun take(date: LocalDate, minute: Int?, duration: Int) {
            counts[date] = count(date) + 1
            if (minute != null) busyOn(date) += minute..(minute + duration)
        }
    }

    companion object {
        const val HORIZON = 14L
        const val KEEP = 3
        val byImportance: Comparator<Item> =
            compareByDescending<Item> { it.priority }.thenBy { it.deadline ?: Long.MAX_VALUE }
                .thenBy { it.day ?: Long.MAX_VALUE }.thenBy { it.minute ?: 1440 }.thenBy { it.id }
    }
}
