package app.kismet

import app.kismet.core.DeviceEvent
import app.kismet.core.Item
import app.kismet.core.Move
import app.kismet.core.PlanMode
import app.kismet.core.Planner
import app.kismet.core.QuickParse
import app.kismet.core.Repeat
import app.kismet.core.Settings
import app.kismet.core.VoiceMeter
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    private val now = LocalDateTime.of(2026, 12, 29, 10, 7) // a Tuesday
    private val today = now.toLocalDate()
    private fun parse(s: String) = QuickParse.parse(s, now)
    private fun Item.at() = date to minute

    @Test fun parsesEverydayPhrases() {
        parse("gym tomorrow 7am for 1h").let { assertEquals("Gym", it.title); assertEquals(today.plusDays(1) to 420, it.at()); assertEquals(60, it.duration) }
        parse("call mum at 5").let { assertEquals("Call mum", it.title); assertEquals(today to 1020, it.at()); assertFalse(it.event) }
        parse("remind me to take pills every day at 8:30").let { assertEquals("Take pills", it.title); assertEquals(Repeat.DAILY, it.repeat); assertEquals(510, it.minute); assertEquals(today.plusDays(1), it.date) }
        parse("meeting with Ana friday 3-4:30pm").let { assertEquals("Meeting with Ana", it.title); assertTrue(it.event); assertEquals(LocalDate.of(2027, 1, 1) to 900, it.at()); assertEquals(90, it.duration) }
        parse("finish report by friday !!").let { assertEquals("Finish report", it.title); assertEquals(LocalDate.of(2027, 1, 1), it.deadlineDate); assertNull(it.day); assertEquals(2, it.priority) }
        parse("check oven in 20 min").let { assertEquals("Check oven", it.title); assertEquals(today to 627, it.at()) }
        parse("rent 1.2. every month").let { assertEquals("Rent", it.title); assertEquals(LocalDate.of(2027, 2, 1), it.date); assertEquals(Repeat.MONTHLY, it.repeat) }
        parse("dentist jan 12 14:00 remind me 30 min before").let { assertEquals("Dentist", it.title); assertEquals(LocalDate.of(2027, 1, 12) to 840, it.at()); assertEquals(30, it.remind) }
    }

    @Test fun leavesPlainNumbersAlone() {
        for (s in listOf("Buy 3 apples", "Read chapter 4 to 6", "Watch 300", "Call 112 may be useful", "Pay invoice 2024-99-99"))
            parse(s).let { assertNull(s, it.day); assertNull(s, it.minute); assertEquals(s, it.title) }
    }

    @Test fun repeatRulesHandleShortMonths() {
        val jan31 = LocalDate.of(2027, 1, 31)
        assertEquals(LocalDate.of(2027, 2, 28), Repeat.MONTHLY.nextAfter(jan31, jan31))
        assertEquals(LocalDate.of(2027, 3, 31), Repeat.MONTHLY.nextAfter(jan31, LocalDate.of(2027, 2, 28)))
        assertEquals(LocalDate.of(2027, 1, 4), Repeat.WEEKDAYS.nextAfter(today, LocalDate.of(2027, 1, 1)))
    }

    @Test fun remindersFindTheNextOccurrence() {
        val weekly = Item(id = 1, title = "Class", event = true, day = today.minusDays(14).toEpochDay(), minute = 600, repeat = Repeat.WEEKLY, anchor = today.minusDays(14).toEpochDay(), remind = 10)
        assertEquals(today.plusDays(7).atTime(9, 50), weekly.reminderAfter(now))
        assertNull(Item(title = "x", day = today.toEpochDay(), minute = 600, remind = 0).reminderAfter(now))
        assertNull(weekly.copy(doneAt = 1).reminderAfter(now))
    }

    private fun task(id: Long, day: LocalDate, minute: Int? = null, priority: Int = 0, duration: Int = 60, deadline: LocalDate? = null) =
        Item(id = id, title = "t$id", day = day.toEpochDay(), minute = minute, priority = priority, duration = duration, deadline = deadline?.toEpochDay())

    @Test fun catchUpAvoidsBusyTimeAndOverlap() {
        val yesterday = today.minusDays(1)
        val items = listOf(task(1, yesterday, 600), task(2, yesterday, 600, priority = 2), task(3, yesterday), Item(id = 4, title = "e", event = true, day = today.toEpochDay(), minute = 660, duration = 60))
        val busy = DeviceEvent(9, "x", today.atTime(13, 0), today.atTime(19, 30), false, 0, "")
        val moves = Planner(items, listOf(busy), Settings(), now).plan(PlanMode.CATCH_UP).associateBy { it.id }
        assertEquals(setOf(1L, 2L, 3L), moves.keys)
        assertEquals(today.toEpochDay() to 720, moves[2]!!.day to moves[2]!!.minute) // urgent gets the only hole today
        assertEquals(today.plusDays(1).toEpochDay() to 600, moves[1]!!.day to moves[1]!!.minute) // its usual time tomorrow
        assertNull(moves[3]!!.minute)
    }

    @Test fun badAiMovesAreReplaced() {
        val yesterday = today.minusDays(1)
        val items = listOf(task(1, yesterday, 600), task(2, yesterday, 600), Item(id = 4, title = "e", event = true, day = today.plusDays(1).toEpochDay(), minute = 600, duration = 60))
        val proposed = listOf(
            Move(1, today.plusDays(1).toEpochDay(), 630, "overlaps the event"), Move(2, today.minusDays(3).toEpochDay(), 600, "in the past"), Move(77, today.toEpochDay(), 700, "unknown id"),
        )
        val moves = Planner(items, emptyList(), Settings(), now).complete(PlanMode.CATCH_UP, proposed)
        assertEquals(setOf(1L, 2L), moves.map { it.id }.toSet())
        assertTrue(moves.all { it.day >= today.toEpochDay() })
        assertFalse(moves.any { it.day == today.plusDays(1).toEpochDay() && it.minute!! < 660 && it.minute + 60 > 600 })
    }

    @Test fun lightenKeepsUrgentAndDue() {
        val items = (1L..6L).map { task(it, today) } + task(7, today, priority = 2) + task(8, today, deadline = today)
        val moves = Planner(items, emptyList(), Settings(), now).plan(PlanMode.LIGHTEN)
        assertEquals(5, moves.size)
        assertTrue(moves.none { it.id == 7L || it.id == 8L })
        assertTrue(moves.all { it.day > today.toEpochDay() })
    }

    @Test fun smartPlanTimesEverythingByImportance() {
        val items = listOf(task(1, today), task(2, today.minusDays(2), priority = 1), Item(id = 3, title = "loose", priority = 2, duration = 60), task(4, today.plusDays(3)))
        val moves = Planner(items, emptyList(), Settings(), now).plan(PlanMode.SMART)
        assertEquals(listOf(3L, 2L, 1L), moves.map { it.id })
        assertEquals(listOf(615, 675, 735), moves.map { it.minute })
        val chosen = Planner(items, emptyList(), Settings(), now).complete(PlanMode.SMART, listOf(Move(1, today.toEpochDay(), 700, "")), fillRest = false)
        assertEquals(listOf(1L), chosen.map { it.id })
    }

    @Test fun wandFillsOnlyTheRestOfToday() {
        val items = listOf(task(1, today), Item(id = 2, title = "loose", duration = 30), task(3, today, 700), task(4, today.plusDays(2)))
        val planner = Planner(items, emptyList(), Settings(), now)
        val moves = planner.plan(PlanMode.FILL_DAY).associateBy { it.id }
        assertEquals(setOf(1L, 2L), moves.keys) // timed and future tasks stay put
        assertTrue(moves.values.all { it.day == today.toEpochDay() && it.minute != null })
        // The model may set a length nobody chose, but not one the user did.
        val ai = planner.complete(PlanMode.FILL_DAY, listOf(Move(1, today.toEpochDay(), 800, "", minutes = 15), Move(2, today.toEpochDay(), 900, "", minutes = 90)), fillRest = false).associateBy { it.id }
        assertEquals(60 to 90, ai[1]!!.minutes to ai[2]!!.minutes)
        val evening = Planner(listOf(task(1, today)), emptyList(), Settings(), today.atTime(20, 30)).plan(PlanMode.FILL_DAY)
        assertEquals(1230, evening.single().minute)
        assertTrue(Planner(listOf(task(1, today)), emptyList(), Settings(), today.atTime(22, 30)).plan(PlanMode.FILL_DAY).isEmpty())
    }

    @Test fun tellsRequestsFromTasks() {
        for (s in listOf("move dentist to friday", "what is on tomorrow", "plan my week", "milk, eggs, call bank")) assertTrue(s, QuickParse.isRequest(s))
        for (s in listOf("call mum tomorrow 5pm", "gym every monday", "Send invoice !!")) assertFalse(s, QuickParse.isRequest(s))
    }

    @Test fun projectsAreNamesNotTasks() {
        assertEquals("Call the printer" to "thesis", QuickParse.splitProject("Call the printer #thesis"))
        assertEquals("no hash" to null, QuickParse.splitProject("no hash"))
        assertEquals("kismet", QuickParse.projectName("the kismet project"))
        assertTrue(QuickParse.isNote("think about the kismet project"))
        assertFalse(QuickParse.isNote("delete the dentist"))
        assertFalse(QuickParse.isNote("what is left today?"))
    }

    @Test fun voiceMeterHearsPitch() {
        fun tone(hz: Double, loud: Int) = ShortArray(VoiceMeter.SIZE) { (kotlin.math.sin(2 * Math.PI * hz * it / 16_000) * loud).toInt().toShort() }
        val meter = VoiceMeter(16_000)
        repeat(6) { meter.hear(ShortArray(VoiceMeter.SIZE), 0f) }
        // After the silent start, the noise of a room settles down to nearly nothing.
        val random = java.util.Random(1)
        fun noise() = ShortArray(VoiceMeter.SIZE) { (random.nextGaussian() * 120).toInt().toShort() }
        repeat(40) { meter.hear(noise(), 0f) }
        assertTrue((1..20).map { meter.hear(noise(), 0f).bands.average() }.average() < 0.05)
        val low = meter.hear(tone(200.0, 9000), 0.8f)
        val high = meter.hear(tone(3000.0, 9000), 0.8f)
        assertTrue(low.bands.indices.maxBy { low.bands[it] } < high.bands.indices.maxBy { high.bands[it] })
        assertTrue(low.bright < 0.3f && high.bright > 0.7f)
        assertTrue(meter.hear(ShortArray(VoiceMeter.SIZE), 0f).bands.all { it == 0f })
    }

    @Test fun nothingIsPlannedOnADayThatIsOver() {
        val late = today.atTime(23, 45)
        val moves = Planner(listOf(task(1, today.minusDays(1)), task(2, today.minusDays(1), 600)), emptyList(), Settings(), late).plan(PlanMode.CATCH_UP)
        assertEquals(2, moves.size)
        assertTrue(moves.all { it.day == today.plusDays(1).toEpochDay() })
    }
}
