package hu.rmz.hometodo.model

import java.time.LocalDate

/** Magyar dátum- és szövegformázás, locale-adatoktól függetlenül. */
object Hu {
    val dayShort = listOf("H", "K", "Sze", "Cs", "P", "Szo", "V")
    val dayLong = listOf("hétfő", "kedd", "szerda", "csütörtök", "péntek", "szombat", "vasárnap")
    private val monthShort = listOf("jan.", "febr.", "márc.", "ápr.", "máj.", "jún.", "júl.", "aug.", "szept.", "okt.", "nov.", "dec.")
    private val monthLong = listOf("január", "február", "március", "április", "május", "június", "július", "augusztus", "szeptember", "október", "november", "december")

    fun short(d: LocalDate) = "${monthShort[d.monthValue - 1]} ${d.dayOfMonth}."
    fun long(d: LocalDate) = "${monthLong[d.monthValue - 1]} ${d.dayOfMonth}., ${dayLong[d.dayOfWeek.value - 1]}"
    fun dayName(d: LocalDate) = dayLong[d.dayOfWeek.value - 1].replaceFirstChar { it.uppercase() }

    /** Relatív napnév: Ma, Holnap, Tegnap, egyébként a hét napja. */
    fun relDay(d: LocalDate, today: LocalDate): String = when (d) {
        today -> "Ma"
        today.plusDays(1) -> "Holnap"
        today.minusDays(1) -> "Tegnap"
        else -> dayName(d)
    }

    fun range(from: LocalDate, to: LocalDate): String =
        if (from.year == to.year && from.month == to.month) "${from.year}. ${monthShort[from.monthValue - 1]} ${from.dayOfMonth}–${to.dayOfMonth}."
        else "${short(from)} – ${short(to)}"

    fun minutes(m: Int): String = when {
        m < 60 -> "$m perc"
        m % 60 == 0 -> "${m / 60} óra"
        else -> "${m / 60} ó ${m % 60} p"
    }

    fun repeat(r: Repeat): String {
        val n = r.interval.coerceAtLeast(1)
        return when (r.type) {
            RepeatType.ONCE -> "Egyszeri · ${short(Planner.startDate(r))}"
            RepeatType.ANYTIME -> "Bármikor"
            RepeatType.DAILY -> "Naponta"
            RepeatType.EVERY_N_DAYS -> if (n == 1) "Naponta" else "$n naponta"
            RepeatType.WEEKLY -> {
                val days = r.days.ifEmpty { listOf(Planner.startDate(r).dayOfWeek.value) }.sorted().joinToString(", ") { dayShort[it - 1] }
                (if (n == 1) "Hetente: " else "$n hetente: ") + days
            }
            RepeatType.WEEKLY_ANY -> if (n == 1) "Hetente egyszer" else "$n hetente egyszer"
            RepeatType.MONTHLY -> {
                val years = CustomRepeat.yearsOf(r)
                if (years == null) (if (n == 1) "Havonta" else "$n havonta") + ", ${r.dayOfMonth}. napon"
                else {
                    val month = Planner.startDate(r).month
                    (if (years == 1) "Évente" else "$years évente") + ", ${monthShort[month.value - 1]} ${r.dayOfMonth.coerceIn(1, month.maxLength())}."
                }
            }
        }
    }

    /** „2” → „2 db”, 1.5 → „1,5 kg” (R21). */
    fun amount(a: Double, unit: String): String {
        val n = if (a == Math.floor(a) && a < 1e12) a.toLong().toString() else "%.3f".format(java.util.Locale.ROOT, a).trimEnd('0').trimEnd('.').replace('.', ',')
        return if (unit.isBlank()) n else "$n $unit"
    }

    /** Mennyiség szövegből: „1,5” → 1.5; érvénytelen vagy nem pozitív → null. */
    fun parseAmount(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && !it.isInfinite() }

    /** „2 kg alma” → (alma, 2.0, kg); „3 zsemle” → (zsemle, 3.0, null); „tej” → (tej, null, null). */
    fun parseShopInput(input: String): Triple<String, Double?, String?> {
        val (q, name) = parseShop(input)
        if (q.isEmpty()) return Triple(name, null, null)
        val m = Regex("""^(\d+(?:[.,]\d+)?)\s*(\p{L}*)\.?$""").matchEntire(q) ?: return Triple(name, null, null)
        return Triple(name, parseAmount(m.groupValues[1]), m.groupValues[2].takeIf { it.isNotEmpty() }?.let(::unit))
    }

    private val unitAliases = mapOf(
        "cs" to "csomag", "köt" to "kötés", "dbz" to "doboz", "darab" to "db", "liter" to "l", "tek" to "tekercs", "tekerék" to "tekercs",
    )

    /** Egységes mértékegység: „cs.” → „csomag”, „L” → „l”. */
    fun unit(s: String): String = s.trim().trimEnd('.').lowercase().let { unitAliases[it] ?: it }

    private val qtyRegex = Regex("""^(\d+(?:[.,]\d+)?\s*(?:kg|dkg|g|l|dl|ml|db|cs|csomag|doboz|üveg|tekercs|kötés|köt|szál|fej|gerezd)?\.?)\s+(.+)$""", RegexOption.IGNORE_CASE)

    /** „2 kg alma” → ("2 kg", "alma"); „tej” → ("", "tej") (R8). */
    fun parseShop(input: String): Pair<String, String> {
        val s = input.trim().replace(Regex("\\s+"), " ")
        val m = qtyRegex.matchEntire(s) ?: return "" to s
        return m.groupValues[1].trim() to m.groupValues[2].trim()
    }
}
