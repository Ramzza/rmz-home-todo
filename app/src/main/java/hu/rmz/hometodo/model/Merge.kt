package hu.rmz.hometodo.model

/** Két verzióvektor viszonya. */
enum class VvOrder { SAME, AFTER, BEFORE, CONCURRENT }

fun vvCompare(a: Map<String, Long>, b: Map<String, Long>): VvOrder {
    var aAhead = false
    var bAhead = false
    for (k in a.keys + b.keys) {
        val x = a[k] ?: 0
        val y = b[k] ?: 0
        if (x > y) aAhead = true
        if (y > x) bAhead = true
    }
    return when {
        aAhead && bAhead -> VvOrder.CONCURRENT
        aAhead -> VvOrder.AFTER
        bAhead -> VvOrder.BEFORE
        else -> VvOrder.SAME
    }
}

fun vvMax(a: Map<String, Long>, b: Map<String, Long>): Map<String, Long> =
    if (b.isEmpty()) a else if (a.isEmpty()) b else (a.keys + b.keys).associateWith { maxOf(a[it] ?: 0, b[it] ?: 0) }

/**
 * Egy rekord két verziójának összefésülése (R13, R19).
 *
 * - Ha az egyik verzió a másikra épül (verzióvektor), az újabb nyer.
 * - Ha egymástól függetlenül, ugyanarról az alapról módosították őket, és a tartalmuk eltér, az az ütközés:
 *   a későbbi lesz az érvényes, a másik [Rec.alt]-ként megmarad, amíg valaki fel nem oldja. Mivel az
 *   ütközéses verzió mindkettőnél újabb, a másik telefon is pontosan ugyanezt az ütközést kapja meg.
 * - Két egyidejű feloldás közül az számít, amelyik előbb készült.
 * - Régi (verzióvektor nélküli) adatnál a régi szabály: a későbbi időbélyeg nyer.
 *
 * Kommutatív és idempotens; két telefon között asszociatív is.
 */
fun <T : Rec<T>> mergeRec(x: T, y: T): T {
    if (x == y) return x
    val hi = if (x.stamp >= y.stamp) x else y
    val lo = if (hi === x) y else x
    if (x.vv.isEmpty() || y.vv.isEmpty()) return hi
    return when (vvCompare(x.vv, y.vv)) {
        VvOrder.AFTER -> x
        VvOrder.BEFORE -> y
        VvOrder.SAME -> hi.meta(alt = pickAlt(hi, hi.alt, lo.alt))
        VvOrder.CONCURRENT -> {
            val vv = vvMax(x.vv, y.vv)
            when {
                x.res && y.res -> lo.meta(vv = vv, alt = null, res = true)
                x.content() == y.content() -> hi.meta(vv = vv, alt = pickAlt(hi, hi.alt, lo.alt))
                else -> hi.meta(vv = vv, alt = lo.meta(alt = null), res = false)
            }
        }
    }
}

/** A megmaradó ütközéses verzió: a később készült; ha az egyezik a nyertessel, akkor nincs ütközés. */
private fun <T : Rec<T>> pickAlt(winner: T, a: T?, b: T?): T? {
    val alt = listOfNotNull(a, b).maxByOrNull { it.stamp } ?: return null
    return alt.takeIf { it.content() != winner.content() }
}

fun <T : Rec<T>> mergeMaps(a: Map<String, T>, b: Map<String, T>): Map<String, T> {
    if (b.isEmpty() || a === b) return a
    if (a.isEmpty()) return b
    val out = HashMap(a)
    for ((k, v) in b) {
        val cur = out[k]
        out[k] = if (cur == null) v else mergeRec(cur, v)
    }
    return out
}

fun HomeData.merge(other: HomeData): HomeData = HomeData(
    members = mergeMaps(members, other.members),
    tasks = mergeMaps(tasks, other.tasks),
    completions = mergeMaps(completions, other.completions),
    assignments = mergeMaps(assignments, other.assignments),
    shopping = mergeMaps(shopping, other.shopping),
    stores = mergeMaps(stores, other.stores),
    recipes = mergeMaps(recipes, other.recipes),
    inventory = mergeMaps(inventory, other.inventory),
    menu = mergeMaps(menu, other.menu),
)

/** Hibrid logikai óra: monoton nő, és sosem marad le a látott távoli időbélyegek mögött. */
class HybridClock(val deviceId: String, private val now: () -> Long = System::currentTimeMillis) {
    private var last = 0L

    @Synchronized
    fun next(): Stamp {
        val t = maxOf(now(), last + 1)
        last = t
        return Stamp(t, deviceId)
    }

    @Synchronized
    fun observe(t: Long) {
        if (t > last) last = t
    }
}
