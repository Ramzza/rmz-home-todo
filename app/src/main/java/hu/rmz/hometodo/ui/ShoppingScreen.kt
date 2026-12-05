package hu.rmz.hometodo.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import hu.rmz.hometodo.model.Category
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.OccKind
import hu.rmz.hometodo.model.Planner
import hu.rmz.hometodo.model.ShopItem
import hu.rmz.hometodo.model.shopSuggestions

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

/** Bevásárlólista (R8, R9). */
@Composable
fun ShoppingScreen(app: AppState, data: HomeData, contentPadding: PaddingValues) {
    var input by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<ShopItem?>(null) }
    val items = data.liveShopping
    val open = items.filter { !it.bought }.sortedBy { it.name.lowercase() }
    val bought = items.filter { it.bought }.sortedByDescending { it.boughtAt }
    val suggestions = data.shopSuggestions()
    val next = Planner.nextShopping(data, app.today)

    fun add() {
        if (input.isNotBlank()) app.addShop(input)
        input = ""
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
                        Text(
                            "$whenText · ${data.member(next.assigneeId)?.name ?: "Bárki"} · ${Hu.minutes(next.minutes)} · ${open.size} tétel",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        Text("${open.size} tétel a listán", style = MaterialTheme.typography.titleSmall)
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
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("pl. 2 kg alma") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    modifier = Modifier.weight(1f).testTag("shopInput"),
                )
                Spacer(Modifier.padding(4.dp))
                FilledIconButton(onClick = { add() }, modifier = Modifier.testTag("shopAdd")) { Icon(AppIcons.Add, "Hozzáadás") }
            }
        }
        if (suggestions.isNotEmpty()) item(key = "sugg") {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(suggestions) { s -> AssistChip(onClick = { app.store.edit { addShop(s, "", app.me) } }, label = { Text("+ $s") }) }
            }
        }
        item(key = "h-open") { SectionTitle("Megvenni", "${open.size} tétel") }
        if (open.isEmpty()) item(key = "e-open") { EmptyHint("A lista üres.") }
        items(open, key = { it.id }) { ShopRow(app, it, data, onEdit = { editing = it }) }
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

    editing?.let { item ->
        var name by remember(item.id) { mutableStateOf(item.name) }
        var qty by remember(item.id) { mutableStateOf(item.qty) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Tétel") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Név") }, singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(qty, { qty = it }, label = { Text("Mennyiség") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = { if (name.isNotBlank()) app.store.edit { updateShop(item.id, name, qty) }; editing = null }) { Text("Mentés") }
            },
            dismissButton = {
                TextButton(onClick = { app.store.edit { deleteShop(item.id) }; editing = null }) { Text("Törlés", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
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
                item.qty.takeIf { it.isNotBlank() },
                if (item.bought) data.member(item.boughtBy)?.let { "megvette: ${it.name}" } else data.member(item.addedBy)?.let { "felírta: ${it.name}" },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { app.store.edit { deleteShop(item.id) } }) { Icon(AppIcons.Close, "Törlés") }
    }
}
