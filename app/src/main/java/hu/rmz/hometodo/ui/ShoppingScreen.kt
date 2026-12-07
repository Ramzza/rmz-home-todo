package hu.rmz.hometodo.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import hu.rmz.hometodo.model.Category
import hu.rmz.hometodo.model.DEFAULT_UNIT
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.OccKind
import hu.rmz.hometodo.model.Planner
import hu.rmz.hometodo.model.Search
import hu.rmz.hometodo.model.ShopItem
import hu.rmz.hometodo.model.ShopUnits
import hu.rmz.hometodo.model.shopSuggestions

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

const val GENERAL_STORE = "Általános"

/** A bevásárlólista mennyiségének alapértéke (R21): 1 db. */
const val DEFAULT_AMOUNT = "1"

/** Bevásárlólista (R8, R9, R21, R22). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShoppingScreen(app: AppState, data: HomeData, contentPadding: PaddingValues) {
    var name by rememberSaveable { mutableStateOf("") }
    /** A mennyiség alapból 1 db (R21). */
    var amount by rememberSaveable { mutableStateOf(DEFAULT_AMOUNT) }
    var unit by rememberSaveable { mutableStateOf(DEFAULT_UNIT) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<ShopItem?>(null) }
    var newStore by remember { mutableStateOf(false) }
    val items = data.liveShopping.filter { Search.matches(app.query, it.name) }
    val stores = data.liveStores
    val open = items.filter { !it.bought }
    val bought = items.filter { it.bought }.sortedByDescending { it.boughtAt }
    val suggestions = data.shopSuggestions()
    val next = Planner.nextShopping(data, app.today)

    /**
     * Felvétel a megadott üzletbe (null = Általános). A mennyiség kötelező, alapból 1 db (R21);
     * ha a mennyiség mező az alapértéken (vagy üresen) maradt, a beírt „2 kg alma” mennyisége számít.
     */
    fun add(storeId: String?) {
        val (parsedName, parsedAmount, parsedUnit) = Hu.parseShopInput(name)
        val untouched = amount.isBlank() || (amount == DEFAULT_AMOUNT && unit == DEFAULT_UNIT)
        val useParsed = untouched && parsedAmount != null
        val n = if (useParsed) parsedName else name.trim()
        val a = if (useParsed) parsedAmount else Hu.parseAmount(amount)
        val u = if (useParsed && parsedUnit != null) parsedUnit else unit
        error = when {
            n.isBlank() -> "Mit kell venni?"
            a == null -> "A mennyiség kötelező (pozitív szám)."
            else -> null
        }
        if (error != null) return
        app.addShop(n, a!!, u, storeId)
        name = ""; amount = DEFAULT_AMOUNT; unit = DEFAULT_UNIT
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "next") {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Column(Modifier.padding(14.dp)) {
                    if (next != null) {
                        val whenText = when (next.kind) {
                            OccKind.WEEK -> "a héten bármikor"
                            else -> next.date?.let { dayHeader(it, app.today) } ?: "bármikor"
                        }
                        Text("Következő bevásárlás: ${next.task.title}", style = MaterialTheme.typography.titleSmall)
                        val shop = data.openShopItems(next.task.storeId).size
                        val where = data.store(next.task.storeId)?.name?.let { " ($it)" } ?: ""
                        Text(
                            "$whenText · ${data.member(next.assigneeId)?.name ?: "Bárki"} · ${Hu.minutes(next.minutes)} · $shop tétel$where",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        Text("${data.openShopItems(null).size} tétel a listán", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Tipp: vegyél fel egy Bevásárlás feladatot (pl. hetente szombaton), így a heti tervben és a terhelésben is látszik.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { app.open(Overlay.EditTask(null, Category.SHOPPING)) }) { Text("Bevásárlás feladat felvétele") }
                    }
                }
            }
        }
        item(key = "input") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; error = null },
                        placeholder = { Text("Mit kell venni?") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1f).testTag("shopName"),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { v -> amount = v.filter { it.isDigit() || it == ',' || it == '.' }.take(7); error = null },
                        label = { Text("Menny.") },
                        singleLine = true,
                        isError = error != null && amount.isBlank(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { add(null) }),
                        modifier = Modifier.width(96.dp).testTag("shopAmount"),
                    )
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (ShopUnits + listOfNotNull(unit.takeIf { it !in ShopUnits })).forEach { u ->
                        FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) }, modifier = Modifier.testTag("unit:$u"))
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("shopError")) }
                Text("Hová kerüljön? Egy érintés, és felkerül a listára:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (s in stores) {
                        FilledTonalButton(onClick = { add(s.id) }, modifier = Modifier.testTag("addTo:${s.name}")) { Text(s.name) }
                    }
                    OutlinedButton(onClick = { add(null) }, modifier = Modifier.testTag("addTo:$GENERAL_STORE")) { Text(GENERAL_STORE) }
                    TextButton(onClick = { newStore = true }, modifier = Modifier.testTag("newStore")) { Text("+ Új üzlet") }
                }
            }
        }
        if (suggestions.isNotEmpty()) item(key = "sugg") {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(suggestions, key = { it.id }) { s ->
                    AssistChip(onClick = {
                        name = s.name
                        amount = s.amount?.let { Hu.amount(it, "") } ?: DEFAULT_AMOUNT
                        unit = s.unit.ifBlank { DEFAULT_UNIT }
                        error = null
                    }, label = { Text("+ ${s.name}") })
                }
            }
        }
        if (open.isEmpty()) {
            item(key = "h-open") { SectionTitle("Megvenni", "0 tétel") }
            item(key = "e-open") { EmptyHint(if (app.query.isNotBlank()) "Nincs találat: „${app.query.trim()}”" else "A lista üres.") }
        }
        // Üzletenként csoportosítva, a végén az Általános.
        val groups = stores.map { it.id to it.name } + listOf<Pair<String?, String>>(null to GENERAL_STORE)
        for ((sid, sname) in groups) {
            val list = open.filter { (if (data.store(it.storeId) == null) null else it.storeId) == sid }.sortedBy { it.name.lowercase() }
            if (list.isEmpty()) continue
            item(key = "h-store:$sid") { SectionTitle("🏬 $sname", "${list.size} tétel", Modifier.testTag("storeGroup:$sname")) }
            items(list, key = { it.id }) { ShopRow(app, it, data, onEdit = { editing = it }) }
        }
        if (bought.isNotEmpty()) {
            item(key = "h-bought") {
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { SectionTitle("Megvett", "${bought.size}") }
                    TextButton(onClick = { app.store.edit { clearBought() } }, modifier = Modifier.padding(top = 10.dp)) { Text("Törlés") }
                }
            }
            items(bought, key = { it.id }) { ShopRow(app, it, data, onEdit = { editing = it }) }
        }
        item(key = "pad") { Spacer(Modifier.height(88.dp)) }
    }

    editing?.let { item -> ShopItemDialog(app, data, item) { editing = null } }
    if (newStore) StoreNameDialog("Új üzlet", "", onDone = { newStore = false }) { n -> app.store.edit { addStore(n) } }
}

@Composable
private fun ShopRow(app: AppState, item: ShopItem, data: HomeData, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onEdit).padding(start = 4.dp, end = 4.dp).testTag("shop:${item.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = item.bought, onCheckedChange = { b -> app.store.edit { setBought(item.id, b, app.me) } })
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (item.bought) TextDecoration.LineThrough else null,
                color = if (item.bought) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            val meta = listOfNotNull(
                item.qtyText.takeIf { it.isNotBlank() },
                if (item.bought) data.store(item.storeId)?.name else null,
                if (item.bought) data.member(item.boughtBy)?.let { "megvette: ${it.name}" } else data.member(item.addedBy)?.let { "felírta: ${it.name}" },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { app.store.edit { deleteShop(item.id) } }) { Icon(AppIcons.Close, "Törlés") }
    }
}

/** Tétel szerkesztése: név, kötelező mennyiség, mértékegység, üzlet. */
@Composable
private fun ShopItemDialog(app: AppState, data: HomeData, item: ShopItem, onDone: () -> Unit) {
    val legacy = remember(item.id) { if (item.amount == null) Hu.parseShopInput("${item.qty} x") else null }
    var name by remember(item.id) { mutableStateOf(item.name) }
    var amount by remember(item.id) { mutableStateOf((item.amount ?: legacy?.second)?.let { Hu.amount(it, "") } ?: "") }
    var unit by remember(item.id) { mutableStateOf(item.unit.ifBlank { legacy?.third ?: DEFAULT_UNIT }) }
    var storeId by remember(item.id) { mutableStateOf(data.store(item.storeId)?.id) }
    val a = Hu.parseAmount(amount)
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Tétel") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Név") }, singleLine = true)
                OutlinedTextField(
                    amount, { v -> amount = v.filter { it.isDigit() || it == ',' || it == '.' }.take(7) }, label = { Text("Mennyiség (kötelező)") }, singleLine = true,
                    isError = a == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (ShopUnits + listOfNotNull(unit.takeIf { it !in ShopUnits })).forEach { u -> FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) }) }
                }
                Text("Üzlet", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    data.liveStores.forEach { s -> FilterChip(selected = storeId == s.id, onClick = { storeId = s.id }, label = { Text(s.name) }) }
                    FilterChip(selected = storeId == null, onClick = { storeId = null }, label = { Text(GENERAL_STORE) })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && a != null, onClick = {
                app.store.edit { updateShop(item.id, name, a!!, unit, storeId) }
                onDone()
            }) { Text("Mentés") }
        },
        dismissButton = {
            TextButton(onClick = { app.store.edit { deleteShop(item.id) }; onDone() }) { Text("Törlés", color = MaterialTheme.colorScheme.error) }
        },
    )
}

@Composable
fun StoreNameDialog(title: String, initial: String, onDone: () -> Unit, onDelete: (() -> Unit)? = null, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it }, label = { Text("Üzlet neve") }, singleLine = true, modifier = Modifier.testTag("storeName"),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name); onDone() }, modifier = Modifier.testTag("storeSave")) { Text("Mentés") } },
        dismissButton = {
            if (onDelete != null) TextButton(onClick = { onDelete(); onDone() }) { Text("Törlés", color = MaterialTheme.colorScheme.error) }
            else TextButton(onClick = onDone) { Text("Mégse") }
        },
    )
}
