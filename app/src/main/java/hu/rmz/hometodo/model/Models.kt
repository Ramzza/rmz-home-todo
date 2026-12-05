package hu.rmz.hometodo.model

import kotlinx.serialization.Serializable

/** Hibrid logikai időbélyeg: (idő, eszköz). A nagyobb nyer (R13). */
@Serializable
data class Stamp(val t: Long, val d: String) : Comparable<Stamp> {
    override fun compareTo(other: Stamp): Int =
        if (t != other.t) t.compareTo(other.t) else d.compareTo(other.d)

    companion object {
        val ZERO = Stamp(0, "")
    }
}

/** Minden szinkronizált rekord közös felülete. */
interface Rec {
    val id: String
    val stamp: Stamp
    val deleted: Boolean
}

@Serializable
enum class Category(val label: String, val emoji: String) {
    CHORE("Házimunka", "🧹"),
    SHOPPING("Bevásárlás", "🛒"),
    GOAL("Cél", "🎯"),
    OTHER("Egyéb", "📌"),
}

@Serializable
enum class RepeatType(val label: String) {
    ONCE("Egyszeri"),
    ANYTIME("Bármikor"),
    DAILY("Naponta"),
    EVERY_N_DAYS("N naponta"),
    WEEKLY("Hetente"),
    WEEKLY_ANY("Heti 1×"),
    MONTHLY("Havonta"),
}

/**
 * Ismétlődési szabály (R2).
 * @param start ISO dátum. Egyszerinél a határidő, ismétlődőnél az első lehetséges nap.
 * @param interval N naponta / N hetente / N havonta.
 * @param days ISO hétnapok (1 = hétfő … 7 = vasárnap) a WEEKLY típushoz.
 */
@Serializable
data class Repeat(
    val type: RepeatType = RepeatType.ONCE,
    val start: String,
    val interval: Int = 1,
    val days: List<Int> = emptyList(),
    val dayOfMonth: Int = 1,
)

@Serializable
data class Member(
    override val id: String,
    val name: String,
    val color: Long,
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
) : Rec

@Serializable
data class TaskDef(
    override val id: String,
    val title: String,
    val category: Category = Category.CHORE,
    /** null = Bárki. */
    val assigneeId: String? = null,
    val minutes: Int = 15,
    val repeat: Repeat,
    val notes: String = "",
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
) : Rec

/** Egy alkalom elvégzése. Azonosító: az alkalom kulcsa (lásd [occKey]). */
@Serializable
data class Completion(
    override val id: String,
    val taskId: String,
    val done: Boolean,
    val byId: String? = null,
    val at: Long = 0,
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
) : Rec

/** Egy alkalom átosztása (R7). Ha létezik és nincs törölve, felülírja a feladat felelősét; null = Bárki. */
@Serializable
data class Assignment(
    override val id: String,
    val taskId: String,
    val assigneeId: String?,
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
) : Rec

@Serializable
data class ShopItem(
    override val id: String,
    val name: String,
    val qty: String = "",
    val bought: Boolean = false,
    val boughtBy: String? = null,
    val boughtAt: Long = 0,
    val addedBy: String? = null,
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
) : Rec

/** A háztartás teljes, szinkronizált állapota. */
@Serializable
data class HomeData(
    val members: Map<String, Member> = emptyMap(),
    val tasks: Map<String, TaskDef> = emptyMap(),
    val completions: Map<String, Completion> = emptyMap(),
    val assignments: Map<String, Assignment> = emptyMap(),
    val shopping: Map<String, ShopItem> = emptyMap(),
) {
    val liveMembers: List<Member> get() = members.values.filter { !it.deleted }.sortedBy { it.name.lowercase() }
    val liveTasks: List<TaskDef> get() = tasks.values.filter { !it.deleted }
    val liveShopping: List<ShopItem> get() = shopping.values.filter { !it.deleted }

    fun member(id: String?): Member? = id?.let { members[it] }?.takeIf { !it.deleted }

    fun maxStampTime(): Long = sequenceOf(members, tasks, completions, assignments, shopping)
        .flatMap { it.values.asSequence() }
        .maxOfOrNull { it.stamp.t } ?: 0L
}

fun occKey(taskId: String, dateKey: String) = "$taskId@$dateKey"

const val ANY_KEY = "any"
