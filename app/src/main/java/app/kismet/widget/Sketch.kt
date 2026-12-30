package app.kismet.widget

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.graphics.*
import android.graphics.drawable.Icon
import android.text.*
import android.widget.RemoteViews
import app.kismet.R
import app.kismet.core.*
import kotlin.math.*

/** Paper strength (0 to 1) and pen colour. A null [dark] follows the phone's dark mode. */
data class Look(val paper: Float, val dark: Boolean?) {
    companion object {
        fun home(context: Context, s: Settings) = Look(s.widgetPaper / 100f, when (s.widgetInk) {
            WidgetInk.WHITE -> true
            WidgetInk.BLACK -> false
            // Once the paper is mostly gone, the wallpaper decides what can be read.
            WidgetInk.AUTO -> if (s.widgetPaper >= 50) null else !wallpaperIsBright(context)
        })

        /** One UI recolours lock widgets itself, so they are always drawn in white. */
        fun lock(s: Settings) = Look(s.lockPaper / 100f, true)

        private fun wallpaperIsBright(context: Context) = runCatching {
            WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)!!.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        }.getOrDefault(false)
    }
}

/** A canvas measured in dp, with the app's handwriting and pen strokes. */
class Sketch(private val context: Context, private val canvas: Canvas, val w: Float, val h: Float, private val dark: Boolean, private val glow: Boolean) {
    val ink = if (dark) 0xFFF7F5EF.toInt() else 0xFF161612.toInt()
    val faint = if (dark) (if (glow) 0xFFE6E1D6 else 0xFFC4BFB4).toInt() else (if (glow) 0xFF34322C else 0xFF57544C).toInt()
    val red = if (dark) 0xFFFF987F.toInt() else 0xFFB33520.toInt()
    fun pen(project: Project): Int = (if (dark) DARK_PENS else LIGHT_PENS).let { it[project.color.mod(it.size)].toInt() }

    /** Without paper behind them, strokes need a soft edge to stay readable on a busy wallpaper. */
    private fun Paint.lit() = apply { if (glow) setShadowLayer(3.5f, 0f, 0.6f, if (dark) 0xB0000000.toInt() else 0xB0FFFFFF.toInt()) }
    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }.lit()
    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }.lit()

    /** Writes [text] with its first baseline at [y]. Returns where it ends. */
    fun write(text: String, x: Float, y: Float, size: Float, color: Int = ink, room: Float = w - x, bold: Boolean = false, struck: Boolean = false, lines: Int = 1, align: Paint.Align = Paint.Align.LEFT): Float {
        if (room <= 4f || text.isEmpty()) return x
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = hand(context); textSize = size; this.color = color; isFakeBoldText = bold; isStrikeThruText = struck; isSubpixelText = true
        }.lit() as TextPaint
        val wide = min(room, ceil(Layout.getDesiredWidth(text, paint)) + 3f)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, max(1, wide.toInt())).setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(0f, 0.88f).build()
        val left = when (align) { Paint.Align.RIGHT -> x - wide; Paint.Align.CENTER -> x - wide / 2; else -> x }
        canvas.save()
        canvas.translate(left, y - layout.getLineBaseline(0))
        layout.draw(canvas)
        canvas.restore()
        return left + wide
    }

    fun linesOf(text: String, size: Float, room: Float): Int {
        val paint = TextPaint().apply { typeface = hand(context); textSize = size; isFakeBoldText = true }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, max(1, room.toInt())).build().lineCount
    }

    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int = faint, width: Float = 1.5f, bend: Float = 1f) {
        val dx = x2 - x1; val dy = y2 - y1; val len = max(1f, hypot(dx, dy)); val nx = -dy / len * bend; val ny = dx / len * bend
        canvas.drawPath(Path().apply { moveTo(x1, y1); cubicTo(x1 + dx * 0.33f + nx, y1 + dy * 0.33f + ny, x1 + dx * 0.66f - nx, y1 + dy * 0.66f - ny, x2, y2) }, stroke(color, width))
    }

    /** Not quite round, and the end overshoots the start. [part] draws only the beginning. */
    fun circle(x: Float, y: Float, r: Float, color: Int = ink, width: Float = 1.8f, seed: Int = 1, part: Float = 1f) {
        val path = Path()
        for (i in 0..(44 * part).toInt()) {
            val a = -1.5f + seed * 0.4f + i / 40f * 2 * PI.toFloat()
            val q = r * (0.94f + 0.04f * sin(a * 2 + seed) + 0.06f * i / 44f)
            if (i == 0) path.moveTo(x + cos(a) * q, y + sin(a) * q) else path.lineTo(x + cos(a) * q, y + sin(a) * q)
        }
        canvas.drawPath(path, stroke(color, width))
    }

    fun dot(x: Float, y: Float, r: Float, color: Int = ink) = canvas.drawCircle(x, y, r, fill(color))

    fun check(x: Float, y: Float, r: Float, done: Boolean, color: Int = ink, seed: Int = 1) {
        circle(x, y, r, color, if (r > 11) 2.1f else 1.7f, seed)
        if (!done) return
        val path = Path()
        for (i in 0..9) {
            val t = -1f + i / 9f * 2
            val half = sqrt(max(0f, 1 - t * t)) * r
            val side = if (i % 2 == 0) -1 else 1
            val px = x + t * r * 0.6f + side * half * 0.7f; val py = y + t * r * 0.6f - side * half * 0.7f
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        canvas.drawPath(path, stroke(color, 2f))
    }

    /** The loop around whatever matters now, drawn round twice. */
    fun loop(l: Float, t: Float, r: Float, b: Float, color: Int = red) {
        val bw = r - l; val bh = b - t
        for (n in 0..1) {
            val o = n * 2f
            canvas.drawPath(Path().apply {
                moveTo(l + bw * 0.1f, t + 1 + o)
                cubicTo(l + bw * 0.4f, t - 2.5f + o, l + bw * 0.75f, t + 3 - o, l + bw * 0.95f, t + 2 + o)
                cubicTo(r + 2.5f - o, t + bh * 0.12f, r - 1.5f + o, t + bh * 0.8f, l + bw * 0.96f, b - 2.5f + o)
                cubicTo(l + bw * 0.7f, b + 2 - o, l + bw * 0.3f, b - 3.5f + o, l + bw * 0.04f, b - 1.5f - o)
                cubicTo(l - 2.5f + o, t + bh * 0.8f, l + 2 - o, t + bh * 0.2f, l + bw * 0.04f, t + 4 - o)
                lineTo(l + bw * 0.14f, t - 1 + o)
            }, stroke(if (n == 0) color else color and 0x00FFFFFF or 0x70000000, 1.8f))
        }
    }

    fun plus(x: Float, y: Float, r: Float, color: Int = red) { line(x + 0.4f, y - r, x - 0.4f, y + r, color, 2.4f); line(x - r, y + 0.7f, x + r, y - 0.7f, color, 2.4f) }

    fun mic(x: Float, y: Float, s: Float, color: Int = ink) {
        fun p(v: Float) = v * s / 24f
        val pen = stroke(color, p(1.9f))
        canvas.save(); canvas.translate(x - s / 2, y - s / 2)
        canvas.drawPath(Path().apply { moveTo(p(12.2f), p(2.8f)); cubicTo(p(9.6f), p(2.7f), p(8.6f), p(4.4f), p(8.7f), p(6.6f)); lineTo(p(8.6f), p(10.8f)); cubicTo(p(8.6f), p(13.2f), p(10f), p(14.5f), p(12.1f), p(14.4f)); cubicTo(p(14.3f), p(14.3f), p(15.4f), p(13f), p(15.3f), p(10.7f)); lineTo(p(15.4f), p(6.4f)); cubicTo(p(15.4f), p(4.2f), p(14.4f), p(2.8f), p(11.8f), p(2.9f)) }, pen)
        canvas.drawPath(Path().apply { moveTo(p(5.4f), p(10.8f)); cubicTo(p(5.5f), p(15.4f), p(8f), p(17.7f), p(12.1f), p(17.6f)); cubicTo(p(16.2f), p(17.5f), p(18.5f), p(15f), p(18.7f), p(10.6f)); moveTo(p(12.1f), p(17.8f)); lineTo(p(11.9f), p(21.3f)); moveTo(p(8.6f), p(21.5f)); lineTo(p(15.5f), p(21.2f)) }, pen)
        canvas.restore()
    }

    fun face(x: Float, y: Float, s: Float, color: Int = ink) {
        val d = context.getDrawable(R.drawable.face)!!.mutate()
        d.setTint(color)
        d.setBounds((x - s / 2).toInt(), (y - s / 2).toInt(), (x + s / 2).toInt(), (y + s / 2).toInt())
        d.draw(canvas)
    }

    fun tally(right: Float, y: Float, count: Int, color: Int = red) {
        val n = min(count, 5)
        val left = right - (if (n == 5) 4 else n) * 4.5f
        for (i in 0 until min(n, 4)) line(left + i * 4.5f + 0.6f, y - 6, left + i * 4.5f, y + 6, color, 1.7f, 0.4f)
        if (n == 5) line(left - 2.5f, y + 4, right - 2, y - 4, color, 1.7f, 0.4f)
    }

    companion object {
        private val LIGHT_PENS = longArrayOf(0xFF2B5FA8, 0xFF2F7548, 0xFF8A4B9C, 0xFF9A5B00, 0xFF0F7078, 0xFFAD3A6B)
        private val DARK_PENS = longArrayOf(0xFF93BDF5, 0xFF8FD3A4, 0xFFD9A5E8, 0xFFF0BE6B, 0xFF7FD0D6, 0xFFF59DBF)
        private var face: Typeface? = null
        fun hand(context: Context): Typeface = face ?: context.applicationContext.resources.getFont(R.font.caveat).also { face = it }
    }
}

/** Puts drawings into one RemoteViews, within the memory a widget may use. [area] is everything drawn, in square dp. */
class Easel(private val context: Context, val views: RemoteViews, private val look: Look, area: Float) {
    private val scale = min(context.resources.displayMetrics.density, sqrt(BUDGET / (4f * area * if (look.dark == null) 2 else 1)))

    fun draw(into: RemoteViews, id: Int, w: Float, h: Float, about: String, block: Sketch.() -> Unit) {
        fun picture(dark: Boolean): Bitmap {
            val bitmap = Bitmap.createBitmap(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap).apply { scale(scale, scale) }
            Sketch(context, canvas, w, h, dark, look.paper < 0.6f).block()
            return bitmap
        }
        if (look.dark != null) into.setImageViewBitmap(id, picture(look.dark))
        else into.setIcon(id, "setImageIcon", Icon.createWithBitmap(picture(false)), Icon.createWithBitmap(picture(true)))
        into.setContentDescription(id, about)
    }

    fun paper(id: Int = R.id.paper) {
        val light = 0xFFF7F5EF.toInt(); val night = 0xFF1A1917.toInt()
        views.setColorInt(id, "setColorFilter", if (look.dark == true) night else light, if (look.dark == false) light else night)
        views.setInt(id, "setImageAlpha", (look.paper * 255).roundToInt())
    }

    private companion object { const val BUDGET = 8_000_000f }
}
