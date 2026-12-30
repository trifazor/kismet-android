package app.kismet.ui
import androidx.compose.ui.unit.sp

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kismet.ai.AiException
import app.kismet.core.AutoMode
import app.kismet.core.formatDuration
import app.kismet.core.formatMinute
import app.kismet.kismet
import app.kismet.system.Shortcuts
import kotlinx.coroutines.launch

private fun Context.tryOpen(vararg intents: Intent) {
    for (i in intents) try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
    Toast.makeText(this, "This phone doesn't offer that screen.", Toast.LENGTH_LONG).show()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by vm.prefs.settings.collectAsStateWithLifecycle()
    val hasKey by vm.prefs.hasKey.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var time by remember { mutableStateOf<Pair<Int, (Int) -> Unit>?>(null) }
    val calendarAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        vm.prefs.update { it.copy(deviceCalendar = ok) }
        if (!ok) Toast.makeText(context, "Allow calendar access for kismet in Android settings.", Toast.LENGTH_LONG).show()
    }
    val app = context.kismet
    fun resync() { app.scope.launch { app.reminders.sync() } }

    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeFlexibleTopAppBar({ Text("Settings", fontFamily = Hand, fontSize = 32.sp) }, navigationIcon = { IconButton({ vm.settingsOpen.value = false }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } }, scrollBehavior = scroll) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            SectionTitle("Mistral AI")
            if (hasKey) SettingFrame(null, "API key saved", groupShape(0, 1), null, "Encrypted on this phone, and left out of backups") { TextButton({ vm.prefs.apiKey = null }) { Text("Remove") } }
            else {
                var key by remember { mutableStateOf("") }
                var checking by remember { mutableStateOf(false) }
                var error by remember { mutableStateOf<String?>(null) }
                OutlinedTextField(
                    key, { key = it; error = null }, Modifier.fillMaxWidth(), label = { Text("API key") }, singleLine = true, shape = MaterialTheme.shapes.large,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    isError = error != null, supportingText = { Text(error ?: "Needed for voice, breaking tasks down and smarter plans. Everything else works without it.") },
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({
                        checking = true
                        scope.launch {
                            try { app.mistral.checkKey(key); vm.prefs.apiKey = key } catch (e: AiException) { error = e.message } finally { checking = false }
                        }
                    }, ButtonDefaults.shapes(), enabled = key.isNotBlank() && !checking) { Text(if (checking) "Checking…" else "Save key") }
                    TextButton({ context.tryOpen(Intent(Intent.ACTION_VIEW, Uri.parse("https://console.mistral.ai/api-keys"))) }) {
                        Text("Get a key"); Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.padding(start = 6.dp).size(16.dp))
                    }
                }
            }
            var advanced by remember { mutableStateOf(false) }
            TextButton({ advanced = !advanced }) { Text(if (advanced) "Hide models" else "Models") }
            if (advanced) {
                ModelField("Quick commands", s.fastModel) { v -> vm.prefs.update { it.copy(fastModel = v) } }
                ModelField("Planning and breaking down", s.smartModel) { v -> vm.prefs.update { it.copy(smartModel = v) } }
                ModelField("Speech to text", s.voiceModel) { v -> vm.prefs.update { it.copy(voiceModel = v) } }
            }

            SectionTitle("When tasks slip")
            Choice(AutoMode.entries, s.auto, { m -> vm.prefs.update { it.copy(auto = m) } }, { it.label }, Modifier.fillMaxWidth())
            Text(
                when (s.auto) {
                    AutoMode.OFF -> "Slipped tasks wait on the Today screen until you deal with them."
                    AutoMode.SUGGEST -> "Each morning kismet offers new times. Nothing moves until you agree."
                    AutoMode.AUTO -> "Each morning kismet moves slipped tasks by itself and tells you, with an undo button."
                },
                Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingFrame(null, "Morning brief", groupShape(0, 2), { vm.prefs.update { it.copy(brief = !it.brief) } }, "What's on today, as a notification") { Switch(s.brief, { v -> vm.prefs.update { it.copy(brief = v) } }) }
            Spacer(Modifier.size(3.dp))
            Setting(null, "Morning starts at", formatMinute(context, s.briefAt), groupShape(1, 2), { time = s.briefAt to { v -> vm.prefs.update { it.copy(briefAt = v) }; resync() } })

            SectionTitle("Your day")
            Setting(null, "Plan from", formatMinute(context, s.dayStart), groupShape(0, 3), { time = s.dayStart to { v -> if (v < s.dayEnd - 60) vm.prefs.update { it.copy(dayStart = v) } else Toast.makeText(context, "The day has to start at least an hour before it ends.", Toast.LENGTH_LONG).show() } })
            Spacer(Modifier.size(3.dp))
            Setting(null, "Plan until", formatMinute(context, s.dayEnd), groupShape(1, 3), { time = s.dayEnd to { v -> if (v > s.dayStart + 60) vm.prefs.update { it.copy(dayEnd = v) } else Toast.makeText(context, "The day has to end at least an hour after it starts.", Toast.LENGTH_LONG).show() } })
            Spacer(Modifier.size(3.dp))
            MenuSetting(null, "Tasks a day", "${s.capacity}", groupShape(2, 3), (1..12).toList(), { "$it" }, "kismet won't plan more than this") { v -> vm.prefs.update { it.copy(capacity = v) } }

            SectionTitle("Calendar and reminders")
            val showCalendars = { on: Boolean -> if (on && !app.calendar.allowed) calendarAccess.launch(Manifest.permission.READ_CALENDAR) else vm.prefs.update { it.copy(deviceCalendar = on) } }
            SettingFrame(null, "Show phone calendars", groupShape(0, 4), { showCalendars(!s.deviceCalendar) }, "Google, Samsung and others. kismet reads them and plans around them.") { Switch(s.deviceCalendar, showCalendars) }
            Spacer(Modifier.size(3.dp))
            MenuSetting(null, "Remind me of events", remindLabel(s.eventLead), groupShape(1, 4), listOf(0, 5, 10, 15, 30, 60), ::remindLabel) { v -> vm.prefs.update { it.copy(eventLead = v) } }
            Spacer(Modifier.size(3.dp))
            Setting(null, "Notifications", if (app.notifier.allowed) "On" else "Off", groupShape(2, 4), { context.tryOpen(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)) })
            Spacer(Modifier.size(3.dp))
            Setting(null, "Battery", "Open", groupShape(3, 4), { context.tryOpen(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }, "If reminders come late, set Battery to Unrestricted")

            SectionTitle("Widgets")
            WidgetSettings(vm)

            SectionTitle("Reach kismet from anywhere")
            if (Build.VERSION.SDK_INT >= 33) {
                Note("Quick Settings tiles", "Pull down from the top and tap.")
                Buttons("Add Speak" to { Shortcuts.requestTile(context, true) }, "Add Quick add" to { Shortcuts.requestTile(context, false) })
            }
            Note("Side button or assist gesture", "Choose kismet as the digital assistant app, and holding the button starts listening. This replaces your current assistant.")
            Buttons("Choose assistant" to { context.tryOpen(Intent(AndroidSettings.ACTION_VOICE_INPUT_SETTINGS), Intent(AndroidSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) })
            Note("From other apps", "Select text and pick “Add to kismet”, or share text to kismet.")
        }
    }
    time?.let { (initial, done) -> TimeDialog(initial, { time = null }, done) }
}

@Composable
private fun Note(title: String, text: String) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLargeEmphasized)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Buttons(vararg buttons: Pair<String, () -> Unit>) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        buttons.forEach { (label, onClick) -> FilledTonalButton(onClick, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text(label, maxLines = 1) } }
    }
}

@Composable
private fun ModelField(label: String, value: String, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    OutlinedTextField(text, { text = it.trim(); if (text.isNotEmpty()) onChange(text) }, Modifier.fillMaxWidth().padding(bottom = 8.dp), label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.large, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
}
