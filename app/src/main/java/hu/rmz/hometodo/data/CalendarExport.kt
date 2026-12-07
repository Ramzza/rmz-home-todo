package hu.rmz.hometodo.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import hu.rmz.hometodo.model.CalendarEvent
import java.time.ZoneId

/** A telefonon elérhető, írható naptár (pl. a Google-fiók naptára). */
data class DeviceCalendar(val id: Long, val name: String, val account: String, val accountType: String, val primary: Boolean) {
    val isGoogle: Boolean get() = accountType == "com.google"
}

/**
 * Naptárba küldés (R31) a telefon naptárán keresztül: a Google-fiók naptárába írt esemény
 * a Google Naptárral szinkronizálódik, ehhez nem kell felhő vagy bejelentkezés az alkalmazásban.
 */
object CalendarExport {
    val PERMISSIONS = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    fun hasPermission(ctx: Context): Boolean =
        PERMISSIONS.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

    /** Az írható, látható naptárak; elöl a Google-fiókok elsődleges naptára. */
    fun calendars(ctx: Context): List<DeviceCalendar> {
        if (!hasPermission(ctx)) return emptyList()
        val cols = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.IS_PRIMARY,
        )
        val sel = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${CalendarContract.Calendars.VISIBLE} = 1"
        val args = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
        val out = ArrayList<DeviceCalendar>()
        runCatching {
            ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, cols, sel, args, null)?.use { c ->
                while (c.moveToNext()) {
                    out += DeviceCalendar(
                        id = c.getLong(0),
                        name = c.getString(1) ?: "",
                        account = c.getString(2) ?: "",
                        accountType = c.getString(3) ?: "",
                        primary = !c.isNull(4) && c.getInt(4) == 1,
                    )
                }
            }
        }
        return out.sortedWith(compareByDescending<DeviceCalendar> { it.isGoogle }.thenByDescending { it.primary }.thenBy { it.name.lowercase() })
    }

    /** Esemény és emlékeztető felvétele a megadott naptárba. @return az esemény azonosítója, vagy null hiba esetén. */
    fun insert(ctx: Context, calendarId: Long, ev: CalendarEvent, zone: ZoneId): Long? = runCatching {
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, ev.title)
            put(CalendarContract.Events.DESCRIPTION, ev.description)
            put(CalendarContract.Events.DTSTART, ev.startMillis(zone))
            put(CalendarContract.Events.DTEND, ev.endMillis(zone))
            put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
            put(CalendarContract.Events.HAS_ALARM, if (ev.reminderMinutes != null) 1 else 0)
        }
        val uri = ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values) ?: return null
        val eventId = uri.lastPathSegment?.toLongOrNull() ?: return null
        ev.reminderMinutes?.let { m ->
            ctx.contentResolver.insert(
                CalendarContract.Reminders.CONTENT_URI,
                ContentValues().apply {
                    put(CalendarContract.Reminders.EVENT_ID, eventId)
                    put(CalendarContract.Reminders.MINUTES, m)
                    put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                },
            )
        }
        eventId
    }.getOrNull()

    /** Tartalék naptár-hozzáférés nélkül: a naptár alkalmazás új esemény képernyője, kitöltve (emlékeztető ott állítható). */
    fun insertIntent(ev: CalendarEvent, zone: ZoneId): Intent = Intent(Intent.ACTION_INSERT)
        .setData(CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, ev.title)
        .putExtra(CalendarContract.Events.DESCRIPTION, ev.description)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, ev.startMillis(zone))
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, ev.endMillis(zone))
}
