package hu.rmz.hometodo.model

import java.time.LocalDate

/** Megvan-e egy hozzávaló a leltárban (R40). */
enum class Have { YES, PARTLY, NO }

/** Egy hozzávaló állapota; [missing] a hiányzó rész (részben megvan) vagy az egész (nincs). */
data class IngredientCheck(val ingredient: Ingredient, val have: Have, val missing: Ingredient?)

/** Egy recept összevetése a leltárral (R40). */
data class RecipeCheck(val recipe: Recipe, val items: List<IngredientCheck>) {
    val total: Int get() = items.size
    val haveCount: Int get() = items.count { it.have == Have.YES }

    /** 0–1: mennyi van meg a hozzávalókból (a részben meglévő fél pontot ér); hozzávaló nélkül 1. */
    val ratio: Double get() = if (items.isEmpty()) 1.0 else (haveCount + 0.5 * items.count { it.have == Have.PARTLY }) / total
    val missing: List<Ingredient> get() = items.mapNotNull { it.missing }
}

/**
 * Receptek, leltár és heti menü (R38–R40).
 *
 * A hozzávalókat név szerint veti össze a leltárral: kis- és nagybetűtől, ékezettől és szóközöktől függetlenül
 * („Csirke mell” = „csirkemell”). A mennyiségek átváltódnak (g / dkg / kg, ml / dl / l); ha nem válthatók át
 * (pl. „2 ek olaj” és „1 l olaj”), a hozzávaló megvan, ha a leltárban van belőle.
 */
object Kitchen {
    fun key(name: String): String = Search.fold(name).replace(" ", "")

    /** Mértékegységek közös alapra: tömeg grammban, térfogat milliliterben. */
    private val base = mapOf(
        "g" to ("g" to 1.0), "dkg" to ("g" to 10.0), "kg" to ("g" to 1000.0),
        "ml" to ("ml" to 1.0), "cl" to ("ml" to 10.0), "dl" to ("ml" to 100.0), "l" to ("ml" to 1000.0),
    )

    /** Konyhai mértékek, amelyekben nem vásárolunk (a bevásárlólistára 1 db-ként kerülnek). */
    val KitchenUnits = setOf("ek", "tk", "kk", "csipet", "bögre", "pohár", "marék", "szelet", "gerezd")

    private val unitAliases = mapOf(
        "evőkanál" to "ek", "teáskanál" to "tk", "kávéskanál" to "kk", "ml." to "ml", "gr" to "g", "gramm" to "g", "deka" to "dkg",
    )

    fun unit(u: String): String = Hu.unit(u).let { unitAliases[it] ?: it }.ifBlank { DEFAULT_UNIT }

    /** [amount] [from] egységben, [to] egységre váltva; null, ha nem váltható át. */
    fun convert(amount: Double, from: String, to: String): Double? {
        val f = unit(from)
        val t = unit(to)
        if (f == t) return amount
        val a = base[f] ?: return null
        val b = base[t] ?: return null
        return if (a.first == b.first) amount * a.second / b.second else null
    }

    private val unitPattern = (
        listOf("kg", "dkg", "deka", "gramm", "gr", "g", "l", "dl", "cl", "ml", "db", "darab", "cs", "csomag", "doboz", "dbz", "üveg", "tekercs", "kötés", "köt", "szál", "fej") +
            listOf("gerezd", "evőkanál", "teáskanál", "kávéskanál", "ek", "tk", "kk", "csipet", "bögre", "pohár", "marék", "szelet")
        ).joinToString("|")
    private val lineRegex = Regex("""^(\d+/\d+|\d+(?:[.,]\d+)?|½|¼|¾)\s*(?:($unitPattern)\.?(?=\s|$))?\s*(.+)$""", RegexOption.IGNORE_CASE)

    /** „2 kg krumpli” → (krumpli, 2, kg); „1/2 tk só” → (só, 0,5, tk); „só” → (só, –, –). */
    fun parseIngredient(line: String): Ingredient? {
        val s = line.trim().trimStart('-', '•', '*', '–').trim().replace(Regex("\\s+"), " ")
        if (s.isEmpty()) return null
        val m = lineRegex.matchEntire(s) ?: return Ingredient(s)
        val (num, u, name) = m.destructured
        val amount = when (num) {
            "½" -> 0.5
            "¼" -> 0.25
            "¾" -> 0.75
            else -> if ('/' in num) num.split('/').let { (a, b) -> b.toDouble().takeIf { it > 0 }?.let { a.toDouble() / it } } else Hu.parseAmount(num)
        }
        if (amount == null || name.isBlank()) return Ingredient(s)
        return Ingredient(name.trim(), amount, if (u.isBlank()) DEFAULT_UNIT else unit(u))
    }

    /** Soronként egy hozzávaló (R38). */
    fun parseIngredients(text: String): List<Ingredient> = text.lines().mapNotNull(::parseIngredient)

    fun ingredientsText(list: List<Ingredient>): String = list.joinToString("\n") { it.text }

    private fun matching(items: List<InvItem>, ing: Ingredient): List<InvItem> {
        val k = key(ing.name)
        return items.filter { !it.deleted && key(it.name) == k }
    }

    /** Egy hozzávaló összevetése a leltár tételeivel. */
    fun check(ing: Ingredient, items: List<InvItem>): IngredientCheck {
        val same = matching(items, ing).filter { it.inStock }
        if (same.isEmpty()) return IngredientCheck(ing, Have.NO, ing)
        val need = ing.amount
        if (need == null || same.any { it.amount == null }) return IngredientCheck(ing, Have.YES, null)
        val convertible = same.mapNotNull { i -> convert(i.amount!!, i.unit, ing.unit) }
        if (convertible.isEmpty()) return IngredientCheck(ing, Have.YES, null)
        val have = convertible.sum()
        return when {
            have >= need - 1e-9 -> IngredientCheck(ing, Have.YES, null)
            else -> IngredientCheck(ing, Have.PARTLY, ing.copy(amount = need - have))
        }
    }

    fun check(recipe: Recipe, items: List<InvItem>): RecipeCheck = RecipeCheck(recipe, recipe.ingredients.map { check(it, items) })

    /**
     * A leltár tételei egy recept elkészítése után ([sign] = -1) vagy annak visszavonásakor (+1).
     * Csak a megszámolt, átváltható mennyiségek változnak; elvételnél előbb a hamarabb lejáró tételből, 0 alá nem megy.
     * @return csak a megváltozott tételek.
     */
    fun consume(items: List<InvItem>, recipe: Recipe, sign: Int = -1): List<InvItem> {
        val current = items.associateBy { it.id }.toMutableMap()
        for (ing in recipe.ingredients) {
            var left = ing.amount ?: continue
            val same = matching(current.values.toList(), ing).filter { it.amount != null && convert(1.0, it.unit, ing.unit) != null }
            if (sign > 0) {
                val i = same.firstOrNull() ?: continue
                current[i.id] = i.copy(amount = i.amount!! + convert(left, ing.unit, i.unit)!!)
                continue
            }
            for (i in same.filter { it.amount!! > 0 }.sortedWith(compareBy(nullsLast()) { it.expiryDate })) {
                if (left <= 1e-9) break
                val have = convert(i.amount!!, i.unit, ing.unit)!!
                val take = minOf(have, left)
                left -= take
                val rest = (have - take).takeIf { it > 1e-9 } ?: 0.0
                current[i.id] = i.copy(amount = round(convert(rest, ing.unit, i.unit)!!))
            }
        }
        return current.values.filter { it != items.first { o -> o.id == it.id } }
    }

    private fun round(a: Double) = Math.round(a * 1000) / 1000.0

    private fun applyTo(items: List<InvItem>, changed: List<InvItem>): List<InvItem> {
        if (changed.isEmpty()) return items
        val byId = changed.associateBy { it.id }
        return items.map { byId[it.id] ?: it }
    }

    /** A nap még el nem készített receptjei. */
    private fun planned(data: HomeData, day: LocalDate): List<Recipe> {
        val m = data.menu[day.toString()]?.takeIf { !it.deleted } ?: return emptyList()
        return m.recipeIds.filter { it !in m.cooked }.mapNotNull { data.recipe(it) }
    }

    /**
     * Javaslat a menü üres napjaira a leltár alapján (R40). Napról napra halad: a már betervezett és a most javasolt
     * receptek hozzávalóit „elhasználja”, így a későbbi napokon az marad, ami még otthon van. Elöl a héten még nem
     * szereplő recept, utána amelyiknek több hozzávalója van meg, majd amelyik az előző két hétben nem volt.
     * @return napok → javasolt recept azonosítója.
     */
    fun suggest(data: HomeData, days: List<LocalDate>): Map<LocalDate, String> {
        val recipes = data.liveRecipes
        if (recipes.isEmpty() || days.isEmpty()) return emptyMap()
        var stock = data.liveInventory
        val sorted = days.sorted()
        val used = sorted.flatMap { d -> data.menuOn(d).map { it.id } }.toMutableSet()
        val first = sorted.first()
        val recent = (1..14L).flatMap { data.menuOn(first.minusDays(it)).map { r -> r.id } }.toSet()
        val out = LinkedHashMap<LocalDate, String>()
        for (d in sorted) {
            val planned = planned(data, d)
            val todays = if (data.menuOn(d).isNotEmpty()) planned else {
                val best = recipes.map { check(it, stock) }.sortedWith(
                    compareBy<RecipeCheck> { it.recipe.id in used }
                        .thenByDescending { it.ratio }
                        .thenBy { it.recipe.id in recent }
                        .thenBy { it.missing.size }
                        .thenBy(byTitleHu) { it.recipe.name },
                ).first().recipe
                out[d] = best.id
                used += best.id
                listOf(best)
            }
            for (r in todays) stock = applyTo(stock, consume(stock, r))
        }
        return out
    }

    /**
     * A megadott napok még el nem készített receptjeihez hiányzó hozzávalók, összevonva (R40). A napok sorrendjében
     * fogyasztja a leltárt, így ha két recept is kér tojást, a kettő együttes igénye számít.
     */
    fun missing(data: HomeData, days: List<LocalDate>): List<Ingredient> {
        var stock = data.liveInventory
        val all = ArrayList<Ingredient>()
        for (d in days.sorted()) for (r in planned(data, d)) {
            all += check(r, stock).missing
            stock = applyTo(stock, consume(stock, r))
        }
        return merge(all)
    }

    /** Azonos nevű hozzávalók összevonása; az átválthatók mennyisége összeadódik. */
    fun merge(list: List<Ingredient>): List<Ingredient> {
        val out = ArrayList<Ingredient>()
        for (ing in list) {
            val i = out.indexOfFirst { o ->
                key(o.name) == key(ing.name) && (o.amount == null || ing.amount == null || convert(1.0, ing.unit, o.unit) != null)
            }
            if (i < 0) { out += ing; continue }
            val o = out[i]
            out[i] = when {
                o.amount == null -> ing
                ing.amount == null -> o
                else -> o.copy(amount = round(o.amount + convert(ing.amount, ing.unit, o.unit)!!))
            }
        }
        return out.sortedWith(compareBy(byTitleHu) { it.name })
    }
}
