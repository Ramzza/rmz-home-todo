package hu.rmz.hometodo.model

/**
 * Bevásárlólista betöltése táblázatból (R35), pl. egy Google Táblázat CSV exportjából.
 *
 * Az első sor a fejléc; az oszlopok sorrendje tetszőleges, csak a „tétel” kötelező:
 * `pipa, mennyiség, mértékegység, tétel, részleg, üzlet`. A pipa IGAZ/TRUE, ha megvan; pipa nélkül venni kell.
 */
object ShopCsv {
    /**
     * @param store üres = Általános.
     * @param amount null, ha a mennyiség hiányzik vagy nem szám („kis adag”); ilyenkor a [qty] a szöveg.
     */
    data class Row(
        val name: String,
        val store: String = "",
        val section: String = "",
        val needed: Boolean = true,
        val amount: Double? = null,
        val unit: String = "",
        val qty: String = "",
    )

    /** @param skipped a tételnév nélküli (de nem üres) sorok száma. */
    data class Parsed(val rows: List<Row>, val skipped: Int)

    private enum class Col(vararg val names: String) {
        DONE("pipa", "megvan"),
        QTY("mennyiseg"),
        UNIT("mertekegyseg", "egyseg"),
        NAME("tetel", "nev", "termek"),
        SECTION("reszleg", "kategoria"),
        STORE("uzlet", "bolt"),
    }

    private val ticked = setOf("true", "igaz", "igen", "x", "1", "✓")
    private val number = Regex("""^(\d+(?:[.,]\d+)?)\s*(\p{L}*)\.?$""")

    /** @throws IllegalArgumentException ha a fájl nem ilyen táblázat. */
    fun parse(text: String): Parsed {
        val src = text.removePrefix("﻿")
        require('�' !in src && '\u0000' !in src) { "A fájl nem UTF-8 kódolású CSV." }
        val header = src.lineSequence().firstOrNull().orEmpty()
        val records = split(src, if (header.count { it == ';' } > header.count { it == ',' }) ';' else ',')
        val titles = records.firstOrNull().orEmpty().map { Search.fold(it) }
        val cols = Col.entries.associateWith { c -> titles.indexOfFirst { it in c.names } }
        require(cols.getValue(Col.NAME) >= 0) {
            "A CSV első sorában legyen „tétel” oszlop (pipa, mennyiség, mértékegység, tétel, részleg, üzlet)."
        }
        val rows = ArrayList<Row>()
        var skipped = 0
        for (rec in records.drop(1)) {
            fun cell(c: Col) = rec.getOrNull(cols.getValue(c)).orEmpty().trim().replace(Regex("\\s+"), " ")
            val name = cell(Col.NAME)
            if (name.isEmpty()) {
                if (rec.any { it.isNotBlank() }) skipped++
                continue
            }
            val (amount, unit, qty) = quantity(cell(Col.QTY), cell(Col.UNIT))
            val section = cell(Col.SECTION)
            rows += Row(
                name, cell(Col.STORE), ShopSections.firstOrNull { shopNameKey(it) == shopNameKey(section) } ?: section,
                needed = cell(Col.DONE).lowercase() !in ticked, amount = amount, unit = unit, qty = qty,
            )
        }
        return Parsed(rows, skipped)
    }

    /** („1 cs”, „”) és („1”, „cs”) → 1 csomag; („kis adag”, „”) → csak szöveg; üres → nincs mennyiség. */
    private fun quantity(q: String, unitCell: String): Triple<Double?, String, String> {
        if (q.isEmpty()) return Triple(null, "", "")
        val m = number.matchEntire(q)
        val amount = m?.let { Hu.parseAmount(it.groupValues[1]) } ?: return Triple(null, "", "$q $unitCell".trim())
        val unit = Hu.unit(m.groupValues[2].ifEmpty { unitCell }).ifEmpty { DEFAULT_UNIT }
        return Triple(amount, unit, Hu.amount(amount, unit))
    }

    /** CSV rekordok: idézőjeles mezők („""” = idézőjel), bennük elválasztó és sortörés is lehet. */
    private fun split(s: String, sep: Char): List<List<String>> {
        val out = ArrayList<List<String>>()
        var rec = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { rec.add(cell.toString()); cell.clear() }
        fun endRecord() { endCell(); out.add(rec); rec = ArrayList() }
        while (i < s.length) {
            val c = s[i]
            when {
                quoted && c == '"' && s.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> cell.append(c)
                c == '"' && cell.isBlank() -> { cell.clear(); quoted = true }
                c == sep -> endCell()
                c == '\n' -> endRecord()
                c != '\r' -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || rec.isNotEmpty()) endRecord()
        return out
    }
}
