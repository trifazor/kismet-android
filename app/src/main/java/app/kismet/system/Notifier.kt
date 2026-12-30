package app.kismet.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import app.kismet.MainActivity
import app.kismet.R
import app.kismet.core.Item
import app.kismet.core.formatDay
import app.kismet.core.formatDuration
import app.kismet.core.formatMinute
import java.time.LocalDateTime

class Notifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    val allowed: Boolean
        get() = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun createChannels() {
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply { description = "Tasks and events when they are due" },
                NotificationChannel(BRIEF, "Morning brief", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "What's on today, and what was rescheduled" },
            ),
        )
    }

    fun cancel(id: Int) = manager.cancel(id)

    private fun action(action: String, id: Long): PendingIntent = PendingIntent.getBroadcast(
        context, id.toInt(), Intent(context, ActionReceiver::class.java).setAction(action).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun remind(item: Item, now: LocalDateTime) {
        if (!allowed) return
        val start = item.minute?.let { formatMinute(context, it) }
        val day = item.date?.takeIf { !item.event || item.repeat == app.kismet.core.Repeat.NONE }?.let { formatDay(it, now.toLocalDate()) }
        val text = listOfNotNull(listOfNotNull(day, start).joinToString(" ").ifBlank { null }, formatDuration(item.duration).takeIf { item.minute != null }).joinToString(" · ")
        val builder = NotificationCompat.Builder(context, REMINDERS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(item.title)
            .setContentText(text)
            .setCategory(if (item.event) NotificationCompat.CATEGORY_EVENT else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(MainActivity.open(context, item = item.id))
        if (item.notes.isNotBlank()) builder.setStyle(NotificationCompat.BigTextStyle().bigText("$text\n${item.notes}"))
        if (!item.event) builder.addAction(0, "Done", action(ActionReceiver.DONE, item.id))
        builder.addAction(0, "In ${ActionReceiver.SNOOZE_MINUTES} min", action(ActionReceiver.SNOOZE, item.id))
        if (!item.event) builder.addAction(0, "Tomorrow", action(ActionReceiver.TOMORROW, item.id))
        manager.notify(item.id.toInt(), builder.build())
    }

    fun brief(title: String, lines: List<String>, undo: Boolean, review: Boolean) {
        if (!allowed) return
        val open = MainActivity.open(context, screen = if (review) "plan" else "today")
        val builder = NotificationCompat.Builder(context, BRIEF)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(lines.firstOrNull())
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setAutoCancel(true)
            .setContentIntent(open)
        if (undo) builder.addAction(0, "Undo", action(ActionReceiver.UNDO_AUTO, 0))
        if (review) builder.addAction(0, "Reschedule", open)
        manager.notify(BRIEF_ID, builder.build())
    }

    companion object {
        const val REMINDERS = "reminders"
        const val BRIEF = "brief"
        const val BRIEF_ID = -1
    }
}
