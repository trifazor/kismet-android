package app.kismet.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Instances
import app.kismet.core.DeviceEvent
import app.kismet.core.toLocalDateTime
import app.kismet.core.toMillis
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads the calendars already on the phone. kismet never writes to them. */
class DeviceCalendar(private val context: Context, private val prefs: Prefs) {
    val allowed get() = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    suspend fun events(from: LocalDate, to: LocalDate): List<DeviceEvent> = withContext(Dispatchers.IO) {
        if (!prefs.settings.value.deviceCalendar || !allowed) return@withContext emptyList()
        // One day of slack each side, because all-day events are stored in UTC.
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from.minusDays(1).atStartOfDay().toMillis())
            ContentUris.appendId(it, to.plusDays(2).atStartOfDay().toMillis())
        }.build()
        val columns = arrayOf(Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.DISPLAY_COLOR, Instances.CALENDAR_DISPLAY_NAME)
        val out = mutableListOf<DeviceEvent>()
        runCatching {
            context.contentResolver.query(uri, columns, "${Instances.VISIBLE} = 1", null, Instances.BEGIN)?.use { c ->
                while (c.moveToNext()) {
                    val allDay = c.getInt(4) == 1
                    fun time(i: Int) = if (allDay) Instant.ofEpochMilli(c.getLong(i)).atZone(ZoneOffset.UTC).toLocalDateTime() else c.getLong(i).toLocalDateTime()
                    out += DeviceEvent(c.getLong(0), c.getString(1).orEmpty().ifBlank { "Busy" }, time(2), time(3), allDay, c.getInt(5), c.getString(6).orEmpty())
                }
            }
        }
        out.filter { it.start.toLocalDate() <= to && it.end.toLocalDate() >= from }
    }
}
