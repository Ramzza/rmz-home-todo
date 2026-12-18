package hu.rmz.hometodo.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

private fun newStore(dev: String = "A"): HomeStore {
    var t = 1_000L
    return HomeStore(HomeData(), dev, persist = {}, now = { t++ })
}

private val mon = LocalDate.of(2026, 11, 30)

/** R24: egy-egy ismétlődő alkalom kihagyása. */
class SkipTest {
    private val s = newStore()
    private val daily = TaskDef("d", "Főzés", assigneeId = "m1", minutes = 30, repeat = Repeat(RepeatType.DAILY, mon.toString()))

    private fun occOn(d: LocalDate) = Planner.dated(s.data.value, d, d).single()

    init {
        s.edit {
            addMember("Anna", 0, id = "m1")
            put(daily)
        }
    }

    @Test
    fun skippingOneOccurrenceLeavesTheOthersAlone() {
        s.edit { setSkipped(occOn(mon.plusDays(1)), true) }
        val occs = Planner.dated(s.data.value, mon, mon.plusDays(2))
        assertEquals(listOf(false, true, false), occs.map { it.skipped })
        assertTrue(occs.none { it.done })
        assertEquals(daily.repeat, s.data.value.tasks["d"]!!.repeat)
    }

    @Test
    fun skippedOccurrenceDoesNotCountInLoadOrDistribution() {
        s.edit { setSkipped(occOn(mon), true) }
        val occs = Planner.dated(s.data.value, mon, mon.plusDays(1))
        val load = Planner.summarize(occs, s.data.value.liveMembers).first { it.memberId == "m1" }
        assertEquals(30, load.total)
        assertEquals(1, load.count)

        val any = TaskDef("x", "Porszívó", minutes = 40, repeat = Repeat(RepeatType.DAILY, mon.toString()))
        s.edit { put(any); setSkipped(Planner.occ(data, any, OccKind.DATED, mon), true) }
        val plan = Planner.autoDistribute(Planner.dated(s.data.value, mon, mon), s.data.value.liveMembers, mon)
        assertTrue(plan.isEmpty())
    }

    @Test
    fun skipCanBeUndoneAndDoneClearsTheSkip() {
        s.edit { setSkipped(occOn(mon), true) }
        s.edit { setSkipped(occOn(mon), false) }
        assertFalse(occOn(mon).skipped)

        s.edit { setSkipped(occOn(mon), true) }
        s.edit { setDone(occOn(mon), true, "m1") }
        assertTrue(occOn(mon).done)
        assertFalse(occOn(mon).skipped)
    }

    @Test
    fun skippedSortsLastAndIsNotInStats() {
        val other = TaskDef("e", "Etetés", minutes = 5, repeat = Repeat(RepeatType.DAILY, mon.toString()), priority = 5)
        s.edit { put(other); setSkipped(Planner.dated(data, mon, mon).first { it.task.id == "d" }, true) }
        val sorted = Planner.sortOccs(Planner.dated(s.data.value, mon, mon), s.data.value)
        assertEquals(listOf("e", "d"), sorted.map { it.task.id })
        assertTrue(Stats.entries(s.data.value, java.time.ZoneOffset.UTC).isEmpty())
    }

    @Test
    fun weeklyAnyOccurrenceCanBeSkipped() {
        val w = TaskDef("w", "Ablak", repeat = Repeat(RepeatType.WEEKLY_ANY, mon.toString()))
        s.edit { put(w); setSkipped(Planner.weekFlex(data, mon).single { it.task.id == "w" }, true) }
        assertTrue(Planner.weekFlex(s.data.value, mon).single { it.task.id == "w" }.skipped)
        assertFalse(Planner.weekFlex(s.data.value, mon.plusWeeks(1)).single { it.task.id == "w" }.skipped)
    }

    @Test
    fun oneTimeAndAnytimeTasksCannotBeSkipped() {
        val once = TaskDef("o", "Csap", repeat = Repeat(RepeatType.ONCE, mon.toString()))
        val any = TaskDef("a", "Cél", repeat = Repeat(RepeatType.ANYTIME, mon.toString()))
        s.edit {
            put(once); put(any)
            setSkipped(Planner.occ(data, once, OccKind.DATED, mon), true)
            setSkipped(Planner.occ(data, any, OccKind.ANYTIME, null), true)
        }
        assertNull(s.data.value.completions[occKey("o", mon.toString())])
        assertNull(s.data.value.completions[occKey("a", ANY_KEY)])
    }

    @Test
    fun skipSyncsAndBothPhonesSkippingIsNotAConflict() {
        val b = newStore("B")
        b.mergeRemote(s.data.value)
        s.edit { setSkipped(occOn(mon), true) }
        b.edit { setSkipped(Planner.dated(data, mon, mon).single(), true) }
        b.mergeRemote(s.data.value)
        s.mergeRemote(b.data.value)
        assertEquals(s.data.value, b.data.value)
        assertTrue(s.data.value.conflicts().isEmpty())
        assertTrue(Planner.dated(b.data.value, mon, mon).single().skipped)
    }

    @Test
    fun skipVersusDoneOnTheOtherPhoneIsAConflict() {
        val b = newStore("B")
        b.mergeRemote(s.data.value)
        s.edit { setSkipped(occOn(mon), true) }
        b.edit { setDone(Planner.dated(data, mon, mon).single(), true, "m1") }
        b.mergeRemote(s.data.value)
        assertEquals(1, b.data.value.conflicts().size)
    }

    @Test
    fun oldCompletionWithoutSkipFieldReadsAsNotSkipped() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val c = json.decodeFromString(Completion.serializer(), """{"id":"d@2026-11-30","taskId":"d","done":false}""")
        assertFalse(c.skipped)
    }
}

/** R25: a feladatlista rendezése és a határidő. */
class TaskSortTest {
    private val today = LocalDate.of(2026, 12, 1) // kedd
    private val s = newStore()
    private val tasks = listOf(
        TaskDef("z", "Zokni párosítás", repeat = Repeat(RepeatType.WEEKLY, mon.toString(), days = listOf(5)), priority = 1), // péntek
        TaskDef("a", "ablakpucolás", repeat = Repeat(RepeatType.MONTHLY, mon.toString(), dayOfMonth = 15), priority = 2),
        TaskDef("aa", "Ágyazás", repeat = Repeat(RepeatType.DAILY, mon.toString()), priority = 5),
        TaskDef("c", "Cél", repeat = Repeat(RepeatType.ANYTIME, mon.toString()), priority = 1),
        TaskDef("o", "Csekk", repeat = Repeat(RepeatType.ONCE, "2026-11-28"), priority = 4),
        TaskDef("w", "Hűtő", repeat = Repeat(RepeatType.WEEKLY_ANY, mon.toString()), priority = 3),
    )

    init {
        s.edit { tasks.forEach { put(it) } }
    }

    private fun sorted(sort: TaskSort) = sortTasks(s.data.value.liveTasks, sort, s.data.value, today).map { it.id }

    @Test
    fun alphabeticalSortIsNoLongerOffered() {
        assertEquals(listOf(TaskSort.PRIORITY, TaskSort.DUE), TaskSort.entries)
    }

    @Test
    fun priorityIsTheDefaultOrder() {
        assertEquals(listOf("c", "z", "a", "w", "o", "aa"), sorted(TaskSort.PRIORITY))
    }

    @Test
    fun dueOrdersByNextOpenOccurrenceWithoutDeadlineLast() {
        // csekk lejárt (nov. 28.), ágyazás ma, zokni péntek, hűtő vasárnapig, ablak 15-én, cél határidő nélkül
        assertEquals(listOf("o", "aa", "z", "w", "a", "c"), sorted(TaskSort.DUE))
    }

    @Test
    fun nextDueSkipsDoneAndSkippedOccurrences() {
        val d = s.data.value
        val bed = d.tasks["aa"]!!
        assertEquals(today, Planner.nextDue(d, bed, today))
        s.edit { setDone(Planner.occ(data, bed, OccKind.DATED, today), true, null) }
        s.edit { setSkipped(Planner.occ(data, bed, OccKind.DATED, today.plusDays(1)), true) }
        assertEquals(today.plusDays(2), Planner.nextDue(s.data.value, bed, today))

        val fridge = d.tasks["w"]!!
        assertEquals(LocalDate.of(2026, 12, 6), Planner.nextDue(d, fridge, today))
        s.edit { setSkipped(Planner.occ(data, fridge, OccKind.WEEK, mon), true) }
        assertEquals(LocalDate.of(2026, 12, 13), Planner.nextDue(s.data.value, fridge, today))

        assertNull(Planner.nextDue(d, d.tasks["c"]!!, today))
    }

    @Test
    fun groupingKeepsTheChosenOrderWithinGroups() {
        val extra = TaskDef("b", "Babakaja", repeat = Repeat(RepeatType.DAILY, today.plusDays(1).toString()), priority = 1)
        s.edit { put(extra) }
        val d = s.data.value
        assertEquals(listOf("aa", "b"), groupByFrequency(d.liveTasks, TaskSort.DUE, d, today)[FreqGroup.DAILY]!!.map { it.id })
        assertEquals(listOf("b", "aa"), groupByFrequency(d.liveTasks, TaskSort.PRIORITY, d, today)[FreqGroup.DAILY]!!.map { it.id })
    }
}

/** R26: három választható kategória; a régi verzió az ismeretlen kategóriát házimunkának olvassa. */
class CategoryTest {
    @Test
    fun onlyShoppingChoreAndTodoAreSelectableTodoIsDefault() {
        assertEquals(listOf(Category.SHOPPING, Category.CHORE, Category.OTHER), Category.selectable)
        assertEquals(Category.OTHER, Category.DEFAULT)
        assertEquals("Teendő", Category.OTHER.label)
        assertEquals("📋", Category.OTHER.emoji)
        assertEquals("🧹", Category.CHORE.emoji)
        assertEquals("Házimunka", Category.CHORE.label)
    }

    @Test
    fun formerCategoriesShowAsTodo() {
        for (c in listOf(Category.GOAL, Category.DOCTORAL, Category.BEDTIME, Category.OTHER)) {
            assertEquals(Category.OTHER, c.shown)
            assertEquals("Teendő", c.label)
        }
        assertEquals(Category.CHORE, Category.CHORE.shown)
        assertEquals(Category.SHOPPING, Category.SHOPPING.shown)
        assertTrue(Search.matches("teendo", TaskDef("t", "x", Category.DOCTORAL, repeat = Repeat(RepeatType.ANYTIME, "2026-12-01"))))
    }

    @Test
    fun unknownCategoryFallsBackToChore() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val t = json.decodeFromString(TaskDef.serializer(), """{"id":"t","title":"x","category":"SOMETHING_NEW","repeat":{"start":"2026-12-01"}}""")
        assertEquals(Category.CHORE, t.category)
        val back = json.decodeFromString(TaskDef.serializer(), json.encodeToString(TaskDef.serializer(), t.copy(category = Category.BEDTIME)))
        assertEquals(Category.BEDTIME, back.category)
    }
}
