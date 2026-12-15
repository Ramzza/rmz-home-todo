package hu.rmz.hometodo.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

private fun store(dev: String, t0: Long = 1_000): HomeStore {
    var t = t0
    return HomeStore(HomeData(), dev, persist = {}, now = { t++ })
}

private fun task(id: String, repeat: Repeat, minutes: Int = 10, who: String? = null, cat: Category = Category.CHORE) =
    TaskDef(id, id, cat, who, minutes, repeat)

/** R13: összefésülés. */
class MergeTest {
    @Test
    fun lastWriterWinsPerRecord() {
        val a = store("A")
        val b = store("B", t0 = 5_000)
        a.edit { put(task("t", Repeat(RepeatType.DAILY, "2026-01-01")).copy(title = "régi")) }
        b.mergeRemote(a.data.value)
        b.edit { put(b.data.value.tasks["t"]!!.copy(title = "új")) }
        a.mergeRemote(b.data.value)
        assertEquals("új", a.data.value.tasks["t"]!!.title)
    }

    @Test
    fun mergeIsCommutativeAssociativeIdempotent() {
        val a = store("A"); val b = store("B"); val c = store("C")
        a.edit { addMember("Anna", 1, id = "m1"); addShop("tej", 1.0) }
        b.edit { addMember("Béla", 2, id = "m2"); addShop("kenyér", 1.0) }
        c.edit { addMember("Anna2", 3, id = "m1") }
        val x = a.data.value; val y = b.data.value; val z = c.data.value
        assertEquals(x.merge(y), y.merge(x))
        assertEquals(x.merge(y).merge(z), x.merge(y.merge(z)))
        assertEquals(x.merge(y), x.merge(y).merge(y))
    }

    @Test
    fun deletionPropagatesAsTombstone() {
        val a = store("A"); val b = store("B", t0 = 10)
        a.edit { put(task("t", Repeat(RepeatType.ONCE, "2026-01-01"))) }
        b.mergeRemote(a.data.value)
        a.edit { deleteTask("t") }
        b.mergeRemote(a.data.value)
        assertTrue(b.data.value.tasks["t"]!!.deleted)
        assertTrue(b.data.value.liveTasks.isEmpty())
    }

    @Test
    fun clockNeverGoesBehindSeenRemoteStamps() {
        val a = store("A", t0 = 100)
        val remote = HomeData(members = mapOf("m" to Member("m", "X", 0, Stamp(1_000_000, "B"))))
        a.mergeRemote(remote)
        a.edit { updateMember("m", "Y", 0) }
        assertEquals("Y", a.data.value.members["m"]!!.name)
        assertTrue(a.data.value.members["m"]!!.stamp.t > 1_000_000)
    }

    @Test
    fun remoteMergeDoesNotTriggerLocalChangeListener() {
        val a = store("A")
        var calls = 0
        a.onLocalChange { calls++ }
        a.mergeRemote(HomeData(members = mapOf("m" to Member("m", "X", 0, Stamp(5, "B")))))
        assertEquals(0, calls)
        a.edit { addMember("Y", 0) }
        assertEquals(1, calls)
    }
}

/** R2–R5, R7, R9: ütemezés és összesítés. */
class PlannerTest {
    private val mon = LocalDate.of(2026, 11, 30) // hétfő

    private fun data(vararg tasks: TaskDef, members: List<Member> = emptyList()) =
        HomeData(tasks = tasks.associateBy { it.id }, members = members.associateBy { it.id })

    @Test
    fun recurrenceRules() {
        val start = mon.toString()
        fun days(r: Repeat) = (0L until 28).map { mon.plusDays(it) }.filter { Planner.occursOn(r, it) }.map { it.dayOfMonth }
        assertEquals(listOf(30), days(Repeat(RepeatType.ONCE, start)))
        assertEquals(28, days(Repeat(RepeatType.DAILY, start)).size)
        assertEquals(listOf(30, 3, 6, 9), days(Repeat(RepeatType.EVERY_N_DAYS, start, interval = 3)).take(4))
        assertEquals(listOf(30, 3, 7, 10, 14, 17, 21, 24), days(Repeat(RepeatType.WEEKLY, start, days = listOf(1, 4))))
        assertEquals(listOf(30, 3, 14, 17), days(Repeat(RepeatType.WEEKLY, start, interval = 2, days = listOf(1, 4))))
        assertEquals(emptyList<Int>(), days(Repeat(RepeatType.ANYTIME, start)))
        assertEquals(emptyList<Int>(), days(Repeat(RepeatType.WEEKLY_ANY, start)))
    }

    @Test
    fun monthlyClampsToMonthEnd() {
        val r = Repeat(RepeatType.MONTHLY, "2026-01-31", dayOfMonth = 31)
        assertTrue(Planner.occursOn(r, LocalDate.of(2026, 2, 28)))
        assertTrue(Planner.occursOn(r, LocalDate.of(2026, 4, 30)))
        assertFalse(Planner.occursOn(r, LocalDate.of(2026, 4, 29)))
        val q = Repeat(RepeatType.MONTHLY, "2026-01-05", interval = 3, dayOfMonth = 5)
        assertTrue(Planner.occursOn(q, LocalDate.of(2026, 4, 5)))
        assertFalse(Planner.occursOn(q, LocalDate.of(2026, 3, 5)))
    }

    @Test
    fun nothingBeforeStart() {
        assertFalse(Planner.occursOn(Repeat(RepeatType.DAILY, "2026-12-10"), LocalDate.of(2026, 12, 9)))
    }

    @Test
    fun weekFlexAppearsOncePerDueWeek() {
        val d = data(task("porszívó", Repeat(RepeatType.WEEKLY_ANY, mon.plusDays(2).toString(), interval = 2)))
        val occs = Planner.range(d, mon, mon.plusDays(27))
        assertEquals(listOf(mon, mon.plusWeeks(2)), occs.map { it.date })
        assertTrue(occs.all { it.kind == OccKind.WEEK })
    }

    @Test
    fun todayPlanContainsOverdueTodayWeekAndAnytime() {
        val d = data(
            task("lejárt", Repeat(RepeatType.ONCE, mon.minusDays(2).toString())),
            task("mai", Repeat(RepeatType.DAILY, mon.toString())),
            task("heti", Repeat(RepeatType.WEEKLY_ANY, mon.toString())),
            task("cél", Repeat(RepeatType.ANYTIME, mon.toString()), cat = Category.GOAL),
            task("holnapi", Repeat(RepeatType.ONCE, mon.plusDays(1).toString())),
        )
        val p = Planner.today(d, mon.plusDays(1), 0)
        assertEquals(listOf("lejárt"), p.overdue.map { it.task.title })
        assertEquals(listOf("holnapi", "mai"), p.today.map { it.task.title })
        assertEquals(listOf("heti"), p.thisWeek.map { it.task.title })
        assertEquals(listOf("cél"), p.anytime.map { it.task.title })
    }

    @Test
    fun overdueDisappearsWhenDone() {
        val s = store("A")
        s.edit { put(task("x", Repeat(RepeatType.ONCE, mon.toString()))) }
        val o = Planner.today(s.data.value, mon.plusDays(3), 0).overdue.single()
        s.edit { setDone(o, true, null) }
        assertTrue(Planner.today(s.data.value, mon.plusDays(3), 0).overdue.isEmpty())
    }

    @Test
    fun summaryPerMemberWithUnassignedBucket() {
        val ann = Member("a", "Anna", 0); val bel = Member("b", "Béla", 0)
        val s = store("A")
        s.edit {
            put(ann); put(bel)
            put(task("mosogatás", Repeat(RepeatType.DAILY, mon.toString()), 15, "a"))
            put(task("szemét", Repeat(RepeatType.WEEKLY, mon.toString(), days = listOf(1, 4)), 5, "b"))
            put(task("porszívó", Repeat(RepeatType.WEEKLY_ANY, mon.toString()), 40, null))
        }
        val occs = Planner.range(s.data.value, mon, mon.plusDays(6))
        s.edit { setDone(occs.first { it.task.title == "mosogatás" }, true, "a") }
        val loads = Planner.summarize(Planner.range(s.data.value, mon, mon.plusDays(6)), s.data.value.liveMembers)
        assertEquals(listOf("a", "b", null), loads.map { it.memberId })
        assertEquals(Load("a", 105, 15, 7, 1), loads[0])
        assertEquals(Load("b", 10, 0, 2, 0), loads[1])
        assertEquals(Load(null, 40, 0, 1, 0), loads[2])
        assertEquals(90, loads[0].remaining)
    }

    @Test
    fun reassignOneOccurrenceOnly() {
        val s = store("A")
        s.edit { put(Member("a", "Anna", 0)); put(Member("b", "Béla", 0)); put(task("főzés", Repeat(RepeatType.DAILY, mon.toString()), 60, "a")) }
        val tue = Planner.dated(s.data.value, mon.plusDays(1), mon.plusDays(1)).single()
        s.edit { assign(tue, "b") }
        val week = Planner.range(s.data.value, mon, mon.plusDays(6))
        assertEquals(listOf("a", "b", "a", "a", "a", "a", "a"), week.map { it.assigneeId })
        // visszaállítás az alapra törli a felülírást
        s.edit { assign(week[1], "a") }
        assertFalse(Planner.range(s.data.value, mon, mon.plusDays(6))[1].reassigned)
    }

    @Test
    fun autoDistributeBalancesLoad() {
        val s = store("A")
        s.edit {
            put(Member("a", "Anna", 0)); put(Member("b", "Béla", 0))
            put(task("A-fix", Repeat(RepeatType.ONCE, mon.toString()), 60, "a"))
            put(task("x1", Repeat(RepeatType.ONCE, mon.toString()), 50))
            put(task("x2", Repeat(RepeatType.ONCE, mon.toString()), 30))
            put(task("x3", Repeat(RepeatType.ONCE, mon.toString()), 20))
            put(task("múlt", Repeat(RepeatType.ONCE, mon.minusDays(1).toString()), 20))
        }
        val occs = Planner.range(s.data.value, mon.minusDays(1), mon.plusDays(5))
        val plan = Planner.autoDistribute(occs, s.data.value.liveMembers, mon)
        assertEquals(mapOf("x1" to "b", "x2" to "b", "x3" to "a"), plan.associate { it.first.task.title to it.second })
    }

    @Test
    fun nextShoppingTrip() {
        val d = data(
            task("nagybevásárlás", Repeat(RepeatType.WEEKLY, mon.toString(), days = listOf(6)), 60, cat = Category.SHOPPING),
            task("mosás", Repeat(RepeatType.DAILY, mon.toString())),
        )
        val n = Planner.nextShopping(d, mon)!!
        assertEquals(mon.plusDays(5), n.date)
    }
}

/** R1, R6, R8: műveletek és formázás. */
class StoreAndFormatTest {
    @Test
    fun toggleRecordsWhoAndUndo() {
        val s = store("A")
        s.edit { put(task("t", Repeat(RepeatType.DAILY, "2026-12-01"))) }
        val o = Planner.dated(s.data.value, LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 2)).single()
        s.edit { toggle(o, "anna") }
        val done = Planner.occ(s.data.value, o.task, o.kind, o.date)
        assertTrue(done.done); assertEquals("anna", done.doneBy)
        s.edit { toggle(done, "anna") }
        val undone = Planner.occ(s.data.value, o.task, o.kind, o.date)
        assertFalse(undone.done); assertNull(undone.doneBy)
        // csak az adott nap alkalma változott
        assertFalse(Planner.occ(s.data.value, o.task, o.kind, o.date!!.plusDays(1)).done)
    }

    @Test
    fun shoppingAddDedupesAndSuggests() {
        val s = store("A")
        s.edit { addShop("Tej", 1.0); addShop("tej", 2.0, "l"); addShop("kenyér", 1.0) }
        assertEquals(2, s.data.value.liveShopping.size)
        val tej = s.data.value.liveShopping.first { it.name == "Tej" }
        assertEquals("2 l", tej.qtyText)
        assertEquals("2 l", tej.qty) // a régebbi verziójú telefon ezt látja
        assertTrue(s.data.value.shopSuggestions("te").isEmpty()) // még a venni valók között van
        s.edit { setBought(tej.id, true, "b") }
        assertTrue(s.data.value.shopSuggestions("").isEmpty())
        val sugg = s.data.value.shopSuggestions("te").single()
        assertEquals(Triple("Tej", 2.0, "l"), Triple(sugg.name, sugg.amount, sugg.unit))
    }

    /** R21: a mennyiség kötelező szám, a mértékegység alapból darab. */
    @Test
    fun shoppingQuantityIsMandatoryNumberWithDefaultUnit() {
        val s = store("A")
        s.edit {
            assertNull(addShop("tej", 0.0))
            assertNull(addShop("tej", -1.0))
            assertNull(addShop("tej", Double.NaN))
            assertNull(addShop("  ", 1.0))
        }
        assertTrue(s.data.value.liveShopping.isEmpty())
        s.edit { addShop("tojás", 10.0) }
        val i = s.data.value.liveShopping.single()
        assertEquals(DEFAULT_UNIT, i.unit)
        assertEquals("10 db", i.qtyText)
    }

    /** R22: üzletek; ugyanaz a tétel két üzletben külön sor; üzlet törlésekor Általánosba kerül. */
    @Test
    fun shoppingStores() {
        val s = store("A")
        s.seedDefaults()
        assertEquals(listOf("Emag", "Lidl", "DM", "Penny", "Piac", "Kávé"), s.data.value.liveStores.map { it.name })
        val lidl = s.data.value.liveStores.first { it.name == "Lidl" }.id
        val piac = s.data.value.liveStores.first { it.name == "Piac" }.id
        s.edit { addShop("alma", 2.0, "kg", lidl); addShop("alma", 1.0, "kg", piac); addShop("só", 1.0, storeId = "nincs-ilyen") }
        val d = s.data.value
        assertEquals(3, d.liveShopping.size)
        assertNull(d.liveShopping.single { it.name == "só" }.storeId)
        var drogeria: String? = null
        s.edit { drogeria = addStore("Rossmann"); addShop("fogkrém", 1.0, storeId = drogeria) }
        assertEquals("Rossmann", s.data.value.liveStores.last().name)
        s.edit { deleteStore(lidl) }
        assertNull(s.data.value.liveShopping.single { it.name == "alma" && it.amount == 2.0 }.storeId)
        assertFalse(s.data.value.liveStores.any { it.name == "Lidl" })
    }

    @Test
    fun seedingTwoPhonesGivesSameStoresAndNoConflict() {
        val a = store("A"); val b = store("B")
        a.seedDefaults(); b.seedDefaults()
        a.edit { renameStore("store-6", "Kávézó") }
        b.mergeRemote(a.data.value); a.mergeRemote(b.data.value)
        assertEquals(a.data.value, b.data.value)
        assertEquals("Kávézó", b.data.value.stores["store-6"]!!.name)
        assertTrue(a.data.value.conflicts().isEmpty())
    }

    /** R17: másolás. */
    @Test
    fun copyTaskCreatesIndependentTask() {
        val s = store("A")
        s.edit { put(task("t", Repeat(RepeatType.ONCE, "2026-12-01"), 30, "a").copy(priority = 1, notes = "x")) }
        val o = Planner.dated(s.data.value, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1)).single()
        s.edit { setDone(o, true, "a") }
        var id: String? = null
        s.edit { id = copyTask("t") }
        val copy = s.data.value.tasks[id]!!
        assertEquals(listOf("t", "a", 30, 1, "x"), listOf(copy.title, copy.assigneeId, copy.minutes, copy.priority, copy.notes))
        assertFalse(Planner.occ(s.data.value, copy, OccKind.DATED, LocalDate.of(2026, 12, 1)).done)
        s.edit { put(copy.copy(title = "másolat")) }
        assertEquals("t", s.data.value.tasks["t"]!!.title)
    }

    @Test
    fun parseShopInput() {
        assertEquals(Triple("alma", 2.0, "kg"), Hu.parseShopInput("2 kg alma"))
        assertEquals(Triple("tej", 1.5, "l"), Hu.parseShopInput("1,5 l tej"))
        assertEquals(Triple("zsemle", 3.0, null), Hu.parseShopInput("3 zsemle"))
        assertEquals(Triple("tej", null, null), Hu.parseShopInput("tej"))
        assertEquals("1,5 kg", Hu.amount(1.5, "kg"))
        assertEquals("2 db", Hu.amount(2.0, "db"))
        assertEquals(0.25, Hu.parseAmount("0,25")!!, 1e-9)
        assertNull(Hu.parseAmount("0"))
        assertNull(Hu.parseAmount("abc"))
    }

    @Test
    fun parseQuantity() {
        assertEquals("2 kg" to "alma", Hu.parseShop("2 kg alma"))
        assertEquals("1,5 l" to "tej", Hu.parseShop(" 1,5 l   tej "))
        assertEquals("3" to "zsemle", Hu.parseShop("3 zsemle"))
        assertEquals("" to "tej", Hu.parseShop("tej"))
    }

    @Test
    fun hungarianTexts() {
        assertEquals("Hetente: H, Cs", Hu.repeat(Repeat(RepeatType.WEEKLY, "2026-12-01", days = listOf(4, 1))))
        assertEquals("2 hetente egyszer", Hu.repeat(Repeat(RepeatType.WEEKLY_ANY, "2026-12-01", interval = 2)))
        assertEquals("1 ó 30 p", Hu.minutes(90))
        assertEquals("december 4., péntek", Hu.long(LocalDate.of(2026, 12, 4)))
        assertEquals("2026. dec. 1–7.", Hu.range(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7)))
    }
}
