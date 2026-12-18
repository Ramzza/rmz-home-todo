package hu.rmz.hometodo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hu.rmz.hometodo.model.Category
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.Occ
import hu.rmz.hometodo.model.OccKind
import hu.rmz.hometodo.model.PlanMove
import hu.rmz.hometodo.model.Planner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import hu.rmz.hometodo.model.monday

private fun LazyListScope.occSection(
    app: AppState, data: HomeData, title: String, occs: List<Occ>,
    showDate: Boolean = false, dim: Boolean = false, empty: String? = null, trailing: String? = null,
) {
    val shown = occs.filter(app::matches)
    // Keresés közben csak a találatot tartalmazó részek látszanak (R30).
    if (shown.isEmpty() && (empty == null || app.query.isNotBlank())) return
    item(key = "h:$title") { SectionTitle(title, trailing) }
    if (shown.isEmpty()) item(key = "e:$title") { EmptyHint(empty!!) }
    items(shown, key = { "$title:${it.key}" }) { OccRow(app, it, data, showDate = showDate, dim = dim) }
}

private fun LazyListScope.noMatch(app: AppState, occs: List<Occ>) {
    if (app.query.isNotBlank() && occs.none(app::matches)) item(key = "nomatch") { EmptyHint("Nincs találat: „${app.query.trim()}”") }
}

private fun sectionTrailing(occs: List<Occ>): String? {
    val counted = occs.filter { !it.skipped }
    if (counted.isEmpty()) return null
    val total = counted.sumOf { it.minutes }
    val left = counted.filter { !it.done }.sumOf { it.minutes }
    return if (left == 0) "${Hu.minutes(total)} · kész" else "${Hu.minutes(total)} · hátra ${Hu.minutes(left)}"
}

/**
 * „Ma” nézet (R3, R5). Bármelyik nap kiválasztható (pl. a holnap megtervezéséhez), alapból a mai (R28).
 */
@Composable
fun TodayScreen(app: AppState, data: HomeData, contentPadding: PaddingValues) {
    val today = app.today
    val day = app.viewDay
    val isToday = day == today
    val dayStart = day.atStartOfDay(app.zone).toInstant().toEpochMilli()
    val dayEnd = day.plusDays(1).atStartOfDay(app.zone).toInstant().toEpochMilli()
    val plan = Planner.day(data, day, today, dayStart, dayEnd)
    val members = data.liveMembers
    var pickDay by remember { mutableStateOf(false) }
    val dayTitle = if (isToday) "Ma" else dayHeader(day, today)
    LazyColumn(Modifier.fillMaxSize().testTag("todayList"), contentPadding = contentPadding) {
        item(key = "day") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { app.showDay(day.minusDays(1)) }, modifier = Modifier.testTag("dayPrev")) { Icon(AppIcons.Left, "Előző nap") }
                TextButton(onClick = { pickDay = true }, modifier = Modifier.weight(1f).testTag("dayPick")) {
                    Icon(AppIcons.Calendar, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(dayHeader(day, today), style = MaterialTheme.typography.titleMedium)
                }
                IconButton(onClick = { app.showDay(day.plusDays(1)) }, modifier = Modifier.testTag("dayNext")) { Icon(AppIcons.Right, "Következő nap") }
            }
            if (!isToday) {
                TextButton(onClick = { app.showDay(today) }, modifier = Modifier.padding(horizontal = 8.dp).testTag("dayToday")) { Text("Vissza a mához") }
            }
        }
        item(key = "load") { LoadCard(if (isToday) "Mai teendők" else "Teendők: $dayTitle", Planner.summarize(plan.forSummary, members), data) }
        if (day >= today) item(key = "autoplan") {
            AutoPlanButton("Nap tervezése", app, Modifier.testTag("autoPlanDay")) { app.planDays(day, day) }
        }
        item(key = "who") { WhoFilter(app, members) }
        noMatch(app, plan.all)
        occSection(app, data, "Lejárt", plan.overdue, showDate = true)
        occSection(
            app, data, dayTitle, plan.today, dim = day < today,
            empty = if (isToday) "Mára nincs több teendő. 🎉" else "Erre a napra nincs teendő.",
            trailing = sectionTrailing(plan.today.filter(app::matches)),
        )
        occSection(app, data, if (day.monday() == today.monday()) "Ezen a héten bármikor" else "A héten bármikor (${Hu.range(day.monday(), day.monday().plusDays(6))})", plan.thisWeek, trailing = sectionTrailing(plan.thisWeek.filter(app::matches)))
        occSection(app, data, "Bármikor / célok", plan.anytime)
        item(key = "pad") { Spacer(Modifier.height(88.dp)) }
    }
    if (pickDay) HuDatePickerDialog(day, onDismiss = { pickDay = false }) { app.showDay(it) }
}

/** „Hét” nézet (R4, R5, R7). */
@Composable
fun WeekScreen(app: AppState, data: HomeData, contentPadding: PaddingValues) {
    val ctx = LocalContext.current
    val today = app.today
    val from = if (app.rolling) today.plusDays(7L * app.weekOffset) else today.monday().plusWeeks(app.weekOffset.toLong())
    val to = from.plusDays(6)
    val occs = Planner.range(data, from, to)
    val members = data.liveMembers

    LazyColumn(Modifier.fillMaxSize().testTag("weekList"), contentPadding = contentPadding) {
        item(key = "nav") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { app.weekOffset-- }) { Icon(AppIcons.Left, "Előző") }
                Text(Hu.range(from, to), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { app.weekOffset++ }) { Icon(AppIcons.Right, "Következő") }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !app.rolling, onClick = { app.rolling = false; app.weekOffset = 0 }, label = { Text("Naptári hét") })
                FilterChip(selected = app.rolling, onClick = { app.rolling = true; app.weekOffset = 0 }, label = { Text("Következő 7 nap") })
                if (app.weekOffset != 0) TextButton(onClick = { app.weekOffset = 0 }) { Text("Vissza a mához") }
            }
        }
        item(key = "load") {
            LoadCard("A hét terhelése", Planner.summarize(occs, members), data, onDistribute = {
                val n = app.autoDistribute(occs, from.monday())
                toast(ctx, if (n == 0) "Nincs elosztható teendő" else "$n alkalom kiosztva")
            })
        }
        if (to >= today) item(key = "autoplan") {
            AutoPlanButton("Hét tervezése", app, Modifier.testTag("autoPlanWeek")) { app.planDays(from, to) }
        }
        item(key = "who") { WhoFilter(app, members) }
        noMatch(app, occs)

        val flex = occs.filter { it.kind == OccKind.WEEK }
        val weekStarts = flex.mapNotNull { it.date }.distinct().sorted()
        for (w in weekStarts) {
            val list = Planner.sortOccs(flex.filter { it.date == w }, data)
            val title = if (weekStarts.size == 1) "A héten bármikor" else "Bármikor: ${Hu.range(w, w.plusDays(6))}"
            occSection(app, data, title, list, trailing = sectionTrailing(list.filter(app::matches)))
        }

        var d = from
        while (d <= to) {
            val day = d
            val list = Planner.sortOccs(occs.filter { it.kind == OccKind.DATED && it.date == day }, data)
            occSection(
                app, data, dayHeader(day, today), list,
                dim = day < today, empty = "—", trailing = sectionTrailing(list.filter(app::matches)),
            )
            d = d.plusDays(1)
        }
        item(key = "pad") { Spacer(Modifier.height(88.dp)) }
    }
}

/**
 * Automatikus tervezés (R37): a gomb kiszámolja, mely egyszeri teendők kerüljenek későbbre (vagy kihez), hogy senkinek
 * ne legyen egy napon a keretnél több teendője; a javaslat jóváhagyás után érvényes.
 */
@Composable
private fun AutoPlanButton(label: String, app: AppState, modifier: Modifier, plan: () -> List<PlanMove>) {
    val ctx = LocalContext.current
    val cap = app.config.value.collectAsState().value.dailyCapMinutes
    var moves by remember { mutableStateOf<List<PlanMove>?>(null) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = {
                val m = plan()
                if (m.isEmpty()) toast(ctx, "Minden belefér a napi ${Hu.minutes(cap)} keretbe.") else moves = m
            },
            modifier = modifier,
        ) { Text("$label (max ${Hu.minutes(cap)}/fő)") }
    }
    moves?.let { m ->
        val data = app.store.data.value
        AlertDialog(
            onDismissRequest = { moves = null },
            title = { Text("Automatikus tervezés") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Az ismétlődő teendők maradnak. Hogy senkinek ne legyen egy napon több teendője a keretnél (${Hu.minutes(cap)}), ezek az egyszeri teendők változnak:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    for (mv in m) {
                        val day = if (mv.to == mv.from) Hu.short(mv.to) else "${Hu.short(mv.from)} → ${dayHeader(mv.to, app.today)}"
                        Text(
                            "• ${mv.title} (${Hu.minutes(mv.minutes)}): $day · ${data.member(mv.assigneeId)?.name ?: "?"}",
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("move:${mv.title}"),
                        )
                    }
                    Text("A keret a Beállításokban módosítható.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = { app.applyPlan(m); moves = null; toast(ctx, "${m.size} teendő átütemezve") }, modifier = Modifier.testTag("applyPlan")) { Text("Alkalmazás") }
            },
            dismissButton = { TextButton(onClick = { moves = null }) { Text("Mégse") } },
        )
    }
}

/** Gyors hozzáadásnál a fülhöz illő alapértékek. */
fun defaultCategory(tab: Tab): Category = if (tab == Tab.SHOPPING) Category.SHOPPING else Category.DEFAULT
