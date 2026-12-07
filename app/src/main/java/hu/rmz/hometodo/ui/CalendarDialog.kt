package hu.rmz.hometodo.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hu.rmz.hometodo.data.CalendarExport
import hu.rmz.hometodo.data.NO_REMINDER
import hu.rmz.hometodo.model.CalendarPlan
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.ReminderUnit
import java.time.LocalDateTime

private enum class ReminderChoice(val label: String) { DAY("1 nappal előtte"), HOUR("1 órával előtte"), CUSTOM("Egyéni"), NONE("Nincs") }

/**
 * Egy alkalom elküldése a telefon naptárába (R31): nap, időpont és emlékeztető (1 nappal / 1 órával előtte vagy egyéni).
 * A Google-fiók naptárába írt esemény a Google Naptárban is megjelenik. Naptár-hozzáférés nélkül
 * a naptár alkalmazás új esemény képernyője nyílik meg kitöltve.
 */
@Composable
fun CalendarDialog(app: AppState) {
    val o = app.calendarFor ?: return
    val ctx = LocalContext.current
    val cfg = app.config.value.value
    val close = { app.calendarFor = null }

    var date by remember(o.key) { mutableStateOf(CalendarPlan.defaultDate(o, app.today)) }
    var time by remember(o.key) { mutableStateOf(CalendarPlan.defaultTime(date, LocalDateTime.now())) }
    val savedReminder: Int? = cfg.calendarReminder.takeIf { it != NO_REMINDER }
    var choice by remember(o.key) {
        mutableStateOf(
            when (savedReminder) {
                null -> ReminderChoice.NONE
                CalendarPlan.DAY_BEFORE -> ReminderChoice.DAY
                CalendarPlan.HOUR_BEFORE -> ReminderChoice.HOUR
                else -> ReminderChoice.CUSTOM
            },
        )
    }
    val savedUnit = when {
        savedReminder == null || savedReminder == 0 -> ReminderUnit.MINUTE
        savedReminder % ReminderUnit.DAY.minutes == 0 -> ReminderUnit.DAY
        savedReminder % ReminderUnit.HOUR.minutes == 0 -> ReminderUnit.HOUR
        else -> ReminderUnit.MINUTE
    }
    var customUnit by remember(o.key) { mutableStateOf(if (choice == ReminderChoice.CUSTOM) savedUnit else ReminderUnit.MINUTE) }
    var customN by remember(o.key) { mutableStateOf(if (choice == ReminderChoice.CUSTOM) (savedReminder!! / savedUnit.minutes).toString() else "30") }
    var granted by remember { mutableStateOf(CalendarExport.hasPermission(ctx)) }
    val calendars = remember(granted) { CalendarExport.calendars(ctx) }
    var calendarId by remember(calendars) { mutableStateOf(calendars.firstOrNull { it.id == cfg.calendarId }?.id ?: calendars.firstOrNull()?.id) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = CalendarExport.hasPermission(ctx)
        asked = true
    }

    val reminder: Int? = when (choice) {
        ReminderChoice.DAY -> CalendarPlan.DAY_BEFORE
        ReminderChoice.HOUR -> CalendarPlan.HOUR_BEFORE
        ReminderChoice.CUSTOM -> customN.toIntOrNull()?.let { CalendarPlan.customMinutes(it, customUnit) }
        ReminderChoice.NONE -> null
    }
    val event = CalendarPlan.event(o.task, date, time, reminder)

    AlertDialog(
        onDismissRequest = close,
        title = { Text("Naptárba: ${o.task.title}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Nap", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = date == app.today, onClick = { date = app.today }, label = { Text("Ma") })
                    FilterChip(selected = date == app.today.plusDays(1), onClick = { date = app.today.plusDays(1) }, label = { Text("Holnap") })
                    FilterChip(selected = false, onClick = { pickDate = true }, label = { Text("${Hu.dayName(date)}, ${Hu.short(date)} …") }, modifier = Modifier.testTag("calDate"))
                }
                Text("Időpont", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.testTag("calTime")) { Text("%02d:%02d".format(time.hour, time.minute)) }
                    Text("– %02d:%02d (${Hu.minutes(event.minutes)})".format(event.end.hour, event.end.minute), style = MaterialTheme.typography.bodySmall)
                }
                Text("Emlékeztető", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReminderChoice.entries.forEach { c ->
                        FilterChip(selected = choice == c, onClick = { choice = c }, label = { Text(c.label) }, modifier = Modifier.testTag("rem:${c.name}"))
                    }
                }
                if (choice == ReminderChoice.CUSTOM) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            customN, { v -> customN = v.filter(Char::isDigit).take(5) }, singleLine = true, label = { Text("Mennyi") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(90.dp).testTag("remN"),
                        )
                        ReminderUnit.entries.forEach { u -> FilterChip(selected = customUnit == u, onClick = { customUnit = u }, label = { Text(u.label) }) }
                    }
                    Text(CalendarPlan.reminderText(reminder) + " (legfeljebb 4 hét)", style = MaterialTheme.typography.bodySmall)
                }
                Text("Naptár", style = MaterialTheme.typography.labelLarge)
                when {
                    !granted -> {
                        Text(
                            if (asked) "Nincs hozzáférés a naptárhoz. Engedélyezd a Beállításokban, vagy nyisd meg a Naptár alkalmazásban (ott az emlékeztetőt kézzel kell beállítani)."
                            else "A Google Naptárba íráshoz hozzáférés kell a telefon naptárához.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedButton(onClick = { permission.launch(CalendarExport.PERMISSIONS) }) { Text("Hozzáférés engedélyezése") }
                    }
                    calendars.isEmpty() -> Text(
                        "Nincs írható naptár a telefonon. Adj hozzá Google-fiókot a telefon beállításaiban, vagy nyisd meg a Naptár alkalmazásban.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        calendars.forEach { c ->
                            FilterChip(
                                selected = calendarId == c.id, onClick = { calendarId = c.id },
                                label = { Text(if (c.account.isNotBlank() && c.account != c.name) "${c.name} · ${c.account}" else c.name) },
                            )
                        }
                    }
                }
                if (!granted || calendars.isEmpty()) {
                    TextButton(onClick = {
                        runCatching { ctx.startActivity(CalendarExport.insertIntent(event, app.zone)) }
                            .onFailure { toast(ctx, "Nincs naptár alkalmazás a telefonon.") }
                        close()
                    }) { Text("Megnyitás a Naptár alkalmazásban") }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = granted && calendarId != null && (choice != ReminderChoice.CUSTOM || reminder != null),
                onClick = {
                    val id = calendarId!!
                    val ok = CalendarExport.insert(ctx, id, event, app.zone) != null
                    if (ok) {
                        app.config.update { it.copy(calendarId = id, calendarReminder = reminder ?: NO_REMINDER) }
                        toast(ctx, "Naptárba téve: ${Hu.short(date)} %02d:%02d, ${CalendarPlan.reminderText(reminder)}".format(time.hour, time.minute))
                        close()
                    } else {
                        toast(ctx, "Nem sikerült a naptárba írni.")
                    }
                },
                modifier = Modifier.testTag("calSave"),
            ) { Text("Hozzáadás") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Mégse") } },
    )

    if (pickDate) HuDatePickerDialog(date, onDismiss = { pickDate = false }) { date = it }
    if (pickTime) HuTimePickerDialog(time, onDismiss = { pickTime = false }) { time = it }
}
