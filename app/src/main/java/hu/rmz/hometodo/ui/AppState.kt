package hu.rmz.hometodo.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.rmz.hometodo.AppContainer
import hu.rmz.hometodo.model.Backup
import hu.rmz.hometodo.model.Category
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Occ
import hu.rmz.hometodo.model.Planner
import hu.rmz.hometodo.model.RecKind
import hu.rmz.hometodo.model.Search
import hu.rmz.hometodo.model.ShopCsv
import hu.rmz.hometodo.model.ShopImport
import hu.rmz.hometodo.model.ShopItem
import hu.rmz.hometodo.model.Stats
import hu.rmz.hometodo.model.Repeat
import hu.rmz.hometodo.model.RepeatType
import hu.rmz.hometodo.model.TaskDef
import hu.rmz.hometodo.model.TaskSort
import hu.rmz.hometodo.model.newId
import hu.rmz.hometodo.sync.Household
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

enum class Tab(val label: String) { TODAY("Ma"), WEEK("Hét"), SHOPPING("Bevásárlás"), TASKS("Feladatok"), STATS("Kimutatás") }

sealed interface Overlay {
    /** @param copyOf ha meg van adva, új feladat ennek a mintájára (R17). */
    data class EditTask(val id: String?, val category: Category? = null, val date: LocalDate? = null, val copyOf: String? = null) : Overlay
    data object Settings : Overlay
    data object Conflicts : Overlay
    data object PairHost : Overlay
    data object PairJoin : Overlay
}

/** Személyszűrő a listákhoz. */
sealed interface Who {
    data object All : Who
    data object Nobody : Who
    data class One(val id: String) : Who
}

/** Üzletszűrő a bevásárlólistához (R34); [One.storeId] null = Általános. */
sealed interface ShopFilter {
    data object All : ShopFilter
    data class One(val storeId: String?) : ShopFilter
}

/** A felület állapota és a felhasználói műveletek. */
class AppState(
    val c: AppContainer,
    private val clockToday: () -> LocalDate = { LocalDate.now() },
    /** Háztartás létrejötte / beállítás változása után (háttérszolgáltatás indítása). */
    var onServiceSettingsChanged: () -> Unit = {},
) {
    val store get() = c.store
    val config get() = c.config
    val sync get() = c.sync

    var today by mutableStateOf(clockToday())
        private set
    var tab by mutableStateOf(Tab.TODAY)
    val overlays = mutableStateListOf<Overlay>()
    var who by mutableStateOf<Who>(Who.All)
    var weekOffset by mutableIntStateOf(0)
    var rolling by mutableStateOf(false)
    var statsWeekOffset by mutableIntStateOf(0)
    /** A részletező lapon mutatott alkalom. */
    var sheet by mutableStateOf<Occ?>(null)
    /** A naptárba küldés párbeszédablakában lévő alkalom (R31). */
    var calendarFor by mutableStateOf<Occ?>(null)

    /** A „Ma” fülön választott nap (R28); null = mindig a mai nap. */
    private var selectedDay by mutableStateOf<LocalDate?>(null)
    val viewDay: LocalDate get() = selectedDay?.takeIf { it != today } ?: today
    fun showDay(d: LocalDate) { selectedDay = if (d == today) null else d }

    /** Keresés (R30): a keresőmező nyitva van-e, és mit keresünk. */
    var searching by mutableStateOf(false)
    var query by mutableStateOf("")
    fun closeSearch() { searching = false; query = "" }

    /** A bevásárlólista szűrői (R34): a teljes állandó lista vagy csak a venni valók, és melyik üzlet. */
    var shopFull by mutableStateOf(false)
    var shopStore by mutableStateOf<ShopFilter>(ShopFilter.All)

    val me: String? get() = config.value.value.myMemberId

    fun refreshToday() {
        today = clockToday()
        carryOver()
    }

    /** A határidőig el nem végzett egyszeri teendők átkerülnek mára (R29). */
    fun carryOver() = store.edit { carryOverOnce(today) }

    val startOfToday: Long get() = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val zone: ZoneId get() = ZoneId.systemDefault()

    fun open(o: Overlay) { overlays += o }
    fun back(): Boolean = if (overlays.isNotEmpty()) { overlays.removeAt(overlays.lastIndex); true } else false
    fun close(o: Overlay) { overlays.remove(o) }

    fun matches(o: Occ): Boolean = matchesQuery(o.task) && when (val w = who) {
        Who.All -> true
        Who.Nobody -> o.assigneeId == null
        is Who.One -> o.assigneeId == w.id
    }

    fun matchesQuery(t: TaskDef): Boolean = Search.matches(query, t)

    /** Tömör nézet (R32), ezen a telefonon megjegyezve. */
    var compact by mutableStateOf(config.value.value.compact)
        private set
    fun updateCompact(on: Boolean) {
        compact = on
        config.update { it.copy(compact = on) }
    }

    /** A bevásárlólista kategória vagy üzlet szerint csoportosít (R36), ezen a telefonon megjegyezve. */
    var shopByCategory by mutableStateOf(config.value.value.shopByCategory)
        private set
    fun groupShopByCategory(on: Boolean) {
        shopByCategory = on
        config.update { it.copy(shopByCategory = on) }
    }

    /** Az alkalom friss állapota a jelenlegi adatokból. */
    fun refresh(o: Occ, data: HomeData): Occ? {
        val t = data.tasks[o.task.id]?.takeIf { !it.deleted } ?: return null
        return Planner.occ(data, t, o.kind, o.date, o.overdue)
    }

    // ------------------------------------------------------------ műveletek
    fun toggle(o: Occ) = store.edit { toggle(o, me) }
    fun setDone(o: Occ, done: Boolean) = store.edit { setDone(o, done, me) }
    fun assign(o: Occ, memberId: String?) = store.edit { assign(o, memberId) }
    fun saveTask(t: TaskDef) = store.edit { saveTask(t) }
    fun deleteTask(id: String) = store.edit { deleteTask(id) }

    fun setDoneBy(o: Occ, memberId: String?) = store.edit { setDoneBy(o.key, memberId) }

    /** Egy ismétlődő alkalom kihagyása / visszavétele (R24). */
    fun setSkipped(o: Occ, skipped: Boolean) = store.edit { setSkipped(o, skipped) }

    fun setTaskSort(sort: TaskSort) = config.update { it.copy(taskSort = sort) }

    /**
     * A kiosztatlan alkalmak elosztása; ha be van kapcsolva, a múltbeli lezárt hetek
     * többletmunkáját is beszámítja (R7, R20).
     */
    fun autoDistribute(occs: List<Occ>, weekStart: LocalDate): Int {
        val data = store.data.value
        val carry = Stats.carry(data, data.liveMembers, weekStart, config.value.value.balanceWeeks, zone)
        val plan = Planner.autoDistribute(occs, data.liveMembers, today, carry)
        if (plan.isNotEmpty()) store.edit { plan.forEach { (o, m) -> assign(o, m) } }
        return plan.size
    }

    fun setBalanceWeeks(weeks: Int) = config.update { it.copy(balanceWeeks = weeks.coerceIn(0, 52)) }

    /** Bevásárlólista tétel kötelező mennyiséggel és választott üzlettel (R21, R22). */
    fun addShop(name: String, amount: Double, unit: String, storeId: String?, category: String = ""): Boolean {
        var id: String? = null
        store.edit { id = addShop(name, amount, unit, storeId, me, category) }
        return id != null
    }

    /** Az üzlet már ismert tétele a megjegyzett mennyiségével újra kell (R34). Hamis, ha nincs ilyen tétel. */
    fun needShop(name: String, storeId: String?): Boolean {
        var found = false
        store.edit { found = needShop(name, storeId, me) }
        return found
    }

    fun setBought(item: ShopItem, bought: Boolean) = store.edit { setBought(item.id, bought, me) }

    /** Bevásárlólista betöltése CSV-ből (R35). @return felhasználónak szóló üzenet. */
    fun importShopping(text: String): String {
        val parsed = ShopCsv.parse(text)
        var r = ShopImport(0, 0, 0)
        store.edit { r = importShop(parsed.rows) }
        return listOfNotNull(
            "${r.added} új tétel betöltve" + if (r.needed > 0) " (${r.needed} venni való)" else "",
            if (r.known > 0) "${r.known} már megvolt" else null,
            if (parsed.skipped > 0) "${parsed.skipped} sor név nélkül kimaradt" else null,
        ).joinToString(", ") + "."
    }

    fun resolve(kind: RecKind, id: String, useOther: Boolean) = store.edit { resolve(kind, id, useOther) }

    /** Olvasható biztonsági mentés (R23). */
    fun backupJson(): String = Backup.encode(store.data.value, c.appVersion, System.currentTimeMillis())

    /** Mentés betöltése összefésüléssel. @return felhasználónak szóló üzenet. */
    fun importBackup(text: String): String {
        val loaded = Backup.decode(text)
        val changed = store.mergeRemote(loaded.data)
        if (changed) sync.syncNow()
        val note = if (loaded.newer) " (Újabb verzióból származik: az itt ismeretlen részek kimaradtak.)" else ""
        return (if (changed) "Mentés betöltve, az adatok összefésülve." else "Nem volt új adat a mentésben.") + note
    }

    /** Új telefon: háztartás létrehozása egy mentés adataiból (pl. újratelepítés után). */
    fun restoreHousehold(text: String): String {
        val loaded = Backup.decode(text)
        config.setHousehold(Household.create())
        store.mergeRemote(loaded.data)
        store.seedDefaults()
        setMe(null)
        sync.householdChanged()
        onServiceSettingsChanged()
        open(Overlay.Settings)
        return "Visszaállítva. Válaszd ki, ki vagy ezen a telefonon, majd párosítsd a másik telefont."
    }

    fun setMe(id: String?) = config.update { it.copy(myMemberId = id) }

    fun setBackgroundSync(on: Boolean) {
        config.update { it.copy(backgroundSync = on) }
        onServiceSettingsChanged()
    }

    fun setDeviceName(name: String) {
        if (name.isBlank()) return
        config.update { it.copy(deviceName = name.trim()) }
        sync.householdChanged()
    }

    /** Új háztartás létrehozása ezen a telefonon. */
    fun createHousehold(myName: String, partnerName: String, samples: Boolean) {
        config.setHousehold(Household.create())
        var myId: String? = null
        store.edit {
            myId = addMember(myName.ifBlank { "Én" }, MemberPalette[0])
            val partner = if (partnerName.isNotBlank()) addMember(partnerName, MemberPalette[1]) else null
            if (samples) sampleTasks(today, myId, partner).forEach { saveTask(it) }
        }
        setMe(myId)
        sync.householdChanged()
        onServiceSettingsChanged()
    }

    fun joined() {
        sync.householdChanged()
        onServiceSettingsChanged()
    }
}

/** Kezdő példafeladatok egy új háztartáshoz. */
fun sampleTasks(today: LocalDate, me: String?, partner: String?): List<TaskDef> {
    val s = today.toString()
    val sat = today.with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)).toString()
    return listOf(
        TaskDef(newId(), "Mosogatás / mosogatógép", Category.CHORE, me, 15, Repeat(RepeatType.DAILY, s), priority = 2),
        TaskDef(newId(), "Szemét levitele", Category.CHORE, partner ?: me, 5, Repeat(RepeatType.WEEKLY, s, days = listOf(1, 4))),
        TaskDef(newId(), "Porszívózás", Category.CHORE, null, 40, Repeat(RepeatType.WEEKLY_ANY, s)),
        TaskDef(newId(), "Ágyneműcsere", Category.CHORE, null, 20, Repeat(RepeatType.WEEKLY_ANY, s, interval = 2)),
        TaskDef(newId(), "Nagybevásárlás", Category.SHOPPING, partner ?: me, 60, Repeat(RepeatType.WEEKLY, sat, days = listOf(6)), priority = 2),
        TaskDef(newId(), "Növények locsolása", Category.CHORE, me, 10, Repeat(RepeatType.WEEKLY, s, days = listOf(3, 7))),
    )
}
