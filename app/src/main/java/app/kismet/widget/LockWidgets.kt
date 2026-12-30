package app.kismet.widget

import android.content.Context
import android.graphics.Paint
import android.widget.RemoteViews
import app.kismet.CaptureActivity
import app.kismet.MainActivity
import app.kismet.R
import app.kismet.core.*

/** One UI offers these in two sizes, 1x1 and 2x1, and tints them to match its clock. */
abstract class LockWidget : PaperWidget(150f, 64f) {
    override fun look(context: Context, s: Settings) = Look.lock(s)

    protected fun sheet(context: Context, look: Look, w: Float, h: Float, about: String, intent: android.content.Intent, block: Sketch.() -> Unit): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_lock)
        val easel = Easel(context, views, look, w * h)
        easel.paper()
        easel.draw(views, R.id.pic, w, h, about, block)
        return views.opens(context, R.id.pic, intent)
    }

    protected fun tiny(w: Float) = w < 100
}

class LockNext : LockWidget() {
    override fun paint(context: Context, data: WidgetData, look: Look, w: Float, h: Float): RemoteViews {
        val next = data.next
        val intent = if (next == null) CaptureActivity.intent(context) else MainActivity.intent(context, "today", next.entry?.item?.id ?: 0)
        return sheet(context, look, w, h, next?.let { "${whenLabel(context, it, data)}, ${it.title}" } ?: "Nothing next", intent) {
            val mid = h / 2
            if (next == null) { if (tiny(w)) face(w / 2, mid, minOf(w, h) * 0.8f) else { face(30f, mid, 48f); write("nothing next", 58f, mid + 7, 23f, bold = true) }; return@sheet }
            val at = if (next.date == data.today) next.minute?.let { formatMinute(context, it) } ?: "today" else formatDay(next.date, data.today).take(3).lowercase()
            if (tiny(w)) {
                write(at, w / 2, mid - 2, 25f, room = w - 4, bold = true, align = Paint.Align.CENTER)
                line(w * 0.22f, mid + 4, w * 0.78f, mid + 3, ink, 1.6f, 1.5f)
                write(next.title, w / 2, mid + 21, 17f, room = w - 6, align = Paint.Align.CENTER)
            } else {
                line(16f, 2f, 16f, mid - 11, ink); line(16f, mid + 11, 16f, h - 2, ink, bend = -1f)
                if (next.event) dot(16f, mid, 5f) else check(16f, mid, 9f, false)
                val label = whenLabel(context, next, data).substringBefore(", ")
                val room = w - 33
                // A long title gets smaller and takes two lines before it loses its end.
                if (linesOf(next.title, 24f, room) == 1) { write(label, 32f, mid - 7, 19f, room = room); write(next.title, 32f, mid + 17, 24f, room = room, bold = true) }
                else { write(label, 32f, mid - 14, 17f, room = room); write(next.title, 32f, mid + 5, 20f, room = room, bold = true, lines = 2) }
            }
        }
    }
}

class LockLeft : LockWidget() {
    override fun paint(context: Context, data: WidgetData, look: Look, w: Float, h: Float): RemoteViews {
        val total = data.tasksToday
        val left = data.leftToday
        return sheet(context, look, w, h, if (left == 0) "All done today" else "$left left today", MainActivity.intent(context, "today")) {
            val mid = h / 2
            val x = if (tiny(w)) w / 2 else 31f
            circle(x, mid, 24f, ink and 0x00FFFFFF or 0x55000000, 2.6f)
            val part = if (total == 0) 1f else (total - left) / total.toFloat()
            if (part > 0) circle(x, mid, 24f, ink, 2.8f, part = part)
            if (left == 0) { line(x - 9, mid + 1, x - 3, mid + 8, ink, 3f, 0.5f); line(x - 3, mid + 8, x + 11, mid - 9, ink, 3f, -1f) }
            else write("$left", x, mid + 10, 31f, bold = true, room = 40f, align = Paint.Align.CENTER)
            if (tiny(w)) return@sheet
            // The count alone doesn't help much, so name the first two.
            val open = data.day(data.today).filter { !it.done && it.entry != null && !it.event }.take(2)
            when (open.size) {
                0 -> write("all done", 64f, mid + 8, 25f, bold = true)
                1 -> linesOf(open[0].title, 22f, w - 62).let { n -> write(open[0].title, 61f, if (n == 1) mid + 7 else mid - 4, if (n == 1) 22f else 20f, bold = true, room = w - 62, lines = 2) }
                else -> open.forEachIndexed { i, s -> write(s.title, 61f, mid - 4 + i * 22, 19f, bold = i == 0, room = w - 62) }
            }
        }
    }
}

class LockSpeak : LockWidget() {
    override fun paint(context: Context, data: WidgetData, look: Look, w: Float, h: Float) =
        sheet(context, look, w, h, "Speak to kismet", CaptureActivity.intent(context, voice = true)) {
            if (tiny(w)) face(w / 2, h / 2, minOf(w, h, 68f) * 0.95f)
            else { face(32f, h / 2, 56f); write("tell kismet", 63f, h / 2 + 8, 25f, bold = true, room = w - 64) }
        }
}
