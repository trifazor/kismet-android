package app.kismet.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.kismet.kismet
import app.kismet.widget.Widgets
import java.time.LocalDate
import kotlinx.coroutines.launch

private fun BroadcastReceiver.async(context: Context, block: suspend () -> Unit) {
    val pending = goAsync()
    context.kismet.scope.launch {
        try { block() } finally { pending.finish() }
    }
}

/** Alarm, boot, app update and clock changes all lead to the same catch-up. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        async(context) {
            context.kismet.reminders.sync(woken = true)
            Widgets.refresh(context)
        }
    }

    companion object { const val ACTION_ALARM = "app.kismet.ALARM" }
}

/** Buttons on notifications and lock screen widgets. Not exported. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("id", 0)
        val app = context.kismet
        async(context) {
            when (intent.action) {
                DONE -> app.repo.edit { complete(id) }
                SNOOZE -> app.repo.edit { find(id)?.let { save(it.item.copy(snoozeUntil = System.currentTimeMillis() + SNOOZE_MINUTES * 60_000)) } }
                TOMORROW -> app.repo.edit { find(id)?.let { move(id, LocalDate.now().plusDays(1).toEpochDay(), it.item.minute) } }
                UNDO_AUTO -> {
                    app.prefs.lastAuto?.let { app.repo.undo(it) }
                    app.prefs.lastAuto = null
                }
            }
            app.notifier.cancel(if (intent.action == UNDO_AUTO) Notifier.BRIEF_ID else id.toInt())
        }
    }

    companion object {
        const val DONE = "app.kismet.DONE"
        const val SNOOZE = "app.kismet.SNOOZE"
        const val TOMORROW = "app.kismet.TOMORROW"
        const val UNDO_AUTO = "app.kismet.UNDO_AUTO"
        const val SNOOZE_MINUTES = 15L
    }
}
