package app.kismet.ui

import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kismet.core.WidgetInk
import app.kismet.kismet
import app.kismet.widget.*
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The widgets as they will look, on the colours of the wallpaper they will sit on. */
@Composable
fun WidgetSettings(vm: AppViewModel) {
    val context = LocalContext.current
    val s by vm.prefs.settings.collectAsStateWithLifecycle()
    var data by remember { mutableStateOf<WidgetData?>(null) }
    LaunchedEffect(Unit) { data = Widgets.load(context).takeIf { it.next != null } ?: WidgetData.sample() }
    // Widgets on the home screen follow once the finger rests.
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(s.widgetPaper, s.widgetInk, s.lockPaper) { if (first) first = false else { delay(400); Widgets.refresh(context) } }

    fun pin(widget: PaperWidget) {
        val m = AppWidgetManager.getInstance(context)
        val drawing = widget.paint(context, data ?: return, widget.look(context, s), widget.width, widget.height)
        val extras = android.os.Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, drawing) }
        if (!m.isRequestPinAppWidgetSupported || !m.requestPinAppWidget(ComponentName(context, widget.javaClass), extras, null)) Toast.makeText(context, "Long-press your home screen and pick Widgets, then kismet.", Toast.LENGTH_LONG).show()
    }
    val ready = data ?: return
    val home = remember(s.widgetPaper, s.widgetInk) { Look.home(context, s) }
    val lock = remember(s.lockPaper) { Look.lock(s) }
    val (today, next, week, capture) = Widgets.home

    Wall(WallpaperManager.FLAG_SYSTEM) {
        Preview(today, ready, home, 260.dp, "Add Today to the home screen") { pin(today) }
        Preview(next, ready, home, 112.dp, "Add Next up to the home screen") { pin(next) }
        Preview(week, ready, home, 260.dp, "Add Week to the home screen") { pin(week) }
        Preview(capture, ready, home, 64.dp, "Add Quick add to the home screen") { pin(capture) }
    }
    Background(s.widgetPaper, 100) { v -> vm.prefs.update { it.copy(widgetPaper = v) } }
    Text("Ink", Modifier.padding(start = 8.dp, top = 4.dp, bottom = 6.dp), style = MaterialTheme.typography.bodyLarge)
    Choice(WidgetInk.entries, s.widgetInk, { v -> vm.prefs.update { it.copy(widgetInk = v) } }, { it.label }, Modifier.fillMaxWidth())

    SectionTitle("Lock screen widgets")
    Wall(WallpaperManager.FLAG_LOCK) {
        Widgets.lock.forEach { w ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
                Preview(w, ready, lock, 64.dp, null, 150.dp)
                Preview(w, ready, lock, 64.dp, null, 68.dp)
            }
        }
    }
    Background(s.lockPaper, 50) { v -> vm.prefs.update { it.copy(lockPaper = v) } }
    Text("Long-press the lock screen and tap the space under the clock to add them.", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Wall(which: Int, content: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    val colors = remember {
        runCatching {
            val m = WallpaperManager.getInstance(context)
            (m.getWallpaperColors(which) ?: m.getWallpaperColors(WallpaperManager.FLAG_SYSTEM))!!.let { c -> listOfNotNull(c.primaryColor, c.secondaryColor, c.tertiaryColor).map { Color(it.toArgb()) } }
        }.getOrDefault(emptyList()).let { if (it.size >= 2) it else listOf(it.firstOrNull() ?: Color(0xFF5B6B8C), Color(0xFFB07A6A)) }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(colors)).padding(14.dp), Arrangement.spacedBy(14.dp)) { content() }
}

@Composable
private fun Preview(widget: PaperWidget, data: WidgetData, look: Look, height: Dp, label: String?, width: Dp? = null, onClick: () -> Unit = {}) {
    val context = LocalContext.current
    BoxWithConstraints(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()) {
        val w = maxWidth
        val views = remember(data, look, w) { widget.paint(context, data, look, w.value, height.value) }
        AndroidView({ FrameLayout(it) }, Modifier.fillMaxWidth().height(height).clearAndSetSemantics { }) { host -> host.removeAllViews(); host.addView(views.apply(context, host)) }
        // Covers the drawing, so a tap adds the widget instead of doing what the widget does.
        Box(Modifier.matchParentSize().then(if (label != null) Modifier.clickable(onClickLabel = label, onClick = onClick).semantics { contentDescription = label } else Modifier))
    }
}

/** Either just the pen strokes, or paper behind them that lets as much through as you like. */
@Composable
private fun Background(paper: Int, usual: Int, onChange: (Int) -> Unit) {
    val bare = paper == 0
    val flip = { onChange(if (bare) usual else 0) }
    Spacer(Modifier.height(10.dp))
    SettingFrame(null, "Only the drawing", groupShape(0, 1), flip, "No background at all") { Switch(bare, { flip() }) }
    if (bare) return
    var value by remember { mutableFloatStateOf(100f - paper) }
    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 14.dp)) {
        Row { Text("Transparency", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); Text("${value.roundToInt()}%", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary) }
        // Stops short of nothing, because that is what the switch is for.
        Slider(value, { value = it; onChange(100 - it.roundToInt()) }, Modifier.semantics { contentDescription = "Transparency" }, valueRange = 0f..95f)
    }
}
