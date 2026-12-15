package hu.rmz.hometodo.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Közös, kézzel léptethető óra: a teszt dönti el, melyik telefon „gyorsabb”. */
private class TestClock(var t: Long = 1_000) {
    fun tick(): Long = t++
}

private fun phone(dev: String, clock: TestClock) = HomeStore(HomeData(), dev, persist = {}, now = clock::tick)

private fun once(id: String, date: String, minutes: Int = 10, who: String? = null, prio: Int = PRIORITY_DEFAULT) =
    TaskDef(id, id, Category.CHORE, who, minutes, Repeat(RepeatType.ONCE, date), priority = prio)

/** Két telefon szinkronja: kliens küld, szerver összefésül és visszaküldi az eredményt. */
private fun sync(client: HomeStore, server: HomeStore) {
    server.mergeRemote(client.data.value)
    client.mergeRemote(server.data.value)
}

/** R19: ütközések felismerése és feloldása. */
class ConflictTest {
    private val clock = TestClock()
    private val a = phone("A", clock)
    private val b = phone("B", clock)

    private fun setUpConcurrentTitleEdit() {
        a.edit { put(once("t", "2026-12-01")) }
        sync(b, a)
        a.edit { put(a.data.value.tasks["t"]!!.copy(title = "A címe")) }
        b.edit { put(b.data.value.tasks["t"]!!.copy(title = "B címe")) }
        sync(b, a)
    }

    @Test
    fun concurrentEditsShowConflictOnBothPhones() {
        setUpConcurrentTitleEdit()
        assertEquals(a.data.value, b.data.value)
        for (p in listOf(a, b)) {
            val c = p.data.value.conflicts().single()
            assertEquals(RecKind.TASK, c.kind)
            assertEquals(setOf("A címe", "B címe"), setOf((c.current as TaskDef).title, (c.other as TaskDef).title))
        }
    }

    @Test
    fun sequentialEditsAreNotConflicts() {
        a.edit { put(once("t", "2026-12-01")) }
        sync(b, a)
        a.edit { put(a.data.value.tasks["t"]!!.copy(title = "1")) }
        sync(b, a)
        b.edit { put(b.data.value.tasks["t"]!!.copy(title = "2")) }
        sync(b, a)
        a.edit { deleteTask("t") }
        sync(a, b)
        assertTrue(a.data.value.conflicts().isEmpty())
        assertTrue(b.data.value.tasks["t"]!!.deleted)
    }

    @Test
    fun resolvingOnOnePhoneClearsTheWarningOnBoth() {
        setUpConcurrentTitleEdit()
        val c = b.data.value.conflicts().single()
        val keepA = (c.other as TaskDef).title == "A címe"
        b.edit { resolve(c.kind, c.id, useOther = keepA) }
        assertTrue(b.data.value.conflicts().isEmpty())
        sync(b, a)
        assertTrue(a.data.value.conflicts().isEmpty())
        assertEquals("A címe", a.data.value.tasks["t"]!!.title)
        assertEquals(a.data.value, b.data.value)
    }

    @Test
    fun whenBothResolveTheFasterOneWins() {
        setUpConcurrentTitleEdit()
        fun pick(p: HomeStore, title: String) {
            val c = p.data.value.conflicts().single()
            p.edit { resolve(c.kind, c.id, useOther = (c.other as TaskDef).title == title) }
        }
        pick(b, "B címe") // B dönt előbb
        clock.t += 60_000
        pick(a, "A címe") // A egy perccel később, még szinkron nélkül
        sync(a, b)
        assertEquals(a.data.value, b.data.value)
        assertTrue(a.data.value.conflicts().isEmpty())
        assertEquals("B címe", a.data.value.tasks["t"]!!.title)
        // ezután a szokásos szerkesztés már nem ütközik
        a.edit { put(a.data.value.tasks["t"]!!.copy(title = "végleges")) }
        sync(a, b)
        assertEquals("végleges", b.data.value.tasks["t"]!!.title)
        assertTrue(b.data.value.conflicts().isEmpty())
    }

    @Test
    fun identicalConcurrentChangeIsNotAConflict() {
        a.edit { put(once("t", "2026-12-01")) }
        sync(b, a)
        val o = Planner.dated(a.data.value, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1)).single()
        a.edit { setDone(o, true, "anna") }
        b.edit { setDone(o, true, "bela") }
        sync(b, a)
        assertTrue(a.data.value.conflicts().isEmpty())
        assertEquals(a.data.value, b.data.value)
    }

    @Test
    fun editVersusDeleteIsAConflict() {
        a.edit { put(once("t", "2026-12-01")) }
        sync(b, a)
        a.edit { deleteTask("t") }
        b.edit { put(b.data.value.tasks["t"]!!.copy(minutes = 99)) }
        sync(a, b)
        val c = a.data.value.conflicts().single()
        assertEquals(setOf(true, false), setOf(c.current.deleted, c.other.deleted))
        // a törölt változatot elvetve a feladat visszajön
        a.edit { resolve(c.kind, c.id, useOther = c.current.deleted) }
        sync(a, b)
        assertFalse(b.data.value.tasks["t"]!!.deleted)
        assertEquals(99, b.data.value.tasks["t"]!!.minutes)
    }

    @Test
    fun editingAConflictedRecordKeepsTheWarningUntilResolved() {
        setUpConcurrentTitleEdit()
        a.edit { put(a.data.value.tasks["t"]!!.copy(minutes = 5)) }
        sync(a, b)
        assertEquals(1, b.data.value.conflicts().size)
    }

    @Test
    fun mergeStaysCommutativeAndIdempotentWithConflicts() {
        a.edit { put(once("t", "2026-12-01")); addShop("tej", 1.0) }
        sync(b, a)
        a.edit { put(a.data.value.tasks["t"]!!.copy(title = "x")) }
        b.edit { put(b.data.value.tasks["t"]!!.copy(title = "y")) }
        val x = a.data.value; val y = b.data.value
        assertEquals(x.merge(y), y.merge(x))
        assertEquals(x.merge(y), x.merge(y).merge(y))
        assertEquals(x.merge(y), x.merge(y).merge(x))
        assertEquals(x.merge(y), x.merge(y).merge(x.merge(y)))
    }

    /** A régi (1.0-s) adatban nincs verzióvektor: ott továbbra is a későbbi módosítás nyer, ütközés nélkül. */
    @Test
    fun legacyRecordsUseLastWriterWins() {
        val old = HomeData(tasks = mapOf("t" to once("t", "2026-12-01").copy(stamp = Stamp(10, "A"))))
        val newer = HomeData(tasks = mapOf("t" to once("t", "2026-12-01").copy(title = "régi app", stamp = Stamp(20, "B"))))
        assertEquals("régi app", old.merge(newer).tasks["t"]!!.title)
        a.mergeRemote(old)
        a.edit { put(a.data.value.tasks["t"]!!.copy(title = "új app")) }
        a.mergeRemote(newer)
        assertEquals("új app", a.data.value.tasks["t"]!!.title)
        assertTrue(a.data.value.conflicts().isEmpty())
    }
}

/** R18: prioritás; R17: csoportosítás gyakoriság szerint. */
class PriorityAndGroupingTest {
    @Test
    fun priorityOrdersWithinADay() {
        val d = HomeData(tasks = listOf(once("c", "2026-12-01", prio = 5), once("a", "2026-12-01", prio = 1), once("b", "2026-12-01")).associateBy { it.id })
        val day = LocalDate.of(2026, 12, 1)
        assertEquals(listOf("a", "b", "c"), Planner.sortOccs(Planner.dated(d, day, day), d).map { it.task.title })
    }

    @Test
    fun priorityIsClampedAndOldDataDefaultsToMiddle() {
        val s = phone("A", TestClock())
        s.edit { saveTask(once("t", "2026-12-01").copy(priority = 9)) }
        assertEquals(5, s.data.value.tasks["t"]!!.priority)
        assertEquals(PRIORITY_DEFAULT, once("x", "2026-12-01").prio)
    }

    @Test
    fun groupsByFrequencyWithOneTimeTasksSeparate() {
        val s = "2026-12-01"
        val tasks = listOf(
            TaskDef("d", "mosogatás", repeat = Repeat(RepeatType.DAILY, s)),
            TaskDef("n1", "1 naponta", repeat = Repeat(RepeatType.EVERY_N_DAYS, s, interval = 1)),
            TaskDef("n3", "3 naponta", repeat = Repeat(RepeatType.EVERY_N_DAYS, s, interval = 3)),
            TaskDef("w", "szemét", repeat = Repeat(RepeatType.WEEKLY, s, days = listOf(1))),
            TaskDef("wa", "porszívó", repeat = Repeat(RepeatType.WEEKLY_ANY, s)),
            TaskDef("m", "számlák", repeat = Repeat(RepeatType.MONTHLY, s)),
            TaskDef("y", "vízszűrő", repeat = Repeat(RepeatType.MONTHLY, s, interval = 12)),
            TaskDef("any", "cél", repeat = Repeat(RepeatType.ANYTIME, s)),
            once("o2", "2026-12-09"), once("o1", "2026-12-02", prio = 1),
        )
        val g = groupByFrequency(tasks)
        assertEquals(FreqGroup.entries.toList(), g.keys.toList())
        assertEquals(listOf("1 naponta", "mosogatás"), g[FreqGroup.DAILY]!!.map { it.title })
        assertEquals(listOf("o1", "o2"), g[FreqGroup.ONCE]!!.map { it.id })
        assertEquals(FreqGroup.ONCE, g.keys.first())
    }
}

/** R20: kimutatás és kiegyensúlyozás. */
class StatsTest {
    private val mon = LocalDate.of(2026, 11, 30)
    private val utc = ZoneOffset.UTC
    private fun millis(d: LocalDate, h: Int = 12) = d.atTime(h, 0).toInstant(utc).toEpochMilli()

    private fun storeAt(time: () -> Long) = HomeStore(HomeData(), "A", persist = {}, now = time)

    @Test
    fun weeklyStatsUseSnapshotEvenAfterEditOrDelete() {
        var now = millis(mon)
        val s = storeAt { now++ }
        s.edit {
            put(Member("a", "Anna", 0)); put(Member("b", "Béla", 0))
            put(TaskDef("t", "főzés", minutes = 60, repeat = Repeat(RepeatType.DAILY, mon.toString())))
        }
        fun occ(d: LocalDate) = Planner.dated(s.data.value, d, d).single()
        s.edit { setDone(occ(mon), true, "a") }
        now = millis(mon.plusDays(1))
        s.edit { setDone(occ(mon.plusDays(1)), true, "b") }
        now = millis(mon.plusDays(8))
        s.edit { setDone(occ(mon.plusDays(8)), true, "a") }
        s.edit { put(s.data.value.tasks["t"]!!.copy(title = "vacsora", minutes = 10)); deleteTask("t") }

        val all = Stats.entries(s.data.value, utc)
        val week1 = Stats.perMember(Stats.between(all, mon, mon.plusDays(6)), s.data.value.liveMembers)
        assertEquals(listOf(MemberStat("a", 1, 60), MemberStat("b", 1, 60)), week1)
        assertEquals(listOf("főzés", "főzés", "főzés"), all.map { it.title })
        val week2 = Stats.perMember(Stats.between(all, mon.plusWeeks(1), mon.plusDays(13)), s.data.value.liveMembers)
        assertEquals(listOf(MemberStat("a", 1, 60), MemberStat("b", 0, 0)), week2)
    }

    @Test
    fun doneByCanBeCorrectedAfterwards() {
        var now = millis(mon)
        val s = storeAt { now++ }
        s.edit { put(Member("a", "Anna", 0)); put(Member("b", "Béla", 0)); put(once("t", mon.toString())) }
        val o = Planner.dated(s.data.value, mon, mon).single()
        s.edit { setDone(o, true, "a") }
        s.edit { setDoneBy(o.key, "b") }
        assertEquals("b", Stats.entries(s.data.value, utc).single().byId)
    }

    @Test
    fun pastWorkIsBalancedInAutoDistribution() {
        var now = millis(mon.minusWeeks(1))
        val s = storeAt { now++ }
        val m = listOf(Member("a", "Anna", 0), Member("b", "Béla", 0))
        s.edit {
            m.forEach { put(it) }
            put(once("múlt1", mon.minusWeeks(1).toString(), 90, "a"))
            put(once("múlt2", mon.minusWeeks(1).toString(), 30, "b"))
            put(once("x1", mon.toString(), 40)); put(once("x2", mon.toString(), 30))
        }
        val last = Planner.dated(s.data.value, mon.minusWeeks(1), mon.minusWeeks(1))
        s.edit { last.forEach { setDone(it, true, it.assigneeId) } }

        val carry = Stats.carry(s.data.value, s.data.value.liveMembers, mon, 4, utc)
        assertEquals(mapOf("a" to 60, "b" to 0), carry)
        val occs = Planner.range(s.data.value, mon, mon.plusDays(6))
        // múlt nélkül fele-fele; a múlttal Anna (60 perc előnyben) semmit nem kap
        assertEquals(setOf("a", "b"), Planner.autoDistribute(occs, s.data.value.liveMembers, mon).map { it.second }.toSet())
        assertEquals(setOf("b"), Planner.autoDistribute(occs, s.data.value.liveMembers, mon, carry).map { it.second }.toSet())
        assertTrue(Stats.carry(s.data.value, s.data.value.liveMembers, mon, 0, utc).isEmpty())
    }
}

/** R23: mentés és visszafelé kompatibilitás. */
class BackupTest {
    @Test
    fun roundTrip() {
        val s = phone("A", TestClock())
        s.seedDefaults()
        s.edit { addMember("Anna", 1, id = "a"); put(once("t", "2026-12-01", prio = 1)); addShop("alma", 2.0, "kg", "store-2", "a") }
        val text = Backup.encode(s.data.value, "1.1.0", 42)
        assertTrue(text.contains(Backup.FORMAT))
        val loaded = Backup.decode(text)
        assertEquals(s.data.value, loaded.data)
        assertFalse(loaded.newer)
    }

    /** Az 1.0.0 által írt adatfájl (prioritás, mennyiség, üzlet, verzióvektor nélkül) gond nélkül betölthető. */
    @Test
    fun readsVersion1DataFile() {
        val v1 = """
            {"members":{"a":{"id":"a","name":"Anna","color":4282090441,"stamp":{"t":5,"d":"X"},"deleted":false}},
             "tasks":{"t":{"id":"t","title":"Porszívózás","category":"CHORE","assigneeId":null,"minutes":40,
                "repeat":{"type":"WEEKLY_ANY","start":"2026-12-01","interval":1,"days":[],"dayOfMonth":1},"notes":"","stamp":{"t":6,"d":"X"},"deleted":false}},
             "completions":{"t@2026-11-30":{"id":"t@2026-11-30","taskId":"t","done":true,"byId":"a","at":1764500000000,"stamp":{"t":7,"d":"X"},"deleted":false}},
             "assignments":{},
             "shopping":{"s":{"id":"s","name":"alma","qty":"2 kg","bought":false,"boughtBy":null,"boughtAt":0,"addedBy":"a","stamp":{"t":8,"d":"X"},"deleted":false}}}
        """.trimIndent()
        val d = Backup.decode(v1).data
        assertEquals("Porszívózás", d.tasks["t"]!!.title)
        assertEquals(PRIORITY_DEFAULT, d.tasks["t"]!!.priority)
        assertEquals("2 kg", d.shopping["s"]!!.qtyText)
        assertNull(d.shopping["s"]!!.storeId)
        assertEquals(40, Stats.entries(d, ZoneOffset.UTC).single().minutes)
        // és az új telefon tovább tudja szerkeszteni, ütközés nélkül
        val s = phone("A", TestClock(100))
        s.mergeRemote(d)
        s.edit { put(s.data.value.tasks["t"]!!.copy(priority = 1)) }
        assertTrue(s.data.value.conflicts().isEmpty())
    }

    /** Egy későbbi verzió mentéséből az ismeretlen mezők és értékek kimaradnak, a többi betöltődik. */
    @Test
    fun readsNewerVersionBestEffort() {
        val future = """
            {"format":"rmz-home-todo-backup","version":7,"app":"3.0","exportedAt":1,"futureField":{"x":1},
             "data":{"tasks":{"t":{"id":"t","title":"Kutyasétáltatás","category":"PET","repeat":{"type":"HOURLY","start":"2026-12-01"},
                "priority":2,"mood":"happy","stamp":{"t":6,"d":"X"}}},"pets":{"p":{"id":"p"}}}}
        """.trimIndent()
        val loaded = Backup.decode(future)
        assertTrue(loaded.newer)
        val t = loaded.data.tasks["t"]!!
        assertEquals("Kutyasétáltatás", t.title)
        assertEquals(Category.CHORE, t.category)
        assertEquals(RepeatType.ONCE, t.repeat.type)
        assertEquals(2, t.priority)
    }

    @Test
    fun rejectsOtherFiles() {
        for (bad in listOf("nem json", """{"format":"valami-más","data":{}}""", """{"foo":1}""")) {
            try {
                Backup.decode(bad)
                fail("el kellett utasítani: $bad")
            } catch (e: IllegalArgumentException) {
                assertNotNull(e.message)
            }
        }
    }

    @Test
    fun importMergesAndNeverOverwritesNewerChanges() {
        val s = phone("A", TestClock())
        s.edit { put(once("t", "2026-12-01")) }
        val backup = Backup.encode(s.data.value, "1.1.0", 1)
        s.edit { put(s.data.value.tasks["t"]!!.copy(title = "újabb")); addShop("tej", 1.0) }
        assertFalse(s.mergeRemote(Backup.decode(backup).data))
        assertEquals("újabb", s.data.value.tasks["t"]!!.title)
    }
}
