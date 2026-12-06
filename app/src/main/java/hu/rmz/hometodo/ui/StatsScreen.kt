package hu.rmz.hometodo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.Member
import hu.rmz.hometodo.model.MemberStat
import hu.rmz.hometodo.model.Stats
import hu.rmz.hometodo.model.monday

/** Kimutatás: ki mennyit végzett el hetente, és a múltbeli egyenleg (R20). */
@Composable
fun StatsScreen(app: AppState, data: HomeData, contentPadding: PaddingValues) {
    val cfg by app.config.value.collectAsState()
    val members = data.liveMembers
    val all = Stats.entries(data, app.zone)
    val thisMonday = app.today.monday()
    val from = thisMonday.plusWeeks(app.statsWeekOffset.toLong())
    val to = from.plusDays(6)
    val week = Stats.between(all, from, to)
    val trend = (0 until 8).map { i -> thisMonday.minusWeeks(i.toLong()) }
    val lookback = cfg.balanceWeeks.takeIf { it > 0 } ?: 4
    val past = Stats.between(all, thisMonday.minusWeeks(lookback.toLong()), thisMonday.minusDays(1))

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "nav") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { app.statsWeekOffset-- }, modifier = Modifier.testTag("statsPrev")) { Icon(AppIcons.Left, "Előző hét") }
                Text(Hu.range(from, to), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { app.statsWeekOffset++ }, enabled = app.statsWeekOffset < 0) { Icon(AppIcons.Right, "Következő hét") }
            }
            if (app.statsWeekOffset != 0) TextButton(onClick = { app.statsWeekOffset = 0 }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Vissza erre a hétre") }
        }
        item(key = "week") {
            StatCard(
                if (app.statsWeekOffset == 0) "Ezen a héten elvégezve" else "A hét eredménye (lezárt)",
                Stats.perMember(week, members), data, Modifier.testTag("statsWeek"),
            )
        }
        item(key = "past") {
            val stats = Stats.perMember(past, members)
            StatCard("Az elmúlt $lookback lezárt hét", stats, data) {
                val known = stats.filter { it.memberId != null }
                if (known.size >= 2) {
                    val top = known.maxBy { it.minutes }
                    val low = known.minBy { it.minutes }
                    val diff = top.minutes - low.minutes
                    Text(
                        if (diff == 0) "Kiegyensúlyozott: mindenki ugyanannyit dolgozott."
                        else "${data.member(top.memberId)?.name} ${Hu.minutes(diff)} munkával többet végzett el, mint ${data.member(low.memberId)?.name}.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        item(key = "balance") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text("Az automatikus elosztás ennyi lezárt hetet vesz figyelembe", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 2, 4, 8).forEach { w ->
                        FilterChip(
                            selected = cfg.balanceWeeks == w, onClick = { app.setBalanceWeeks(w) },
                            label = { Text(if (w == 0) "Egyet sem" else "$w hét") }, modifier = Modifier.testTag("balance:$w"),
                        )
                    }
                }
                Text(
                    "A Hét nézet „elosztás” gombja annak ad kevesebbet, aki ezekben a hetekben többet dolgozott, így hosszabb távon kiegyenlítődik a terhelés.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "trend-h") { SectionTitle("Hetek összevetése", "elvégzett idő") }
        items(trend, key = { "trend:$it" }) { w ->
            val per = Stats.perMember(Stats.between(all, w, w.plusDays(6)), members)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (w == thisMonday) "E hét" else Hu.short(w), Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall)
                Text(
                    per.joinToString(" · ") { "${data.member(it.memberId)?.name ?: "?"} ${Hu.minutes(it.minutes)} (${it.count})" },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "list-h") { SectionTitle("Elvégzett teendők a héten", "${week.size} db") }
        if (week.isEmpty()) item(key = "list-e") { EmptyHint("Ezen a héten még nincs elvégzett teendő.") }
        items(week, key = { "done:${it.key}" }) { e ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(e.title, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        listOf(dayHeader(e.day, app.today), Hu.minutes(e.minutes), e.category.emoji).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                MemberBadge(data.member(e.byId), 24)
            }
        }
        item(key = "pad") { Spacer(Modifier.height(32.dp)) }
    }
}

@Composable
private fun StatCard(title: String, stats: List<MemberStat>, data: HomeData, modifier: Modifier = Modifier, footer: @Composable () -> Unit = {}) {
    val max = stats.maxOfOrNull { it.minutes }?.coerceAtLeast(1) ?: 1
    Card(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    "${stats.sumOf { it.count }} db · ${Hu.minutes(stats.sumOf { it.minutes })}",
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            for (s in stats) StatRow(s, data.member(s.memberId), max)
            footer()
        }
    }
}

@Composable
private fun StatRow(s: MemberStat, m: Member?, max: Int) {
    val color = m?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("stat:${m?.name ?: "?"}"), verticalAlignment = Alignment.CenterVertically) {
        MemberBadge(m, 22)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(m?.name ?: "Ismeretlen", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text("${s.count} db · ${Hu.minutes(s.minutes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(3.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(color.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth(s.minutes.toFloat() / max).height(6.dp).clip(RoundedCornerShape(3.dp)).background(color))
            }
        }
    }
}
