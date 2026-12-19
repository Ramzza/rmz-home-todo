package hu.rmz.hometodo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hu.rmz.hometodo.model.Category
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.Load
import hu.rmz.hometodo.model.Member
import hu.rmz.hometodo.model.Occ
import hu.rmz.hometodo.model.OccKind
import hu.rmz.hometodo.model.RepeatType
import hu.rmz.hometodo.model.recurring
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = {
            Column {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) { Icon(AppIcons.Back, contentDescription = "Vissza") }
        },
        actions = { actions() },
    )
}

@Composable
fun MemberBadge(m: Member?, size: Int = 28) {
    val bg = m?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outlineVariant
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            m?.name?.firstOrNull()?.uppercase() ?: "?",
            color = if (m != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = (size * 0.5).sp,
            lineHeight = (size * 0.6).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun SectionTitle(text: String, trailing: String? = null, modifier: Modifier = Modifier, compact: Boolean = false) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = if (compact) 8.dp else 18.dp, bottom = if (compact) 0.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Csoport címe egy napon belül (R41). */
@Composable
fun GroupTitle(text: String, compact: Boolean, modifier: Modifier = Modifier) {
    Text(
        text, modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = if (compact) 2.dp else 8.dp),
        style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Egy teendő sorának legkisebb magassága tömör nézetben (R32); a rendes sor a jelölőnégyzet miatt legalább 48 dp. */
val COMPACT_ROW = 32.dp

@Composable
fun EmptyHint(text: String, compact: Boolean = false) {
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (compact) 2.dp else 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

/** Egy alkalom sora: egy érintéssel kipipálható (R6). */
@Composable
fun OccRow(app: AppState, o: Occ, data: HomeData, showDate: Boolean = false, dim: Boolean = false) {
    val assignee = data.member(o.assigneeId)
    val compact = app.compact
    Row(
        Modifier.fillMaxWidth().clickable { app.sheet = o }.alpha(if (dim && !o.done) 0.65f else 1f).heightIn(min = if (compact) COMPACT_ROW else 0.dp).padding(start = 4.dp, end = 16.dp, top = if (compact) 0.dp else 2.dp, bottom = if (compact) 0.dp else 2.dp)
            .testTag("occ:${o.task.title}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Tömör nézetben a jelölőnégyzet nem kap 48 dp-s érintési magasságot, különben a sor sem lehetne alacsonyabb (R32).
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (compact) 0.dp else LocalMinimumInteractiveComponentSize.current) {
            Checkbox(
                checked = o.done, onCheckedChange = { app.toggle(o) },
                modifier = Modifier.then(if (compact) Modifier.size(48.dp, COMPACT_ROW) else Modifier).testTag("check:${o.task.title}"),
            )
        }
        Column(Modifier.weight(1f).padding(vertical = if (compact) 0.dp else 6.dp)) {
            Text(
                o.task.title,
                style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                textDecoration = if (o.closed) TextDecoration.LineThrough else null,
                color = when {
                    o.closed -> MaterialTheme.colorScheme.onSurfaceVariant
                    compact && o.overdue -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                },
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            // Tömör nézetben a részletek (prioritás, idő, kategória…) rejtve vannak (R32).
            if (compact) return@Column
            val shop = if (o.task.category == Category.SHOPPING && !o.closed) shopCountText(data, o.task.storeId) else null
            val meta = buildList {
                if (o.skipped) add("⏭ Kihagyva")
                add(o.task.category.emoji)
                if (showDate && o.date != null && o.kind == OccKind.DATED) add(Hu.short(o.date))
                if (o.minutes > 0) add(Hu.minutes(o.minutes))
                if (o.task.repeat.type.recurring) add("↻")
                if (shop != null) add(shop)
                if (o.done && o.doneBy != null && o.doneBy != o.assigneeId) data.member(o.doneBy)?.let { add("kész: ${it.name}") }
            }.joinToString(" · ")
            Row(verticalAlignment = Alignment.CenterVertically) {
                PriorityTag(o.task.prio)
                if (o.overdue && !o.done) {
                    Text("Lejárt (${Hu.short(o.date!!)}) · ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        MemberBadge(assignee, if (compact) 20 else 28)
    }
}

/** A Bevásárlás feladat üzletének (vagy a teljes listának) nyitott tételszáma (R9); üres listánál null. */
fun shopCountText(data: HomeData, storeId: String?): String? {
    val n = data.openShopItems(storeId).size
    if (n == 0) return null
    return data.store(storeId)?.let { "$n tétel (${it.name})" } ?: "$n tétel a listán"
}

/** Prioritás jelölése (R18): „P1” … „P5”, színkóddal. */
@Composable
fun PriorityTag(p: Int, modifier: Modifier = Modifier) {
    Text(
        "P$p",
        modifier = modifier.padding(end = 6.dp),
        color = priorityColor(p),
        fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.labelMedium,
    )
}

/** Terhelés-összesítő kártya (R5): ki mennyit vállalt, mennyi van kész, mennyi van hátra. */
@Composable
fun LoadCard(title: String, loads: List<Load>, data: HomeData, onDistribute: (() -> Unit)? = null) {
    val total = loads.sumOf { it.total }
    val remaining = loads.sumOf { it.remaining }
    val maxTotal = loads.maxOfOrNull { it.total }?.coerceAtLeast(1) ?: 1
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).testTag("load:$title"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    if (total == 0) "nincs teendő" else "${Hu.minutes(total)} · hátra ${Hu.minutes(remaining)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            for (l in loads) {
                if (l.memberId == null && l.count == 0) continue
                val m = data.member(l.memberId)
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    MemberBadge(m, 22)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(m?.name ?: "Bárki (kiosztatlan)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(
                                if (l.count == 0) "–" else "${l.doneCount}/${l.count} kész · hátra ${Hu.minutes(l.remaining)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        Box(Modifier.fillMaxWidth(l.total.toFloat() / maxTotal).height(6.dp)) {
                            LinearProgressIndicator(
                                progress = { if (l.total == 0) 0f else l.done.toFloat() / l.total },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                color = m?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline,
                                trackColor = (m?.let { Color(it.color) } ?: MaterialTheme.colorScheme.outline).copy(alpha = 0.22f),
                                drawStopIndicator = {},
                                gapSize = 0.dp,
                            )
                        }
                        Text(Hu.minutes(l.total), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            val unassigned = loads.firstOrNull { it.memberId == null }?.remaining ?: 0
            if (onDistribute != null && unassigned > 0 && loads.count { it.memberId != null } > 0) {
                OutlinedButton(onClick = onDistribute, modifier = Modifier.padding(top = 6.dp).testTag("distribute")) {
                    Text("Kiosztatlan ${Hu.minutes(unassigned)} elosztása")
                }
            }
        }
    }
}

@Composable
fun WhoFilter(app: AppState, members: List<Member>) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = app.who == Who.All, onClick = { app.who = Who.All }, label = { Text("Mindenki") })
        for (m in members) {
            FilterChip(selected = app.who == Who.One(m.id), onClick = { app.who = Who.One(m.id) }, label = { Text(if (m.id == app.me) "${m.name} (én)" else m.name) })
        }
        FilterChip(selected = app.who == Who.Nobody, onClick = { app.who = Who.Nobody }, label = { Text("Bárki") })
    }
}

/** Választó: Bárki + tagok. */
@Composable
fun MemberPicker(members: List<Member>, selected: String?, onSelect: (String?) -> Unit, anyLabel: String = "Bárki") {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text(anyLabel) })
        for (m in members) FilterChip(
            selected = selected == m.id,
            onClick = { onSelect(m.id) },
            label = { Text(m.name) },
            leadingIcon = { MemberBadge(m, 18) },
        )
    }
}

/** Egy alkalom részletei: kész/visszavonás, átosztás erre az alkalomra (R7), szerkesztés. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OccSheet(app: AppState, data: HomeData) {
    val stale = app.sheet ?: return
    val o = app.refresh(stale, data)
    if (o == null) {
        androidx.compose.runtime.LaunchedEffect(stale) { app.sheet = null }
        return
    }
    ModalBottomSheet(onDismissRequest = { app.sheet = null }) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(o.task.title, style = MaterialTheme.typography.titleLarge)
            val whenText = when (o.kind) {
                OccKind.DATED -> o.date?.let { Hu.long(it) }
                OccKind.WEEK -> o.date?.let { "A héten bármikor (${Hu.range(it, it.plusDays(6))})" }
                OccKind.ANYTIME -> "Bármikor"
            }
            Text(
                listOfNotNull(whenText, Hu.repeat(o.task.repeat), o.task.category.label, Hu.minutes(o.minutes), "${o.task.prio}. prioritás").distinct().joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (o.task.notes.isNotBlank()) Text(o.task.notes, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            o.task.carriedFrom?.takeIf { o.task.repeat.type == RepeatType.ONCE }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let {
                Text("Eredeti határidő: ${Hu.short(it)} (áthelyezve)", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = if (it < app.today) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (o.task.category == Category.SHOPPING) {
                // A feladat üzletének nyitott tételei (R9).
                val items = data.openShopItems(o.task.storeId).sortedBy { it.name.lowercase() }
                val where = data.store(o.task.storeId)?.name ?: "Bevásárlólista"
                Text(
                    if (items.isEmpty()) "$where: nincs nyitott tétel" else "$where: ${items.size} tétel",
                    Modifier.padding(top = 8.dp).testTag("sheetShop"), style = MaterialTheme.typography.titleSmall,
                )
                if (items.isNotEmpty()) {
                    Text(
                        items.take(30).joinToString(", ") { "${it.name} (${it.qtyText})" } + if (items.size > 30) " …" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (o.done) {
                val by = data.member(o.doneBy)?.name
                Text("✓ Kész" + (by?.let { " · $it" } ?: ""), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.primary)
                Text("Ki végezte el? (a kimutatáshoz)", Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
                MemberPicker(data.liveMembers, o.doneBy, onSelect = { app.setDoneBy(o, it) }, anyLabel = "Ismeretlen")
            }
            Spacer(Modifier.height(14.dp))
            if (o.skipped) {
                Text("⏭ Ez az alkalom kimarad", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(14.dp))
            Button(onClick = { app.setDone(o, !o.done); app.sheet = null }, modifier = Modifier.fillMaxWidth().testTag("sheetDone")) {
                Text(if (o.done) "Mégsem kész" else "Kész")
            }
            val recurring = o.task.repeat.type.recurring
            if (recurring && !o.done) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = { app.setSkipped(o, !o.skipped); app.sheet = null }, modifier = Modifier.fillMaxWidth().testTag("sheetSkip")) {
                    Text(if (o.skipped) "Mégsem hagyom ki" else "Kihagyás (most nem kell)")
                }
                if (!o.skipped) {
                    Text(
                        "Csak ez az alkalom marad ki, a többi nem változik.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(if (recurring) "Ki csinálja ezt az alkalmat?" else "Ki csinálja?", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            MemberPicker(data.liveMembers, o.assigneeId, onSelect = { app.assign(o, it) })
            if (recurring) {
                val def = data.member(o.task.assigneeId)?.name ?: "Bárki"
                Text(
                    "Csak erre az alkalomra érvényes. Alapértelmezés: $def" + if (o.reassigned) " (átosztva)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 14.dp))
            Row {
                TextButton(onClick = { app.sheet = null; app.open(Overlay.EditTask(o.task.id)) }) {
                    Icon(AppIcons.Edit, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Szerkesztés")
                }
                TextButton(onClick = { app.sheet = null; app.open(Overlay.EditTask(null, copyOf = o.task.id)) }, modifier = Modifier.testTag("sheetCopy")) {
                    Icon(AppIcons.Copy, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Másolat")
                }
            }
            // Naptárba küldés (R31): nap, időpont, emlékeztető.
            TextButton(onClick = { app.sheet = null; app.calendarFor = o }, modifier = Modifier.testTag("sheetCalendar")) {
                Icon(AppIcons.Event, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Naptárba (Google Naptár)")
            }
        }
    }
}

fun dayHeader(d: LocalDate, today: LocalDate): String {
    val rel = Hu.relDay(d, today)
    return if (rel == Hu.dayName(d)) "$rel, ${Hu.short(d)}" else "$rel · ${Hu.dayName(d)}, ${Hu.short(d)}"
}
