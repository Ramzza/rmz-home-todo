package hu.rmz.hometodo.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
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
                    assigneeId = if (a != null) data.member(a.assigneeId)?.id else t.assigneeId,
                ),
            )
            if (a != null) put(a.copy(deleted = true))
            n++
        }
        return n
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

    // --- Bevásárlás (R8, R21, R22) ---
    /**
     * Tétel felvétele kötelező mennyiséggel. Ha ugyanabban az üzletben már van ilyen nyitott tétel,
     * annak a mennyisége frissül. @return a tétel azonosítója, vagy null, ha a név üres vagy a mennyiség nem pozitív.
     */
    fun addShop(name: String, amount: Double, unit: String = DEFAULT_UNIT, storeId: String? = null, byId: String? = null): String? {
        val n = name.trim().replace(Regex("\\s+"), " ")
        if (n.isEmpty() || !(amount > 0) || amount.isInfinite()) return null
        val u = unit.trim().ifEmpty { DEFAULT_UNIT }
        val sid = storeId?.takeIf { data.store(it) != null }
        val open = data.liveShopping.firstOrNull { !it.bought && it.storeId == sid && it.name.equals(n, ignoreCase = true) }
        if (open != null) {
            if (open.amount != amount || open.unit != u) put(open.copy(amount = amount, unit = u, qty = Hu.amount(amount, u)))
            return open.id
        }
        val id = newId()
        put(ShopItem(id, n, Hu.amount(amount, u), addedBy = byId, amount = amount, unit = u, storeId = sid))
        return id
    }

    fun setBought(id: String, bought: Boolean, byId: String?) {
        val i = data.shopping[id] ?: return
        put(i.copy(bought = bought, boughtBy = if (bought) byId else null, boughtAt = if (bought) now() else 0))
    }

    fun updateShop(id: String, name: String, amount: Double, unit: String, storeId: String?) {
        val i = data.shopping[id] ?: return
        if (name.isBlank() || !(amount > 0)) return
        val u = unit.trim().ifEmpty { DEFAULT_UNIT }
        put(i.copy(name = name.trim(), amount = amount, unit = u, qty = Hu.amount(amount, u), storeId = storeId?.takeIf { data.store(it) != null }))
    }

    fun moveShop(id: String, storeId: String?) {
        val i = data.shopping[id] ?: return
        val sid = storeId?.takeIf { data.store(it) != null }
        if (i.storeId != sid) put(i.copy(storeId = sid))
    }

    fun deleteShop(id: String) {
        val i = data.shopping[id] ?: return
        put(i.copy(deleted = true))
    }

    fun clearBought() {
        data.liveShopping.filter { it.bought }.forEach { put(it.copy(deleted = true)) }
    }

    // --- Üzletek (R22) ---
    fun addStore(name: String): String? {
        val n = name.trim()
        if (n.isEmpty()) return null
        data.liveStores.firstOrNull { it.name.equals(n, ignoreCase = true) }?.let { return it.id }
        val id = newId()
        put(Store(id, n, order = (data.stores.values.maxOfOrNull { it.order } ?: -1) + 1))
        return id
    }

    fun renameStore(id: String, name: String) {
        val s = data.stores[id] ?: return
        if (name.isBlank() || s.name == name.trim()) return
        put(s.copy(name = name.trim()))
    }

    /** Az üzlet törlésekor a nyitott tételei az Általános listába kerülnek. */
    fun deleteStore(id: String) {
        val s = data.stores[id] ?: return
        put(s.copy(deleted = true))
        data.liveShopping.filter { it.storeId == id }.forEach { put(it.copy(storeId = null)) }
    }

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
        }
    }
}

/** Korábban felvett, most nem nyitott tételek gyakoriság szerint, a legutóbbi mennyiséggel és üzlettel (R8). */
fun HomeData.shopSuggestions(limit: Int = 12): List<ShopItem> {
    val open = liveShopping.filter { !it.bought }.map { it.name.lowercase() }.toSet()
    return shopping.values
        .groupBy { it.name.trim().lowercase() }
        .filterKeys { it.isNotEmpty() && it !in open }
        .entries
        .sortedWith(compareByDescending<Map.Entry<String, List<ShopItem>>> { it.value.size }.thenByDescending { e -> e.value.maxOf { it.stamp.t } })
        .take(limit)
        .map { e -> e.value.maxBy { it.stamp.t } }
}
