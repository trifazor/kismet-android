package app.kismet.system

import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.TileService
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.kismet.CaptureActivity
import app.kismet.MainActivity
import app.kismet.R

object Shortcuts {
    /** Long-press menu of the app icon. */
    fun publish(context: Context) {
        fun make(id: String, label: String, icon: Int, intent: Intent, rank: Int) =
            ShortcutInfoCompat.Builder(context, id).setShortLabel(label).setIcon(IconCompat.createWithResource(context, icon))
                .setIntent(intent.setAction(Intent.ACTION_VIEW)).setRank(rank).build()
        ShortcutManagerCompat.setDynamicShortcuts(
            context,
            listOf(
                make("speak", "Speak", R.drawable.ic_mic_badge, CaptureActivity.intent(context, voice = true), 0),
                make("add", "New task", R.drawable.ic_add_badge, CaptureActivity.intent(context), 1),
                make("calendar", "Calendar", R.drawable.ic_calendar_badge, MainActivity.intent(context, "calendar"), 2),
                make("plan", "Reschedule", R.drawable.ic_plan_badge, MainActivity.intent(context, "plan"), 3),
            ),
        )
    }

    fun requestTile(context: Context, voice: Boolean) {
        if (Build.VERSION.SDK_INT < 33) return
        context.getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(context, if (voice) SpeakTile::class.java else AddTile::class.java),
            context.getString(if (voice) R.string.tile_speak else R.string.tile_add),
            Icon.createWithResource(context, if (voice) R.drawable.ic_mic else R.drawable.ic_add), context.mainExecutor,
        ) { }
    }
}

abstract class CaptureTile(private val voice: Boolean) : TileService() {
    override fun onClick() {
        val intent = CaptureActivity.intent(this, voice)
        val open = Runnable {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, if (voice) 1 else 2, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(intent)
        }
        if (isLocked) unlockAndRun(open) else open.run()
    }
}

class SpeakTile : CaptureTile(voice = true)
class AddTile : CaptureTile(voice = false)
