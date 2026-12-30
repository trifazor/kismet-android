package app.kismet.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kismet.core.PlanMode
import kotlin.math.*

@Composable
fun Compass(vm: AppViewModel, onCapture: (voice: Boolean, place: Place?) -> Unit, content: @Composable BoxScope.() -> Unit) {
    val haptic = LocalHapticFeedback.current
    val settings by vm.settingsOpen.collectAsStateWithLifecycle()
    val actions = listOf("Now", "Days", "Tasks", "Projects", "Add", "Voice", "Plan", "Settings")
    var center by remember { mutableStateOf<Offset?>(null) }
    var selected by remember { mutableIntStateOf(-1) }
    val radius = with(LocalDensity.current) { 116.dp.toPx() }
    fun vector(i: Int): Offset {
        val angle = (i * 2 * PI / actions.size - PI/2).toFloat()
        return Offset(cos(angle), sin(angle)) * radius
    }
    fun choose(i: Int, place: Place? = null) {
        center = null
        selected = -1
        if (i < 0) return
        vm.settingsOpen.value = i == 7
        when (i) {
            0 -> vm.goTo(null)
            1 -> vm.tab.value = Tab.DAYS
            2 -> vm.tab.value = Tab.TASKS
            3 -> vm.tab.value = Tab.PROJECTS
            4, 5 -> onCapture(i == 5, place)
            6 -> vm.requestPlan(PlanMode.SMART)
        }
    }
    Box(Modifier.fillMaxSize().semantics {
        customActions = actions.mapIndexed { i, label -> CustomAccessibilityAction(label) { choose(i); true } }
    }.pointerInput(radius, settings) {
        var last = -1000L
        var previous = Offset.Zero
        awaitEachGesture {
            val down = awaitFirstDown(false, PointerEventPass.Initial)
            val start = down.position
            val slop = viewConfiguration.touchSlop
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val p = event.changes.first()
                    if (event.changes.size == 2 && !settings) {
                        // Pinch to see more days, spread to come back to the hours.
                        fun spread(e: PointerEvent) = (e.changes[0].position - e.changes[1].position).getDistance()
                        val before = spread(event)
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            e.changes.forEach { it.consume() }
                            if (e.changes.size != 2 || e.changes.any { !it.pressed }) break
                            val ratio = spread(e) / before
                            if (ratio < .72f && vm.tab.value != Tab.DAYS) { vm.tab.value = Tab.DAYS; haptic.performHapticFeedback(HapticFeedbackType.LongPress); break }
                            if (ratio > 1.4f && vm.tab.value == Tab.DAYS) { vm.goTo(null); haptic.performHapticFeedback(HapticFeedbackType.LongPress); break }
                        }
                        last = -1000L
                        break
                    }
                    if (event.changes.size != 1 || (p.position-start).getDistance() > slop) {
                        last = -1000L
                        break
                    }
                    if (!p.pressed) {
                        if (down.uptimeMillis-last in viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis &&
                            (start-previous).getDistance() < slop*4) {
                            p.consume()
                            last = -1000L
                            choose(4, vm.placeAt(start.y))
                        } else {
                            previous = start
                            last = p.uptimeMillis
                        }
                        break
                    }
                }
                true
            }
            if (ended == null) {
                last = -1000L
                val margin = radius + 42.dp.toPx()
                fun clamp(x: Float, max: Int, pad: Float) = if (max < pad*2) max/2f else x.coerceIn(pad,max-pad)
                val anchor = Offset(clamp(start.x,size.width,margin), clamp(start.y,size.height,margin+28.dp.toPx()))
                center = anchor
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                        val p = event.changes.singleOrNull() ?: break
                        val delta = p.position-anchor
                        val i = if ((p.position-start).getDistance() < slop*2 || delta.getDistance() < radius*.39f) -1
                            else actions.indices.minBy { (delta-vector(it)).getDistance() }
                        if (selected != i && i >= 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selected = i
                        if (!p.pressed) { choose(i); break }
                    }
                } finally { center = null; selected = -1 }
            }
        }
    }) {
        content()
        val paper = MaterialTheme.colorScheme.surface
        val ink = MaterialTheme.colorScheme.onSurface
        center?.let { c ->
            Canvas(Modifier.fillMaxSize()) {
                drawRect(paper.copy(alpha = .94f))
                drawCircle(ink, radius, c, style = Stroke(1.dp.toPx()))
                drawCircle(ink, radius+3.dp.toPx(), c+Offset(4f,-3f), style = Stroke(.6.dp.toPx()))
                if (selected >= 0) drawLine(ink,c,c+vector(selected),3.dp.toPx())
                drawCircle(ink, 6.dp.toPx(), c)
            }
            actions.forEachIndexed { i, name ->
                val pos = c + vector(i)
                val active = selected == i
                Box(Modifier.offset { IntOffset(pos.x.roundToInt()-40.dp.roundToPx(), pos.y.roundToInt()-29.dp.roundToPx()) }
                    .size(80.dp,58.dp).background(if (active) ink else paper, CircleShape), contentAlignment = Alignment.Center) {
                    Text(name, color = if (active) paper else ink, fontFamily = Hand, fontSize = 23.sp)
                }
            }
        }
    }
}
