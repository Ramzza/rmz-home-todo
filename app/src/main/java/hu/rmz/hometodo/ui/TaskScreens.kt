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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hu.rmz.hometodo.model.Category
import hu.rmz.hometodo.model.CustomRepeat
import hu.rmz.hometodo.model.FreqGroup
import hu.rmz.hometodo.model.OccKind
import hu.rmz.hometodo.model.PRIORITY_DEFAULT
import hu.rmz.hometodo.model.PRIORITY_HIGHEST
import hu.rmz.hometodo.model.PRIORITY_LOWEST
import hu.rmz.hometodo.model.groupByFrequency
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.Planner
import hu.rmz.hometodo.model.Repeat
import hu.rmz.hometodo.model.RepeatUnit
import hu.rmz.hometodo.model.RepeatType
import hu.rmz.hometodo.model.TaskDef
import hu.rmz.hometodo.model.TaskSort
import hu.rmz.hometodo.model.sortTasks
import hu.rmz.hometodo.model.newId
import java.time.LocalDate

/**
 * Az összes feladat gyakoriság (alapból) vagy kategória szerint; az egyszeriek külön (R1, R17).
 * Csoporton belül prioritás, ABC vagy határidő szerint rendezhető (R25); a választás megmarad.
 */
@Composable
fun TasksScreen(app: AppState, data: HomeData, contentPadding: PaddingValues) {
    val tasks = data.liveTasks.filter(app::matchesQuery)
    val today = app.today
    val sort = app.config.value.collectAsState().value.taskSort
    var byCategory by rememberSaveable { mutableStateOf(false) }
    var showDoneOnce by rememberSaveable { mutableStateOf(false) }
    val due: (TaskDef) -> LocalDate? = { t -> if (sort == TaskSort.DUE) Planner.nextDue(data, t, today) else null }
    LazyColumn(Modifier.fillMaxSize().testTag("taskList"), contentPadding = contentPadding) {
        item(key = "mode") {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !byCategory, onClick = { byCategory = false }, label = { Text("Gyakoriság szerint") }, modifier = Modifier.testTag("byFreq"))
                    FilterChip(selected = byCategory, onClick = { byCategory = true }, label = { Text("Kategória szerint") }, modifier = Modifier.testTag("byCategory"))
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Rendezés:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TaskSort.entries.forEach { s ->
                        FilterChip(selected = sort == s, onClick = { app.setTaskSort(s) }, label = { Text(s.label) }, modifier = Modifier.testTag("sort:${s.name}"))
                    }
                }
            }
        }
        if (tasks.isEmpty()) item {
            EmptyHint(if (app.query.isNotBlank()) "Nincs találat: „${app.query.trim()}”" else "Még nincs feladat. Vegyél fel egyet a + gombbal.")
        }
        if (byCategory) {
            for (cat in Category.selectable) {
                val list = sortTasks(tasks.filter { it.category.shown == cat }, sort, data, today)
                if (list.isEmpty()) continue
                item(key = "h:$cat") { SectionTitle("${cat.emoji} ${cat.label}", "${list.size} db", Modifier.testTag("catGroup:${cat.name}"), app.compact) }
                items(list, key = { it.id }) { TaskRow(app, data, it, due = due(it)) }
            }
        } else {
            for ((g, list) in groupByFrequency(tasks, sort, data, today)) {
                if (g == FreqGroup.ONCE) {
                    val (done, open) = list.partition { Planner.occ(data, it, OccKind.DATED, Planner.startDate(it.repeat)).done }
                    item(key = "h:once") {
                        SectionTitle("📅 ${g.label}", "${open.size} nyitott", Modifier.testTag("group:${g.name}"), app.compact)
                    }
                    if (open.isEmpty()) item(key = "e:once") { EmptyHint("Nincs nyitott egyszeri teendő.") }
                    items(open, key = { it.id }) { TaskRow(app, data, it, showOnceDate = true, due = due(it)) }
                    if (done.isNotEmpty()) {
                        item(key = "h:once-done") {
                            TextButton(onClick = { showDoneOnce = !showDoneOnce }, modifier = Modifier.padding(horizontal = 8.dp).testTag("onceDone")) {
                                Text((if (showDoneOnce) "▾ " else "▸ ") + "Elvégzett egyszeriek (${done.size})")
                            }
                        }
                        if (showDoneOnce) items(done.sortedByDescending { Planner.startDate(it.repeat) }, key = { it.id }) { TaskRow(app, data, it, showOnceDate = true, dim = true) }
                    }
                } else {
                    item(key = "h:${g.name}") { SectionTitle("↻ ${g.label}", "${list.size} db", Modifier.testTag("group:${g.name}"), app.compact) }
                    items(list, key = { it.id }) { TaskRow(app, data, it, due = due(it)) }
                }
            }
        }
        item { Spacer(Modifier.height(88.dp)) }
    }
}

@Composable
private fun TaskRow(app: AppState, data: HomeData, t: TaskDef, showOnceDate: Boolean = false, dim: Boolean = false, due: LocalDate? = null) {
    val compact = app.compact
    Row(
        Modifier.fillMaxWidth().clickable { app.open(Overlay.EditTask(t.id)) }.alpha(if (dim) 0.6f else 1f)
            .heightIn(min = if (compact) COMPACT_ROW else 0.dp).padding(horizontal = 16.dp, vertical = if (compact) 0.dp else 10.dp).testTag("task:${t.title}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Tömör nézetben csak a cím és a felelős látszik (R32).
        if (!compact) PriorityTag(t.prio)
        Column(Modifier.weight(1f)) {
            Text(
                t.title, style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                maxLines = if (compact) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
            )
            if (compact) return@Column
            val repeat = if (t.repeat.type == RepeatType.ONCE && showOnceDate) Hu.dayName(Planner.startDate(t.repeat)) + ", " + Hu.short(Planner.startDate(t.repeat)) else Hu.repeat(t.repeat)
            val store = if (t.category == Category.SHOPPING) data.store(t.storeId)?.name else null
            val carried = t.carriedFrom?.takeIf { t.repeat.type == RepeatType.ONCE }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            Text(
                listOfNotNull(t.category.emoji, repeat, Hu.minutes(t.minutes), store?.let { "🏬 $it" }, carried?.let { "áthozva (${Hu.short(it)})" }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Határidő szerinti rendezésnél látszik, mikor esedékes legközelebb (R25).
            if (due != null && !(t.repeat.type == RepeatType.ONCE && showOnceDate)) {
                Text(
                    "Következő: ${dayHeader(due, app.today)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (due < app.today) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("due:${t.title}"),
                )
            }
        }
        MemberBadge(data.member(t.assigneeId), if (compact) 20 else 28)
    }
}

/** Feladat létrehozása / szerkesztése (R1, R2). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditor(app: AppState, data: HomeData, overlay: Overlay.EditTask) {
    val existing = overlay.id?.let { data.tasks[it] }?.takeIf { !it.deleted }
    /** Az alapértékek forrása: a szerkesztett feladat, vagy másolásnál a minta (R17). */
    val src = existing ?: overlay.copyOf?.let { data.tasks[it] }
    val today = app.today
    var title by remember { mutableStateOf(src?.title ?: "") }
    var category by remember { mutableStateOf(src?.category?.shown ?: overlay.category ?: Category.DEFAULT) }
    var assignee by remember { mutableStateOf(if (src != null) src.assigneeId else app.me) }
    var minutes by remember { mutableStateOf((src?.minutes ?: 15).toString()) }
    var priority by remember { mutableStateOf(src?.prio ?: PRIORITY_DEFAULT) }
    var type by remember { mutableStateOf(src?.repeat?.type ?: RepeatType.ONCE) }
    var start by remember { mutableStateOf(src?.let { Planner.startDate(it.repeat) } ?: overlay.date ?: today) }
    /** Egyéni ismétlődés (R27); az évenkénti feladat így nyílik meg újra, a többi a saját típusával. */
    val srcYears = src?.repeat?.let(CustomRepeat::yearsOf)
    var custom by remember { mutableStateOf(srcYears != null) }
    var unit by remember { mutableStateOf(if (srcYears != null) RepeatUnit.YEAR else RepeatUnit.MONTH) }
    var interval by remember { mutableStateOf((srcYears ?: src?.repeat?.interval ?: 1).toString()) }
    var days by remember { mutableStateOf(src?.repeat?.days?.toSet() ?: setOf(start.dayOfWeek.value)) }
    var dayOfMonth by remember { mutableStateOf((src?.repeat?.dayOfMonth ?: start.dayOfMonth).toString()) }
    var notes by remember { mutableStateOf(src?.notes ?: "") }
    /** Bevásárlás feladatnál az üzlet (R9); null = a teljes lista. */
    var storeId by remember { mutableStateOf(src?.storeId?.takeIf { data.store(it) != null }) }
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val close = { app.close(overlay) }
    BackHandler { close() }

    fun build(): TaskDef? {
        if (title.isBlank()) return null
        val n = interval.toIntOrNull()?.coerceIn(1, CustomRepeat.MAX_INTERVAL) ?: 1
        val repeat = if (custom) CustomRepeat.of(n, unit, start) else Repeat(
            type = type,
            start = start.toString(),
            interval = if (type in setOf(RepeatType.EVERY_N_DAYS, RepeatType.WEEKLY, RepeatType.WEEKLY_ANY, RepeatType.MONTHLY)) n else 1,
            days = if (type == RepeatType.WEEKLY) days.sorted().ifEmpty { listOf(start.dayOfWeek.value) } else emptyList(),
            dayOfMonth = if (type == RepeatType.MONTHLY) dayOfMonth.toIntOrNull()?.coerceIn(1, 31) ?: start.dayOfMonth else 1,
        )
        val base = existing ?: TaskDef(newId(), title, repeat = repeat)
        // Ha a napot kézzel átállítják, az már nem „áthozott” határidő (R29).
        val carried = base.carriedFrom?.takeIf { repeat.type == RepeatType.ONCE && repeat.start == base.repeat.start && existing != null }
        return base.copy(
            title = title, category = category, assigneeId = assignee, minutes = minutes.toIntOrNull() ?: 0, repeat = repeat, notes = notes.trim(), priority = priority,
            storeId = if (category == Category.SHOPPING) storeId else null, carriedFrom = carried,
        )
    }

    Scaffold(
        topBar = {
            val heading = when {
                existing != null -> "Feladat szerkesztése"
                src != null -> "Új feladat (másolat)"
                else -> "Új feladat"
            }
            AppBar(heading, onBack = close) {
                if (existing != null) {
                    IconButton(onClick = { app.close(overlay); app.open(Overlay.EditTask(null, copyOf = existing.id)) }, modifier = Modifier.testTag("copy")) {
                        Icon(AppIcons.Copy, "Másolat készítése")
                    }
                    IconButton(onClick = { confirmDelete = true }) { Icon(AppIcons.Delete, "Törlés") }
                }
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
                Category.selectable.forEach { c -> FilterChip(selected = category == c, onClick = { category = c }, label = { Text("${c.emoji} ${c.label}") }, modifier = Modifier.testTag("cat:${c.name}")) }
            }
            if (category == Category.SHOPPING) {
                Label("Melyik üzlet?")
                ChipRow {
                    FilterChip(selected = storeId == null, onClick = { storeId = null }, label = { Text("Teljes lista") }, modifier = Modifier.testTag("taskStore:all"))
                    data.liveStores.forEach { st ->
                        FilterChip(selected = storeId == st.id, onClick = { storeId = st.id }, label = { Text(st.name) }, modifier = Modifier.testTag("taskStore:${st.name}"))
                    }
                }
                val n = data.openShopItems(storeId).size
                Hint("A feladatnál ${data.store(storeId)?.let { "a(z) ${it.name} üzlet" } ?: "a teljes bevásárlólista"} nyitott tételeinek száma látszik (most $n).")
            }
            if (src != null && existing == null) Hint("Másolat: módosítsd, amit kell (pl. a napot vagy a felelőst), majd mentsd. Az eredeti feladat nem változik.")
            Label("Prioritás (1 = legfontosabb, 5 = ráér)")
            ChipRow {
                (PRIORITY_HIGHEST..PRIORITY_LOWEST).forEach { p ->
                    FilterChip(
                        selected = priority == p, onClick = { priority = p },
                        label = { Text("$p", color = if (priority == p) MaterialTheme.colorScheme.onSurface else priorityColor(p), fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("prio:$p"),
                    )
                }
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
                RepeatType.entries.forEach { t ->
                    FilterChip(selected = !custom && type == t, onClick = { type = t; custom = false }, label = { Text(t.label) }, modifier = Modifier.testTag("repeat:${t.name}"))
                }
                FilterChip(selected = custom, onClick = { custom = true }, label = { Text("Egyéni") }, modifier = Modifier.testTag("repeat:CUSTOM"))
            }
            if (custom) {
                Hint("Pl. vízszűrő csere évente, vagy valami 3 havonta. Az első alkalom a lent megadott nap, onnan ismétlődik.")
                ChipRow {
                    RepeatUnit.entries.forEach { u -> FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u.label) }, modifier = Modifier.testTag("unit:${u.name}")) }
                }
                NumberField("Hány ${unit.label}?", interval, Modifier.testTag("interval")) { interval = it }
                Text(
                    "Ismétlődés: " + Hu.repeat(CustomRepeat.of(interval.toIntOrNull() ?: 1, unit, start)),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("customPreview"),
                )
            } else when (type) {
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
            if (custom || type != RepeatType.ANYTIME) {
                Label(
                    when {
                        custom -> "Első alkalom"
                        type == RepeatType.ONCE -> "Határidő / nap"
                        else -> "Kezdődik"
                    },
                )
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
        HuDatePickerDialog(start, onDismiss = { pickDate = false }) { d ->
            start = d
            if (type == RepeatType.MONTHLY) dayOfMonth = d.dayOfMonth.toString()
        }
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
private fun NumberField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { v -> onChange(v.filter(Char::isDigit).take(3)) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = modifier.fillMaxWidth(),
    )
}
