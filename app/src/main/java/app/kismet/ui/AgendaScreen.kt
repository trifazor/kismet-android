package app.kismet.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kismet.core.*
import java.time.*
import java.time.format.*
import java.util.Locale
import kotlin.math.*

private val TIME = 62.dp
private val SPINE = 44.dp

private sealed interface Line {
    val key: String
    val date: LocalDate
    data class Head(override val date: LocalDate, val empty: Boolean = false) : Line { override val key = "h$date" }
    data class Thing(override val date: LocalDate, val slot: Slot, val late: Boolean = false, val focus: Boolean = false) : Line { override val key = (if (late) "late" else "$date") + slot.key }
    /** Empty time. Its height follows its length, so a free afternoon looks free. */
    data class Gap(override val date: LocalDate, val from: Int, val to: Int) : Line { override val key = "g$date-$to" }
    data class Now(override val date: LocalDate, val wand: Boolean) : Line { override val key = "now" }
    data class Slipped(override val date: LocalDate, val count: Int, val movable: Boolean) : Line { override val key = "slipped" }
    data class Setup(override val date: LocalDate) : Line { override val key = "setup" }
}

private fun lines(entries: List<Entry>, device: List<DeviceEvent>, now: LocalDateTime, settings: Settings): List<Line> = buildList {
    val today = now.toLocalDate()
    val minute = now.minuteOfDay
    // The one to look at: what is on right now, or else whatever comes next.
    val focus = Agenda.next(now, entries, device)
    fun isFocus(s: Slot) = focus != null && s.key == focus.key && s.date == focus.date
    fun things(date: LocalDate, slots: List<Slot>, start: Int?) {
        var end = start
        for (s in slots) {
            if (end != null && s.minute != null && s.minute - end >= 45) add(Line.Gap(date, end, s.minute))
            add(Line.Thing(date, s, focus = isFocus(s)))
            if (s.minute != null) end = max(end ?: 0, s.end)
        }
    }
    val late = entries.filter { it.item.isOverdue(now) }.sortedWith(compareBy({ it.item.day }, { it.item.minute }))
    val lateIds = late.map { it.item.id }.toSet()
    for (back in 7L downTo 1L) {
        val date = today.minusDays(back)
        val slots = Agenda.day(date, entries, device).filter { it.entry?.item?.id !in lateIds }
        if (slots.isNotEmpty()) { add(Line.Head(date)); things(date, slots, null) }
    }
    add(Line.Head(today))
    val slots = Agenda.day(today, entries, device).filter { it.entry?.item?.id !in lateIds }
    val (behind, rest) = slots.filter { !isFocus(it) }.partition { it.done || it.minute != null && it.minute <= minute }
    val first = slots.find(::isFocus)
    things(today, behind, null)
    // The wand is only there when it could do something: loose tasks, and room for them.
    add(Line.Now(today, Planner(entries.map { it.item }, device, settings, now).plan(PlanMode.FILL_DAY).isNotEmpty()))
    // Then the rest of today, before anything else.
    first?.let { add(Line.Thing(today, it, focus = true)) }
    things(today, rest, first?.takeIf { it.minute != null }?.end)
    if (late.isNotEmpty()) {
        add(Line.Slipped(today, late.size, late.any { it.item.flexible }))
        late.forEach { add(Line.Thing(today, Slot(it.item.date!!, it.item.title, it.item.minute, it.item.duration, it), late = true)) }
    }
    add(Line.Setup(today))
    for (n in 1L..60L) {
        val date = today.plusDays(n)
        val day = Agenda.day(date, entries, device)
        if (day.isEmpty() && n > 14) continue
        add(Line.Head(date, day.isEmpty()))
        things(date, day, null)
    }
}

/** The whole app in one line: time runs downward, and now is a place on it. */
@Composable
fun AgendaScreen(vm: AppViewModel, padding: PaddingValues, onDevice: (Slot) -> Unit, setup: @Composable () -> Unit) {
    val entries = vm.entries.collectAsStateWithLifecycle().value ?: return
    val device by vm.device.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val jump by vm.jump.collectAsStateWithLifecycle()
    val settings by vm.prefs.settings.collectAsStateWithLifecycle()
    val waving by vm.waving.collectAsStateWithLifecycle()
    val rows = remember(entries, device, now, settings) { lines(entries, device, now, settings) }
    val current by rememberUpdatedState(rows)
    val state = rememberLazyListState(rows.indexOfFirst { it is Line.Now }.coerceAtLeast(0))
    val density = LocalDensity.current
    var arrived by remember { mutableStateOf(false) }

    LaunchedEffect(jump) {
        val target = current.indexOfFirst { if (jump.day == null) it is Line.Now else it is Line.Head && it.date >= jump.day!! }.takeIf { it >= 0 } ?: current.lastIndex
        val above = with(density) { (if (jump.day == null) 130.dp else 24.dp).roundToPx() }
        if (arrived) state.animateScrollToItem(target, -above) else state.scrollToItem(target, -above)
        arrived = true
    }
    DisposableEffect(state) {
        vm.placeAt = { y ->
            val hit = state.layoutInfo.visibleItemsInfo.lastOrNull { it.offset - state.layoutInfo.viewportStartOffset <= y }
            hit?.let { info ->
                current.getOrNull(info.index)?.let { line ->
                    if (line is Line.Gap) {
                        val part = ((y - (info.offset - state.layoutInfo.viewportStartOffset)) / info.size).coerceIn(0f, 1f)
                        val at = ((line.from + part * (line.to - line.from)) / 30).roundToInt() * 30
                        Place(line.date, at.coerceIn(line.from, line.to).coerceAtMost(1425))
                    } else Place(line.date)
                }
            }
        }
        onDispose { vm.placeAt = { null } }
    }

    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 320.dp)) {
        items(rows, key = { it.key }, contentType = { it::class }) { line ->
            when (line) {
                is Line.Head -> HeadRow(line.date, now.toLocalDate(), line.empty)
                is Line.Now -> NowRow(now, line.wand || waving, waving, vm::fillToday)
                is Line.Gap -> SpineRow(line.key, height = ((line.to - line.from) * 0.32f).coerceIn(26f, 130f).dp)
                is Line.Setup -> Box(Modifier.padding(horizontal = 16.dp)) { setup() }
                is Line.Slipped -> SpineRow(line.key) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("slipped", Modifier.weight(1f), fontFamily = Hand, fontSize = 27.sp, color = MaterialTheme.colorScheme.primary)
                        if (line.movable) TextButton({ vm.requestPlan(PlanMode.CATCH_UP) }) { Text("find new times") }
                    }
                }
                is Line.Thing -> Swipeable(line.slot, { line.slot.entry?.let { vm.toggleDone(it.item) } }, { line.slot.entry?.let { vm.toTomorrow(it.item) } }, Modifier.animateItem()) {
                    if (line.focus) FocusRow(line.slot, now, { line.slot.entry?.let(vm::open) ?: onDevice(line.slot) }) { line.slot.entry?.let { vm.toggleDone(it.item) } }
                    else ThingRow(line, now, { line.slot.entry?.let(vm::open) ?: onDevice(line.slot) }) { line.slot.entry?.let { vm.toggleDone(it.item) } }
                }
            }
        }
    }
}

/** One row of the agenda: time on the left, the drawn line, then whatever happens there. */
@Composable
private fun SpineRow(
    key: String, modifier: Modifier = Modifier, height: Dp = 0.dp, time: String = "", timeColor: Color = MaterialTheme.colorScheme.onSurface,
    mark: @Composable BoxScope.() -> Unit = {}, content: @Composable () -> Unit = {},
) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val bend = remember(key) { ((key.hashCode() and 3) - 1.5f) * 1.1f }
    Row(
        modifier.fillMaxWidth().heightIn(min = height).drawBehind {
            val x = (TIME + SPINE / 2).toPx()
            val path = Path().apply {
                moveTo(x, -1f)
                cubicTo(x + bend.dp.toPx(), size.height * 0.33f, x - bend.dp.toPx(), size.height * 0.66f, x, size.height + 1f)
            }
            drawPath(path, ink, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
        }.padding(end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time, Modifier.width(TIME), fontFamily = Hand, fontSize = 22.sp, color = timeColor, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
        Box(Modifier.width(SPINE), contentAlignment = Alignment.Center, content = mark)
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun HeadRow(date: LocalDate, today: LocalDate, empty: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val paper = scheme.surface
    val past = date < today
    val ink = if (past || empty) scheme.onSurfaceVariant else scheme.onSurface
    SpineRow("h$date", height = if (empty) 50.dp else 84.dp, mark = {
        Box(Modifier.size(if (empty) 32.dp else 42.dp).drawBehind { drawCircle(paper, size.minDimension / 2) }, contentAlignment = Alignment.Center) {
            Text("${date.dayOfMonth}", fontFamily = Hand, fontSize = if (empty) 23.sp else 31.sp, fontWeight = FontWeight.Bold, color = ink)
        }
    }) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(date.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())), Modifier.alignByBaseline().rotate(-1.5f), fontFamily = Hand, fontSize = if (empty) 25.sp else 36.sp, color = ink)
            if (date == today || date.dayOfMonth == 1) Text(date.format(DateTimeFormatter.ofPattern("MMMM", Locale.getDefault())), Modifier.alignByBaseline().padding(start = 10.dp), fontFamily = Hand, fontSize = 23.sp, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NowRow(now: LocalDateTime, wand: Boolean, waving: Boolean, onWand: () -> Unit) {
    val context = LocalContext.current
    val red = MaterialTheme.colorScheme.primary
    val paper = MaterialTheme.colorScheme.surface
    val pulse by rememberInfiniteTransition(label = "now").animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse")
    SpineRow("now", height = 64.dp, mark = {
        Canvas(Modifier.size(42.dp)) { drawCircle(paper, size.minDimension / 2); sky(now.hour, red, paper, pulse) }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatMinute(context, now.minuteOfDay), Modifier.weight(1f), fontFamily = Hand, fontSize = 40.sp, lineHeight = 40.sp, color = red, maxLines = 1)
            if (wand) Wand(waving, onWand)
        }
    }
}

/** Moon at night, sun by day, and a half sun on the horizon in between. */
private fun DrawScope.sky(hour: Int, ink: Color, paper: Color, pulse: Float) {
    val pen = 2.dp.toPx()
    fun ray(a: Float, from: Float, to: Float) { val d = Offset(cos(a), sin(a)); drawLine(ink, center + d * from.dp.toPx(), center + d * to.dp.toPx(), pen, StrokeCap.Round) }
    when (hour) {
        in 8..17 -> {
            drawCircle(ink, 7.dp.toPx() + pulse * 1.2.dp.toPx())
            for (i in 0..8) ray(i * 0.698f + pulse * 0.16f, 12f, 15.5f + i % 3 + pulse * 1.6f)
        }
        in 5..7, in 18..20 -> {
            val y = center.y + 6.dp.toPx()
            clipRect(bottom = y) {
                drawCircle(ink, 8.dp.toPx(), Offset(center.x, y))
                translate(top = 6.dp.toPx()) { for (i in 1..5) ray(PI.toFloat() * (1 + i / 6f), 12f, 15f + i % 2 * 2 + pulse * 1.5f) }
            }
            drawLine(ink, Offset(center.x - 16.dp.toPx(), y), Offset(center.x + 16.dp.toPx(), y + 1.dp.toPx()), pen, StrokeCap.Round)
        }
        else -> {
            drawCircle(ink, 11.dp.toPx())
            drawCircle(paper, 10.dp.toPx(), center + Offset(5.5.dp.toPx(), -3.5.dp.toPx()))
            // Two stars that take turns.
            fun star(at: Offset, r: Float) { drawLine(ink, at - Offset(r, 0f), at + Offset(r, 0f), pen * 0.7f, StrokeCap.Round); drawLine(ink, at - Offset(0f, r), at + Offset(0f, r), pen * 0.7f, StrokeCap.Round) }
            star(center + Offset(7.dp.toPx(), -7.dp.toPx()), (1.5f + pulse * 1.8f).dp.toPx())
            star(center + Offset(11.dp.toPx(), 3.dp.toPx()), (3.2f - pulse * 1.8f).dp.toPx())
        }
    }
}

/** What to do now, or next. Bigger than everything else and circled in pen. */
@Composable
private fun FocusRow(slot: Slot, now: LocalDateTime, onOpen: () -> Unit, onToggle: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val item = slot.entry?.item
    val wait = slot.minute?.let { minutesUntil(now, slot) }
    val label = when {
        wait == null -> if (slot.date == now.toLocalDate()) "next" else ""
        wait <= 0 -> "now, until ${formatMinute(context, slot.end)}"
        wait < 24 * 60 -> "in ${formatDuration(wait)}"
        else -> "next"
    }
    val red = scheme.primary
    Box(Modifier.background(scheme.surface).clickable(onClick = onOpen)) {
        SpineRow("focus${slot.key}", height = 120.dp, time = slot.minute?.let { formatMinute(context, it) }.orEmpty(), timeColor = red, mark = {
            if (item != null && !item.event) DoneToggle(false, slot.title, onToggle, color = red, touch = 44.dp, mark = 32.dp)
            else Canvas(Modifier.size(20.dp)) { drawCircle(red) }
        }) {
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).drawBehind {
                // Drawn round twice, the way you circle something that matters.
                for (n in 0..1) {
                    val o = n * 2.5.dp.toPx()
                    val w = size.width; val h = size.height
                    val path = Path().apply {
                        moveTo(w * 0.12f, 3f + o)
                        cubicTo(w * 0.4f, -5f + o, w * 0.75f, 5f - o, w * 0.94f, 4f + o)
                        cubicTo(w + 5f - o, h * 0.12f, w - 3f + o, h * 0.8f, w * 0.95f, h - 5f + o)
                        cubicTo(w * 0.7f, h + 4f - o, w * 0.3f, h - 7f + o, w * 0.05f, h - 3f - o)
                        cubicTo(-5f + o, h * 0.8f, 4f - o, h * 0.2f, w * 0.05f, 8f - o)
                        lineTo(w * 0.16f, -2f + o)
                    }
                    drawPath(path, red.copy(alpha = if (n == 0) 1f else 0.45f), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
                }
            }.padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (label.isNotEmpty()) Text(label, fontFamily = Hand, fontSize = 22.sp, color = red)
                Text(slot.title, fontFamily = Hand, fontSize = 40.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                ProjectName(item?.project)
                val facts = slotFacts(slot, now.toLocalDate())
                if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), fontSize = 14.sp, color = scheme.onSurfaceVariant, maxLines = 2)
                slot.entry?.orderedSteps?.firstOrNull { !it.done }?.let { Text("→ ${it.title}", fontFamily = Hand, fontSize = 24.sp, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

private fun minutesUntil(now: LocalDateTime, slot: Slot): Int =
    Duration.between(now.withSecond(0).withNano(0), slot.date.atStartOfDay().plusMinutes(slot.minute!!.toLong())).toMinutes().toInt()

@Composable
private fun ThingRow(line: Line.Thing, now: LocalDateTime, onOpen: () -> Unit, onToggle: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val slot = line.slot
    val item = slot.entry?.item
    val start = slot.minute?.let { slot.date.atStartOfDay().plusMinutes(it.toLong()) }
    val running = !slot.done && start != null && start <= now && start.plusMinutes(slot.duration.toLong()) > now
    val over = slot.done || !line.late && !running && (start?.plusMinutes(slot.duration.toLong()) ?: slot.date.plusDays(1).atStartOfDay()) <= now
    val ink = if (over) scheme.onSurfaceVariant.copy(alpha = 0.7f) else scheme.onSurface
    val accent = if (running || line.late || item?.priority == 2) scheme.primary else ink
    Box(Modifier.background(scheme.surface).clickable(onClick = onOpen)) {
        SpineRow(
            line.key, height = 58.dp, time = if (line.late) slot.date.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) else slot.minute?.let { formatMinute(context, it) }.orEmpty(),
            timeColor = accent,
            mark = {
                if (item != null && !item.event) DoneToggle(slot.done, slot.title, onToggle, color = accent)
                else Canvas(Modifier.size(15.dp)) {
                    // An event is a place on the line, not something to tick off.
                    val dot = slot.device?.let { Color(it.color or 0xFF000000.toInt()) } ?: accent
                    drawCircle(if (over) ink else dot, size.minDimension / 2)
                }
            },
        ) {
            Column(Modifier.padding(vertical = 7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        slot.title, Modifier.weight(1f, fill = false), fontFamily = Hand, fontSize = 27.sp, lineHeight = 27.sp, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        fontWeight = if ((item?.priority ?: 0) > 0) FontWeight.Bold else FontWeight.Normal, textDecoration = if (slot.done) TextDecoration.LineThrough else null,
                    )
                    if (item != null && item.priority > 0 && !slot.done) Text(if (item.priority == 2) " !!" else " !", fontFamily = Hand, fontSize = 29.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
                }
                ProjectName(item?.project)
                val about = slotFacts(slot, now.toLocalDate())
                if (about.isNotEmpty()) Text(about.joinToString("  ·  "), fontSize = 13.sp, lineHeight = 17.sp, color = scheme.onSurfaceVariant.copy(alpha = if (over) 0.7f else 1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                slot.entry?.orderedSteps?.firstOrNull { !it.done }?.takeIf { !slot.done && slot.date == now.toLocalDate() }?.let {
                    Text("→ ${it.title}", fontFamily = Hand, fontSize = 20.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The agenda seen from further away: a line per day, with a tally of what is on it. */
@Composable
fun DaysScreen(vm: AppViewModel, padding: PaddingValues) {
    val entries = vm.entries.collectAsStateWithLifecycle().value ?: return
    val device by vm.device.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val today = now.toLocalDate()
    val scheme = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding() + 12.dp, bottom = 64.dp)) {
        items(120) { n ->
            val date = today.plusDays(n.toLong())
            val slots = remember(date, entries, device) { Agenda.day(date, entries, device).filter { !it.done } }
            if (n == 0 || date.dayOfMonth == 1) Text(
                date.format(DateTimeFormatter.ofPattern("LLLL", Locale.getDefault())), Modifier.padding(start = TIME + SPINE, top = 18.dp, bottom = 4.dp).rotate(-1.5f),
                fontFamily = Hand, fontSize = 40.sp, color = scheme.onSurface,
            )
            Row(Modifier.fillMaxWidth().clickable { vm.goTo(date) }.heightIn(min = 54.dp).padding(end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(date.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())), Modifier.width(TIME), fontFamily = Hand, fontSize = 21.sp, textAlign = TextAlign.End, color = if (date == today) scheme.primary else scheme.onSurfaceVariant)
                Box(Modifier.width(SPINE), contentAlignment = Alignment.Center) {
                    if (date == today) Canvas(Modifier.size(38.dp)) { handCircle(scheme.primary, 3) }
                    Text("${date.dayOfMonth}", fontFamily = Hand, fontSize = 27.sp, color = if (date.dayOfWeek >= DayOfWeek.SATURDAY && date != today) scheme.onSurfaceVariant else scheme.onSurface)
                }
                Text(slots.joinToString(", ") { it.title }, Modifier.weight(1f).padding(vertical = 6.dp), fontFamily = Hand, fontSize = 21.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (slots.isNotEmpty()) Tally(slots.size, Modifier.padding(start = 10.dp))
            }
        }
    }
}

@Composable
private fun Tally(count: Int, modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.primary
    val shown = min(count, 10)
    Canvas(modifier.size((shown * 5 + (shown - 1) / 5 * 5).dp, 20.dp)) {
        for (i in 0 until shown) {
            val x = (i * 5 + i / 5 * 5 + 2).dp.toPx()
            if (i % 5 == 4) drawLine(ink, Offset(x - 22.dp.toPx(), size.height * 0.8f), Offset(x + 1, size.height * 0.2f), 2.dp.toPx(), StrokeCap.Round)
            else drawLine(ink, Offset(x + sin(i * 2f) * 3, 1f), Offset(x - sin(i * 3f) * 3, size.height - 1), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}
