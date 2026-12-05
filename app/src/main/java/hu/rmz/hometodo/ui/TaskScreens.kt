package hu.rmz.hometodo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hu.rmz.hometodo.model.Category
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.Planner
import hu.rmz.hometodo.model.Repeat
import hu.rmz.hometodo.model.RepeatType
import hu.rmz.hometodo.model.TaskDef
import hu.rmz.hometodo.model.newId
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Az összes feladat kategóriánként (R1). */
@Composable
fun TasksScreen(app: AppState, data: HomeData, contentPadding: PaddingValues) {
    val tasks = data.liveTasks
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        if (tasks.isEmpty()) item { EmptyHint("Még nincs feladat. Vegyél fel egyet a + gombbal.") }
        for (cat in Category.entries) {
            val list = tasks.filter { it.category == cat }.sortedBy { it.title.lowercase() }
            if (list.isEmpty()) continue
            item(key = "h:$cat") { SectionTitle("${cat.emoji} ${cat.label}", "${list.size} db") }
            items(list, key = { it.id }) { t ->
                Row(
                    Modifier.fillMaxWidth().clickable { app.open(Overlay.EditTask(t.id)) }.padding(horizontal = 16.dp, vertical = 10.dp).testTag("task:${t.title}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            listOf(Hu.repeat(t.repeat), Hu.minutes(t.minutes)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    MemberBadge(data.member(t.assigneeId))
                }
            }
        }
        item { Spacer(Modifier.height(88.dp)) }
    }
}

private fun LocalDate.toUtcMillis() = atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
private fun Long.utcToDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

/** Feladat létrehozása / szerkesztése (R1, R2). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditor(app: AppState, data: HomeData, overlay: Overlay.EditTask) {
    val existing = overlay.id?.let { data.tasks[it] }?.takeIf { !it.deleted }
    val today = app.today
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var category by remember { mutableStateOf(existing?.category ?: overlay.category ?: Category.CHORE) }
    var assignee by remember { mutableStateOf(existing?.assigneeId ?: if (existing == null) app.me else null) }
    var minutes by remember { mutableStateOf((existing?.minutes ?: 15).toString()) }
    var type by remember { mutableStateOf(existing?.repeat?.type ?: RepeatType.ONCE) }
    var start by remember { mutableStateOf(existing?.let { Planner.startDate(it.repeat) } ?: overlay.date ?: today) }
    var interval by remember { mutableStateOf((existing?.repeat?.interval ?: 1).toString()) }
    var days by remember { mutableStateOf(existing?.repeat?.days?.toSet() ?: setOf(start.dayOfWeek.value)) }
    var dayOfMonth by remember { mutableStateOf((existing?.repeat?.dayOfMonth ?: start.dayOfMonth).toString()) }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val close = { app.close(overlay) }
    BackHandler { close() }

    fun build(): TaskDef? {
        if (title.isBlank()) return null
        val n = interval.toIntOrNull()?.coerceIn(1, 365) ?: 1
        val repeat = Repeat(
            type = type,
            start = start.toString(),
            interval = if (type in setOf(RepeatType.EVERY_N_DAYS, RepeatType.WEEKLY, RepeatType.WEEKLY_ANY, RepeatType.MONTHLY)) n else 1,
            days = if (type == RepeatType.WEEKLY) days.sorted().ifEmpty { listOf(start.dayOfWeek.value) } else emptyList(),
            dayOfMonth = if (type == RepeatType.MONTHLY) dayOfMonth.toIntOrNull()?.coerceIn(1, 31) ?: start.dayOfMonth else 1,
        )
        return (existing ?: TaskDef(newId(), title, repeat = repeat)).copy(
            title = title, category = category, assigneeId = assignee, minutes = minutes.toIntOrNull() ?: 0, repeat = repeat, notes = notes.trim(),
        )
    }

    Scaffold(
        topBar = {
            AppBar(if (existing == null) "Új feladat" else "Feladat szerkesztése", onBack = close) {
                if (existing != null) IconButton(onClick = { confirmDelete = true }) { Icon(AppIcons.Delete, "Törlés") }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                title, { title = it }, label = { Text("Megnevezés") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().testTag("title"),
            )
            Label("Kategória")
            ChipRow {
                Category.entries.forEach { c -> FilterChip(selected = category == c, onClick = { category = c }, label = { Text("${c.emoji} ${c.label}") }) }
            }
            Label("Ki csinálja?")
            MemberPicker(data.liveMembers, assignee, onSelect = { assignee = it })
            Label("Becsült idő (perc)")
            ChipRow {
                listOf(5, 10, 15, 30, 45, 60, 90, 120).forEach { m ->
                    FilterChip(selected = minutes == m.toString(), onClick = { minutes = m.toString() }, label = { Text(Hu.minutes(m)) })
                }
            }
            OutlinedTextField(
                minutes, { v -> minutes = v.filter(Char::isDigit).take(4) }, label = { Text("Perc") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(140.dp),
            )
            Label("Ismétlődés")
            ChipRow {
                RepeatType.entries.forEach { t -> FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) }, modifier = Modifier.testTag("repeat:${t.name}")) }
            }
            when (type) {
                RepeatType.EVERY_N_DAYS -> NumberField("Hány naponta?", interval) { interval = it }
                RepeatType.WEEKLY -> {
                    ChipRow {
                        (1..7).forEach { d ->
                            FilterChip(selected = d in days, onClick = { days = if (d in days) days - d else days + d }, label = { Text(Hu.dayShort[d - 1]) })
                        }
                    }
                    NumberField("Hány hetente? (1 = minden héten)", interval) { interval = it }
                }
                RepeatType.WEEKLY_ANY -> {
                    Hint("A hét bármelyik napján elvégezhető; a heti tervben egyszer szerepel.")
                    NumberField("Hány hetente? (1 = minden héten)", interval) { interval = it }
                }
                RepeatType.MONTHLY -> {
                    NumberField("A hónap hányadik napján?", dayOfMonth) { dayOfMonth = it }
                    NumberField("Hány havonta?", interval) { interval = it }
                }
                RepeatType.ANYTIME -> Hint("Határidő nélküli teendő vagy cél: a Ma nézetben a „Bármikor / célok” részben marad, amíg kész nem lesz.")
                else -> {}
            }
            if (type != RepeatType.ANYTIME) {
                Label(if (type == RepeatType.ONCE) "Határidő / nap" else "Kezdődik")
                ChipRow {
                    FilterChip(selected = start == today, onClick = { start = today }, label = { Text("Ma") })
                    FilterChip(selected = start == today.plusDays(1), onClick = { start = today.plusDays(1) }, label = { Text("Holnap") })
                    FilterChip(selected = false, onClick = { pickDate = true }, label = { Text("${Hu.dayName(start)}, ${Hu.short(start)} …") })
                }
            }
            OutlinedTextField(notes, { notes = it }, label = { Text("Megjegyzés") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            Button(
                onClick = { build()?.let { app.saveTask(it); close() } },
                enabled = title.isNotBlank(),
                modifier = Modifier.fillMaxWidth().testTag("save"),
            ) { Text("Mentés") }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = start.toUtcMillis())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { start = it.utcToDate(); if (type == RepeatType.MONTHLY) dayOfMonth = start.dayOfMonth.toString() }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Mégse") } },
        ) { DatePicker(state) }
    }
    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Törlöd?") },
            text = { Text("„${existing.title}” és minden jövőbeli alkalma eltűnik mindkét telefonról.") },
            confirmButton = { TextButton(onClick = { app.deleteTask(existing.id); confirmDelete = false; close() }) { Text("Törlés") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Mégse") } },
        )
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { v -> onChange(v.filter(Char::isDigit).take(3)) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
    )
}
