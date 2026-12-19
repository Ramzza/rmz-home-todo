package hu.rmz.hometodo.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A háztartás adatainak egyetlen forrása. Szálbiztos: a UI és a szinkron szálai is írhatják.
 * Helyi módosításnál értesíti a figyelőket (pl. a szinkront); távoli összefésülésnél nem.
 */
class HomeStore(
    initial: HomeData,
    deviceId: String,
    private val persist: (HomeData) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val clock = HybridClock(deviceId, now)
    private val _data = MutableStateFlow(initial)
    val data: StateFlow<HomeData> = _data
    private val localListeners = CopyOnWriteArrayList<() -> Unit>()

    init {
        clock.observe(initial.maxStampTime())
    }

    fun onLocalChange(listener: () -> Unit) {
        localListeners += listener
    }

    fun edit(block: Tx.() -> Unit) {
        synchronized(this) {
            val before = _data.value
            val tx = Tx(before, clock, now)
            tx.block()
            if (tx.data == before) return
            _data.value = tx.data
            persist(tx.data)
        }
        localListeners.forEach { it() }
    }

    /** Távoli állapot összefésülése. Igaz, ha változott a helyi állapot. */
    fun mergeRemote(remote: HomeData): Boolean = synchronized(this) {
        clock.observe(remote.maxStampTime())
        val before = _data.value
        val merged = before.merge(remote)
        if (merged == before) return false
        _data.value = merged
        persist(merged)
        true
    }

    /**
     * Az induló üzletek felvétele, ha még egy sincs (R22). Rögzített azonosítóval és a lehető
     * legkorábbi időbélyeggel, így két telefon ugyanazt hozza létre, és bármely valódi módosítás felülírja.
     */
    fun seedDefaults() {
        synchronized(this) {
            val before = _data.value
            if (before.stores.isNotEmpty()) return
            val seeded = before.copy(stores = DefaultStores.associateBy { it.id })
            _data.value = seeded
            persist(seeded)
        }
    }
}

fun newId(): String = UUID.randomUUID().toString()

/** Egy módosítás. Minden put új időbélyeget és verziót kap. */
class Tx(var data: HomeData, private val clock: HybridClock, val now: () -> Long) {
    private val device get() = clock.deviceId

    /** Új időbélyeg, és a verzióvektorban ennek a telefonnak a számlálója eggyel nő (R19). */
    private fun <T : Rec<T>> stamped(r: T, existing: T?, res: Boolean = false): T {
        val base = vvMax(existing?.vv ?: emptyMap(), r.vv)
        return r.meta(stamp = clock.next(), vv = base + (device to (base[device] ?: 0) + 1), res = res)
    }

    fun put(m: Member, res: Boolean = false) { data = data.copy(members = data.members + (m.id to stamped(m, data.members[m.id], res))) }
    fun put(t: TaskDef, res: Boolean = false) { data = data.copy(tasks = data.tasks + (t.id to stamped(t, data.tasks[t.id], res))) }
    fun put(c: Completion, res: Boolean = false) { data = data.copy(completions = data.completions + (c.id to stamped(c, data.completions[c.id], res))) }
    fun put(a: Assignment, res: Boolean = false) { data = data.copy(assignments = data.assignments + (a.id to stamped(a, data.assignments[a.id], res))) }
    fun put(i: ShopItem, res: Boolean = false) { data = data.copy(shopping = data.shopping + (i.id to stamped(i, data.shopping[i.id], res))) }
    fun put(s: Store, res: Boolean = false) { data = data.copy(stores = data.stores + (s.id to stamped(s, data.stores[s.id], res))) }
    fun put(r: Recipe, res: Boolean = false) { data = data.copy(recipes = data.recipes + (r.id to stamped(r, data.recipes[r.id], res))) }
    fun put(i: InvItem, res: Boolean = false) { data = data.copy(inventory = data.inventory + (i.id to stamped(i, data.inventory[i.id], res))) }
    fun put(m: MenuDay, res: Boolean = false) { data = data.copy(menu = data.menu + (m.id to stamped(m, data.menu[m.id], res))) }

    // --- Tagok ---
    fun addMember(name: String, color: Long, id: String = newId()): String {
        put(Member(id, name.trim(), color))
        return id
    }

    fun updateMember(id: String, name: String, color: Long) {
        val m = data.members[id] ?: return
        put(m.copy(name = name.trim(), color = color))
    }

    fun deleteMember(id: String) {
        val m = data.members[id] ?: return
        put(m.copy(deleted = true))
    }

    // --- Feladatok (R1, R17, R18) ---
    fun saveTask(t: TaskDef) = put(
        t.copy(title = t.title.trim(), minutes = t.minutes.coerceIn(0, 24 * 60), priority = t.priority.coerceIn(PRIORITY_HIGHEST, PRIORITY_LOWEST)),
    )

    /** Új feladat egy meglévő mintájára (R17). Az alkalmak, elvégzések és átosztások nem másolódnak. */
    fun copyTask(id: String, title: String? = null): String? {
        val t = data.tasks[id]?.takeIf { !it.deleted } ?: return null
        val nid = newId()
        saveTask(TaskDef(nid, title ?: t.title, t.category, t.assigneeId, t.minutes, t.repeat, t.notes, t.priority, storeId = t.storeId))
        return nid
    }

    fun deleteTask(id: String) {
        val t = data.tasks[id] ?: return
        put(t.copy(deleted = true))
    }

    /**
     * A határidőig el nem végzett egyszeri feladatok átkerülnek a [today] napra (R29); az eredeti határidő
     * a [TaskDef.carriedFrom] mezőben marad. Ha az alkalmat valakire átosztották, az átkerül a feladat felelősének.
     * Minden nappal, amennyivel tolódik, egy szinttel fontosabb lesz (legfeljebb 1-es). A napok száma számít, nem az,
     * hányszor nyitották meg közben az alkalmazást, így a ritkábban megnyitott telefon is ugyanazt a prioritást írja.
     * Két telefon ugyanazt az eredményt írja, így ez nem okoz ütközést. @return az áthelyezett feladatok száma.
     */
    fun carryOverOnce(today: LocalDate): Int {
        var n = 0
        for (t in data.liveTasks) {
            if (t.repeat.type != RepeatType.ONCE) continue
            val due = Planner.startDate(t.repeat)
            if (due >= today) continue
            val key = occKey(t.id, due.toString())
            if (data.completions[key]?.takeIf { !it.deleted }?.done == true) continue
            val a = data.assignments[key]?.takeIf { !it.deleted }
            put(
                t.copy(
                    repeat = t.repeat.copy(start = today.toString()),
                    carriedFrom = t.carriedFrom ?: due.toString(),
                    priority = maxOf(PRIORITY_HIGHEST.toLong(), t.prio - ChronoUnit.DAYS.between(due, today)).toInt(),
                    assigneeId = if (a != null) data.member(a.assigneeId)?.id else t.assigneeId,
                ),
            )
            if (a != null) put(a.copy(deleted = true))
            n++
        }
        return n
    }

    /**
     * Az automatikus tervezés javaslatának alkalmazása (R37): az egyszeri feladat új napra és/vagy felelőshöz kerül.
     * Az eredeti határidő a [TaskDef.carriedFrom] mezőben marad (ha oda kerül vissza, törlődik); a régi napra szóló átosztás a feladat felelősébe olvad.
     */
    fun applyPlan(moves: List<PlanMove>) {
        for (m in moves) {
            val t = data.tasks[m.taskId]?.takeIf { !it.deleted && it.repeat.type == RepeatType.ONCE } ?: continue
            val from = Planner.startDate(t.repeat)
            if (from != m.from) continue // azóta módosult
            put(
                t.copy(
                    repeat = t.repeat.copy(start = m.to.toString()),
                    carriedFrom = (if (m.to != from) t.carriedFrom ?: from.toString() else t.carriedFrom).takeIf { it != m.to.toString() },
                    assigneeId = m.assigneeId,
                ),
            )
            data.assignments[occKey(t.id, from.toString())]?.takeIf { !it.deleted }?.let { put(it.copy(deleted = true)) }
        }
    }

    // --- Alkalmak (R6, R7, R20) ---
    fun setDone(occ: Occ, done: Boolean, byId: String?) {
        val t = occ.task
        put(
            Completion(
                occ.key, t.id, done, if (done) byId else null, if (done) now() else 0,
                title = t.title, minutes = t.minutes, category = t.category,
            ).copy(vv = data.completions[occ.key]?.vv ?: emptyMap(), alt = data.completions[occ.key]?.alt),
        )
    }

    fun toggle(occ: Occ, byId: String?) = setDone(occ, !occ.done, byId)

    /**
     * Egy ismétlődő feladat egyetlen alkalmának kihagyása vagy a kihagyás visszavonása (R24).
     * A feladat többi alkalma nem változik. Egyszeri és határidő nélküli feladatnál nem hat.
     */
    fun setSkipped(occ: Occ, skipped: Boolean) {
        val t = occ.task
        if (!t.repeat.type.recurring) return
        val existing = data.completions[occ.key]
        put(
            Completion(occ.key, t.id, done = false, skipped = skipped, title = t.title, minutes = t.minutes, category = t.category)
                .copy(vv = existing?.vv ?: emptyMap(), alt = existing?.alt),
        )
    }

    /** Utólag megadható, ki végezte el ténylegesen (a kimutatáshoz, R20). */
    fun setDoneBy(key: String, byId: String?) {
        val c = data.completions[key]?.takeIf { it.done && !it.deleted } ?: return
        if (c.byId != byId) put(c.copy(byId = byId))
    }

    /** Az alkalom átosztása; ha a feladat alap felelősére állítjuk, a felülírás törlődik. */
    fun assign(occ: Occ, memberId: String?) {
        val existing = data.assignments[occ.key]
        if (memberId == occ.task.assigneeId) {
            if (existing != null && !existing.deleted) put(existing.copy(deleted = true))
        } else if (existing == null || existing.deleted || existing.assigneeId != memberId) {
            put(Assignment(occ.key, occ.task.id, memberId, vv = existing?.vv ?: emptyMap(), alt = existing?.alt))
        }
    }

    // --- Bevásárlás (R8, R21, R22, R34, R35) ---
    /** A már használt saját kategória írásmódja marad („kisállat” → „Kisállat”). */
    private fun categoryName(name: String): String =
        shopCategory(name).let { n -> data.shopCategories.firstOrNull { shopNameKey(it) == shopNameKey(n) } ?: n }

    /** Az állandó lista ilyen nevű tétele az üzletben (null = Általános), vagy null, ha még nincs. */
    private fun knownShop(name: String, storeId: String?): ShopItem? {
        val key = storeId to shopNameKey(name)
        return data.shopList.firstOrNull { data.shopKey(it) == key }
    }

    /**
     * Tétel felvétele kötelező mennyiséggel. Ha ugyanabban az üzletben már van ilyen tétel, nem jön létre új:
     * annak a mennyisége frissül, és ha ki volt pipálva, újra venni kell (R34).
     * @return a tétel azonosítója, vagy null, ha a név üres vagy a mennyiség nem pozitív.
     */
    fun addShop(name: String, amount: Double, unit: String = DEFAULT_UNIT, storeId: String? = null, byId: String? = null, category: String = ""): String? {
        val n = name.trim().replace(Regex("\\s+"), " ")
        if (n.isEmpty() || !(amount > 0) || amount.isInfinite()) return null
        val u = unit.trim().ifEmpty { DEFAULT_UNIT }
        val sid = storeId?.takeIf { data.store(it) != null }
        val known = knownShop(n, sid)
        if (known != null) {
            val next = known.copy(
                amount = amount, unit = u, qty = Hu.amount(amount, u), section = categoryName(category).ifEmpty { known.section },
                bought = false, boughtBy = null, boughtAt = 0, addedBy = if (known.bought) byId else known.addedBy,
            )
            if (next != known) put(next)
            return known.id
        }
        val id = newId()
        put(ShopItem(id, n, Hu.amount(amount, u), addedBy = byId, amount = amount, unit = u, storeId = sid, section = categoryName(category)))
        return id
    }

    /**
     * Ha az üzletben már van ilyen tétel, az a megjegyzett mennyiségével újra venni kell (R34).
     * @return hamis, ha nincs ilyen tétel.
     */
    fun needShop(name: String, storeId: String?, byId: String?): Boolean {
        val known = knownShop(name, data.store(storeId)?.id) ?: return false
        if (known.bought) setBought(known.id, false, byId)
        return true
    }

    /** A pipa be- vagy kivétele (R34): kipipálva megvan, pipa nélkül venni kell. A tétel a listán marad. */
    fun setBought(id: String, bought: Boolean, byId: String?) {
        val i = data.shopping[id] ?: return
        put(
            i.copy(
                bought = bought, boughtBy = if (bought) byId else null, boughtAt = if (bought) now() else 0,
                addedBy = if (bought) i.addedBy else byId ?: i.addedBy,
            ),
        )
    }

    /** @param amount null csak akkor lehet, ha a tételnek eddig sem volt szám szerinti mennyisége (importált tétel, R35). */
    fun updateShop(id: String, name: String, amount: Double?, unit: String, storeId: String?, category: String? = null) {
        val i = data.shopping[id] ?: return
        if (name.isBlank() || (if (amount == null) i.amount != null else !(amount > 0))) return
        val u = unit.trim().ifEmpty { DEFAULT_UNIT }
        val q = if (amount == null) i else i.copy(amount = amount, unit = u, qty = Hu.amount(amount, u))
        put(q.copy(name = name.trim(), storeId = storeId?.takeIf { data.store(it) != null }, section = category?.let(::categoryName) ?: i.section))
    }

    fun moveShop(id: String, storeId: String?) {
        val i = data.shopping[id] ?: return
        val sid = storeId?.takeIf { data.store(it) != null }
        if (i.storeId != sid) put(i.copy(storeId = sid))
    }

    /** Törlés az állandó listáról, a tétel korábbi (rejtett) megvett példányaival együtt. */
    fun deleteShop(id: String) {
        val i = data.shopping[id]?.takeIf { !it.deleted } ?: return
        val key = data.shopKey(i)
        data.liveShopping.filter { it.id == id || (it.bought && data.shopKey(it) == key) }.forEach { put(it.copy(deleted = true)) }
    }

    /**
     * Táblázatból beolvasott tételek felvétele (R35). A már meglévő tétel nem változik. Az azonosító az üzletből és
     * a névből készül, így ha mindkét telefonon betöltik ugyanazt a fájlt, szinkron után sem lesz minden kétszer.
     */
    fun importShop(rows: List<ShopCsv.Row>): ShopImport {
        val known = data.liveShopping.mapTo(HashSet()) { data.shopKey(it) }
        var added = 0
        var needed = 0
        for (r in rows) {
            val storeKey = shopNameKey(r.store)
            val sid = if (storeKey.isEmpty() || storeKey == shopNameKey(GENERAL_STORE)) null else importStore(r.store)
            val id = importId("shop", storeKey, shopNameKey(r.name))
            // Élő azonosító más néven: a korábban betöltött tételt azóta átnevezték vagy áthelyezték.
            if (!known.add(sid to shopNameKey(r.name)) || data.shopping[id]?.deleted == false) continue
            put(ShopItem(id, r.name, r.qty, bought = !r.needed, amount = r.amount, unit = r.unit, storeId = sid, section = categoryName(r.category)))
            added++
            if (r.needed) needed++
        }
        return ShopImport(added, rows.size - added, needed)
    }

    private fun importStore(name: String): String {
        data.liveStores.firstOrNull { shopNameKey(it.name) == shopNameKey(name) }?.let { return it.id }
        val id = importId("store", shopNameKey(name))
        if (data.store(id) == null) put(Store(id, name, order = nextStoreOrder()))
        return id
    }

    private fun importId(vararg parts: String) = UUID.nameUUIDFromBytes(parts.joinToString("\n").toByteArray()).toString()

    private fun nextStoreOrder() = (data.stores.values.maxOfOrNull { it.order } ?: -1) + 1

    // --- Üzletek (R22) ---
    fun addStore(name: String): String? {
        val n = name.trim()
        if (n.isEmpty()) return null
        data.liveStores.firstOrNull { it.name.equals(n, ignoreCase = true) }?.let { return it.id }
        val id = newId()
        put(Store(id, n, order = nextStoreOrder()))
        return id
    }

    fun renameStore(id: String, name: String) {
        val s = data.stores[id] ?: return
        if (name.isBlank() || s.name == name.trim()) return
        put(s.copy(name = name.trim()))
    }

    /** Az üzlet törlésekor a tételei az Általános listába kerülnek. */
    fun deleteStore(id: String) {
        val s = data.stores[id] ?: return
        put(s.copy(deleted = true))
        data.liveShopping.filter { it.storeId == id }.forEach { put(it.copy(storeId = null)) }
    }

    // --- Receptek (R38) ---
    fun saveRecipe(r: Recipe): String? {
        val n = r.name.trim()
        if (n.isEmpty()) return null
        put(r.copy(name = n, servings = r.servings.coerceIn(1, 99), minutes = r.minutes.coerceIn(0, 24 * 60), steps = r.steps.trim(), link = r.link.trim()))
        return r.id
    }

    fun deleteRecipe(id: String) {
        val r = data.recipes[id] ?: return
        put(r.copy(deleted = true))
    }

    // --- Leltár (R39) ---
    fun saveInv(i: InvItem): String? {
        val n = i.name.trim().replace(Regex("\\s+"), " ")
        if (n.isEmpty() || (i.amount != null && (i.amount < 0 || i.amount.isInfinite() || i.amount.isNaN()))) return null
        val next = i.copy(name = n, place = i.place.trim(), unit = if (i.amount == null) "" else Kitchen.unit(i.unit), notes = i.notes.trim())
        if (data.inventory[i.id] != next) put(next)
        return i.id
    }

    /** Mennyiség növelése / csökkentése (0 alá nem megy); meg nem számolt tételnél nem hat. */
    fun adjustInv(id: String, delta: Double) {
        val i = data.inventory[id]?.takeIf { !it.deleted } ?: return
        val a = i.amount ?: return
        val next = maxOf(0.0, Math.round((a + delta) * 1000) / 1000.0)
        if (next != a) put(i.copy(amount = next))
    }

    fun deleteInv(id: String) {
        val i = data.inventory[id] ?: return
        put(i.copy(deleted = true))
    }

    // --- Heti menü (R40) ---
    private fun menuDay(day: LocalDate): MenuDay = data.menu[day.toString()]?.takeIf { !it.deleted } ?: MenuDay(day.toString())

    private fun putMenu(old: MenuDay, next: MenuDay) {
        if (next.recipeIds == old.recipeIds && next.cooked == old.cooked && data.menu[old.id]?.deleted != true) return
        put(next.copy(deleted = false, vv = data.menu[old.id]?.vv ?: emptyMap(), alt = data.menu[old.id]?.alt))
    }

    fun addToMenu(day: LocalDate, recipeId: String) {
        if (data.recipe(recipeId) == null) return
        val m = menuDay(day)
        if (recipeId !in m.recipeIds) putMenu(m, m.copy(recipeIds = m.recipeIds + recipeId))
    }

    /** Recept levétele a napról; ha már elkészült, a leltár nem változik. */
    fun removeFromMenu(day: LocalDate, recipeId: String) {
        val m = menuDay(day)
        if (recipeId in m.recipeIds) putMenu(m, m.copy(recipeIds = m.recipeIds - recipeId, cooked = m.cooked - recipeId))
    }

    /** A javasolt receptek felvétele a menübe (R40). */
    fun applyMenu(plan: Map<LocalDate, String>) = plan.forEach { (d, r) -> addToMenu(d, r) }

    /**
     * Elkészült-e a recept azon a napon (R40). Elkészültnek jelölve a hozzávalói levonódnak a leltárból,
     * visszavonáskor visszakerülnek.
     */
    fun setCooked(day: LocalDate, recipeId: String, cooked: Boolean) {
        val r = data.recipe(recipeId) ?: return
        val m = menuDay(day)
        if (recipeId !in m.recipeIds || (recipeId in m.cooked) == cooked) return
        putMenu(m, m.copy(cooked = if (cooked) m.cooked + recipeId else m.cooked - recipeId))
        Kitchen.consume(data.liveInventory, r, if (cooked) -1 else 1).forEach { put(it) }
    }

    /**
     * Hiányzó hozzávalók a bevásárlólistára, a megadott üzletbe (R40). A konyhai mértékben (pl. evőkanál) megadott vagy
     * mennyiség nélküli hozzávaló a már ismert tétel megjegyzett mennyiségével, ennek híján 1 db-ként kerül fel.
     * A kategória a más üzletben már meglévő azonos nevű tételé. @return a felvett tételek száma.
     */
    fun addMissingToShop(items: List<Ingredient>, storeId: String?, byId: String?): Int {
        var n = 0
        for (ing in items) {
            val shoppable = ing.amount != null && Kitchen.unit(ing.unit) !in Kitchen.KitchenUnits
            if (!shoppable && needShop(ing.name, storeId, byId)) { n++; continue }
            val category = data.liveShopping.firstOrNull { shopNameKey(it.name) == shopNameKey(ing.name) }?.section ?: ""
            val amount = if (shoppable) Math.ceil(ing.amount!! * 100) / 100 else 1.0
            if (addShop(ing.name, amount, if (shoppable) Kitchen.unit(ing.unit) else DEFAULT_UNIT, storeId, byId, category) != null) n++
        }
        return n
    }

    /** A „Lidl” üzlet azonosítója; ha nincs ilyen, létrejön (R40). */
    fun lidlStore(): String = data.liveStores.firstOrNull { shopNameKey(it.name) == "lidl" }?.id ?: addStore("Lidl")!!

    // --- Ütközések (R19) ---
    /**
     * Ütközés feloldása: [useOther] esetén a másik verzió, különben a jelenlegi marad meg.
     * A feloldás mindkét ütköző verziónál újabb, így szinkron után a másik telefonon is eltűnik a figyelmeztetés.
     */
    fun resolve(kind: RecKind, id: String, useOther: Boolean) {
        fun <T : Rec<T>> pick(cur: T?): T? {
            val c = cur?.takeIf { it.alt != null } ?: return null
            return (if (useOther) c.alt!!.meta(vv = c.vv) else c).meta(alt = null)
        }
        when (kind) {
            RecKind.TASK -> pick(data.tasks[id])?.let { put(it, res = true) }
            RecKind.SHOP -> pick(data.shopping[id])?.let { put(it, res = true) }
            RecKind.MEMBER -> pick(data.members[id])?.let { put(it, res = true) }
            RecKind.ASSIGNMENT -> pick(data.assignments[id])?.let { put(it, res = true) }
            RecKind.COMPLETION -> pick(data.completions[id])?.let { put(it, res = true) }
            RecKind.STORE -> pick(data.stores[id])?.let { put(it, res = true) }
            RecKind.RECIPE -> pick(data.recipes[id])?.let { put(it, res = true) }
            RecKind.INVENTORY -> pick(data.inventory[id])?.let { put(it, res = true) }
            RecKind.MENU -> pick(data.menu[id])?.let { put(it, res = true) }
        }
    }
}

/** Egy táblázat betöltésének eredménye (R35). */
data class ShopImport(val added: Int, val known: Int, val needed: Int)

/** Az állandó lista kipipált tételei, amelyek a beírt szövegre illenek; elöl, amelyik azzal kezdődik (R8). */
fun HomeData.shopSuggestions(query: String, limit: Int = 8): List<ShopItem> {
    val q = Search.fold(query)
    if (q.isEmpty()) return emptyList()
    return shopList
        .filter { it.bought && Search.matches(q, it.name) }
        .sortedWith(compareBy({ !Search.fold(it.name).startsWith(q) }, { it.name.lowercase() }))
        .take(limit)
}
