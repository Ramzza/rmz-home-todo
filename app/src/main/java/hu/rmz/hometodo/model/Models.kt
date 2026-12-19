package hu.rmz.hometodo.model

import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Hibrid logikai időbélyeg: (idő, eszköz). A nagyobb nyer (R13). */
@Serializable
data class Stamp(val t: Long, val d: String) : Comparable<Stamp> {
    override fun compareTo(other: Stamp): Int =
        if (t != other.t) t.compareTo(other.t) else d.compareTo(other.d)

    companion object {
        val ZERO = Stamp(0, "")
    }
}

/**
 * Minden szinkronizált rekord közös felülete.
 *
 * Visszafelé kompatibilitás: minden új mezőnek van alapértéke, így a régebbi verzió által írt
 * adat (és a régebbi verziójú telefon szinkronja) gond nélkül beolvasható (R23).
 */
interface Rec<T : Rec<T>> {
    val id: String
    val stamp: Stamp
    val deleted: Boolean

    /**
     * Verzióvektor: telefononként hányszor módosították a rekordot (R19).
     * Ebből derül ki, hogy két verzió egymásra épül, vagy egymástól függetlenül (ütközve) készült.
     * Üres = régi adat vagy régebbi alkalmazásverzió: ilyenkor a későbbi módosítás nyer.
     */
    val vv: Map<String, Long>

    /** Feloldatlan ütközésnél a másik telefon verziója (R19). */
    val alt: T?

    /** Ez a verzió egy ütközés feloldása. Két egyidejű feloldás közül a korábbi számít. */
    val res: Boolean

    fun meta(stamp: Stamp = this.stamp, vv: Map<String, Long> = this.vv, alt: T? = this.alt, res: Boolean = this.res): T

    /** A felhasználó számára lényeges tartalom: ha két egyidejű verzióban ez egyezik, nincs ütközés. */
    fun content(): Any
}

/**
 * Feladatkategóriák. Új érték csak a végére vagy közéjük kerülhet, a meglévők neve nem változhat (sorosítás név szerint).
 * A régebbi verzió az ismeretlen kategóriát házimunkának olvassa (R23).
 *
 * Az 1.6.0-tól három kategória választható (R26): Bevásárlás, Házimunka és Teendő (az [OTHER] értéken, ez az alapértelmezés).
 * A korábbi Cél, Doktori és Altatás alatt értékek megmaradnak a régi adatok és a régebbi telefonok miatt,
 * de Teendőként látszanak ([shown]); szerkesztés után Teendőként mentődnek.
 */
@Serializable
enum class Category(val label: String, val emoji: String) {
    CHORE("Házimunka", "🧹"),
    SHOPPING("Bevásárlás", "🛒"),
    GOAL("Teendő", "📋"),
    DOCTORAL("Teendő", "📋"),
    BEDTIME("Teendő", "📋"),
    OTHER("Teendő", "📋"),
    ;

    /** A felületen látszó kategória: a megszűnt értékek a Teendő csoportba tartoznak. */
    val shown: Category get() = if (this == CHORE || this == SHOPPING) this else OTHER

    companion object {
        /** A választható kategóriák a szerkesztőben és a csoportosításban, ebben a sorrendben (R26, R41). */
        val selectable = listOf(OTHER, SHOPPING, CHORE)

        /** Az új feladat kategóriája (R26). */
        val DEFAULT = OTHER
    }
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
 * @param interval N naponta / N hetente / N havonta (az évenkénti 12 többszöröse, lásd [CustomRepeat]).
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
    override val vv: Map<String, Long> = emptyMap(),
    override val alt: Member? = null,
    override val res: Boolean = false,
) : Rec<Member> {
    override fun meta(stamp: Stamp, vv: Map<String, Long>, alt: Member?, res: Boolean) = copy(stamp = stamp, vv = vv, alt = alt, res = res)
    override fun content(): Any = copy(stamp = Stamp.ZERO, vv = emptyMap(), alt = null, res = false)
}

/** Kihagyható-e egy-egy alkalom (R24): csak az ismétlődő, dátumhoz vagy héthez kötött feladatoknál. */
val RepeatType.recurring: Boolean get() = this != RepeatType.ONCE && this != RepeatType.ANYTIME

/** Prioritás (R18): 1 = legfontosabb, 5 = legkevésbé fontos. */
const val PRIORITY_HIGHEST = 1
const val PRIORITY_LOWEST = 5
const val PRIORITY_DEFAULT = 3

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
    val priority: Int = PRIORITY_DEFAULT,
    /** Bevásárlás feladatnál az üzlet, amelynek a tételeit mutatja (R9); null = a teljes lista. */
    val storeId: String? = null,
    /**
     * Egyszeri feladatnál az eredeti határidő, ha a feladat nem készült el időben, és
     * automatikusan a következő napra került (R29). null = nem került át.
     */
    val carriedFrom: String? = null,
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
    override val vv: Map<String, Long> = emptyMap(),
    override val alt: TaskDef? = null,
    override val res: Boolean = false,
) : Rec<TaskDef> {
    override fun meta(stamp: Stamp, vv: Map<String, Long>, alt: TaskDef?, res: Boolean) = copy(stamp = stamp, vv = vv, alt = alt, res = res)
    override fun content(): Any = copy(stamp = Stamp.ZERO, vv = emptyMap(), alt = null, res = false)

    /** A régi vagy kézzel szerkesztett adatban is 1–5 közé eső prioritás. */
    val prio: Int get() = priority.coerceIn(PRIORITY_HIGHEST, PRIORITY_LOWEST)
}

/**
 * Egy alkalom elvégzése vagy kihagyása. Azonosító: az alkalom kulcsa (lásd [occKey]).
 * A [title] és a [minutes] az elvégzés pillanatának pillanatképe, így a kimutatás (R20)
 * akkor is pontos marad, ha a feladatot később módosítják vagy törlik.
 */
@Serializable
data class Completion(
    override val id: String,
    val taskId: String,
    val done: Boolean,
    val byId: String? = null,
    val at: Long = 0,
    val title: String? = null,
    val minutes: Int? = null,
    val category: Category? = null,
    /**
     * Az ismétlődő feladat ezen alkalma kimarad (R24): nem esedékes, nem számít a terhelésbe.
     * Csak akkor érvényes, ha [done] hamis. A régebbi verzió nem ismeri, ott nyitott alkalomként látszik.
     */
    val skipped: Boolean = false,
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
    override val vv: Map<String, Long> = emptyMap(),
    override val alt: Completion? = null,
    override val res: Boolean = false,
) : Rec<Completion> {
    override fun meta(stamp: Stamp, vv: Map<String, Long>, alt: Completion?, res: Boolean) = copy(stamp = stamp, vv = vv, alt = alt, res = res)

    /** Ha mindkét telefonon késznek jelölték (vagy kihagyták), az nem ütközés, akkor sem, ha más-más nevén. */
    override fun content(): Any = listOf(done, skipped && !done, deleted)
}

/** Egy alkalom átosztása (R7). Ha létezik és nincs törölve, felülírja a feladat felelősét; null = Bárki. */
@Serializable
data class Assignment(
    override val id: String,
    val taskId: String,
    val assigneeId: String?,
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
    override val vv: Map<String, Long> = emptyMap(),
    override val alt: Assignment? = null,
    override val res: Boolean = false,
) : Rec<Assignment> {
    override fun meta(stamp: Stamp, vv: Map<String, Long>, alt: Assignment?, res: Boolean) = copy(stamp = stamp, vv = vv, alt = alt, res = res)
    override fun content(): Any = copy(stamp = Stamp.ZERO, vv = emptyMap(), alt = null, res = false)
}

/** Üzlet a bevásárlólistához (R22). */
@Serializable
data class Store(
    override val id: String,
    val name: String,
    val order: Int = 0,
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
    override val vv: Map<String, Long> = emptyMap(),
    override val alt: Store? = null,
    override val res: Boolean = false,
) : Rec<Store> {
    override fun meta(stamp: Stamp, vv: Map<String, Long>, alt: Store?, res: Boolean) = copy(stamp = stamp, vv = vv, alt = alt, res = res)
    override fun content(): Any = copy(stamp = Stamp.ZERO, vv = emptyMap(), alt = null, res = false)
}

/** Mértékegységek a bevásárlólistához (R21); az első az alapértelmezett. */
val ShopUnits = listOf("db", "kg", "dkg", "g", "l", "dl", "ml", "csomag", "doboz", "üveg", "tekercs", "kötés", "szál", "fej")
const val DEFAULT_UNIT = "db"

/** Az üzlet nélküli tételek csoportja (R22). */
const val GENERAL_STORE = "Általános"

/** A tételek alap kategóriái, a lista sorrendjében (R36). Saját név is megadható, az a végére kerül. */
val ShopCategories = listOf(
    "Zöldség", "Gyümölcs", "Kenyérféle", "Tejtermék", "Felvágott", "Húsféle", "Friss tészta", "Fagyasztó", "Kamra", "Édesség", "Háztartás/tisztálkodás",
)

/** Az 1.5.0 részlegnevei, amelyeknek azóta más a nevük; a már tárolt tételeknél is az új név látszik. */
private val renamedCategories = mapOf(
    "zöldségek" to "Zöldség", "tejtermékek" to "Tejtermék", "fagyasztott" to "Fagyasztó", "tartós élelmiszer" to "Kamra", "háztartás" to "Háztartás/tisztálkodás",
)

/** Egységes kategórianév: az alap kategóriák kis- és nagybetűtől függetlenül; a saját név változatlan; üres = nincs. */
fun shopCategory(name: String): String {
    val key = shopNameKey(name)
    return renamedCategories[key] ?: ShopCategories.firstOrNull { shopNameKey(it) == key } ?: name.trim().replace(Regex("\\s+"), " ")
}

/** Két tétel ugyanaz, ha a nevük kis- és nagybetűtől és szóközöktől eltekintve egyezik. */
fun shopNameKey(name: String): String = name.trim().replace(Regex("\\s+"), " ").lowercase()

/** Az induló üzletek (R22). Rögzített azonosítóval, hogy két telefonon se jöjjenek létre kétszer. */
val DefaultStores = listOf("Emag", "Lidl", "DM", "Penny", "Piac", "Kávé")
    .mapIndexed { i, name -> Store("store-${i + 1}", name, order = i, stamp = Stamp(1, "")) }

/**
 * Az állandó bevásárlólista egy tétele (R34). Vásárlás után is a listán marad:
 * [bought] = igaz, ha ki van pipálva (most nem kell), hamis, ha venni kell.
 */
@Serializable
data class ShopItem(
    override val id: String,
    val name: String,
    /** Szöveges mennyiség. Az 1.0-s verzió csak ezt ismerte; az újak is kitöltik a régebbi telefonok kedvéért. */
    val qty: String = "",
    val bought: Boolean = false,
    val boughtBy: String? = null,
    val boughtAt: Long = 0,
    val addedBy: String? = null,
    /** Mennyiség számként (R21); null = régi tétel, csak [qty] van. */
    val amount: Double? = null,
    val unit: String = "",
    /** null = Általános (R22). */
    val storeId: String? = null,
    /** A kategória tárolt neve (R36), üres = nincs megadva. Megjelenítéshez: [category]. */
    val section: String = "",
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
    override val vv: Map<String, Long> = emptyMap(),
    override val alt: ShopItem? = null,
    override val res: Boolean = false,
) : Rec<ShopItem> {
    override fun meta(stamp: Stamp, vv: Map<String, Long>, alt: ShopItem?, res: Boolean) = copy(stamp = stamp, vv = vv, alt = alt, res = res)
    override fun content(): Any = copy(stamp = Stamp.ZERO, vv = emptyMap(), alt = null, res = false, boughtBy = null, boughtAt = 0, addedBy = null)

    val category: String get() = shopCategory(section)

    /** Megjeleníthető mennyiség: „2 kg”, „1,5 l”; régi tételnél a szöveges mennyiség. */
    val qtyText: String get() = amount?.let { Hu.amount(it, unit.ifBlank { DEFAULT_UNIT }) } ?: qty
}

/** A háztartás teljes, szinkronizált állapota. */
@Serializable
data class HomeData(
    val members: Map<String, Member> = emptyMap(),
    val tasks: Map<String, TaskDef> = emptyMap(),
    val completions: Map<String, Completion> = emptyMap(),
    val assignments: Map<String, Assignment> = emptyMap(),
    val shopping: Map<String, ShopItem> = emptyMap(),
    val stores: Map<String, Store> = emptyMap(),
    /** Receptkönyvtár (R38). Az 1.6.0 előtti verzió nem ismeri, ott kimarad. */
    val recipes: Map<String, Recipe> = emptyMap(),
    /** Leltár (R39). */
    val inventory: Map<String, InvItem> = emptyMap(),
    /** Heti menü napokra bontva, kulcs: a nap ISO dátuma (R40). */
    val menu: Map<String, MenuDay> = emptyMap(),
) {
    val liveMembers: List<Member> get() = members.values.filter { !it.deleted }.sortedBy { it.name.lowercase() }
    val liveTasks: List<TaskDef> get() = tasks.values.filter { !it.deleted }
    val liveShopping: List<ShopItem> get() = shopping.values.filter { !it.deleted }
    val liveStores: List<Store> get() = stores.values.filter { !it.deleted }.sortedWith(compareBy<Store>({ it.order }, { it.name.lowercase() }))

    val liveRecipes: List<Recipe> get() = recipes.values.filter { !it.deleted }.sortedWith(compareBy(byTitleHu) { it.name })
    val liveInventory: List<InvItem> get() = inventory.values.filter { !it.deleted }

    fun member(id: String?): Member? = id?.let { members[it] }?.takeIf { !it.deleted }
    fun recipe(id: String?): Recipe? = id?.let { recipes[it] }?.takeIf { !it.deleted }

    /** Az adott nap menüje (R40): a még meglévő receptek, a felvétel sorrendjében. */
    fun menuOn(day: LocalDate): List<Recipe> = menu[day.toString()]?.takeIf { !it.deleted }?.recipeIds.orEmpty().mapNotNull { recipe(it) }
    fun store(id: String?): Store? = id?.let { stores[it] }?.takeIf { !it.deleted }

    /** Ugyanabban az üzletben ugyanaz a név ugyanazt a tételt jelenti (R34). */
    fun shopKey(i: ShopItem): Pair<String?, String> = store(i.storeId)?.id to shopNameKey(i.name)

    /**
     * Az állandó lista (R34): minden felvett tétel, kipipálva is. A korábbi verziókban ugyanabból a tételből
     * több megvett példány is összegyűlhetett; ezekből csak a nyitott, ennek híján a legutóbbi látszik.
     */
    val shopList: List<ShopItem>
        get() = liveShopping.groupBy { shopKey(it) }.values
            .flatMap { same -> same.filter { !it.bought }.ifEmpty { listOf(same.maxBy { it.stamp }) } }

    /** A választható kategóriák (R36): az alap kategóriák, majd a listán használt saját nevek ABC-ben. */
    val shopCategories: List<String>
        get() = ShopCategories + liveShopping.map { it.category }.filter { it.isNotBlank() && it !in ShopCategories }.distinct().sortedBy { it.lowercase() }

    /**
     * A Bevásárlás feladathoz tartozó nyitott tételek (R9): ha a feladathoz üzlet tartozik, csak annak a tételei,
     * különben (vagy ha az üzletet azóta törölték) a teljes lista.
     */
    fun openShopItems(storeId: String?): List<ShopItem> {
        val sid = store(storeId)?.id
        return liveShopping.filter { !it.bought && (sid == null || it.storeId == sid) }
    }

    fun maxStampTime(): Long = sequenceOf<Map<String, Rec<*>>>(members, tasks, completions, assignments, shopping, stores, recipes, inventory, menu)
        .flatMap { it.values.asSequence() }
        .maxOfOrNull { it.stamp.t } ?: 0L
}

/** Egy recept hozzávalója (R38); a mennyiség hiányozhat („só”). */
@Serializable
data class Ingredient(
    val name: String,
    val amount: Double? = null,
    val unit: String = "",
) {
    /** „2 kg krumpli”, „só”. */
    val text: String get() = listOfNotNull(amount?.let { Hu.amount(it, unit) }, name).joinToString(" ")
}

/** Recept a receptkönyvtárban (R38). */
@Serializable
data class Recipe(
    override val id: String,
    val name: String,
    val servings: Int = 4,
    val minutes: Int = 0,
    val ingredients: List<Ingredient> = emptyList(),
    val steps: String = "",
    /** Forrás, pl. egy weboldal címe. */
    val link: String = "",
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
    override val vv: Map<String, Long> = emptyMap(),
    override val alt: Recipe? = null,
    override val res: Boolean = false,
) : Rec<Recipe> {
    override fun meta(stamp: Stamp, vv: Map<String, Long>, alt: Recipe?, res: Boolean) = copy(stamp = stamp, vv = vv, alt = alt, res = res)
    override fun content(): Any = copy(stamp = Stamp.ZERO, vv = emptyMap(), alt = null, res = false)
}

/** A leltár alap helyei (R39); saját hely is megadható. */
val InvPlaces = listOf("Hűtő", "Fagyasztó", "Kamra", "Gyógyszerek", "Lenti vésztartalék", "Fenti vésztartalék")

/**
 * A leltár egy tétele (R39): mi van otthon, hol és mennyi. A 0 mennyiségű tétel a leltárban marad (elfogyott).
 * @param amount null = nincs megszámolva, csak „van”.
 * @param expires ISO dátum, lejárati / minőségmegőrzési idő; null = nincs megadva.
 */
@Serializable
data class InvItem(
    override val id: String,
    val name: String,
    val place: String = "",
    val amount: Double? = null,
    val unit: String = "",
    val expires: String? = null,
    val notes: String = "",
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
    override val vv: Map<String, Long> = emptyMap(),
    override val alt: InvItem? = null,
    override val res: Boolean = false,
) : Rec<InvItem> {
    override fun meta(stamp: Stamp, vv: Map<String, Long>, alt: InvItem?, res: Boolean) = copy(stamp = stamp, vv = vv, alt = alt, res = res)
    override fun content(): Any = copy(stamp = Stamp.ZERO, vv = emptyMap(), alt = null, res = false)

    /** Van-e belőle (meg nem számolt, vagy pozitív mennyiség). */
    val inStock: Boolean get() = amount == null || amount > 0

    val qtyText: String get() = amount?.let { Hu.amount(it, unit.ifBlank { DEFAULT_UNIT }) } ?: ""

    val expiryDate: LocalDate? get() = expires?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
}

/**
 * Egy nap menüje (R40). Azonosító: a nap ISO dátuma.
 * @param cooked a már elkészült receptek; ezek hozzávalói le lettek vonva a leltárból.
 */
@Serializable
data class MenuDay(
    override val id: String,
    val recipeIds: List<String> = emptyList(),
    val cooked: List<String> = emptyList(),
    override val stamp: Stamp = Stamp.ZERO,
    override val deleted: Boolean = false,
    override val vv: Map<String, Long> = emptyMap(),
    override val alt: MenuDay? = null,
    override val res: Boolean = false,
) : Rec<MenuDay> {
    override fun meta(stamp: Stamp, vv: Map<String, Long>, alt: MenuDay?, res: Boolean) = copy(stamp = stamp, vv = vv, alt = alt, res = res)
    override fun content(): Any = copy(stamp = Stamp.ZERO, vv = emptyMap(), alt = null, res = false)
}

fun occKey(taskId: String, dateKey: String) = "$taskId@$dateKey"

const val ANY_KEY = "any"

/** Az egyéni ismétlődés egysége (R27); a címke a „3 havonta”-féle alakhoz kell. */
enum class RepeatUnit(val label: String) {
    DAY("naponta"),
    WEEK("hetente"),
    MONTH("havonta"),
    YEAR("évente"),
}

/**
 * Egyéni ismétlődés (R27): minden N nap / hét / hónap / év, a kezdőnaptól számítva (az az első alkalom).
 * Nincs hozzá új típus: a meglévőkre képez (az év 12 hónap), így a régebbi verziók is ugyanazokat a napokat látják (R23).
 */
object CustomRepeat {
    const val MAX_INTERVAL = 365
    const val MAX_YEARS = 30

    fun of(n: Int, unit: RepeatUnit, start: LocalDate): Repeat {
        val s = start.toString()
        return when (unit) {
            RepeatUnit.DAY -> Repeat(RepeatType.EVERY_N_DAYS, s, interval = n.coerceIn(1, MAX_INTERVAL))
            RepeatUnit.WEEK -> Repeat(RepeatType.WEEKLY, s, interval = n.coerceIn(1, MAX_INTERVAL), days = listOf(start.dayOfWeek.value))
            RepeatUnit.MONTH -> Repeat(RepeatType.MONTHLY, s, interval = n.coerceIn(1, MAX_INTERVAL), dayOfMonth = start.dayOfMonth)
            RepeatUnit.YEAR -> Repeat(RepeatType.MONTHLY, s, interval = 12 * n.coerceIn(1, MAX_YEARS), dayOfMonth = start.dayOfMonth)
        }
    }

    /** Hány évente ismétlődik; null, ha nem évenkénti (havonta, 12 többszörösével). */
    fun yearsOf(r: Repeat): Int? =
        if (r.type == RepeatType.MONTHLY && r.interval >= 12 && r.interval % 12 == 0) r.interval / 12 else null
}
