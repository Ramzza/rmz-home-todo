package hu.rmz.hometodo.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.rmz.hometodo.AppContainer
import hu.rmz.hometodo.model.Category
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.Occ
import hu.rmz.hometodo.model.Planner
import hu.rmz.hometodo.model.Repeat
import hu.rmz.hometodo.model.RepeatType
import hu.rmz.hometodo.model.TaskDef
import hu.rmz.hometodo.model.newId
import hu.rmz.hometodo.sync.Household
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

enum class Tab(val label: String) { TODAY("Ma"), WEEK("Hét"), SHOPPING("Bevásárlás"), TASKS("Feladatok") }

sealed interface Overlay {
    data class EditTask(val id: String?, val category: Category? = null, val date: LocalDate? = null) : Overlay
    data object Settings : Overlay
    data object PairHost : Overlay
    data object PairJoin : Overlay
}

/** Személyszűrő a listákhoz. */
sealed interface Who {
    data object All : Who
    data object Nobody : Who
    data class One(val id: String) : Who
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
    /** A részletező lapon mutatott alkalom. */
    var sheet by mutableStateOf<Occ?>(null)

    val me: String? get() = config.value.value.myMemberId

    fun refreshToday() { today = clockToday() }

    val startOfToday: Long get() = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun open(o: Overlay) { overlays += o }
    fun back(): Boolean = if (overlays.isNotEmpty()) { overlays.removeAt(overlays.lastIndex); true } else false
    fun close(o: Overlay) { overlays.remove(o) }

    fun matches(o: Occ): Boolean = when (val w = who) {
        Who.All -> true
        Who.Nobody -> o.assigneeId == null
        is Who.One -> o.assigneeId == w.id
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

    fun autoDistribute(occs: List<Occ>): Int {
        val plan = Planner.autoDistribute(occs, store.data.value.liveMembers, today)
        if (plan.isNotEmpty()) store.edit { plan.forEach { (o, m) -> assign(o, m) } }
        return plan.size
    }

    fun addShop(text: String) {
        val (qty, name) = hu.rmz.hometodo.model.Hu.parseShop(text)
        store.edit { addShop(name, qty, me) }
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
        TaskDef(newId(), "Mosogatás / mosogatógép", Category.CHORE, me, 15, Repeat(RepeatType.DAILY, s)),
        TaskDef(newId(), "Szemét levitele", Category.CHORE, partner ?: me, 5, Repeat(RepeatType.WEEKLY, s, days = listOf(1, 4))),
        TaskDef(newId(), "Porszívózás", Category.CHORE, null, 40, Repeat(RepeatType.WEEKLY_ANY, s)),
        TaskDef(newId(), "Ágyneműcsere", Category.CHORE, null, 20, Repeat(RepeatType.WEEKLY_ANY, s, interval = 2)),
        TaskDef(newId(), "Nagybevásárlás", Category.SHOPPING, partner ?: me, 60, Repeat(RepeatType.WEEKLY, sat, days = listOf(6))),
        TaskDef(newId(), "Növények locsolása", Category.CHORE, me, 10, Repeat(RepeatType.WEEKLY, s, days = listOf(3, 7))),
    )
}
