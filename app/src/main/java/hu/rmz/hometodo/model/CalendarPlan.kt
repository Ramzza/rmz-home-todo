package hu.rmz.hometodo.model

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Az egyéni emlékeztető egysége (R31). */
enum class ReminderUnit(val label: String, val minutes: Int) {
    MINUTE("perc", 1),
    HOUR("óra", 60),
    DAY("nap", 24 * 60),
}

/** Egy alkalom naptárba küldendő eseménye (R31). */
data class CalendarEvent(
    val title: String,
    val description: String,
    val start: LocalDateTime,
    val minutes: Int,
    /** Hány perccel előtte szóljon; null = nincs emlékeztető. */
    val reminderMinutes: Int?,
) {
    val end: LocalDateTime get() = start.plusMinutes(minutes.toLong())
    fun startMillis(zone: ZoneId): Long = start.atZone(zone).toInstant().toEpochMilli()
    fun endMillis(zone: ZoneId): Long = end.atZone(zone).toInstant().toEpochMilli()
}

/** Naptárba küldés (R31): az esemény adatai egy alkalomból, napra, időpontra és emlékeztetővel. */
object CalendarPlan {
    const val DAY_BEFORE = 24 * 60
    const val HOUR_BEFORE = 60
    /** A Google Naptár legfeljebb 4 héttel előbbi emlékeztetőt enged. */
    const val MAX_REMINDER = 4 * 7 * 24 * 60
    /** Ennyi lesz az esemény hossza, ha a feladatnak nincs becsült ideje. */
    const val DEFAULT_MINUTES = 30
    val DEFAULT_TIME: LocalTime = LocalTime.of(9, 0)

    /** Az esemény alapértelmezett napja: az alkalom napja; heti 1×-nél és határidő nélkülinél a mai (vagy a hét első) napja. */
    fun defaultDate(o: Occ, today: LocalDate): LocalDate = when (o.kind) {
        OccKind.DATED -> o.date ?: today
        OccKind.WEEK -> maxOf(o.date ?: today, today)
        OccKind.ANYTIME -> today
    }

    /** Alapértelmezett időpont: 9:00, de ma a következő egész óra (ha még van ilyen a napon). */
    fun defaultTime(date: LocalDate, now: LocalDateTime): LocalTime =
        if (date != now.toLocalDate() || now.toLocalTime() < DEFAULT_TIME) DEFAULT_TIME
        else if (now.hour >= 23) LocalTime.of(23, 0) else LocalTime.of(now.hour + 1, 0)

    fun customMinutes(n: Int, unit: ReminderUnit): Int = (n.coerceAtLeast(0).toLong() * unit.minutes).coerceAtMost(MAX_REMINDER.toLong()).toInt()

    fun event(task: TaskDef, date: LocalDate, time: LocalTime, reminderMinutes: Int?): CalendarEvent = CalendarEvent(
        title = task.title,
        description = listOf(task.notes.trim(), "${task.category.emoji} ${task.category.label} · Otthoni teendők").filter { it.isNotEmpty() }.joinToString("\n\n"),
        start = date.atTime(time),
        minutes = task.minutes.takeIf { it > 0 } ?: DEFAULT_MINUTES,
        reminderMinutes = reminderMinutes?.coerceIn(0, MAX_REMINDER),
    )

    /** „1 nappal előtte”, „2 órával előtte”, „15 perccel előtte”; null → „nincs”. */
    fun reminderText(m: Int?): String = when {
        m == null -> "nincs emlékeztető"
        m == 0 -> "a kezdéskor"
        m % (24 * 60) == 0 -> "${m / (24 * 60)} nappal előtte"
        m % 60 == 0 -> "${m / 60} órával előtte"
        else -> "$m perccel előtte"
    }
}
