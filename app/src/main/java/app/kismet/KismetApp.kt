package app.kismet

import android.app.Application
import android.content.Context
import androidx.room.Room
import app.kismet.ai.Assistant
import app.kismet.ai.Mistral
import app.kismet.data.Db
import app.kismet.data.DeviceCalendar
import app.kismet.data.Prefs
import app.kismet.data.Repo
import app.kismet.system.Notifier
import app.kismet.system.Reminders
import app.kismet.system.Shortcuts
import app.kismet.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class KismetApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs by lazy { Prefs(this) }
    val notifier by lazy { Notifier(this) }
    val calendar by lazy { DeviceCalendar(this, prefs) }
    val repo: Repo by lazy {
        Repo(Room.databaseBuilder(this, Db::class.java, "kismet.db").build()) {
            reminders.sync()
            Widgets.refresh(this)
        }
    }
    val reminders: Reminders by lazy { Reminders(this) }
    val mistral by lazy { Mistral(prefs) }
    val assistant by lazy { Assistant(mistral, repo, calendar, prefs) }

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
        scope.launch {
            reminders.sync()
            Shortcuts.publish(this@KismetApp)
            Widgets.refresh(this@KismetApp)
            Widgets.publishPreviews(this@KismetApp)
        }
    }
}

val Context.kismet: KismetApp get() = applicationContext as KismetApp
