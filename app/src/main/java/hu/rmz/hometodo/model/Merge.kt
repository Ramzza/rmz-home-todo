package hu.rmz.hometodo.model

/**
 * Állapot-alapú CRDT összefésülés (R13): rekordonként a nagyobb [Stamp] nyer.
 * Kommutatív, asszociatív és idempotens, így a szinkron sorrendje és ismétlése mindegy.
 */
fun <T : Rec> mergeMaps(a: Map<String, T>, b: Map<String, T>): Map<String, T> {
    if (b.isEmpty()) return a
    if (a.isEmpty()) return b
    val out = HashMap(a)
    for ((k, v) in b) {
        val cur = out[k]
        if (cur == null || v.stamp > cur.stamp) out[k] = v
    }
    return out
}

fun HomeData.merge(other: HomeData): HomeData = HomeData(
    members = mergeMaps(members, other.members),
    tasks = mergeMaps(tasks, other.tasks),
    completions = mergeMaps(completions, other.completions),
    assignments = mergeMaps(assignments, other.assignments),
    shopping = mergeMaps(shopping, other.shopping),
)

/** Hibrid logikai óra: monoton nő, és sosem marad le a látott távoli időbélyegek mögött. */
class HybridClock(private val deviceId: String, private val now: () -> Long = System::currentTimeMillis) {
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
