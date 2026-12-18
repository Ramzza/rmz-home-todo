package hu.rmz.hometodo.model

/** A szinkronizált rekordok fajtái. */
enum class RecKind(val label: String) {
    TASK("Feladat"),
    SHOP("Bevásárlólista"),
    MEMBER("Tag"),
    ASSIGNMENT("Átosztás"),
    COMPLETION("Elvégzés"),
    STORE("Üzlet"),
    RECIPE("Recept"),
    INVENTORY("Leltár"),
    MENU("Menü"),
}

/** Egy feloldatlan ütközés (R19): a jelenleg érvényes és a másik telefonon készült verzió. */
data class Conflict(val kind: RecKind, val id: String, val current: Rec<*>, val other: Rec<*>)

/** Minden feloldatlan ütközés, a legutóbbi elöl. */
fun HomeData.conflicts(): List<Conflict> {
    val out = ArrayList<Conflict>()
    fun <T : Rec<T>> scan(kind: RecKind, map: Map<String, T>) {
        for (r in map.values) r.alt?.let { out += Conflict(kind, r.id, r, it) }
    }
    scan(RecKind.TASK, tasks)
    scan(RecKind.SHOP, shopping)
    scan(RecKind.MEMBER, members)
    scan(RecKind.ASSIGNMENT, assignments)
    scan(RecKind.COMPLETION, completions)
    scan(RecKind.STORE, stores)
    scan(RecKind.RECIPE, recipes)
    scan(RecKind.INVENTORY, inventory)
    scan(RecKind.MENU, menu)
    return out.sortedByDescending { maxOf(it.current.stamp, it.other.stamp) }
}
