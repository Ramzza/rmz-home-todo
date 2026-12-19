package hu.rmz.hometodo.model

import hu.rmz.hometodo.data.LocalConfig
import hu.rmz.hometodo.data.json
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

private fun newPhone(dev: String = "A", t0: Long = 1_000L): HomeStore {
    var t = t0
    return HomeStore(HomeData(), dev, persist = {}, now = { t++ })
}

private val tue = LocalDate.of(2026, 12, 1) // kedd

private fun onceTask(id: String, date: LocalDate, who: String? = null) =
    TaskDef(id, id, assigneeId = who, repeat = Repeat(RepeatType.ONCE, date.toString()))

/** R28: a „Ma” fülön bármelyik nap megnézhető és tervezhető. */
class DayPlanTest {
    private val d = HomeData(
        tasks = listOf(
            onceTask("tegnapi", tue.minusDays(1)),
            onceTask("holnapi", tue.plusDays(1)),
            TaskDef("napi", "napi", repeat = Repeat(RepeatType.DAILY, tue.toString())),
            TaskDef("heti", "heti", repeat = Repeat(RepeatType.WEEKLY_ANY, tue.toString())),
            TaskDef("cél", "cél", repeat = Repeat(RepeatType.ANYTIME, tue.toString())),
        ).associateBy { it.id },
    )

    @Test
    fun tomorrowShowsItsOwnTasksWithoutOverdue() {
        val p = Planner.day(d, tue.plusDays(1), tue, 0, Long.MAX_VALUE)
        assertEquals(emptyList<String>(), p.overdue.map { it.task.id })
        assertEquals(setOf("holnapi", "napi"), p.today.map { it.task.id }.toSet())
        assertTrue(p.today.all { it.date == tue.plusDays(1) })
        assertEquals(listOf("heti"), p.thisWeek.map { it.task.id })
        assertEquals(listOf("cél"), p.anytime.map { it.task.id })
    }

    @Test
    fun todayIsTheSameAsTheTodayPlan() {
        assertEquals(Planner.today(d, tue, 0), Planner.day(d, tue, tue, 0, Long.MAX_VALUE))
        assertEquals(listOf("tegnapi"), Planner.today(d, tue, 0).overdue.map { it.task.id })
    }

    @Test
    fun nextWeekHasItsOwnWeeklyTasks() {
        val p = Planner.day(d, tue.plusDays(7), tue, 0, Long.MAX_VALUE)
        assertEquals(tue.plusDays(7).monday(), p.thisWeek.single().date)
    }

    @Test
    fun doneGoalsOnlyOnTheDayTheyWereDone() {
        val s = newPhone()
        s.edit { put(d.tasks["cél"]!!) }
        val goal = Planner.today(s.data.value, tue, 0).anytime.single()
        s.edit { setDone(goal, true, null) }
        val at = s.data.value.completions.values.single().at
        assertEquals(1, Planner.day(s.data.value, tue, tue, at - 1, at + 1).anytime.size)
        assertEquals(0, Planner.day(s.data.value, tue.plusDays(1), tue, at + 1, at + 2).anytime.size)
    }
}

/** R29: az el nem végzett egyszeri teendő automatikusan átkerül a következő napra. */
class CarryOverTest {
    @Test
    fun undoneOnceTaskMovesToTodayAndKeepsTheOriginalDeadline() {
        val s = newPhone()
        s.edit { put(onceTask("csekk", tue.minusDays(2))) }
        s.edit { assertEquals(1, carryOverOnce(tue)) }
        val t = s.data.value.tasks["csekk"]!!
        assertEquals(tue.toString(), t.repeat.start)
        assertEquals(tue.minusDays(2).toString(), t.carriedFrom)
        // a következő napon megint továbbmegy, de az eredeti határidő megmarad
        s.edit { carryOverOnce(tue.plusDays(1)) }
        val t2 = s.data.value.tasks["csekk"]!!
        assertEquals(tue.plusDays(1).toString(), t2.repeat.start)
        assertEquals(tue.minusDays(2).toString(), t2.carriedFrom)
        assertTrue(Planner.today(s.data.value, tue.plusDays(1), 0).overdue.isEmpty())
        assertEquals(listOf("csekk"), Planner.today(s.data.value, tue.plusDays(1), 0).today.map { it.task.id })
    }

    @Test
    fun doneFutureAndRecurringTasksStay() {
        val s = newPhone()
        s.edit {
            put(onceTask("kész", tue.minusDays(1)))
            put(onceTask("jövő", tue.plusDays(1)))
            put(onceTask("mai", tue))
            put(TaskDef("napi", "napi", repeat = Repeat(RepeatType.DAILY, tue.minusDays(5).toString())))
        }
        s.edit { setDone(Planner.occ(data, data.tasks["kész"]!!, OccKind.DATED, tue.minusDays(1)), true, null) }
        val before = s.data.value
        s.edit { assertEquals(0, carryOverOnce(tue)) }
        assertEquals(before, s.data.value)
    }

    @Test
    fun runningTwiceChangesNothing() {
        val s = newPhone()
        s.edit { put(onceTask("x", tue.minusDays(1))) }
        s.edit { carryOverOnce(tue) }
        val after = s.data.value
        s.edit { assertEquals(0, carryOverOnce(tue)) }
        assertEquals(after, s.data.value)
    }

    @Test
    fun occurrenceAssignmentBecomesTheTaskAssignee() {
        val s = newPhone()
        s.edit {
            addMember("Anna", 0, id = "a")
            addMember("Béla", 0, id = "b")
            put(onceTask("x", tue.minusDays(1), who = "a"))
        }
        s.edit { assign(Planner.occ(data, data.tasks["x"]!!, OccKind.DATED, tue.minusDays(1)), "b") }
        s.edit { carryOverOnce(tue) }
        val occ = Planner.today(s.data.value, tue, 0).today.single()
        assertEquals("b", occ.assigneeId)
        assertEquals("b", s.data.value.tasks["x"]!!.assigneeId)
    }

    @Test
    fun priorityRisesOneLevelPerDaySlippedUpToTheHighest() {
        val s = newPhone()
        s.edit {
            put(onceTask("x", tue.minusDays(1)).copy(priority = 4))
            put(onceTask("top", tue.minusDays(1)).copy(priority = 1))
            put(onceTask("jövő", tue.plusDays(9)).copy(priority = 4))
            put(TaskDef("napi", "napi", repeat = Repeat(RepeatType.DAILY, tue.minusDays(5).toString()), priority = 4))
        }
        fun prio(id: String) = s.data.value.tasks[id]!!.priority
        s.edit { carryOverOnce(tue) }
        assertEquals(listOf(3, 1, 4, 4), listOf("x", "top", "jövő", "napi").map(::prio))
        s.edit { carryOverOnce(tue) } // ugyanazon a napon újra megnyitva nem nő tovább
        assertEquals(3, prio("x"))
        s.edit { carryOverOnce(tue.plusDays(1)) }
        assertEquals(2, prio("x"))
        s.edit { carryOverOnce(tue.plusDays(8)) }
        assertEquals(1, prio("x"))
    }

    /** Az egyik telefont naponta, a másikat csak két nap múlva nyitják meg, közben nincs szinkron. */
    @Test
    fun priorityDoesNotDependOnHowOftenThePhoneWasOpened() {
        val a = newPhone("A")
        val b = newPhone("B", 5_000)
        a.edit { put(onceTask("x", tue).copy(priority = 5)) }
        b.mergeRemote(a.data.value)
        a.edit { carryOverOnce(tue.plusDays(1)) }
        a.edit { carryOverOnce(tue.plusDays(2)) }
        b.edit { carryOverOnce(tue.plusDays(2)) }
        a.mergeRemote(b.data.value)
        assertTrue(a.data.value.conflicts().isEmpty())
        assertEquals(3, a.data.value.tasks["x"]!!.priority)
    }

    @Test
    fun bothPhonesCarryingOverIsNotAConflict() {
        val a = newPhone("A")
        val b = newPhone("B", 5_000)
        a.edit { put(onceTask("x", tue.minusDays(1))) }
        b.mergeRemote(a.data.value)
        a.edit { carryOverOnce(tue) }
        b.edit { carryOverOnce(tue) }
        a.mergeRemote(b.data.value)
        b.mergeRemote(a.data.value)
        assertTrue(a.data.value.conflicts().isEmpty())
        assertEquals(a.data.value, b.data.value)
        assertEquals(tue.toString(), a.data.value.tasks["x"]!!.repeat.start)
    }
}

/** R41: a napi és heti nézet csoportosítása és rendezése. */
class ArrangeTest {
    private fun t(id: String, cat: Category, prio: Int, min: Int) =
        TaskDef(id, id, category = cat, priority = prio, minutes = min, repeat = Repeat(RepeatType.ONCE, tue.toString()))

    private val d = HomeData(
        tasks = listOf(
            t("bolt", Category.SHOPPING, 4, 60),
            t("hosszú", Category.CHORE, 1, 90),
            t("rövid", Category.CHORE, 1, 10),
            t("ráér", Category.CHORE, 5, 5),
            t("cél", Category.GOAL, 2, 30), // régi kategória: Teendőként csoportosul
            t("ügy", Category.OTHER, 3, 16),
        ).associateBy { it.id },
    )

    private fun arrange(g: OccGroup, s: OccSort = OccSort.PRIORITY, data: HomeData = d) =
        Planner.groupOccs(Planner.dated(data, tue, tue), data, g, s).map { b -> b.title to b.occs.map { it.task.id } }

    @Test
    fun defaultIsCategoryThenPriorityThenShorterFirst() {
        val c = LocalConfig("d", "n")
        assertEquals(
            listOf("📋 Teendő" to listOf("cél", "ügy"), "🛒 Bevásárlás" to listOf("bolt"), "🧹 Házimunka" to listOf("rövid", "hosszú", "ráér")),
            arrange(c.occGroup, c.occSort),
        )
    }

    @Test
    fun otherGroupsAndSorts() {
        assertEquals(listOf("rövid", "hosszú"), arrange(OccGroup.PRIORITY).first { it.first == "1. prioritás" }.second)
        assertEquals(
            listOf("Legfeljebb 15 perc" to listOf("rövid", "ráér"), "16–30 perc" to listOf("cél", "ügy"), "31–60 perc" to listOf("bolt"), "1 óránál hosszabb" to listOf("hosszú")),
            arrange(OccGroup.DURATION),
        )
        assertEquals(listOf(null to listOf("ráér", "rövid", "ügy", "cél", "bolt", "hosszú")), arrange(OccGroup.NONE, OccSort.DURATION))
        assertEquals(listOf(null to listOf("cél", "ügy", "bolt", "rövid", "hosszú", "ráér")), arrange(OccGroup.NONE, OccSort.CATEGORY))
        assertEquals(emptyList<Any>(), arrange(OccGroup.NONE, data = HomeData()))
    }

    @Test
    fun doneTasksComeAfterEveryGroup() {
        val s = newPhone()
        s.edit { d.tasks.values.forEach { put(it) } }
        s.edit { setDone(Planner.occ(data, data.tasks["cél"]!!, OccKind.DATED, tue), true, null) }
        assertEquals(
            listOf("📋 Teendő" to listOf("ügy"), "🛒 Bevásárlás" to listOf("bolt"), "🧹 Házimunka" to listOf("rövid", "hosszú", "ráér"), Planner.DONE_TITLE to listOf("cél")),
            arrange(OccGroup.CATEGORY, data = s.data.value),
        )
        for (g in OccGroup.entries) assertEquals(Planner.DONE_TITLE to listOf("cél"), arrange(g, data = s.data.value).last())
    }
}

/** R30: keresés kis- és nagybetűtől, ékezettől függetlenül. */
class SearchTest {
    @Test
    fun foldsCaseAndAccents() {
        assertTrue(Search.matches("kave", "Kávé vásárlás"))
        assertTrue(Search.matches("SZÚNYOG", "szunyogháló"))
        assertTrue(Search.matches("  ", "bármi"))
        assertFalse(Search.matches("tej", "kenyér"))
    }

    @Test
    fun allWordsMustMatchInAnyField() {
        val t = TaskDef("t", "Ablakpucolás", repeat = Repeat(RepeatType.ONCE, tue.toString()), notes = "a nappaliban")
        assertTrue(Search.matches("ablak nappali", t))
        assertTrue(Search.matches("házimunka", t))
        assertFalse(Search.matches("ablak konyha", t))
    }
}

/** R31: naptárba küldés napja, időpontja és emlékeztetője. */
class CalendarPlanTest {
    private val task = TaskDef("t", "Fogorvos", category = Category.OTHER, minutes = 45, repeat = Repeat(RepeatType.ONCE, tue.toString()), notes = "kártyát vinni")

    @Test
    fun eventHasDayTimeDurationAndReminder() {
        val ev = CalendarPlan.event(task, tue, LocalTime.of(17, 30), CalendarPlan.DAY_BEFORE)
        assertEquals(tue.atTime(17, 30), ev.start)
        assertEquals(tue.atTime(18, 15), ev.end)
        assertEquals(24 * 60, ev.reminderMinutes)
        assertEquals(45 * 60_000L, ev.endMillis(ZoneOffset.UTC) - ev.startMillis(ZoneOffset.UTC))
        assertTrue(ev.description.startsWith("kártyát vinni"))
        assertEquals(CalendarPlan.DEFAULT_MINUTES, CalendarPlan.event(task.copy(minutes = 0), tue, LocalTime.NOON, null).minutes)
    }

    @Test
    fun customReminderInMinutesHoursOrDaysUpToFourWeeks() {
        assertEquals(90, CalendarPlan.customMinutes(90, ReminderUnit.MINUTE))
        assertEquals(180, CalendarPlan.customMinutes(3, ReminderUnit.HOUR))
        assertEquals(2 * 24 * 60, CalendarPlan.customMinutes(2, ReminderUnit.DAY))
        assertEquals(CalendarPlan.MAX_REMINDER, CalendarPlan.customMinutes(99, ReminderUnit.DAY))
        assertEquals("1 nappal előtte", CalendarPlan.reminderText(CalendarPlan.DAY_BEFORE))
        assertEquals("1 órával előtte", CalendarPlan.reminderText(CalendarPlan.HOUR_BEFORE))
        assertEquals("15 perccel előtte", CalendarPlan.reminderText(15))
        assertEquals("nincs emlékeztető", CalendarPlan.reminderText(null))
    }

    @Test
    fun defaultDayAndTime() {
        val d = HomeData(tasks = mapOf("t" to task))
        val dated = Planner.occ(d, task, OccKind.DATED, tue.plusDays(3))
        assertEquals(tue.plusDays(3), CalendarPlan.defaultDate(dated, tue))
        val week = Planner.occ(d, task, OccKind.WEEK, tue.monday())
        assertEquals(tue, CalendarPlan.defaultDate(week, tue))
        assertEquals(LocalTime.of(9, 0), CalendarPlan.defaultTime(tue.plusDays(1), tue.atTime(15, 20)))
        assertEquals(LocalTime.of(16, 0), CalendarPlan.defaultTime(tue, tue.atTime(15, 20)))
        assertEquals(LocalTime.of(9, 0), CalendarPlan.defaultTime(tue, tue.atTime(7, 0)))
    }
}

/** R9: a Bevásárlás feladat a kiválasztott üzlet tételszámát mutatja. */
class ShoppingTaskStoreTest {
    @Test
    fun countsOnlyTheChosenStore() {
        val s = newPhone()
        s.seedDefaults()
        val lidl = s.data.value.liveStores.first { it.name == "Lidl" }.id
        val dm = s.data.value.liveStores.first { it.name == "DM" }.id
        s.edit {
            addShop("alma", 2.0, "kg", lidl)
            addShop("tej", 1.0, "l", lidl)
            addShop("sampon", 1.0, "db", dm)
            addShop("elem", 4.0, "db", null)
        }
        assertEquals(2, s.data.value.openShopItems(lidl).size)
        assertEquals(4, s.data.value.openShopItems(null).size)
        s.edit { setBought(data.liveShopping.first { it.name == "alma" }.id, true, null) }
        assertEquals(1, s.data.value.openShopItems(lidl).size)
        // törölt üzletnél a teljes lista számít
        s.edit { deleteStore(dm) }
        assertEquals(3, s.data.value.openShopItems(dm).size)
    }

    @Test
    fun copyKeepsTheStore() {
        val s = newPhone()
        s.edit { put(TaskDef("b", "Lidl bevásárlás", Category.SHOPPING, repeat = Repeat(RepeatType.WEEKLY, tue.toString()), storeId = "store-2")) }
        var id: String? = null
        s.edit { id = copyTask("b") }
        assertEquals("store-2", s.data.value.tasks[id]!!.storeId)
    }
}

/** R23: az új mezők alapértékkel; a régi beállítások és adatok gond nélkül beolvashatók. */
class NewFieldsCompatTest {
    @Test
    fun oldTaskWithoutNewFieldsReadsWithDefaults() {
        val old = """{"id":"t","title":"x","repeat":{"type":"ONCE","start":"2026-12-01"}}"""
        val t = Json { ignoreUnknownKeys = true }.decodeFromString(TaskDef.serializer(), old)
        assertNull(t.storeId)
        assertNull(t.carriedFrom)
    }

    @Test
    fun oldAlphabeticalSortSettingFallsBackToPriority() {
        val c = json.decodeFromString(LocalConfig.serializer(), """{"deviceId":"d","deviceName":"n","taskSort":"ALPHA"}""")
        assertEquals(TaskSort.PRIORITY, c.taskSort)
        assertFalse(c.compact)
        assertEquals(60, c.calendarReminder)
        assertNull(c.calendarId)
    }
}
