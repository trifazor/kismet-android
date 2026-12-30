package app.kismet.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import app.kismet.core.*
import java.time.*
import kotlinx.coroutines.launch


/** Big corners outside a group and small ones inside, so neighbours read as one block. */
fun groupShape(index: Int, count: Int): Shape {
    val big = 24.dp
    val small = 6.dp
    return RoundedCornerShape(if (index == 0) big else small, if (index == 0) big else small, if (index == count - 1) big else small, if (index == count - 1) big else small)
}

/** Adds a block of rows. */
fun LazyListScope.slotGroup(slots: List<Slot>, now: LocalDateTime, vm: AppViewModel, prefix: String = "", showDate: Boolean = false, onDevice: (Slot) -> Unit) {
    itemsIndexed(slots, key = { _, s -> prefix + s.key }) { _, slot ->
        SlotRow(slot, now, { slot.entry?.let(vm::open) ?: onDevice(slot) }, { slot.entry?.let { vm.toggleDone(it.item) } }, { slot.entry?.let { vm.toTomorrow(it.item) } }, Modifier.animateItem(), showDate)
    }
}

/** Swipe right to finish a task, left to push it to tomorrow. */
@Composable
fun Swipeable(slot: Slot, onToggle: () -> Unit, onTomorrow: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val item = slot.entry?.item
    if (item == null || item.event || item.done) { Box(modifier) { content() }; return }
    val state = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    SwipeToDismissBox(
        state,
        backgroundContent = {
            val right = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val armed = state.targetValue != SwipeToDismissBoxValue.Settled
            val color by animateColorAsState(if (armed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, label = "swipe")
            Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = if (right) Alignment.CenterStart else Alignment.CenterEnd) {
                Text(if (right) "done!" else "tomorrow", fontFamily = Hand, fontSize = 28.sp, color = color)
            }
        },
        modifier = modifier,
        enableDismissFromEndToStart = onTomorrow != null,
        onDismiss = { value ->
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            if (value == SwipeToDismissBoxValue.StartToEnd) onToggle() else onTomorrow?.invoke()
            scope.launch { state.reset() }
        },
    ) { content() }
}

/** The small print under a title. */
@Composable
fun slotFacts(slot: Slot, today: LocalDate): List<String> {
    val item = slot.entry?.item
    return buildList {
        if (slot.minute != null) add(formatDuration(slot.duration)) else if (slot.event) add("all day") else if (slot.duration != 30) add(formatDuration(slot.duration))
        item?.deadlineDate?.takeIf { !item.done }?.let { add("due ${formatDay(it, today).replaceFirstChar(Char::lowercase)}") }
        slot.entry?.steps?.takeIf { it.isNotEmpty() }?.let { s -> add("${s.count { it.done }}/${s.size} steps") }
        if (item != null && item.repeat != Repeat.NONE) add(item.repeat.label.lowercase())
        if (item?.remind != null && item.remind > 0 && !item.done) add("reminder ${formatDuration(item.remind)} before")
        slot.device?.calendar?.takeIf { it.isNotBlank() }?.let(::add)
    }
}

@Composable
fun SlotRow(slot: Slot, now: LocalDateTime, onOpen: () -> Unit, onToggle: () -> Unit, onTomorrow: (() -> Unit)?, modifier: Modifier = Modifier, showDate: Boolean = false) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val item = slot.entry?.item
    val late = item?.isOverdue(now) == true
    val ink = if (slot.done) scheme.onSurfaceVariant else scheme.onSurface
    val accent = if (late || item?.priority == 2) scheme.primary else ink
    Swipeable(slot, onToggle, onTomorrow, modifier) {
        Row(Modifier.background(scheme.surface).clickable(onClick = onOpen).fillMaxWidth().heightIn(min = 56.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (item != null && !item.event) DoneToggle(item.done, item.title, onToggle, color = accent)
            else Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(14.dp).background(accent, androidx.compose.foundation.shape.CircleShape)) }
            Column(Modifier.weight(1f).padding(start = 4.dp, top = 6.dp, bottom = 6.dp)) {
                Text(
                    slot.title + when { item == null || item.done -> ""; item.priority == 2 -> " !!"; item.priority == 1 -> " !"; else -> "" },
                    fontFamily = Hand, fontSize = 26.sp, lineHeight = 27.sp, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    fontWeight = if ((item?.priority ?: 0) > 0) FontWeight.Bold else FontWeight.Normal, textDecoration = if (slot.done) TextDecoration.LineThrough else null,
                )
                val at = listOfNotNull(if (showDate && slot.date != LocalDate.MAX) formatDay(slot.date, now.toLocalDate()) else null, slot.minute?.let { formatMinute(context, it) }).joinToString(" ")
                val facts = listOfNotNull(at.ifEmpty { null }) + slotFacts(slot, now.toLocalDate())
                ProjectName(item?.project)
                if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), fontSize = 13.sp, color = if (late) scheme.primary else scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Connected button group with one choice. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> Choice(options: List<T>, selected: T, onSelect: (T) -> Unit, label: (T) -> String, modifier: Modifier = Modifier, icon: ((T) -> ImageVector)? = null) {
    val haptics = LocalHapticFeedback.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); onSelect(option) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            ) {
                if (icon != null) Icon(icon(option), null, Modifier.padding(end = 6.dp).size(18.dp))
                Text(label(option), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 8.dp, top = 20.dp, bottom = 8.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontFamily = Hand, fontSize = 28.sp, color = MaterialTheme.colorScheme.onSurface)
        trailing()
    }
}
