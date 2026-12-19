package hu.rmz.hometodo.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.text.Collator
import java.util.Locale
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class OccKind { DATED, WEEK, ANYTIME }

/** Egy feladat egy konkrét alkalma. */
data class Occ(
    val task: TaskDef,
    val key: String,
    val kind: OccKind,
    /** DATED: a nap; WEEK: a hét hétfője; ANYTIME: null. */
    val date: LocalDate?,
    val assigneeId: String?,
    val done: Boolean,
    val doneBy: String?,
    val doneAt: Long,
    val reassigned: Boolean,
    val overdue: Boolean = false,
    /** Ez az alkalom kimarad (R24); nem számít a terhelésbe. */
    val skipped: Boolean = false,
) {
    val minutes: Int get() = task.minutes

    /** Kész vagy kihagyva: nincs vele több teendő. */
    val closed: Boolean get() = done || skipped
}

/** Az automatikus tervezés egy javaslata (R37): az egyszeri teendő [from] napról [to] napra, [assigneeId] felelőssel. */
data class PlanMove(val taskId: String, val title: String, val from: LocalDate, val to: LocalDate, val assigneeId: String, val minutes: Int)

/** Egy személy (vagy memberId == null esetén „Bárki”) terhelése (R5). */
data class Load(
    val memberId: String?,
    val total: Int,
    val done: Int,
    val count: Int,
    val doneCount: Int,
) {
    val remaining: Int get() = total - done
    val remainingCount: Int get() = count - doneCount
}

data class TodayPlan(
    val overdue: List<Occ>,
    val today: List<Occ>,
    val thisWeek: List<Occ>,
    val anytime: List<Occ>,
) {
    /** A mai összesítésbe a lejárt és a mai alkalmak számítanak. */
    val forSummary: List<Occ> get() = overdue + today
    val all: List<Occ> get() = overdue + today + thisWeek + anytime
}

fun LocalDate.monday(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

object Planner {

    fun startDate(r: Repeat): LocalDate = runCatching { LocalDate.parse(r.start) }.getOrElse { LocalDate.of(2000, 1, 1) }

    /** Van-e a szabálynak dátumhoz kötött alkalma az adott napon (R2). */
    fun occursOn(r: Repeat, date: LocalDate): Boolean {
        val start = startDate(r)
        if (date < start) return false
        val n = r.interval.coerceAtLeast(1).toLong()
        return when (r.type) {
            RepeatType.ONCE -> date == start
            RepeatType.ANYTIME, RepeatType.WEEKLY_ANY -> false
            RepeatType.DAILY -> true
            RepeatType.EVERY_N_DAYS -> ChronoUnit.DAYS.between(start, date) % n == 0L
            RepeatType.WEEKLY -> {
                val days = r.days.ifEmpty { listOf(start.dayOfWeek.value) }
                date.dayOfWeek.value in days &&
                    ChronoUnit.WEEKS.between(start.monday(), date.monday()) % n == 0L
            }
            RepeatType.MONTHLY -> {
                val months = ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(date))
                months % n == 0L && date.dayOfMonth == r.dayOfMonth.coerceIn(1, 31).coerceAtMost(date.lengthOfMonth())
            }
        }
    }

    /** Heti 1× szabálynál esedékes-e az adott (hétfővel kezdődő) hét. */
    fun dueInWeek(r: Repeat, weekStart: LocalDate): Boolean {
        if (r.type != RepeatType.WEEKLY_ANY) return false
        val first = startDate(r).monday()
        if (weekStart < first) return false
        return ChronoUnit.WEEKS.between(first, weekStart) % r.interval.coerceAtLeast(1) == 0L
    }

    fun occ(data: HomeData, task: TaskDef, kind: OccKind, date: LocalDate?, overdue: Boolean = false): Occ {
        val key = occKey(task.id, date?.toString() ?: ANY_KEY)
        val c = data.completions[key]?.takeIf { !it.deleted }
        val a = data.assignments[key]?.takeIf { !it.deleted }
        val rawAssignee = if (a != null) a.assigneeId else task.assigneeId
        return Occ(
            task = task,
            key = key,
            kind = kind,
            date = date,
            assigneeId = data.member(rawAssignee)?.id,
            done = c?.done == true,
            doneBy = c?.takeIf { it.done }?.byId,
            doneAt = c?.takeIf { it.done }?.at ?: 0,
            reassigned = a != null,
            overdue = overdue,
            skipped = c != null && !c.done && c.skipped && task.repeat.type.recurring,
        )
    }

    /** Dátumhoz kötött alkalmak [from, to] között (mindkét vég benne van). */
    fun dated(data: HomeData, from: LocalDate, to: LocalDate): List<Occ> {
        val tasks = data.liveTasks
        val out = ArrayList<Occ>()
        var d = from
        while (d <= to) {
            for (t in tasks) if (occursOn(t.repeat, d)) out += occ(data, t, OccKind.DATED, d)
            d = d.plusDays(1)
        }
        return out
    }

    /** „Heti 1×” alkalmak az adott hétre. */
    fun weekFlex(data: HomeData, weekStart: LocalDate): List<Occ> =
        data.liveTasks.filter { dueInWeek(it.repeat, weekStart) }.map { occ(data, it, OccKind.WEEK, weekStart) }

    /** Minden alkalom egy időszakban: a dátumhoz kötöttek, és az érintett hetek heti 1× teendői. */
    fun range(data: HomeData, from: LocalDate, to: LocalDate): List<Occ> {
        val out = ArrayList(dated(data, from, to))
        var w = from.monday()
        while (w <= to) {
            out += weekFlex(data, w)
            w = w.plusWeeks(1)
        }
        return out
    }

    /** A „Ma” nézet tartalma (R3). */
    fun today(data: HomeData, today: LocalDate, startOfTodayMillis: Long): TodayPlan =
        day(data, today, today, startOfTodayMillis, Long.MAX_VALUE)

    /**
     * Egy tetszőleges nap terve a „Ma” fülön (R28): a nap alkalmai, a hét „heti 1×” teendői és a határidő nélküliek.
     * Lejárt teendő csak a mai napon látszik. A határidő nélküliek közül az elvégzettek csak azon a napon,
     * amikor elvégezték ([dayStartMillis], [dayEndMillis] között).
     */
    fun day(data: HomeData, day: LocalDate, today: LocalDate, dayStartMillis: Long, dayEndMillis: Long): TodayPlan {
        val overdue = if (day != today) emptyList() else data.liveTasks
            .filter { it.repeat.type == RepeatType.ONCE && startDate(it.repeat) < today }
            .map { occ(data, it, OccKind.DATED, startDate(it.repeat), overdue = true) }
            .filter { !it.done }
        val anytime = data.liveTasks
            .filter { it.repeat.type == RepeatType.ANYTIME }
            .map { occ(data, it, OccKind.ANYTIME, null) }
            .filter { !it.done || (it.doneAt >= dayStartMillis && it.doneAt < dayEndMillis) }
        return TodayPlan(
            overdue = sortOccs(overdue, data),
            today = sortOccs(dated(data, day, day), data),
            thisWeek = sortOccs(weekFlex(data, day.monday()), data),
            anytime = sortOccs(anytime, data),
        )
    }

    /**
     * Alkalmak rendezése a választott szempont szerint (R41); a lezártak mindig a végén. Egyezésnél a fontosabb,
     * majd a rövidebb, majd a korábbi van elöl, utána a felelős és a cím dönt.
     */
    fun sortOccs(list: List<Occ>, data: HomeData, sort: OccSort = OccSort.PRIORITY): List<Occ> {
        val first: (Occ) -> Int = when (sort) {
            OccSort.PRIORITY -> { o -> o.task.prio }
            OccSort.DURATION -> { o -> o.minutes }
            OccSort.CATEGORY -> { o -> Category.selectable.indexOf(o.task.category.shown) }
        }
        return list.sortedWith(
            compareBy<Occ>(
                { it.closed }, first, { it.task.prio }, { it.minutes }, { it.date },
                { data.member(it.assigneeId)?.name?.lowercase() ?: "￿" }, { it.task.title.lowercase() },
            ),
        )
    }

    /**
     * Alkalmak a választott csoportokban és sorrendben (R41); üres csoport nincs, csoportosítás nélkül a csoport cím nélküli.
     * Az elvégzett és kihagyott alkalmak nem a saját csoportjukban, hanem együtt, minden csoport után vannak.
     */
    fun groupOccs(list: List<Occ>, data: HomeData, group: OccGroup, sort: OccSort): List<OccBlock> {
        val (closed, sorted) = sortOccs(list, data, sort).partition { it.closed }
        fun <K> by(keys: List<K>, title: (K) -> String, key: (Occ) -> K): List<OccBlock> {
            val map = sorted.groupBy(key)
            return keys.mapNotNull { k -> map[k]?.let { OccBlock(title(k), it) } }
        }
        val open = when (group) {
            OccGroup.NONE -> if (sorted.isEmpty()) emptyList() else listOf(OccBlock(null, sorted))
            OccGroup.CATEGORY -> by(Category.selectable, { "${it.emoji} ${it.label}" }) { it.task.category.shown }
            OccGroup.PRIORITY -> by((PRIORITY_HIGHEST..PRIORITY_LOWEST).toList(), { "$it. prioritás" }) { it.task.prio }
            OccGroup.DURATION -> by(DurationBand.entries, { it.label }) { DurationBand.of(it.minutes) }
        }
        return if (closed.isEmpty()) open else open + OccBlock(DONE_TITLE, closed)
    }

    /** Az elvégzett (és kihagyott) alkalmak részének címe. */
    const val DONE_TITLE = "✓ Elvégezve"

    /** Személyenkénti összesítés; az utolsó elem a „Bárki” vödör (R5). A kihagyott alkalmak nem számítanak (R24). */
    fun summarize(occs: List<Occ>, members: List<Member>): List<Load> {
        val ids: List<String?> = members.map { it.id } + listOf(null)
        return ids.map { id ->
            val mine = occs.filter { it.assigneeId == id && !it.skipped }
            Load(
                memberId = id,
                total = mine.sumOf { it.minutes },
                done = mine.filter { it.done }.sumOf { it.minutes },
                count = mine.size,
                doneCount = mine.count { it.done },
            )
        }
    }

    /**
     * Javaslat a kiosztatlan, még nem kész (és nem múltbeli) alkalmak elosztására (R7):
     * a leghosszabbtól haladva mindig a legkevésbé terhelt személy kapja.
     * @param carry a múltbeli többletmunka személyenként percben (R20, lásd [Stats.carry]); aki többet dolgozott, kevesebbet kap.
     */
    fun autoDistribute(occs: List<Occ>, members: List<Member>, today: LocalDate, carry: Map<String, Int> = emptyMap()): List<Pair<Occ, String>> {
        if (members.isEmpty()) return emptyList()
        val load = LinkedHashMap<String, Int>()
        members.forEach { m -> load[m.id] = occs.filter { it.assigneeId == m.id && !it.skipped }.sumOf { it.minutes } + (carry[m.id] ?: 0) }
        val todo = occs
            .filter { it.assigneeId == null && !it.closed }
            .filter { it.kind != OccKind.DATED || it.date == null || it.date >= today }
            .sortedWith(compareByDescending<Occ> { it.minutes }.thenBy { it.task.prio }.thenBy { it.date }.thenBy { it.task.title })
        return todo.map { o ->
            val who = load.minByOrNull { it.value }!!.key
            load[who] = load[who]!! + o.minutes
            o to who
        }
    }

    /** Az alapértelmezett napi keret személyenként percben (R37). */
    const val DEFAULT_DAILY_CAP = 180

    /**
     * Automatikus tervezés (R37): az ismétlődő teendők a helyükön maradnak, a [from]–[to] napokra eső, még nem kész
     * egyszeri teendők pedig úgy tolódnak későbbre, hogy senkinek ne legyen egy napon [cap] percnél több teendője.
     * Ha utána egy napon marad szabad keret, a későbbi egyszeri teendők közül kerül oda előre, amennyi belefér.
     *
     * - A nap terhelésébe a személyre szóló, nem kihagyott dátumhoz kötött alkalmak számítanak (az elvégzettek is);
     *   a kiosztatlan ismétlődők és a „heti 1×” teendők nem.
     * - Napon belül a fontosabb (prioritás), majd a régebbi határidejű, majd a hosszabb teendő marad elöl.
     * - A [to] utáni napokra is tolódhat, és onnan is előrehozható teendő, legfeljebb [horizonDays] napról.
     * - Előre csak az kerül, ami a szabad keretbe teljesen belefér (a nap saját teendőit nem szorítja ki), ugyanebben a
     *   fontossági sorrendben; a becsült idő nélküli teendő marad a napján, mert nem lehet tudni, belefér-e.
     * - A kiosztatlan („Bárki”) egyszeri teendőt annak adja, akinek azon a napon belefér (a kevésbé terhelt elöl).
     * - Ha a teendő egymagában is hosszabb a keretnél, az első olyan napra kerül, amikor a felelősének még nincs teendője.
     * @return csak a változások (új nap vagy új felelős).
     */
    fun autoPlan(data: HomeData, from: LocalDate, to: LocalDate, cap: Int, today: LocalDate, horizonDays: Long = 60): List<PlanMove> {
        val members = data.liveMembers.map { it.id }
        if (members.isEmpty() || cap <= 0) return emptyList()
        val start = maxOf(from, today)
        if (to < start) return emptyList()
        val open = data.liveTasks
            .filter { it.repeat.type == RepeatType.ONCE && startDate(it.repeat) <= to.plusDays(horizonDays) }
            .map { occ(data, it, OccKind.DATED, startDate(it.repeat)) }
            .filter { !it.done && it.date!! >= start }
            .sortedWith(
                compareBy<Occ>({ it.task.prio }, { it.task.carriedFrom ?: it.date.toString() }, { -it.minutes }, { it.task.title.lowercase() }, { it.task.id }),
            )
        if (open.isEmpty()) return emptyList()
        val candidates = open.filter { it.date!! <= to }
        val moving = candidates.map { it.task.id }.toSet()
        val load = HashMap<Pair<String, LocalDate>, Int>()
        val counted = HashSet<LocalDate>()
        fun loadOf(m: String, d: LocalDate): Int {
            if (counted.add(d)) {
                for (o in dated(data, d, d)) {
                    if (o.skipped || o.task.id in moving || o.assigneeId == null) continue
                    load.merge(o.assigneeId to d, o.minutes, Int::plus)
                }
            }
            return load[m to d] ?: 0
        }
        /** Hová és kihez kerül a teendő; ami nincs benne, az a helyén marad. */
        val placed = HashMap<String, Pair<LocalDate, String>>()
        // 1. Ami nem fér bele a napjába, későbbre tolódik.
        for (o in candidates) {
            val orig = o.date!!
            val who = o.assigneeId
            var d = orig
            var pick: String? = null
            val last = maxOf(to, orig).plusDays(horizonDays)
            while (d <= last) {
                val options = (if (who != null) listOf(who) else members).sortedBy { loadOf(it, d) }
                pick = options.firstOrNull { loadOf(it, d) + o.minutes <= cap || loadOf(it, d) == 0 }
                if (pick != null) break
                d = d.plusDays(1)
            }
            if (pick == null) continue // a horizonton belül sehol nem fér el: marad
            load.merge(pick to d, o.minutes, Int::plus)
            placed[o.task.id] = d to pick
        }
        // 2. A szabadon maradt keretbe későbbi teendők jönnek előre; a napok sorrendjében, mert az előrehozás a későbbi napon helyet szabadít fel.
        var day = start
        while (day <= to) {
            for (o in open) {
                val at = placed[o.task.id]
                val current = at?.first ?: o.date!!
                if (current <= day || o.minutes <= 0) continue
                val options = (if (o.assigneeId != null) listOf(o.assigneeId) else members).sortedBy { loadOf(it, day) }
                val pick = options.firstOrNull { loadOf(it, day) + o.minutes <= cap } ?: continue
                val old = at?.second ?: o.assigneeId
                if (old != null) {
                    loadOf(old, current) // a régi nap terhelése legyen meg, mielőtt csökken
                    load.merge(old to current, -o.minutes, Int::plus)
                }
                load.merge(pick to day, o.minutes, Int::plus)
                placed[o.task.id] = day to pick
            }
            day = day.plusDays(1)
        }
        val out = open.mapNotNull { o ->
            val (d, who) = placed[o.task.id] ?: return@mapNotNull null
            if (d == o.date && who == o.assigneeId) null else PlanMove(o.task.id, o.task.title, o.date!!, d, who, o.minutes)
        }
        return out.sortedWith(compareBy({ it.to }, { it.title.lowercase() }))
    }

    /** A következő bevásárlás alkalom a megadott naptól 14 napon belül (R9). */
    fun nextShopping(data: HomeData, from: LocalDate): Occ? =
        range(data, from, from.plusDays(13))
            .filter { it.task.category == Category.SHOPPING && !it.closed }
            .minWithOrNull(compareBy<Occ> { if (it.kind == OccKind.WEEK) maxOf(it.date!!, from) else it.date }.thenBy { it.task.title })


    /** Ennyi napra előre kell keresni, hogy a következő alkalom akkor is meglegyen, ha a mostani már kész (ritka, pl. 3 évente ismétlődő feladatnál is, R27). */
    fun horizon(r: Repeat): Long {
        val n = r.interval.coerceAtLeast(1).toLong()
        val span = when (r.type) {
            RepeatType.EVERY_N_DAYS -> n
            RepeatType.WEEKLY, RepeatType.WEEKLY_ANY -> 7 * n
            RepeatType.MONTHLY -> 31 * n
            else -> 0
        }
        return maxOf(800L, 2 * span + 31)
    }

    /**
     * A feladat határideje a [today] naptól nézve (R25): egyszerinél a megadott nap (lejártnál a múltbeli is),
     * ismétlődőnél a következő nem kész és nem kihagyott alkalom napja, heti 1×-nél annak a hétnek a vasárnapja.
     * Határidő nélküli (bármikor) feladatnál, vagy ha [horizonDays] napon belül nincs alkalom, null.
     */
    fun nextDue(data: HomeData, task: TaskDef, today: LocalDate, horizonDays: Long = horizon(task.repeat)): LocalDate? {
        val r = task.repeat
        return when (r.type) {
            RepeatType.ANYTIME -> null
            RepeatType.ONCE -> startDate(r)
            RepeatType.WEEKLY_ANY -> {
                var w = today.monday()
                val end = today.plusDays(horizonDays)
                while (w <= end) {
                    if (dueInWeek(r, w) && !occ(data, task, OccKind.WEEK, w).closed) return w.plusDays(6)
                    w = w.plusWeeks(1)
                }
                null
            }
            else -> {
                var d = maxOf(today, startDate(r))
                val end = today.plusDays(horizonDays)
                while (d <= end) {
                    if (occursOn(r, d) && !occ(data, task, OccKind.DATED, d).closed) return d
                    d = d.plusDays(1)
                }
                null
            }
        }
    }
}

/**
 * A feladatlista rendezése (R25). Az 1.4.0-tól nincs ABC szerinti rendezés: a régi beállítás
 * („ALPHA”) ismeretlen értékként prioritás szerintire áll vissza.
 */
enum class TaskSort(val label: String) {
    PRIORITY("Prioritás"),
    DUE("Határidő"),
}

/** A napi és heti nézet csoportosítása (R41). */
enum class OccGroup(val label: String) {
    CATEGORY("Kategória"),
    PRIORITY("Prioritás"),
    DURATION("Időtartam"),
    NONE("Nincs"),
}

/** A napi és heti nézet rendezése a csoportokon belül (R41). */
enum class OccSort(val label: String) {
    PRIORITY("Prioritás (fontos elöl)"),
    DURATION("Időtartam (rövid elöl)"),
    CATEGORY("Kategória"),
}

/** Az időtartam szerinti csoportok (R41). */
enum class DurationBand(val label: String) {
    SHORT("Legfeljebb 15 perc"),
    MEDIUM("16–30 perc"),
    LONG("31–60 perc"),
    HUGE("1 óránál hosszabb"),
    ;

    companion object {
        fun of(minutes: Int): DurationBand = when {
            minutes <= 15 -> SHORT
            minutes <= 30 -> MEDIUM
            minutes <= 60 -> LONG
            else -> HUGE
        }
    }
}

/** Egy csoport a napi / heti nézetben; [title] null, ha nincs csoportosítás. */
data class OccBlock(val title: String?, val occs: List<Occ>)

/** Magyar ábécé szerinti összehasonlítás (á az a után, cs a c után stb.), kis- és nagybetűtől függetlenül. */
private val huCollator: Collator = Collator.getInstance(Locale.forLanguageTag("hu-HU")).apply { strength = Collator.SECONDARY }
val byTitleHu: Comparator<String> = Comparator { a, b -> huCollator.compare(a.trim(), b.trim()) }

/**
 * Feladatok rendezése a választott szempont szerint.
 * - Prioritás: prioritás, majd cím ([onceByDate] esetén elöl a nap, mint az egyszeri teendők listájában eddig).
 * - Határidő: a legközelebbi határidő elöl, a határidő nélküliek a végén ([Planner.nextDue]).
 */
fun sortTasks(tasks: List<TaskDef>, sort: TaskSort, data: HomeData, today: LocalDate, onceByDate: Boolean = false): List<TaskDef> {
    val title = compareBy(byTitleHu) { t: TaskDef -> t.title }
    return when (sort) {
        TaskSort.PRIORITY ->
            if (onceByDate) tasks.sortedWith(compareBy<TaskDef>({ Planner.startDate(it.repeat) }, { it.prio }).then(title))
            else tasks.sortedWith(compareBy<TaskDef> { it.prio }.then(title))
        TaskSort.DUE -> {
            val due = tasks.associate { it.id to Planner.nextDue(data, it, today) }
            tasks.sortedWith(compareBy<TaskDef, LocalDate?>(nullsLast()) { due[it.id] }.thenBy { it.prio }.then(title))
        }
    }
}

/** A feladatlista gyakoriság szerinti csoportjai (R17); az egyszeriek külön, elöl. */
enum class FreqGroup(val label: String) {
    ONCE("Egyszeri teendők"),
    DAILY("Naponta"),
    EVERY_N_DAYS("Néhány naponta"),
    WEEKLY("Hetente, adott napokon"),
    WEEKLY_ANY("Hetente egyszer, bármikor"),
    MONTHLY("Havonta"),
    YEARLY("Évente vagy ritkábban"),
    ANYTIME("Bármikor / célok"),
    ;

    companion object {
        fun of(r: Repeat): FreqGroup = when (r.type) {
            RepeatType.DAILY -> DAILY
            RepeatType.EVERY_N_DAYS -> if (r.interval <= 1) DAILY else EVERY_N_DAYS
            RepeatType.WEEKLY -> WEEKLY
            RepeatType.WEEKLY_ANY -> WEEKLY_ANY
            RepeatType.MONTHLY -> if (CustomRepeat.yearsOf(r) != null) YEARLY else MONTHLY
            RepeatType.ANYTIME -> ANYTIME
            RepeatType.ONCE -> ONCE
        }
    }
}

/**
 * A feladatok gyakoriság szerint csoportosítva; csoporton belül a választott rendezéssel (R17, R25).
 * Alapból prioritás és cím szerint, az egyszeriek nap szerint.
 */
fun groupByFrequency(
    tasks: List<TaskDef>,
    sort: TaskSort = TaskSort.PRIORITY,
    data: HomeData = HomeData(),
    today: LocalDate = LocalDate.now(),
): Map<FreqGroup, List<TaskDef>> =
    FreqGroup.entries.associateWith { g ->
        sortTasks(tasks.filter { FreqGroup.of(it.repeat) == g }, sort, data, today, onceByDate = g == FreqGroup.ONCE)
    }.filterValues { it.isNotEmpty() }

/** Egy elvégzett alkalom a történetben (R20). */
data class DoneEntry(
    val key: String,
    val taskId: String,
    val title: String,
    val minutes: Int,
    val category: Category,
    val byId: String?,
    val at: Long,
    val day: LocalDate,
)

/** Egy személy (null = ismeretlen) teljesítménye egy időszakban. */
data class MemberStat(val memberId: String?, val count: Int, val minutes: Int)

/** Kimutatás az elvégzett teendőkről (R20). */
object Stats {
    /**
     * Minden elvégzett alkalom, a legutóbbi elöl. A cím és az idő az elvégzéskori pillanatkép;
     * régebbi (pillanatkép nélküli) bejegyzésnél a feladat jelenlegi adatai.
     */
    fun entries(data: HomeData, zone: ZoneId): List<DoneEntry> = data.completions.values
        .filter { it.done && !it.deleted && it.at > 0 }
        .map { c ->
            val t = data.tasks[c.taskId]
            DoneEntry(
                key = c.id,
                taskId = c.taskId,
                title = c.title ?: t?.title ?: "(törölt feladat)",
                minutes = c.minutes ?: t?.minutes ?: 0,
                category = c.category ?: t?.category ?: Category.OTHER,
                byId = c.byId,
                at = c.at,
                day = Instant.ofEpochMilli(c.at).atZone(zone).toLocalDate(),
            )
        }
        .sortedByDescending { it.at }

    /** [from, to] napok között (mindkét vég benne van) elvégzett alkalmak. */
    fun between(entries: List<DoneEntry>, from: LocalDate, to: LocalDate) = entries.filter { it.day >= from && it.day <= to }

    /** Személyenkénti összesítés: minden tag, utána az ismeretlen, ha van ilyen. */
    fun perMember(entries: List<DoneEntry>, members: List<Member>): List<MemberStat> {
        val ids = members.map { it.id }.toSet()
        val known = members.map { m -> entries.filter { it.byId == m.id }.let { MemberStat(m.id, it.size, it.sumOf { e -> e.minutes }) } }
        val other = entries.filter { it.byId == null || it.byId !in ids }
        return if (other.isEmpty()) known else known + MemberStat(null, other.size, other.sumOf { it.minutes })
    }

    /**
     * A [weekStart] előtti [weeks] lezárt hét többletmunkája személyenként percben: a legkevesebbet dolgozó 0,
     * a többiek annyi, amennyivel többet dolgoztak nála. Az automatikus elosztás ezzel egyensúlyoz.
     */
    fun carry(data: HomeData, members: List<Member>, weekStart: LocalDate, weeks: Int, zone: ZoneId): Map<String, Int> {
        if (weeks <= 0 || members.size < 2) return emptyMap()
        val past = between(entries(data, zone), weekStart.minusWeeks(weeks.toLong()), weekStart.minusDays(1))
        val per = members.associate { m -> m.id to past.filter { it.byId == m.id }.sumOf { it.minutes } }
        val min = per.values.minOrNull() ?: 0
        return per.mapValues { it.value - min }
    }
}
