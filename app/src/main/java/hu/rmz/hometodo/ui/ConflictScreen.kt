package hu.rmz.hometodo.ui

import hu.rmz.hometodo.model.MenuDay
import hu.rmz.hometodo.model.InvItem
import hu.rmz.hometodo.model.Recipe
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hu.rmz.hometodo.model.Assignment
import hu.rmz.hometodo.model.Completion
import hu.rmz.hometodo.model.Conflict
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.GENERAL_STORE
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.Member
import hu.rmz.hometodo.model.Rec
import hu.rmz.hometodo.model.ShopItem
import hu.rmz.hometodo.model.Store
import hu.rmz.hometodo.model.TaskDef
import hu.rmz.hometodo.model.conflicts
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/** Figyelmeztető sáv a fő képernyőn, ha van feloldatlan szinkronütközés (R19). */
@Composable
fun ConflictBanner(count: Int, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("conflictBanner")) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Warning, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(10.dp))
            Text(
                "$count szinkronütközés: ugyanazt a bejegyzést mindkét telefonon módosították. Érintsd meg a feloldáshoz.",
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun time(ms: Long): String = SimpleDateFormat("MMM d. HH:mm", Locale.forLanguageTag("hu")).format(Date(ms))

/** Ütközések feloldása (R19): bármelyik telefonon, az első feloldás számít. */
@Composable
fun ConflictsScreen(app: AppState, data: HomeData) {
    val close = { app.close(Overlay.Conflicts) }
    BackHandler { close() }
    val list = data.conflicts()
    val myDevice = app.config.value.value.deviceId
    fun who(d: String) = if (d == myDevice) "Ezen a telefonon" else app.config.value.value.peers[d]?.name?.let { "Itt: $it" } ?: "A másik telefonon"

    Scaffold(topBar = { AppBar("Szinkronütközések", onBack = close) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "Ezeket a bejegyzéseket a két telefonon egymástól függetlenül módosították. Válaszd ki, melyik változat maradjon meg. " +
                    "Bármelyik telefonon feloldhatod; ha mindkettőn megteszitek, az előbbi döntés számít.",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
            )
            if (list.isEmpty()) {
                EmptyHint("Nincs feloldatlan ütközés. ✓")
                Button(onClick = close, modifier = Modifier.padding(16.dp)) { Text("Vissza") }
            }
            for (c in list) ConflictCard(app, data, c, ::who)
            Spacer(Modifier.padding(16.dp))
        }
    }
}

@Composable
private fun ConflictCard(app: AppState, data: HomeData, c: Conflict, who: (String) -> String) {
    val cur = describe(c.current, data)
    val other = describe(c.other, data)
    val diff = (cur.keys + other.keys).filter { cur[it] != other[it] }.toSet()
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).testTag("conflict:${c.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${c.kind.label}: ${title(c.current, data)}", style = MaterialTheme.typography.titleMedium)
            Version(who(c.current.stamp.d), c.current.stamp.t, cur, diff) {
                Button(onClick = { app.resolve(c.kind, c.id, useOther = false) }, modifier = Modifier.testTag("keepCurrent:${c.id}")) { Text("Ezt tartom meg") }
            }
            Version(who(c.other.stamp.d), c.other.stamp.t, other, diff) {
                OutlinedButton(onClick = { app.resolve(c.kind, c.id, useOther = true) }, modifier = Modifier.testTag("keepOther:${c.id}")) { Text("Ezt tartom meg") }
            }
        }
    }
}

@Composable
private fun Version(header: String, t: Long, lines: Map<String, String>, diff: Set<String>, action: @Composable () -> Unit) {
    Column {
        Text("$header · ${time(t)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        for ((k, v) in lines) {
            val changed = k in diff
            Text(
                "$k: $v",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (changed) FontWeight.Bold else FontWeight.Normal,
                color = if (changed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        action()
    }
}

private fun occLabel(key: String, data: HomeData): String {
    val (taskId, date) = key.substringBefore('@') to key.substringAfter('@', "")
    val t = data.tasks[taskId]?.title ?: "(törölt feladat)"
    val d = runCatching { Hu.short(LocalDate.parse(date)) }.getOrNull()
    return listOfNotNull(t, d).joinToString(", ")
}

private fun title(r: Rec<*>, data: HomeData): String = when (r) {
    is TaskDef -> r.title
    is ShopItem -> r.name
    is Member -> r.name
    is Store -> r.name
    is Recipe -> r.name
    is InvItem -> r.name
    is MenuDay -> "Menü: " + (runCatching { Hu.short(LocalDate.parse(r.id)) }.getOrNull() ?: r.id)
    is Assignment -> occLabel(r.id, data)
    is Completion -> occLabel(r.id, data)
    else -> r.id
}

/** Egy verzió mezői olvasható formában; a felület kiemeli, amiben a két verzió eltér. */
private fun describe(r: Rec<*>, data: HomeData): Map<String, String> {
    val state = if (r.deleted) "Törölve" else "Megvan"
    return when (r) {
        is TaskDef -> linkedMapOf(
            "Állapot" to state,
            "Megnevezés" to r.title,
            "Kategória" to r.category.label,
            "Felelős" to (data.member(r.assigneeId)?.name ?: "Bárki"),
            "Idő" to Hu.minutes(r.minutes),
            "Ismétlődés" to Hu.repeat(r.repeat),
            "Prioritás" to "${r.prio}",
            "Megjegyzés" to r.notes.ifBlank { "–" },
        )
        is ShopItem -> linkedMapOf(
            "Állapot" to if (r.deleted) "Törölve" else if (r.bought) "Megvett" else "Megvenni",
            "Név" to r.name,
            "Mennyiség" to r.qtyText.ifBlank { "–" },
            "Üzlet" to (data.store(r.storeId)?.name ?: GENERAL_STORE),
            "Kategória" to r.category.ifBlank { "–" },
        )
        is Member -> linkedMapOf("Állapot" to state, "Név" to r.name, "Szín" to "#%06X".format(r.color and 0xFFFFFF))
        is Store -> linkedMapOf("Állapot" to state, "Név" to r.name)
        is Recipe -> linkedMapOf(
            "Állapot" to state,
            "Megnevezés" to r.name,
            "Adag / idő" to "${r.servings} adag · ${Hu.minutes(r.minutes)}",
            "Hozzávalók" to r.ingredients.joinToString(", ") { it.text }.ifBlank { "–" },
            "Elkészítés" to r.steps.ifBlank { "–" },
        )
        is InvItem -> linkedMapOf(
            "Állapot" to state,
            "Név" to r.name,
            "Hely" to r.place.ifBlank { "–" },
            "Mennyiség" to (if (r.amount == null) "nincs megszámolva" else r.qtyText),
            "Lejárat" to (r.expiryDate?.let { Hu.short(it) } ?: "–"),
            "Megjegyzés" to r.notes.ifBlank { "–" },
        )
        is MenuDay -> linkedMapOf(
            "Ételek" to (if (r.deleted) "–" else r.recipeIds.map { data.recipe(it)?.name ?: "(törölt recept)" }.joinToString(", ").ifBlank { "–" }),
            "Elkészült" to r.cooked.map { data.recipe(it)?.name ?: "?" }.joinToString(", ").ifBlank { "–" },
        )
        is Assignment -> linkedMapOf(
            "Alkalom" to occLabel(r.id, data),
            "Felelős" to if (r.deleted) "a feladat alap felelőse" else (data.member(r.assigneeId)?.name ?: "Bárki"),
        )
        is Completion -> linkedMapOf(
            "Alkalom" to occLabel(r.id, data),
            "Állapot" to when {
                r.deleted -> "Nincs kész"
                r.done -> "Kész"
                r.skipped -> "Kihagyva"
                else -> "Nincs kész"
            },
        )
        else -> linkedMapOf("Állapot" to state)
    }
}
