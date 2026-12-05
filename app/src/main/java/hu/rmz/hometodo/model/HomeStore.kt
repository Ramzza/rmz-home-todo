package hu.rmz.hometodo.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
}

fun newId(): String = UUID.randomUUID().toString()

/** Egy módosítás. Minden put új időbélyeget kap. */
class Tx(var data: HomeData, private val clock: HybridClock, val now: () -> Long) {
    private fun s() = clock.next()

    fun put(m: Member) { data = data.copy(members = data.members + (m.id to m.copy(stamp = s()))) }
    fun put(t: TaskDef) { data = data.copy(tasks = data.tasks + (t.id to t.copy(stamp = s()))) }
    fun put(c: Completion) { data = data.copy(completions = data.completions + (c.id to c.copy(stamp = s()))) }
    fun put(a: Assignment) { data = data.copy(assignments = data.assignments + (a.id to a.copy(stamp = s()))) }
    fun put(i: ShopItem) { data = data.copy(shopping = data.shopping + (i.id to i.copy(stamp = s()))) }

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

    // --- Feladatok (R1) ---
    fun saveTask(t: TaskDef) = put(t.copy(title = t.title.trim(), minutes = t.minutes.coerceIn(0, 24 * 60)))

    fun deleteTask(id: String) {
        val t = data.tasks[id] ?: return
        put(t.copy(deleted = true))
    }

    // --- Alkalmak (R6, R7) ---
    fun setDone(occ: Occ, done: Boolean, byId: String?) {
        put(Completion(occ.key, occ.task.id, done, if (done) byId else null, if (done) now() else 0))
    }

    fun toggle(occ: Occ, byId: String?) = setDone(occ, !occ.done, byId)

    /** Az alkalom átosztása; ha a feladat alap felelősére állítjuk, a felülírás törlődik. */
    fun assign(occ: Occ, memberId: String?) {
        val existing = data.assignments[occ.key]
        if (memberId == occ.task.assigneeId) {
            if (existing != null && !existing.deleted) put(existing.copy(deleted = true))
        } else {
            put(Assignment(occ.key, occ.task.id, memberId))
        }
    }

    // --- Bevásárlás (R8) ---
    fun addShop(name: String, qty: String, byId: String?): String? {
        val n = name.trim()
        if (n.isEmpty()) return null
        val open = data.liveShopping.firstOrNull { !it.bought && it.name.equals(n, ignoreCase = true) }
        if (open != null) {
            if (qty.isNotBlank() && qty != open.qty) put(open.copy(qty = qty.trim()))
            return open.id
        }
        val id = newId()
        put(ShopItem(id, n, qty.trim(), addedBy = byId))
        return id
    }

    fun setBought(id: String, bought: Boolean, byId: String?) {
        val i = data.shopping[id] ?: return
        put(i.copy(bought = bought, boughtBy = if (bought) byId else null, boughtAt = if (bought) now() else 0))
    }

    fun updateShop(id: String, name: String, qty: String) {
        val i = data.shopping[id] ?: return
        put(i.copy(name = name.trim(), qty = qty.trim()))
    }

    fun deleteShop(id: String) {
        val i = data.shopping[id] ?: return
        put(i.copy(deleted = true))
    }

    fun clearBought() {
        data.liveShopping.filter { it.bought }.forEach { put(it.copy(deleted = true)) }
    }
}

/** Korábban felvett, most nem nyitott tételek nevei gyakoriság szerint (R8). */
fun HomeData.shopSuggestions(limit: Int = 12): List<String> {
    val open = liveShopping.filter { !it.bought }.map { it.name.lowercase() }.toSet()
    return shopping.values
        .groupBy { it.name.trim().lowercase() }
        .filterKeys { it.isNotEmpty() && it !in open }
        .entries
        .sortedWith(compareByDescending<Map.Entry<String, List<ShopItem>>> { it.value.size }.thenByDescending { e -> e.value.maxOf { it.stamp.t } })
        .take(limit)
        .map { e -> e.value.maxBy { it.stamp.t }.name }
}
