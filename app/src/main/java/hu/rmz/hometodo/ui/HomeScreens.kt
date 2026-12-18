package hu.rmz.hometodo.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import hu.rmz.hometodo.model.DEFAULT_UNIT
import hu.rmz.hometodo.model.GENERAL_STORE
import hu.rmz.hometodo.model.Have
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.Ingredient
import hu.rmz.hometodo.model.InvItem
import hu.rmz.hometodo.model.InvPlaces
import hu.rmz.hometodo.model.Kitchen
import hu.rmz.hometodo.model.Recipe
import hu.rmz.hometodo.model.Search
import hu.rmz.hometodo.model.ShopUnits
import hu.rmz.hometodo.model.byTitleHu
import hu.rmz.hometodo.model.newId
import hu.rmz.hometodo.model.shopNameKey
import java.time.LocalDate

/** Hamarosan lejár: 30 napon belül (R39). */
private const val EXPIRY_WARN_DAYS = 30L

/** Az Otthon fül: heti menü, receptkönyvtár és leltár (R38–R40). */
@Composable
fun HomeTabScreen(app: AppState, data: HomeData, contentPadding: PaddingValues) {
    LazyColumn(Modifier.fillMaxSize().testTag("homeList"), contentPadding = contentPadding) {
        item(key = "sections") {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HomeSection.entries.forEach { s ->
                    FilterChip(selected = app.homeSection == s, onClick = { app.homeSection = s }, label = { Text(s.label) }, modifier = Modifier.testTag("home:${s.name}"))
                }
            }
        }
        when (app.homeSection) {
            HomeSection.MENU -> menuSection(app, data)
            HomeSection.RECIPES -> recipesSection(app, data)
            HomeSection.INVENTORY -> inventorySection(app, data)
        }
        item(key = "pad") { Spacer(Modifier.height(88.dp)) }
    }
}

// ------------------------------------------------------------------ heti menü (R40)

private fun androidx.compose.foundation.lazy.LazyListScope.menuSection(app: AppState, data: HomeData) {
    val days = app.menuDays()
    val from = days.first()
    item(key = "menu-nav") {
        var missing by remember { mutableStateOf<List<Ingredient>?>(null) }
        val ctx = LocalContext.current
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { app.menuWeekOffset-- }) { Icon(AppIcons.Left, "Előző hét") }
            Text(Hu.range(from, days.last()), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { app.menuWeekOffset++ }) { Icon(AppIcons.Right, "Következő hét") }
        }
        Card(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (data.liveRecipes.isEmpty()) {
                    Text("Még nincs recept. Vegyél fel néhányat a Receptek részben, és a menü a leltár alapján megtervezhető.", style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { app.homeSection = HomeSection.RECIPES }) { Text("Receptek") }
                } else if (days.last() < app.today) {
                    Text("Ez a hét már elmúlt.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text("A menü üres napjaira a leltár alapján javasol receptet: amelyikhez több minden van otthon.", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = {
                            val n = app.suggestMenu()
                            toast(ctx, if (n == 0) "Nincs üres nap a héten" else "$n nap megtervezve")
                        }, modifier = Modifier.testTag("menuSuggest")) { Text("Menü javaslat") }
                        OutlinedButton(onClick = {
                            val m = app.menuMissing()
                            if (m.isEmpty()) toast(ctx, "Minden hozzávaló megvan otthon") else missing = m
                        }, modifier = Modifier.testTag("menuMissing")) { Text("Hiányzók a listára") }
                    }
                }
            }
        }
        missing?.let { MissingDialog(app, data, it) { missing = null } }
    }
    for (d in days) {
        val recipes = data.menuOn(d)
        val cooked = data.menu[d.toString()]?.takeIf { !it.deleted }?.cooked.orEmpty()
        item(key = "menu-h:$d") { SectionTitle(dayHeader(d, app.today), if (recipes.isEmpty()) null else "${recipes.size} étel", Modifier.testTag("menuDay:$d")) }
        items(recipes, key = { "menu:$d:${it.id}" }) { r -> MenuRow(app, data, d, r, r.id in cooked) }
        item(key = "menu-add:$d") {
            var picking by remember { mutableStateOf(false) }
            TextButton(onClick = { picking = true }, modifier = Modifier.padding(start = 8.dp).testTag("menuAdd:$d")) { Text("+ Recept") }
            if (picking) RecipePicker(app, data, onDone = { picking = false }) { app.addToMenu(d, it) }
        }
    }
}

@Composable
private fun MenuRow(app: AppState, data: HomeData, day: LocalDate, r: Recipe, cooked: Boolean) {
    val check = Kitchen.check(r, data.liveInventory)
    Row(
        Modifier.fillMaxWidth().clickable { app.open(Overlay.ViewRecipe(r.id)) }.padding(start = 4.dp, end = 8.dp).testTag("menuRecipe:$day:${r.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = cooked, onCheckedChange = { app.setCooked(day, r.id, it) }, modifier = Modifier.testTag("cooked:$day:${r.name}"))
        Column(Modifier.weight(1f)) {
            Text(r.name, style = MaterialTheme.typography.bodyLarge, textDecoration = if (cooked) TextDecoration.LineThrough else null)
            Text(
                if (cooked) "elkészült · levonva a leltárból" else availability(check.haveCount, check.total),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = { app.removeFromMenu(day, r.id) }) { Icon(AppIcons.Close, "Levétel a menüről") }
    }
}

private fun availability(have: Int, total: Int) = if (total == 0) "nincs megadva hozzávaló" else if (have == total) "minden hozzávaló megvan ✓" else "$have/$total hozzávaló megvan"

/** Recept választása a menübe: elöl, amelyikhez több minden van otthon. */
@Composable
private fun RecipePicker(app: AppState, data: HomeData, onDone: () -> Unit, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val checks = data.liveRecipes.map { Kitchen.check(it, data.liveInventory) }
        .filter { Search.matches(q, it.recipe.name) }
        .sortedWith(compareByDescending<hu.rmz.hometodo.model.RecipeCheck> { it.ratio }.thenBy(byTitleHu) { it.recipe.name })
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Melyik recept?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(q, { q = it }, placeholder = { Text("Keresés…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (checks.isEmpty()) EmptyHint(if (data.liveRecipes.isEmpty()) "Még nincs recept." else "Nincs találat.")
                for (c in checks) {
                    Column(Modifier.fillMaxWidth().clickable { onPick(c.recipe.id); onDone() }.padding(vertical = 8.dp).testTag("pick:${c.recipe.name}")) {
                        Text(c.recipe.name, style = MaterialTheme.typography.bodyLarge)
                        Text(availability(c.haveCount, c.total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDone) { Text("Mégse") } },
    )
}

/** A hiányzó hozzávalók kiválasztása és felvétele a bevásárlólistára, alapból a Lidl üzletbe (R40). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MissingDialog(app: AppState, data: HomeData, missing: List<Ingredient>, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var chosen by remember { mutableStateOf(missing.indices.toSet()) }
    val lidl = data.liveStores.firstOrNull { shopNameKey(it.name) == "lidl" }?.id
    /** null = a Lidl (ha még nincs ilyen üzlet, létrejön). */
    var storeId by remember { mutableStateOf<String?>(lidl) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Hiányzó hozzávalók") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("A heti menü hátralévő napjaihoz ezek nincsenek meg otthon (a leltár szerint):", style = MaterialTheme.typography.bodySmall)
                missing.forEachIndexed { i, ing ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("missing:${ing.name}")) {
                        Checkbox(checked = i in chosen, onCheckedChange = { chosen = if (it) chosen + i else chosen - i })
                        Text(ing.text)
                    }
                }
                Text("Melyik üzlet listájára?", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (lidl == null) FilterChip(selected = storeId == null, onClick = { storeId = null }, label = { Text("Lidl") })
                    data.liveStores.forEach { s -> FilterChip(selected = storeId == s.id, onClick = { storeId = s.id }, label = { Text(s.name) }) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = {
                val n = app.addMissingToShop(missing.filterIndexed { i, _ -> i in chosen }, storeId)
                toast(ctx, "$n tétel a bevásárlólistán")
                onDone()
            }, modifier = Modifier.testTag("missingAdd")) { Text("Listára (${chosen.size})") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Mégse") } },
    )
}

// ------------------------------------------------------------------ receptek (R38)

private fun androidx.compose.foundation.lazy.LazyListScope.recipesSection(app: AppState, data: HomeData) {
    val inv = data.liveInventory
    val list = data.liveRecipes.filter { r -> Search.matches(app.query, r.name, r.ingredients.joinToString(" ") { it.name }) }
    if (list.isEmpty()) item(key = "r-empty") {
        EmptyHint(if (app.query.isNotBlank()) "Nincs találat: „${app.query.trim()}”" else "Még nincs recept. Vegyél fel egyet a + gombbal.")
    }
    else item(key = "r-h") { SectionTitle("Receptkönyvtár", "${list.size} recept") }
    items(list, key = { "r:${it.id}" }) { r ->
        val c = Kitchen.check(r, inv)
        Column(Modifier.fillMaxWidth().clickable { app.open(Overlay.ViewRecipe(r.id)) }.padding(horizontal = 16.dp, vertical = 10.dp).testTag("recipe:${r.name}")) {
            Text(r.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(r.minutes.takeIf { it > 0 }?.let { Hu.minutes(it) }, "${r.servings} adag", availability(c.haveCount, c.total)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Egy recept: hozzávalók a leltárral összevetve, elkészítés, menübe tétel (R38, R40). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecipeScreen(app: AppState, data: HomeData, overlay: Overlay.ViewRecipe) {
    val close = { app.close(overlay) }
    BackHandler { close() }
    val r = data.recipe(overlay.id)
    if (r == null) {
        androidx.compose.runtime.LaunchedEffect(overlay) { close() }
        return
    }
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val check = Kitchen.check(r, data.liveInventory)
    var missing by remember { mutableStateOf<List<Ingredient>?>(null) }
    Scaffold(topBar = {
        AppBar(r.name, onBack = close) {
            IconButton(onClick = { app.open(Overlay.EditRecipe(null, copyOf = r.id)) }) { Icon(AppIcons.Copy, "Másolat készítése") }
            IconButton(onClick = { app.open(Overlay.EditRecipe(r.id)) }, modifier = Modifier.testTag("recipeEdit")) { Icon(AppIcons.Edit, "Szerkesztés") }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                listOfNotNull(r.minutes.takeIf { it > 0 }?.let { Hu.minutes(it) }, "${r.servings} adag").joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Hozzávalók · ${availability(check.haveCount, check.total)}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            if (check.items.isEmpty()) EmptyHint("Nincs megadva hozzávaló.")
            for (c in check.items) {
                val (mark, color) = when (c.have) {
                    Have.YES -> "✓" to MaterialTheme.colorScheme.primary
                    Have.PARTLY -> "½" to Color(0xFFC28A12)
                    Have.NO -> "✗" to MaterialTheme.colorScheme.error
                }
                Row(Modifier.semantics(mergeDescendants = true) {}.testTag("ing:${c.ingredient.name}")) {
                    Text(mark, color = color, modifier = Modifier.width(24.dp))
                    Text(c.ingredient.text + (if (c.have == Have.PARTLY) " (hiányzik: ${c.missing!!.text})" else ""))
                }
            }
            if (check.missing.isNotEmpty()) {
                OutlinedButton(onClick = { missing = Kitchen.merge(check.missing) }, modifier = Modifier.testTag("recipeMissing")) { Text("Hiányzók a bevásárlólistára") }
            }
            Text("Menübe", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in (0..6L).map { app.today.plusDays(it) }) {
                    val on = data.menuOn(d).any { it.id == r.id }
                    FilterChip(
                        selected = on,
                        onClick = { if (on) app.removeFromMenu(d, r.id) else { app.addToMenu(d, r.id); toast(ctx, "Menüben: ${Hu.relDay(d, app.today)}") } },
                        label = { Text(Hu.relDay(d, app.today)) }, modifier = Modifier.testTag("toMenu:$d"),
                    )
                }
            }
            if (r.steps.isNotBlank()) {
                Text("Elkészítés", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(r.steps, style = MaterialTheme.typography.bodyMedium)
            }
            if (r.link.isNotBlank()) {
                TextButton(onClick = { runCatching { uri.openUri(if ("://" in r.link) r.link else "https://${r.link}") } }) { Text("Forrás: ${r.link}") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    missing?.let { m ->
        // Egy recept hiányzói: ugyanaz a párbeszédablak, mint a heti menünél.
        MissingDialog(app, data, m) { missing = null }
    }
}

/** Recept felvétele / szerkesztése (R38). A hozzávalók soronként, pl. „2 kg krumpli”, „1 ek olaj”, „só”. */
@Composable
fun RecipeEditor(app: AppState, data: HomeData, overlay: Overlay.EditRecipe) {
    val existing = overlay.id?.let { data.recipe(it) }
    val src = existing ?: overlay.copyOf?.let { data.recipe(it) }
    var name by remember { mutableStateOf(src?.name ?: "") }
    var servings by remember { mutableStateOf((src?.servings ?: 4).toString()) }
    var minutes by remember { mutableStateOf(src?.minutes?.takeIf { it > 0 }?.toString() ?: "") }
    var ingredients by remember { mutableStateOf(src?.let { Kitchen.ingredientsText(it.ingredients) } ?: "") }
    var steps by remember { mutableStateOf(src?.steps ?: "") }
    var link by remember { mutableStateOf(src?.link ?: "") }
    var confirmDelete by remember { mutableStateOf(false) }
    val close = { app.close(overlay) }
    BackHandler { close() }
    val parsed = Kitchen.parseIngredients(ingredients)

    Scaffold(topBar = {
        AppBar(if (existing != null) "Recept szerkesztése" else "Új recept", onBack = close) {
            if (existing != null) IconButton(onClick = { confirmDelete = true }) { Icon(AppIcons.Delete, "Törlés") }
        }
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                name, { name = it }, label = { Text("Megnevezés") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().testTag("recipeName"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    servings, { v -> servings = v.filter(Char::isDigit).take(2) }, label = { Text("Adag") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    minutes, { v -> minutes = v.filter(Char::isDigit).take(4) }, label = { Text("Idő (perc)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                ingredients, { ingredients = it }, label = { Text("Hozzávalók, soronként egy") }, minLines = 4,
                placeholder = { Text("50 dkg csirkemell\n2 fej hagyma\n1 ek olaj\nsó") },
                modifier = Modifier.fillMaxWidth().testTag("recipeIngredients"),
            )
            if (parsed.isNotEmpty()) Text(
                "${parsed.size} hozzávaló: " + parsed.joinToString(", ") { it.amount?.let { a -> "${it.name} (${Hu.amount(a, it.unit)})" } ?: it.name },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(steps, { steps = it }, label = { Text("Elkészítés") }, minLines = 4, modifier = Modifier.fillMaxWidth().testTag("recipeSteps"))
            OutlinedTextField(link, { link = it }, label = { Text("Forrás (link, nem kötelező)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = {
                    val base = existing ?: Recipe(newId(), name)
                    val ok = app.saveRecipe(
                        base.copy(
                            name = name, servings = servings.toIntOrNull() ?: 4, minutes = minutes.toIntOrNull() ?: 0,
                            ingredients = parsed, steps = steps, link = link,
                        ),
                    )
                    if (ok) close()
                },
                enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth().testTag("recipeSave"),
            ) { Text("Mentés") }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDelete && existing != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Törlöd?") },
        text = { Text("„${existing.name}” eltűnik a receptek közül és a menüből, mindkét telefonon.") },
        confirmButton = {
            TextButton(onClick = {
                app.deleteRecipe(existing.id)
                confirmDelete = false
                app.overlays.removeAll { it == Overlay.ViewRecipe(existing.id) }
                close()
            }) { Text("Törlés") }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Mégse") } },
    )
}

// ------------------------------------------------------------------ leltár (R39)

/** A választható helyek: az alapok, majd a leltárban használt saját helyek ABC-ben. */
fun HomeData.invPlaces(): List<String> =
    InvPlaces + liveInventory.map { it.place }.filter { p -> p.isNotBlank() && InvPlaces.none { shopNameKey(it) == shopNameKey(p) } }.distinctBy(::shopNameKey).sortedWith(byTitleHu)

/** A tétel helye a választható helyek írásmódjával; üres = nincs megadva. */
private fun HomeData.placeOf(i: InvItem): String = invPlaces().firstOrNull { shopNameKey(it) == shopNameKey(i.place) } ?: ""

private const val NO_PLACE = "Egyéb hely"

private fun androidx.compose.foundation.lazy.LazyListScope.inventorySection(app: AppState, data: HomeData) {
    val places = data.invPlaces()
    val all = data.liveInventory
    val filter = app.invPlace?.takeIf { p -> places.any { it == p } || p == "" }
    val shown = all.filter { i -> (filter == null || data.placeOf(i) == filter) && Search.matches(app.query, i.name, i.place, i.notes) }
    val soon = all.filter { i -> i.expiryDate?.let { it <= app.today.plusDays(EXPIRY_WARN_DAYS) } == true }
    item(key = "inv-filter") {
        Column {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = filter == null, onClick = { app.invPlace = null }, label = { Text("Minden hely (${all.size})") }, modifier = Modifier.testTag("invPlace:all"))
                val perPlace = all.groupBy { data.placeOf(it) }
                for (p in places + "") {
                    val n = perPlace[p]?.size ?: 0
                    if (n == 0 && filter != p) continue
                    FilterChip(selected = filter == p, onClick = { app.invPlace = p }, label = { Text("${p.ifEmpty { NO_PLACE }} ($n)") }, modifier = Modifier.testTag("invPlace:$p"))
                }
            }
            if (soon.isNotEmpty()) Text(
                "⚠ ${soon.size} tétel lejárt vagy ${EXPIRY_WARN_DAYS} napon belül lejár",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("invExpiring"),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (shown.isEmpty()) item(key = "inv-empty") {
        EmptyHint(
            when {
                app.query.isNotBlank() -> "Nincs találat: „${app.query.trim()}”"
                all.isEmpty() -> "A leltár üres. Vedd fel a + gombbal, mi van otthon: gyógyszerek, vésztartalék, hűtő, kamra…"
                else -> "Ezen a helyen nincs tétel."
            },
        )
    }
    val byPlace = shown.groupBy { data.placeOf(it) }
    for (p in places + "") {
        val rows = byPlace[p]?.sortedWith(compareBy(byTitleHu) { it.name }) ?: continue
        item(key = "inv-h:$p") { SectionTitle(p.ifEmpty { NO_PLACE }, "${rows.size} tétel", Modifier.testTag("invGroup:$p")) }
        items(rows, key = { "inv:${it.id}" }) { InvRow(app, it) }
    }
}

@Composable
private fun InvRow(app: AppState, i: InvItem) {
    val exp = i.expiryDate
    Row(
        Modifier.fillMaxWidth().clickable { app.open(Overlay.EditInv(i.id)) }.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp).testTag("inv:${i.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(i.name, style = MaterialTheme.typography.bodyLarge, color = if (i.inStock) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            val meta = listOfNotNull(
                if (!i.inStock) "elfogyott" else i.qtyText.takeIf { it.isNotBlank() },
                exp?.let { if (it < app.today) "lejárt: ${Hu.short(it)}" else "lejár: ${Hu.short(it)}" },
                i.notes.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) Text(
                meta, style = MaterialTheme.typography.bodySmall,
                color = if (exp != null && exp <= app.today.plusDays(EXPIRY_WARN_DAYS)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("invMeta:${i.name}"),
            )
        }
        if (i.amount != null) {
            IconButton(onClick = { app.adjustInv(i, -1.0) }, enabled = i.amount > 0, modifier = Modifier.testTag("invMinus:${i.name}")) { Icon(AppIcons.Remove, "Eggyel kevesebb") }
            IconButton(onClick = { app.adjustInv(i, 1.0) }, modifier = Modifier.testTag("invPlus:${i.name}")) { Icon(AppIcons.Add, "Eggyel több") }
        }
    }
}

/** Leltári tétel felvétele / szerkesztése (R39): név, hely, mennyiség (nem kötelező), lejárat, megjegyzés. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InvEditor(app: AppState, data: HomeData, overlay: Overlay.EditInv) {
    val ctx = LocalContext.current
    val existing = overlay.id?.let { data.inventory[it] }?.takeIf { !it.deleted }
    val close = { app.close(overlay) }
    BackHandler { close() }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var place by remember { mutableStateOf(existing?.let { data.placeOf(it) } ?: overlay.place) }
    var amount by remember { mutableStateOf(existing?.amount?.let { Hu.amount(it, "") } ?: "") }
    var unit by remember { mutableStateOf(existing?.unit?.ifBlank { null } ?: DEFAULT_UNIT) }
    var expires by remember { mutableStateOf(existing?.expiryDate) }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var pickDate by remember { mutableStateOf(false) }
    var newPlace by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val a = amount.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && !it.isInfinite() }
    val amountOk = amount.isBlank() || a != null
    val places = data.invPlaces()
    Scaffold(topBar = {
        AppBar(if (existing != null) "Leltári tétel" else "Új tétel a leltárba", onBack = close) {
            if (existing != null) IconButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag("invDelete")) { Icon(AppIcons.Delete, "Törlés") }
        }
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                name, { name = it }, label = { Text("Név") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("invName"),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Text("Hol van?", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in places + listOfNotNull(place.takeIf { it.isNotBlank() && it !in places })) {
                    FilterChip(selected = place == p, onClick = { place = if (place == p) "" else p }, label = { Text(p) }, modifier = Modifier.testTag("place:$p"))
                }
                AssistChip(onClick = { newPlace = true }, label = { Text("+ Új hely") })
            }
            Text("Mennyiség", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            OutlinedTextField(
                amount, { v -> amount = v.filter { it.isDigit() || it == ',' || it == '.' }.take(7) },
                label = { Text("Üresen: nincs megszámolva, csak „van”") }, singleLine = true, isError = !amountOk,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth().testTag("invAmount"),
            )
            if (amount.isNotBlank()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (ShopUnits + listOfNotNull(unit.takeIf { it !in ShopUnits })).forEach { u ->
                    FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) }, modifier = Modifier.testTag("invUnit:$u"))
                }
            }
            Text("Lejárat / minőségmegőrzés", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.testTag("invExpiry")) {
                    Icon(AppIcons.Calendar, null)
                    Spacer(Modifier.width(8.dp))
                    Text(expires?.let { "${it.year}. ${Hu.short(it)}" } ?: "Nincs megadva")
                }
                if (expires != null) TextButton(onClick = { expires = null }) { Text("Törlés") }
            }
            OutlinedTextField(notes, { notes = it }, label = { Text("Megjegyzés") }, maxLines = 3, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = {
                    val base = existing ?: InvItem(newId(), name)
                    val ok = app.saveInv(base.copy(name = name, place = place, amount = if (amount.isBlank()) null else a, unit = unit, expires = expires?.toString(), notes = notes))
                    if (ok) close()
                },
                enabled = name.isNotBlank() && amountOk, modifier = Modifier.fillMaxWidth().testTag("invSave"),
            ) { Text("Mentés") }
            if (existing != null) OutlinedButton(
                onClick = { app.invToShop(existing, null); toast(ctx, "Felírva a bevásárlólistára ($GENERAL_STORE)") },
                modifier = Modifier.fillMaxWidth().testTag("invToShop"),
            ) { Text("Bevásárlólistára") }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (pickDate) HuDatePickerDialog(expires ?: app.today, onDismiss = { pickDate = false }) { expires = it }
    if (newPlace) {
        var p by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newPlace = false },
            title = { Text("Új hely") },
            text = { OutlinedTextField(p, { p = it }, label = { Text("pl. Pince, Autó") }, singleLine = true) },
            confirmButton = { TextButton(enabled = p.isNotBlank(), onClick = { place = p.trim(); newPlace = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { newPlace = false }) { Text("Mégse") } },
        )
    }
    if (confirmDelete && existing != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Törlöd?") },
        text = { Text("„${existing.name}” eltűnik a leltárból, mindkét telefonon.") },
        confirmButton = { TextButton(onClick = { app.deleteInv(existing.id); confirmDelete = false; close() }) { Text("Törlés") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Mégse") } },
    )
}
