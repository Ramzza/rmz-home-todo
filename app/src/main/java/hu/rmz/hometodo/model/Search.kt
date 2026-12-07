package hu.rmz.hometodo.model

import java.text.Normalizer

/** Keresés a listákban (R30): kis- és nagybetűtől, valamint ékezettől függetlenül („kave” → „Kávé”). */
object Search {
    private val marks = Regex("\\p{Mn}+")
    private val spaces = Regex("\\s+")

    fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "").replace(spaces, " ").trim()

    /** Igaz, ha a keresés minden szava szerepel valamelyik mezőben; üres keresésre mindig igaz. */
    fun matches(query: String, vararg fields: String?): Boolean {
        val words = fold(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val text = fields.filterNotNull().joinToString(" ") { fold(it) }
        return words.all { it in text }
    }

    /** A feladat címében, megjegyzésében vagy kategóriájában keres. */
    fun matches(query: String, t: TaskDef): Boolean = matches(query, t.title, t.notes, t.category.label)
}
