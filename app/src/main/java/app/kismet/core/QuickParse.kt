package app.kismet.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

/** Reads "call mum tomorrow 5pm for 20 min every week !" on the device, with no network. English only. */
object QuickParse {
    private const val DAYS = "monday|tuesday|wednesday|thursday|friday|saturday|sunday"
    private const val MONTHS = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
    private const val DATE = "today|tonight|tomorrow|(?:next |this )?(?:$DAYS)|next week|in \\d+ (?:days?|weeks?)|" +
        "\\d{4}-\\d{1,2}-\\d{1,2}|\\d{1,2}\\.\\d{1,2}\\.(?:\\d{4})?|\\d{1,2}(?:st|nd|rd|th)? (?:$MONTHS)|(?:$MONTHS) \\d{1,2}(?:st|nd|rd|th)?"
    private const val CLOCK = "(\\d{1,2})(?:[:.](\\d{2}))?\\s?(am|pm)?"
    private val EVENT_WORDS = Regex("\\b(meeting|appointment|dinner|lunch|brunch|party|flight|concert|birthday|interview|wedding)\\b", RegexOption.IGNORE_CASE)

    private val REQUEST = Regex(
        "^\\s*(move|reschedule|postpone|push|shift|cancel|delete|remove|clear|mark|plan|organi[sz]e|prepare|break|split|shrink|lighten|help|what|when|which|how|where|who|do i|am i|is there|can you|could you|show|tell|make|change|rename|set|i need|i have|i want|i'm|today is|too much)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Whether [text] asks for something, rather than simply naming one task to write down. */
    fun isRequest(text: String): Boolean =
        REQUEST.containsMatchIn(text) || text.contains('?') || text.count { it == ',' || it == '\n' } >= 2 || text.trim().split(Regex("\\s+")).size > 14

    private val HASH = Regex("(?<=^|\\s)#([\\p{L}\\d][\\p{L}\\d_-]*)")
    private val MANAGE = Regex("^\\s*(?:please )?(move|reschedule|postpone|push|shift|cancel|delete|remove|clear|mark|undo|complete|finish|rename|shrink|lighten|show|tell|what|when|which|how|where|who|why|do i|am i|is|are|can|could|should|thanks?|hi|hello|hey)\\b", RegexOption.IGNORE_CASE)

    /** Splits "call the printer #thesis" into the text and the project it names. */
    fun splitProject(input: String): Pair<String, String?> {
        val hit = HASH.find(input) ?: return input to null
        return input.removeRange(hit.range).replace(Regex(" {2,}"), " ").trim() to projectName(hit.groupValues[1])
    }

    /** "the kismet project" and "#kismet" are both just "kismet". */
    fun projectName(raw: String): String =
        raw.trim().removePrefix("#").replace('_', ' ').replace(Regex("^the |\\s+project$", RegexOption.IGNORE_CASE), "").trim()

    /** Whether [text] can be written down as it is, because it neither asks something nor manages what is there. */
    fun isNote(text: String): Boolean = !text.contains('?') && !MANAGE.containsMatchIn(text)

    fun parse(input: String, now: LocalDateTime, eventLead: Int = 10): Item {
        var text = " $input "
        fun take(pattern: String): MatchResult? {
            val m = Regex("(?<=\\s)(?:$pattern)(?=[\\s,.!?])", RegexOption.IGNORE_CASE).find(text) ?: return null
            text = text.replaceRange(m.range, " ")
            return m
        }
        val today = now.toLocalDate()

        val bangs = Regex("(?<=\\s)(!{1,3})(?=\\s)|(!{2,3})(?=\\s)").find(text)
        val priority = bangs?.let {
            text = text.replaceRange(it.range, " ")
            if (it.value.length == 1) 1 else 2
        } ?: 0

        var remind = take("(?:and )?(?:remind me )?(\\d+)\\s?(min(?:ute)?s?|h(?:ou)?rs?|h|m) (?:before|earlier)")?.let { minutes(it.groupValues[1], it.groupValues[2]) }
        val asked = Regex("^\\s*remind me (?:to |about )?", RegexOption.IGNORE_CASE).find(text)?.also { text = " " + text.substring(it.range.last + 1) } != null

        var date: LocalDate? = null
        var minute: Int? = null
        var duration: Int? = null
        var range = false

        val repeat = take("every ($DAYS)")?.let {
            date = weekday(it.groupValues[1], today)
            Repeat.WEEKLY
        } ?: take("every (?:day|morning)|daily")?.let { Repeat.DAILY }
            ?: take("(?:every|on) (?:weekdays?|workdays?)")?.let { Repeat.WEEKDAYS }
            ?: take("every week|weekly")?.let { Repeat.WEEKLY }
            ?: take("every month|monthly")?.let { Repeat.MONTHLY }
            ?: take("every year|yearly|annually")?.let { Repeat.YEARLY }
            ?: Repeat.NONE

        take("in (\\d+|an?|half an)\\s?(min(?:ute)?s?|h(?:ou)?rs?|hour|h|m)")?.let {
            val n = when (it.groupValues[1].lowercase()) {
                "a", "an" -> if (it.groupValues[2].startsWith("h", true)) 60 else 1
                "half an" -> 30
                else -> minutes(it.groupValues[1], it.groupValues[2])
            }
            val at = now.plusMinutes(n.toLong())
            date = at.toLocalDate()
            minute = at.minuteOfDay
        }

        take("for (\\d+(?:[.,]\\d)?)\\s?(min(?:ute)?s?|h(?:ou)?rs?|h|m)(?:\\s?(\\d{1,2})\\s?(?:min(?:ute)?s?|m)?)?|for (an|half an) hour")?.let {
            duration = when (it.groupValues[4].lowercase()) {
                "an" -> 60
                "half an" -> 30
                else -> minutes(it.groupValues[1], it.groupValues[2]) + (it.groupValues[3].toIntOrNull() ?: 0)
            }
        }

        val beforeDeadline = text
        val deadline = take("(?:by|before|due(?: on)?) ($DATE)")?.let { m -> date(m.groupValues[1], today) ?: null.also { text = beforeDeadline } }

        val beforeDate = text
        take("(?:on |this )?($DATE)")?.let {
            val found = date(it.groupValues[1], today)
            // An impossible date like 31.2. stays in the title.
            if (found == null) text = beforeDate else date = found
            if (it.groupValues[1].equals("tonight", true)) minute = 20 * 60
        }

        val beforeRange = text
        // A bare number is only a time inside a range, after "at", or with am/pm or a colon.
        take("(?:from |at )?$CLOCK\\s?(?:-|–|to|until)\\s?$CLOCK")?.let { m ->
            val g = m.groupValues
            val explicit = g[2].isNotEmpty() || g[3].isNotEmpty() || g[5].isNotEmpty() || g[6].isNotEmpty() || m.value.trim().startsWith("from", true) || m.value.trim().startsWith("at", true)
            val from = clock(g[1], g[2], g[3].ifEmpty { g[6] })
            val to = clock(g[4], g[5], g[6])
            if (explicit && from != null && to != null) {
                val start = if (from > to && g[3].isEmpty() && g[6].equals("pm", true)) from - 720 else from
                if (to > start) {
                    minute = start; duration = to - start; range = true
                    return@let
                }
            }
            text = beforeRange
        }
        if (!range) {
            (take("(?:at |@\\s?)(noon|midday|midnight)|(noon|midday)")?.let { if (it.value.contains("midnight", true)) 0 else 720 }
                ?: take("(?:at |@\\s?)$CLOCK")?.let {
                    val g = it.groupValues
                    val value = clock(g[1], g[2], g[3])
                    // "at 5" almost always means the afternoon.
                    if (value != null && g[3].isEmpty() && g[2].isEmpty() && value in 60..6 * 60) value + 720 else value
                }
                ?: take("(\\d{1,2})(?:[:.](\\d{2}))?\\s?(am|pm)|(\\d{1,2}):(\\d{2})")?.let {
                    val g = it.groupValues
                    if (g[3].isNotEmpty()) clock(g[1], g[2], g[3]) else clock(g[4], g[5], "")
                })?.let { minute = it }
        }

        if (date == null && minute != null) date = if (minute!! > now.minuteOfDay) today else today.plusDays(1)
        if (date == null && repeat != Repeat.NONE) {
            date = if (repeat == Repeat.WEEKDAYS && today.dayOfWeek >= DayOfWeek.SATURDAY) today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) else today
        }

        val title = text.replace(Regex("\\s+"), " ").trim().trim(',', ' ').replace(Regex("\\s+(at|on|by|from)$", RegexOption.IGNORE_CASE), "")
            .replaceFirstChar { it.uppercase() }
        val event = minute != null && !asked && (range || EVENT_WORDS.containsMatchIn(title))
        if (remind == null && minute != null) remind = if (event) eventLead else 0
        return Item(
            title = title, event = event, day = date?.toEpochDay(), minute = minute,
            duration = (duration ?: if (event) 60 else 30).coerceIn(5, 1440), priority = priority,
            deadline = deadline?.toEpochDay(), repeat = repeat, remind = remind,
        )
    }

    private fun minutes(n: String, unit: String): Int {
        val value = n.replace(',', '.').toDoubleOrNull() ?: 0.0
        return (if (unit.startsWith("h", true)) value * 60 else value).coerceAtMost(100_000.0).toInt()
    }

    private fun clock(h: String, m: String, half: String): Int? {
        var hour = h.toIntOrNull() ?: return null
        val min = m.toIntOrNull() ?: 0
        if (half.isNotEmpty()) {
            if (hour !in 1..12) return null
            hour = hour % 12 + if (half.equals("pm", true)) 12 else 0
        }
        return if (hour in 0..23 && min in 0..59) hour * 60 + min else null
    }

    private fun weekday(name: String, today: LocalDate): LocalDate =
        today.with(TemporalAdjusters.nextOrSame(DayOfWeek.valueOf(name.uppercase())))

    private fun date(raw: String, today: LocalDate): LocalDate? = runCatching {
        val s = raw.lowercase()
        when {
            s == "today" || s == "tonight" -> today
            s == "tomorrow" -> today.plusDays(1)
            s == "next week" -> today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            s.startsWith("in ") -> s.split(" ").let { (_, n, unit) -> if (unit.startsWith("w")) today.plusWeeks(n.toLong()) else today.plusDays(n.toLong()) }
            Regex("\\d{4}-.*").matches(s) -> s.split("-").map { it.toInt() }.let { (y, m, d) -> LocalDate.of(y, m, d) }
            Regex("\\d{1,2}\\.\\d{1,2}\\..*").matches(s) -> s.split(".").let { p ->
                if (p[2].isNotEmpty()) LocalDate.of(p[2].toInt(), p[1].toInt(), p[0].toInt()) else upcoming(p[1].toInt(), p[0].toInt(), today)
            }
            s.any(Char::isDigit) -> {
                val month = Regex("[a-z]{3,}").findAll(s).map { it.value.take(3) }.first { it in MONTH_KEYS }
                upcoming(MONTH_KEYS.indexOf(month) + 1, Regex("\\d+").find(s)!!.value.toInt(), today)
            }
            else -> {
                val name = s.substringAfterLast(' ')
                if (s.startsWith("next ")) today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).with(TemporalAdjusters.nextOrSame(DayOfWeek.valueOf(name.uppercase())))
                else weekday(name, today)
            }
        }
    }.getOrNull()

    private val MONTH_KEYS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private fun upcoming(month: Int, day: Int, today: LocalDate): LocalDate =
        LocalDate.of(today.year, month, day).let { if (it < today) it.plusYears(1) else it }
}
