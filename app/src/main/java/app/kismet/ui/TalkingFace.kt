package app.kismet.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.*
import app.kismet.core.Voice
import kotlin.math.*
import kotlinx.coroutines.flow.StateFlow

/** Eases the measurements between two moments of sound. Written every frame, read only while drawing. */
class Speaking {
    var open by mutableFloatStateOf(0f); internal set
    var bright by mutableFloatStateOf(0.5f); internal set
    val bands = FloatArray(Voice.BANDS)
    val wave = FloatArray(Voice.WAVE)
    internal var frame by mutableLongStateOf(0L)

    internal fun follow(v: Voice, seconds: Float) {
        // A mouth snaps open and falls shut a little slower. That also makes it keep pace with fast speech.
        fun ease(now: Float, to: Float, up: Float, down: Float) = now + (to - now) * (1 - exp(-seconds * if (to > now) up else down))
        open = ease(open, v.level, 42f, 20f)
        if (v.level > 0.08f) bright = ease(bright, v.bright, 16f, 16f)
        for (i in bands.indices) bands[i] = ease(bands[i], v.bands[i], 34f, 9f)
        for (i in wave.indices) wave[i] = ease(wave[i], v.wave[i], 30f, 30f)
    }
}

@Composable
fun rememberSpeaking(voice: StateFlow<Voice>): Speaking {
    val speaking = remember { Speaking() }
    LaunchedEffect(voice) {
        var last = 0L
        while (true) withFrameNanos { t ->
            speaking.follow(voice.value, if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceAtMost(0.1f))
            last = t
            speaking.frame = t
        }
    }
    return speaking
}

/**
 * The voice behind the face. Every pen stroke is a frequency: low ones at the edges, where a voice is strongest
 * and the head doesn't cover them, high ones towards the middle. They are as tall as the frequency is strong. The line across is the sound wave itself.
 */
@Composable
fun VoicePrint(speaking: Speaking, modifier: Modifier = Modifier) {
    val pen = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        speaking.frame
        val middle = size.height / 2
        val gap = size.width / 2 / (Voice.BANDS + 0.5f)
        for (i in 0 until Voice.BANDS) {
            val tall = 2.dp.toPx() + speaking.bands[i] * middle * 0.94f
            for (side in intArrayOf(-1, 1)) {
                val x = center.x + side * (Voice.BANDS - i - 0.5f) * gap
                // Leaning a little, and never quite the same twice.
                val lean = sin(i * 2.7f + side) * 2.dp.toPx()
                val up = tall * (1 + 0.08f * sin(i * 5.1f + side)); val down = tall * (1 + 0.08f * cos(i * 3.3f - side))
                drawLine(pen.copy(alpha = (0.16f + 0.24f * speaking.bands[i])), Offset(x + lean, middle - up), Offset(x - lean, middle + down), 3.2.dp.toPx(), StrokeCap.Round)
            }
        }
        val path = Path()
        for (i in speaking.wave.indices) {
            val t = i / (speaking.wave.size - 1f)
            // Calm at both ends, like a string that is tied down.
            val y = middle - speaking.wave[i] * middle * 0.8f * sin(t * PI.toFloat())
            if (i == 0) path.moveTo(0f, y) else path.lineTo(t * size.width, y)
        }
        drawPath(path, ink.copy(alpha = 0.32f), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The drawn mouth, in the coordinates of the original drawing (1100 wide). Closed, it is the original line. */
internal fun DrawScope.mouth(open: Float, bright: Float, ink: Color, inside: Color) {
    val u = size.minDimension / 1100f
    fun at(x: Float, y: Float) = Offset(x * u, y * u)
    val gape = sqrt(open.coerceIn(0f, 1f))
    // "Oh" pulls the corners in, "ee" stretches them.
    val pull = gape * (0.42f - 0.5f * bright)
    val drop = gape * (108f - 34f * bright)
    val lift = gape * (34f - 14f * bright)
    fun x(v: Float) = v + (640 - v) * pull
    val left = at(x(372f), 918 - gape * 6); val right = at(x(903f), 864 + gape * 34)
    val lips = Path().apply {
        moveTo(left.x, left.y)
        cubicTo(x(520f) * u, (912 - lift * 1.3f) * u, x(745f) * u, (916 - lift * 1.3f) * u, right.x, right.y)
        cubicTo(x(790f) * u, (912 + drop * 1.28f) * u, x(500f) * u, (912 + drop * 1.36f) * u, left.x, left.y)
        close()
    }
    if (gape > 0.06f) drawPath(lips, inside.copy(alpha = min(1f, gape * 2.2f)))
    drawPath(lips, ink, style = Stroke(17 * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
