package app.kismet.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import app.kismet.CaptureActivity
import app.kismet.MainActivity
import app.kismet.R
import app.kismet.core.*
import app.kismet.kismet
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/** A widget that is drawn by hand for the exact size it has, measured in dp. */
abstract class PaperWidget(val width: Float, val height: Float) : AppWidgetProvider() {
    abstract fun paint(context: Context, data: WidgetData, look: Look, w: Float, h: Float): RemoteViews
    open fun look(context: Context, s: Settings) = Look.home(context, s)

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        context.kismet.scope.launch { try { update(context, Widgets.load(context), ids) } finally { pending.finish() } }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = onUpdate(context, manager, intArrayOf(id))

    fun update(context: Context, data: WidgetData, ids: IntArray) {
        val manager = AppWidgetManager.getInstance(context)
        val look = look(context, context.kismet.prefs.settings.value)
        ids.forEach { id ->
            val o = manager.getAppWidgetOptions(id)
            // Upright, a widget has its smallest width and its largest height.
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 }?.toFloat() ?: width
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 }?.toFloat() ?: height
            manager.updateAppWidget(id, paint(context, data, look, w, h))
        }
    }
}

internal fun RemoteViews.opens(context: Context, id: Int, intent: Intent) = apply {
    setOnClickPendingIntent(id, PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
}

private fun RemoteViews.ticks(context: Context, id: Int, slot: Slot) {
    val item = slot.entry!!.item
    val intent = Intent(context, WidgetTick::class.java).setAction("toggle").setData(android.net.Uri.parse("kismet://toggle/${item.id}")).putExtra("id", item.id)
    setOnClickPendingIntent(id, PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    setContentDescription(id, if (slot.done) "Mark ${slot.title} as not done" else "Mark ${slot.title} as done")
}

private fun openSlot(context: Context, slot: Slot) = MainActivity.intent(context, if (slot.entry == null) "calendar" else "today", slot.entry?.item?.id ?: 0, slot.date.toEpochDay())
private fun day(date: LocalDate, pattern: String) = date.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))

/** "now, until 10:00", "09:00, 30 min" or "tomorrow 09:00". Never "in 2 h", which would go stale. */
internal fun whenLabel(context: Context, slot: Slot, data: WidgetData): String {
    val at = slot.minute?.let { formatMinute(context, it) }
    return when {
        slot.date != data.today -> listOfNotNull(formatDay(slot.date, data.today).replaceFirstChar(Char::lowercase), at).joinToString(" ")
        at == null -> "today"
        slot.minute <= data.now.minuteOfDay -> "now, until ${formatMinute(context, slot.end)}"
        else -> "$at, ${formatDuration(slot.duration)}"
    }
}

private sealed interface Row {
    data class Day(val date: LocalDate) : Row
    data class Thing(val slot: Slot, val late: Boolean = false) : Row
}

/** The agenda from now on: what is next in a loop, then as much of what follows as fits. */
class TodayReceiver : PaperWidget(340f, 300f) {
    private fun rows(data: WidgetData, focus: Slot?): List<Row> = buildList {
        val minute = data.now.minuteOfDay
        val late = data.overdue
        val lateIds = late.map { it.item.id }.toSet()
        fun isFocus(s: Slot) = focus != null && s.key == focus.key && s.date == focus.date
        val today = data.day(data.today).filter { it.entry?.item?.id !in lateIds && !isFocus(it) }
        today.filter { !it.done && !(it.minute != null && it.end <= minute) }.forEach { add(Row.Thing(it)) }
        late.forEach { add(Row.Thing(Slot(it.item.date!!, it.item.title, it.item.minute, it.item.duration, it), late = true)) }
        today.filter { it.done }.takeLast(2).forEach { add(Row.Thing(it)) }
        for (n in 1L..14L) {
            val date = data.today.plusDays(n)
            val day = data.day(date).filter { !it.done && !isFocus(it) }
            if (day.isEmpty()) continue
            add(Row.Day(date))
            day.forEach { add(Row.Thing(it)) }
        }
    }

    override fun paint(context: Context, data: WidgetData, look: Look, w: Float, h: Float): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_today)
        val easel = Easel(context, views, look, w * h)
        easel.paper()
        val header = h >= 150
        val wide = w >= 230
        val focus = data.next
        val inner = h - 12
        val fits = ((inner - (if (header) HEAD else 0f) - FOCUS - 4) / ROW).toInt().coerceIn(0, 12)
        val left = inner - (if (header) HEAD else 0f) - FOCUS - 4
        views.setViewVisibility(R.id.head, if (header) View.VISIBLE else View.GONE)
        if (header) {
            easel.draw(views, R.id.head_pic, w, HEAD, day(data.today, "EEEE d MMMM")) {
                val room = w - 20 - if (wide) 100 else 52
                val end = write(day(data.today, if (wide) "EEEE" else "EEE"), 20f, 40f, 35f, bold = true, room = room)
                write(day(data.today, if (w >= 360) "d MMMM" else if (wide) "d MMM" else "d"), end + 7, 40f, 21f, faint, room = room - end + 13)
                if (wide) mic(w - 74, 31f, 27f)
                plus(w - 30, 31f, 9.5f)
            }
            views.opens(context, R.id.head_pic, MainActivity.intent(context, "today")).opens(context, R.id.add, CaptureActivity.intent(context))
            views.setViewVisibility(R.id.mic, if (wide) View.VISIBLE else View.GONE)
            views.opens(context, R.id.mic, CaptureActivity.intent(context, true))
        }
        easel.draw(views, R.id.focus_pic, w, FOCUS, focus?.let { "${whenLabel(context, it, data)}, ${it.title}" } ?: "Nothing next") {
            loop(14f, 5f, w - 14, FOCUS - 5)
            if (focus == null) { face(48f, FOCUS / 2, 50f); write("nothing next", 84f, FOCUS / 2 + 9, 29f, room = w - 104) } else {
                val task = !focus.event
                val room = w - 32 - 24 - if (task) 40 else 0
                val end = write(whenLabel(context, focus, data), 32f, 32f, 20f, red, room)
                data.project(focus)?.let { write("#${it.name}", end + 8, 32f, 19f, pen(it), room - (end + 8 - 32), bold = true) }
                write(focus.title, 32f, 63f, 31f, bold = true, room = room)
                if (task) check(w - 44, FOCUS / 2, 14f, false, red)
            }
        }
        views.setViewVisibility(R.id.focus_check, if (focus != null && !focus.event) View.VISIBLE else View.GONE)
        if (focus == null) views.opens(context, R.id.focus_pic, CaptureActivity.intent(context)) else {
            views.opens(context, R.id.focus_pic, openSlot(context, focus))
            if (!focus.event) views.ticks(context, R.id.focus_check, focus)
        }
        views.removeAllViews(R.id.rows)
        val all = rows(data, focus)
        // A day's name alone on the last line says nothing.
        val shown = all.take(fits).dropLastWhile { it is Row.Day }
        // Rows share the space that is left, up to a point.
        val tall = if (shown.isEmpty()) ROW else (left / shown.size).coerceIn(ROW, 46f)
        val time = if (wide) 58f else 0f
        val spine = time + if (wide) 20f else 30f
        shown.forEachIndexed { i, row ->
            val slot = (row as? Row.Thing)?.slot
            val line = RemoteViews(context.packageName, R.layout.widget_row)
            val about = when (row) { is Row.Day -> day(row.date, "EEEE d"); is Row.Thing -> row.slot.title }
            line.setViewLayoutHeight(R.id.row, tall, android.util.TypedValue.COMPLEX_UNIT_DIP)
            easel.draw(line, R.id.row_pic, w, tall, about) {
                val mid = tall / 2
                val color = when { slot?.done == true -> faint; (row as? Row.Thing)?.late == true -> red; else -> ink }
                val gap = if (row is Row.Day) 13f else if (slot!!.event) 8f else 11f
                line(spine, 0f, spine, mid - gap, faint, bend = 0.7f)
                if (i < shown.lastIndex) line(spine, mid + gap, spine, tall, faint, bend = -0.7f)
                val x = spine + 21
                when (row) {
                    is Row.Day -> {
                        write("${row.date.dayOfMonth}", spine, mid + 7.5f, 23f, bold = true, room = 30f, align = Paint.Align.CENTER)
                        write(day(row.date, "EEEE"), x, mid + 7.5f, 25f, faint, w - x - 16)
                    }
                    is Row.Thing -> {
                        val at = if (row.late) day(row.slot.date, "EEE") else row.slot.minute?.let { formatMinute(context, it) }.orEmpty()
                        if (wide) write(at, time, mid + 6, 18f, color, 50f, align = Paint.Align.RIGHT)
                        if (row.slot.event) dot(spine, mid, 5f, color) else check(spine, mid, 9f, row.slot.done, color, row.slot.title.length % 6)
                        val more = if (i == shown.lastIndex) all.drop(shown.size).count { it is Row.Thing } else 0
                        val end = write((if (!wide && at.isNotEmpty()) "$at " else "") + row.slot.title, x, mid + 7, 23f, color, w - x - if (more > 0) 78 else 16, bold = (row.slot.entry?.item?.priority ?: 0) > 0, struck = row.slot.done)
                        if (more > 0) write("+$more more", w - 16, mid + 7, 18f, faint, 58f, align = Paint.Align.RIGHT)
                        else data.project(row.slot)?.let { write("#${it.name}", end + 7, mid + 7, 18f, pen(it), w - end - 23, bold = true) }
                    }
                }
            }
            when (row) {
                is Row.Day -> { line.opens(context, R.id.row_pic, MainActivity.intent(context, "calendar", day = row.date.toEpochDay())); line.setViewVisibility(R.id.row_check, View.GONE) }
                is Row.Thing -> {
                    line.opens(context, R.id.row_pic, openSlot(context, row.slot))
                    line.setViewVisibility(R.id.row_check, if (row.slot.event) View.GONE else View.VISIBLE)
                    line.setViewPadding(R.id.row_check, 0, 0, 0, 0)
                    if (!row.slot.event) line.ticks(context, R.id.row_check, row.slot)
                    line.setViewLayoutMargin(R.id.row_check, RemoteViews.MARGIN_START, spine - 22, android.util.TypedValue.COMPLEX_UNIT_DIP)
                }
            }
            views.addView(R.id.rows, line)
        }
        return views
    }

    private companion object { const val HEAD = 56f; const val FOCUS = 86f; const val ROW = 38f }
}

/** One thing, on the same line the agenda is drawn on. */
class NextReceiver : PaperWidget(250f, 120f) {
    override fun paint(context: Context, data: WidgetData, look: Look, w: Float, h: Float): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_next)
        val easel = Easel(context, views, look, w * h)
        easel.paper()
        val next = data.next
        val after = next?.let { n -> data.day(n.date).firstOrNull { !it.done && it.key != n.key && it.minute != null && it.minute >= (n.minute ?: 0) } }
        easel.draw(views, R.id.pic, w, h, next?.let { "${whenLabel(context, it, data)}, ${it.title}" } ?: "Nothing next") {
            if (next == null) { val s = minOf(h * 0.62f, 64f); face(18 + s / 2, h / 2, s); write("nothing next", 28 + s, h / 2 + 9, 29f, room = w - s - 40); return@draw }
            val tall = h >= 88
            val spine = 32f
            val x = 60f
            val room = w - x - 16
            val size = if (tall) 32f else 25f
            val lines = if (h >= 112) minOf(2, linesOf(next.title, size, room)) else 1
            val showAfter = after != null && h >= 118 + (lines - 1) * 28
            val block = (if (tall) 24 else 19) + lines * size * 0.95f + if (showAfter) 26 else 0
            val top = (h - block) / 2
            val y = top + (if (tall) 24 else 19) + size * 0.42f
            line(spine, 0f, spine, y - 17, faint); line(spine, y + 17, spine, h, faint, bend = -1f)
            if (next.event) dot(spine, y, 7f, red) else check(spine, y, if (tall) 14f else 12f, false, red)
            val end = write(whenLabel(context, next, data), x, top + 17, if (tall) 22f else 18f, red, room)
            data.project(next)?.let { write("#${it.name}", end + 8, top + 17, 19f, pen(it), w - end - 24, bold = true) }
            write(next.title, x, top + (if (tall) 24 else 19) + size * 0.75f, size, bold = true, room = room, lines = lines)
            if (showAfter) write("then ${formatMinute(context, after.minute!!)} ${after.title}", x, top + block - 3, 19f, faint, room)
        }
        if (next == null) views.opens(context, R.id.pic, CaptureActivity.intent(context)) else views.opens(context, R.id.pic, openSlot(context, next))
        views.setViewVisibility(R.id.check, if (next != null && !next.event) View.VISIBLE else View.GONE)
        if (next != null && !next.event) views.ticks(context, R.id.check, next)
        return views
    }
}

/** A line to write on, or just the microphone when it is small. */
class CaptureReceiver : PaperWidget(340f, 70f) {
    override fun paint(context: Context, data: WidgetData, look: Look, w: Float, h: Float): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_capture)
        val easel = Easel(context, views, look, w * 64)
        easel.paper()
        val wide = w >= 150
        val side = if (wide) w else 64f
        easel.draw(views, R.id.pic, side, 64f, if (wide) "Add to kismet" else "Speak to kismet") {
            if (wide) { face(40f, 31f, 46f); write("what's up?", 74f, 40f, 27f, faint, w - 140); line(74f, 47f, w - 74, 46f, faint, 1.2f, 1.6f); mic(w - 38, 32f, 30f, red) }
            else { circle(32f, 32f, 28f, red, 2f); mic(32f, 32f, 32f) }
        }
        views.opens(context, R.id.pic, CaptureActivity.intent(context, !wide))
        views.setViewVisibility(R.id.mic, if (wide) View.VISIBLE else View.GONE)
        return views.opens(context, R.id.mic, CaptureActivity.intent(context, true))
    }
}

/** The next days, one line each. Named Month so widgets that are already placed keep working. */
class MonthReceiver : PaperWidget(340f, 300f) {
    override fun paint(context: Context, data: WidgetData, look: Look, w: Float, h: Float): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_week)
        val easel = Easel(context, views, look, w * h)
        easel.paper()
        val days = ((h - 16) / 35).toInt().coerceIn(1, 7)
        val row = (h - 16) / days
        easel.draw(views, R.id.pic, w, h, "The next $days days") {
            for (n in 0 until days) {
                val date = data.today.plusDays(n.toLong())
                val slots = data.day(date).filter { !it.done && !(n == 0 && it.minute != null && it.end <= data.now.minuteOfDay) }
                val mid = 8 + row * n + row / 2
                if (n > 0) line(18f, mid - row / 2, w - 18, mid - row / 2, faint and 0x00FFFFFF or 0x50000000, 1f, 1.4f)
                write(day(date, "EEE"), 52f, mid + 6, 19f, if (n == 0) red else faint, 48f, align = Paint.Align.RIGHT)
                if (n == 0) circle(75f, mid, minOf(16f, row / 2), red, 1.8f, 3)
                write("${date.dayOfMonth}", 75f, mid + 8, 25f, if (n == 0) red else ink, 34f, bold = true, align = Paint.Align.CENTER)
                val marks = slots.size >= 2
                write(slots.joinToString(", ") { it.title }, 101f, mid + 7, 22f, room = w - 101 - if (marks) 46 else 16)
                if (marks) tally(w - 16, mid, slots.size)
            }
        }
        ROWS.forEachIndexed { n, id ->
            views.setViewVisibility(id, if (n < days) View.VISIBLE else View.GONE)
            views.opens(context, id, MainActivity.intent(context, "calendar", day = data.today.plusDays(n.toLong()).toEpochDay()))
        }
        return views
    }

    private companion object { val ROWS = listOf(R.id.d0, R.id.d1, R.id.d2, R.id.d3, R.id.d4, R.id.d5, R.id.d6) }
}

/** Handles taps on a circle, and redraws the widgets when something starts or ends. */
class WidgetTick : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        context.kismet.scope.launch {
            try {
                val id = intent.getLongExtra("id", 0)
                if (intent.action == "toggle" && id != 0L) context.kismet.repo.edit { if (find(id)?.item?.done == true) reopen(id) else complete(id) }
                else Widgets.refresh(context)
            } finally { pending.finish() }
        }
    }
}
