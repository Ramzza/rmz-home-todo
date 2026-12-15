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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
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
import hu.rmz.hometodo.model.GENERAL_STORE
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.OccKind
import hu.rmz.hometodo.model.Planner
import hu.rmz.hometodo.model.Search
import hu.rmz.hometodo.model.ShopItem
import hu.rmz.hometodo.model.ShopUnits
import hu.rmz.hometodo.model.shopCategory
import hu.rmz.hometodo.model.shopSuggestions

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

/** A bevásárlólista mennyiségének alapértéke (R21): 1 db. */
const val DEFAULT_AMOUNT = "1"

/**
 * Állandó bevásárlólista (R8, R9, R21, R22, R34, R36). Alapból csak a venni való (pipa nélküli) tételek látszanak;
 * kipipálva eltűnnek innen, de a teljes listán megmaradnak, és a pipa kivételével újra venni kell őket.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShoppingScreen(app: AppState, data: HomeData, contentPadding: PaddingValues) {
    var name by rememberSaveable { mutableStateOf("") }
    /** A mennyiség alapból 1 db (R21). */
    var amount by rememberSaveable { mutableStateOf(DEFAULT_AMOUNT) }
    var unit by rememberSaveable { mutableStateOf(DEFAULT_UNIT) }
    var category by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<ShopItem?>(null) }
    var newStore by remember { mutableStateOf(false) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val all = remember(data) { data.shopList }
    val categories = remember(data) { data.shopCategories }
    val stores = data.liveStores
    fun storeOf(i: ShopItem) = data.store(i.storeId)?.id
    // Ha a szűrt üzletet azóta törölték, minden üzlet látszik.
    val filter = (app.shopStore as? ShopFilter.One)?.takeIf { it.storeId == null || data.store(it.storeId) != null }
    val found = all.filter { (filter == null || storeOf(it) == filter.storeId) && Search.matches(app.query, it.name) }
    val visible = if (app.shopFull) found else found.filter { !it.bought }
    val doneToday = if (app.shopFull) emptyList() else found.filter { it.bought && it.boughtAt >= app.startOfToday }.sortedByDescending { it.boughtAt }
    val suggestions = remember(data, name) { data.shopSuggestions(Hu.parseShop(name).second) }
    val next = Planner.nextShopping(data, app.today)

    fun clearInput() { name = ""; amount = DEFAULT_AMOUNT; unit = DEFAULT_UNIT; category = "" }

    /** A mennyiség mezőhöz nem nyúltak. */
    fun untouched() = amount.isBlank() || (amount == DEFAULT_AMOUNT && unit == DEFAULT_UNIT)

    /** Egy javasolt (már ismert) tétel újra kell; a most beírt mennyiséggel, ennek híján a megjegyzettel. */
    fun needAgain(s: ShopItem) {
        val (_, parsedAmount, parsedUnit) = Hu.parseShopInput(name)
        val a = if (untouched()) parsedAmount else Hu.parseAmount(amount)
        if (a == null) app.setBought(s, false) else app.addShop(s.name, a, if (untouched()) parsedUnit ?: s.unit else unit, s.storeId)
        clearInput()
    }

    /**
     * Felvétel a megadott üzletbe (null = Általános). A mennyiség kötelező, alapból 1 db (R21);
     * ha a mennyiség mező az alapértéken (vagy üresen) maradt, a beírt „2 kg alma” mennyisége számít.
     * Ha mennyiség nem lett megadva, és a tétel már a listán van, a megjegyzett mennyiséggel kell újra (R34).
     */
    fun add(storeId: String?) {
        val (parsedName, parsedAmount, parsedUnit) = Hu.parseShopInput(name)
        val useParsed = untouched() && parsedAmount != null
        val n = if (useParsed) parsedName else name.trim()
        val a = if (useParsed) parsedAmount else Hu.parseAmount(amount)
        val u = if (useParsed && parsedUnit != null) parsedUnit else unit
        error = when {
            n.isBlank() -> "Mit kell venni?"
            a == null -> "A mennyiség kötelező (pozitív szám)."
            else -> null
        }
        if (error != null) return
        val known = untouched() && !useParsed && category.isEmpty() && app.needShop(n, storeId)
        if (!known) app.addShop(n, a!!, u, storeId, category)
        clearInput()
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
                        placeholder = { Text("Új tétel vagy keresés a listán") },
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
                // Amíg nincs beírva semmi, a mező nem veszi el a helyet a listától.
                if (name.isBlank()) return@Column
                // Ami már a listán van, egy érintéssel újra venni való (R8).
                if (suggestions.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (s in suggestions) AssistChip(
                        onClick = { needAgain(s) },
                        label = { Text("+ ${s.name.take(40)} · ${data.store(s.storeId)?.name ?: GENERAL_STORE}") },
                        modifier = Modifier.testTag("sugg:${s.name}"),
                    )
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (ShopUnits + listOfNotNull(unit.takeIf { it !in ShopUnits })).forEach { u ->
                        FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) }, modifier = Modifier.testTag("unit:$u"))
                    }
                }
                Text("Kategória (nem kötelező)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CategoryChips(categories, category) { category = it }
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
        item(key = "filters") {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = !app.shopFull, onClick = { app.shopFull = false },
                        label = { Text("Venni kell (${all.count { !it.bought }})") }, modifier = Modifier.testTag("shopNeed"),
                    )
                    FilterChip(
                        selected = app.shopFull, onClick = { app.shopFull = true },
                        label = { Text("Teljes lista (${all.size})") }, modifier = Modifier.testTag("shopFull"),
                    )
                }
                val perStore = all.groupBy { storeOf(it) }
                if (perStore.size > 1 || filter != null) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = filter == null, onClick = { app.shopStore = ShopFilter.All }, label = { Text("Minden üzlet") }, modifier = Modifier.testTag("shopStore:all"))
                        for ((sid, sname) in stores.map { it.id to it.name } + listOf<Pair<String?, String>>(null to GENERAL_STORE)) {
                            val own = perStore[sid].orEmpty()
                            if (own.isEmpty() && filter?.storeId != sid) continue
                            FilterChip(
                                selected = filter != null && filter.storeId == sid, onClick = { app.shopStore = ShopFilter.One(sid) },
                                label = { Text("$sname (${own.count { app.shopFull || !it.bought }})") }, modifier = Modifier.testTag("shopStore:$sname"),
                            )
                        }
                    }
                }
                if (all.isNotEmpty()) Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Csoportosítás:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilterChip(selected = !app.shopByCategory, onClick = { app.groupShopByCategory(false) }, label = { Text("Üzlet") }, modifier = Modifier.testTag("groupByStore"))
                    FilterChip(selected = app.shopByCategory, onClick = { app.groupShopByCategory(true) }, label = { Text("Kategória") }, modifier = Modifier.testTag("groupByCategory"))
                }
                if (app.shopFull && all.isNotEmpty()) EmptyHint("Vedd ki a pipát annál, amit venni kell.")
            }
        }
        if (visible.isEmpty()) item(key = "e-open") {
            EmptyHint(
                when {
                    app.query.isNotBlank() -> "Nincs találat: „${app.query.trim()}”"
                    all.isEmpty() -> "A lista üres. Írj be egy tételt, vagy tölts be egy táblázatot a Beállításokban."
                    app.shopFull -> "Ehhez az üzlethez nincs tétel."
                    else -> "Minden megvan. ✓ Ha kell valami, a teljes listán vedd ki a pipáját."
                },
            )
        }
        fun count(list: List<ShopItem>) = if (app.shopFull) "${list.count { !it.bought }} kell / ${list.size} tétel" else "${list.size} tétel"
        val byCategory = visible.groupBy { it.category }
        if (app.shopByCategory) {
            // Kategóriánként, üzlettől függetlenül (R36); a kategória nélküliek a végén.
            for (c in categories + "") {
                val rows = byCategory[c]?.sortedBy { it.name.lowercase() } ?: continue
                item(key = "h-cat:$c") { SectionTitle(c.ifEmpty { NO_CATEGORY }, count(rows), Modifier.testTag("categoryGroup:$c")) }
                items(rows, key = { it.id }) { ShopRow(app, it, data, onEdit = { editing = it }, showStore = filter == null) }
            }
        } else {
            // Üzletenként (a végén az Általános), azon belül kategóriánként.
            for ((sid, sname) in stores.map { it.id to it.name } + listOf<Pair<String?, String>>(null to GENERAL_STORE)) {
                val list = visible.filter { storeOf(it) == sid }
                if (list.isEmpty()) continue
                item(key = "h-store:$sid") { SectionTitle("🏬 $sname", count(list), Modifier.testTag("storeGroup:$sname")) }
                val inStore = list.groupBy { it.category }
                for (c in categories + "") {
                    val rows = inStore[c]?.sortedBy { it.name.lowercase() } ?: continue
                    if (c.isNotEmpty() || inStore.size > 1) item(key = "h-sub:$sid:$c") {
                        Text(
                            c.ifEmpty { NO_CATEGORY }, Modifier.padding(start = 16.dp, top = 8.dp).testTag("shopCategory:$c"),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(rows, key = { it.id }) { ShopRow(app, it, data, onEdit = { editing = it }) }
                }
            }
        }
        // Tévedésből kipipált tétel visszahozásához; alapból összecsukva.
        if (doneToday.isNotEmpty()) {
            item(key = "h-done") {
                TextButton(onClick = { showDone = !showDone }, modifier = Modifier.padding(start = 4.dp, top = 10.dp).testTag("doneToday")) {
                    Text("Ma kipipálva (${doneToday.size}) " + if (showDone) "▴" else "▾")
                }
            }
            if (showDone) items(doneToday, key = { it.id }) { ShopRow(app, it, data, onEdit = { editing = it }, strike = true) }
        }
        item(key = "pad") { Spacer(Modifier.height(88.dp)) }
    }

    editing?.let { item -> ShopItemDialog(app, data, item) { editing = null } }
    if (newStore) StoreNameDialog("Új üzlet", "", onDone = { newStore = false }) { n -> app.store.edit { addStore(n) } }
}

/** A kategória nélküli tételek csoportja. */
private const val NO_CATEGORY = "Nincs kategória"

/** Kategóriaválasztó (R36): üres = nincs megadva; a kiválasztott újabb érintésre törlődik. Saját kategória is felvehető. */
@Composable
private fun CategoryChips(categories: List<String>, selected: String, onSelect: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    for (c in categories + listOfNotNull(selected.takeIf { it.isNotEmpty() && it !in categories })) {
        FilterChip(selected = c == selected, onClick = { onSelect(if (c == selected) "" else c) }, label = { Text(c) }, modifier = Modifier.testTag("category:$c"))
    }
    AssistChip(onClick = { adding = true }, label = { Text("+ Új kategória") }, modifier = Modifier.testTag("newCategory"))
    if (adding) NameDialog("Új kategória", "Kategória neve", "", onDone = { adding = false }) { onSelect(shopCategory(it)) }
}

/** Egy tétel sora: a pipa jelentése „megvan”; a sorra koppintva szerkeszthető. */
@Composable
private fun ShopRow(app: AppState, item: ShopItem, data: HomeData, onEdit: () -> Unit, strike: Boolean = false, showStore: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onEdit).padding(start = 4.dp, end = 16.dp).testTag("shop:${item.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = item.bought, onCheckedChange = { b -> app.setBought(item, b) }, modifier = Modifier.testTag("shopCheck:${item.name}"))
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (strike) TextDecoration.LineThrough else null,
                color = if (item.bought) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            val meta = listOfNotNull(
                item.qtyText.takeIf { it.isNotBlank() },
                if (showStore) data.store(item.storeId)?.name ?: GENERAL_STORE else null,
                if (item.bought) data.member(item.boughtBy)?.let { "megvette: ${it.name}" } else data.member(item.addedBy)?.let { "felírta: ${it.name}" },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Tétel szerkesztése: név, mennyiség (csak importált tételnél maradhat üres), mértékegység, üzlet, kategória. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShopItemDialog(app: AppState, data: HomeData, item: ShopItem, onDone: () -> Unit) {
    val legacy = remember(item.id) { if (item.amount == null) Hu.parseShopInput("${item.qty} x") else null }
    var name by remember(item.id) { mutableStateOf(item.name) }
    var amount by remember(item.id) { mutableStateOf((item.amount ?: legacy?.second)?.let { Hu.amount(it, "") } ?: "") }
    var unit by remember(item.id) { mutableStateOf(item.unit.ifBlank { legacy?.third ?: DEFAULT_UNIT }) }
    var storeId by remember(item.id) { mutableStateOf(data.store(item.storeId)?.id) }
    var category by remember(item.id) { mutableStateOf(item.category) }
    val a = Hu.parseAmount(amount)
    val amountOk = a != null || (amount.isBlank() && item.amount == null)
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Tétel") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Név") }, maxLines = 4)
                OutlinedTextField(
                    amount, { v -> amount = v.filter { it.isDigit() || it == ',' || it == '.' }.take(7) }, label = { Text(item.qty.takeIf { item.amount == null && it.isNotBlank() }?.let { "Mennyiség (most: $it)" } ?: "Mennyiség") }, singleLine = true,
                    isError = !amountOk, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (ShopUnits + listOfNotNull(unit.takeIf { it !in ShopUnits })).forEach { u -> FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) }) }
                }
                Text("Üzlet", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    data.liveStores.forEach { s -> FilterChip(selected = storeId == s.id, onClick = { storeId = s.id }, label = { Text(s.name) }) }
                    FilterChip(selected = storeId == null, onClick = { storeId = null }, label = { Text(GENERAL_STORE) })
                }
                Text("Kategória", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { CategoryChips(data.shopCategories, category) { category = it } }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && amountOk, onClick = {
                app.store.edit { updateShop(item.id, name, a, unit, storeId, category) }
                onDone()
            }) { Text("Mentés") }
        },
        dismissButton = {
            TextButton(onClick = { app.store.edit { deleteShop(item.id) }; onDone() }) { Text("Törlés a listáról", color = MaterialTheme.colorScheme.error) }
        },
    )
}

@Composable
fun StoreNameDialog(title: String, initial: String, onDone: () -> Unit, onDelete: (() -> Unit)? = null, onSave: (String) -> Unit) =
    NameDialog(title, "Üzlet neve", initial, onDone, onDelete, onSave)

@Composable
private fun NameDialog(title: String, label: String, initial: String, onDone: () -> Unit, onDelete: (() -> Unit)? = null, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.testTag("storeName"),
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
