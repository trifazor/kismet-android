package app.kismet.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import app.kismet.R
import kotlin.math.*

val Hand = FontFamily(Font(R.font.caveat))

/** A circle drawn the way a hand does it: not quite round, and the end overshoots the start. */
fun DrawScope.handCircle(color: Color, seed: Int, center: Offset = this.center, radius: Float = size.minDimension / 2, width: Float = 1.8.dp.toPx()) {
    val path = Path()
    val turn = seed * 1.7f
    for (i in 0..44) {
        val a = turn + i / 40f * 2 * PI.toFloat()
        val r = radius * (0.92f + 0.05f * sin(a * 2 + seed) + 0.06f * i / 44f)
        val p = center + Offset(cos(a) * r, sin(a) * r * 0.95f)
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Scribbles over the circle, stroke by stroke, up to [progress]. */
fun DrawScope.scribble(color: Color, progress: Float, seed: Int, width: Float = 2.4.dp.toPx()) {
    if (progress <= 0f) return
    val full = Path()
    val r = size.minDimension / 2
    for (i in 0..11) {
        val along = -1f + i / 11f * 2f
        val half = sqrt(max(0f, 1f - along * along)) * r * (1.05f + 0.12f * sin(i * 2.3f + seed))
        val side = if (i % 2 == 0) -1 else 1
        // Strokes run across the diagonal, like filling in a box with a pen.
        val x = along * r * 0.9f
        val p = center + Offset(x * 0.7f + side * half * 0.7f, x * 0.7f - side * half * 0.7f)
        if (i == 0) full.moveTo(p.x, p.y) else full.lineTo(p.x, p.y)
    }
    val measure = PathMeasure().apply { setPath(full, false) }
    val part = Path()
    measure.getSegment(0f, measure.length * progress.coerceAtMost(1f), part)
    drawPath(part, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A hand-drawn circle that gets scribbled in when you finish something. */
@Composable
fun DoneToggle(done: Boolean, title: String, onToggle: () -> Unit, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface, touch: Dp = 48.dp, mark: Dp = 22.dp) {
    val haptics = LocalHapticFeedback.current
    val progress by animateFloatAsState(if (done) 1f else 0f, tween(if (done) 420 else 160, easing = LinearEasing), label = "done")
    val seed = remember(title) { title.hashCode() and 7 }
    val paper = MaterialTheme.colorScheme.surface
    Box(
        modifier.size(touch).toggleable(done, role = Role.Checkbox) {
            haptics.performHapticFeedback(if (done) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
            onToggle()
        }.semantics { contentDescription = title },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(mark)) {
            drawCircle(paper, size.minDimension / 2)
            handCircle(color, seed)
            scribble(color, progress, seed)
        }
    }
}

/** A magic wand in pen. It waves and throws sparks while it works. */
@Composable
fun Wand(busy: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val ink = MaterialTheme.colorScheme.onSurface
    val spark = MaterialTheme.colorScheme.primary
    val beat by rememberInfiniteTransition(label = "wand").animateFloat(0f, 1f, infiniteRepeatable(tween(if (busy) 260 else 1700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "beat")
    Box(
        modifier.size(60.dp).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, enabled = !busy, role = Role.Button) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm); onClick()
        }.semantics { contentDescription = if (busy) "Scheduling" else "Schedule loose tasks for the rest of today" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(42.dp).graphicsLayer { rotationZ = if (busy) (beat - 0.5f) * 34f else (beat - 0.5f) * 3f; transformOrigin = TransformOrigin(0.15f, 0.9f) }) {
            val u = size.minDimension / 42f
            fun pen(width: Float) = Stroke(width * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
            // The stick, with a dipped tip.
            drawPath(Path().apply { moveTo(4 * u, 35 * u); cubicTo(10 * u, 30 * u, 17 * u, 22 * u, 24 * u, 15.5f * u); lineTo(27 * u, 18.5f * u); cubicTo(20 * u, 25 * u, 13 * u, 32 * u, 7.5f * u, 38 * u); cubicTo(5 * u, 38.5f * u, 3.4f * u, 37 * u, 4.4f * u, 34.4f * u) }, ink, style = pen(1.9f))
            drawPath(Path().apply { moveTo(20 * u, 19.5f * u); lineTo(23 * u, 22.3f * u) }, ink, style = pen(1.9f))
            fun star(x: Float, y: Float, r: Float) {
                val c = Offset(x * u, y * u); val w = 2f * u
                drawLine(spark, c - Offset(r * u, 0.3f * u), c + Offset(r * u, 0.3f * u), w, StrokeCap.Round)
                drawLine(spark, c - Offset(-0.3f * u, r * u), c + Offset(-0.3f * u, r * u), w, StrokeCap.Round)
            }
            star(32f, 9f, 4.6f + beat * 1.6f)
            star(17f, 8f, 3.4f - beat * 1.6f)
            star(36f, 24f, 1.6f + beat * 1.8f)
        }
    }
}

/** The kismet face. Its mouth moves with [speaking]; [restless], it fidgets and mutters while it thinks. */
@Composable
fun Face(size: Dp, modifier: Modifier = Modifier, speaking: Speaking? = null, restless: Boolean = false) {
    val breath = rememberInfiniteTransition(label = "face")
    val tilt by breath.animateFloat(-1f, 1f, infiniteRepeatable(tween(if (restless) 380 else 1900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "tilt")
    val ink = MaterialTheme.colorScheme.onSurface
    val inside = MaterialTheme.colorScheme.primary
    Box(modifier.size(size).graphicsLayer {
        val open = speaking?.open ?: 0f
        rotationZ = tilt * (if (restless) 7f else 2.5f)
        // The head goes along with the voice a little; the mouth does the talking.
        scaleX = 1f + open * 0.03f
        scaleY = 1f + open * 0.07f
        transformOrigin = TransformOrigin(0.5f, 0.2f)
    }) {
        Icon(painterResource(R.drawable.face_open), null, Modifier.fillMaxSize(), tint = ink)
        Canvas(Modifier.fillMaxSize()) { mouth(speaking?.open ?: if (restless) max(0f, tilt) * 0.12f else 0f, speaking?.bright ?: 0.5f, ink, inside) }
    }
}
