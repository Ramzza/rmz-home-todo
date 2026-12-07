package hu.rmz.hometodo.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** R27: egyéni ismétlődés („minden N nap / hét / hónap / év”). */
class CustomRepeatTest {
    private val start = LocalDate.of(2026, 12, 7) // hétfő

    private fun occurrences(r: Repeat, from: LocalDate, years: Long): List<LocalDate> =
        generateSequence(from) { it.plusDays(1) }.takeWhile { it < from.plusYears(years) }.filter { Planner.occursOn(r, it) }.toList()

    @Test
    fun yearlyRepeatsOnTheSameDayEveryYear() {
        val r = CustomRepeat.of(1, RepeatUnit.YEAR, start)
        assertEquals(listOf(start, start.plusYears(1), start.plusYears(2)), occurrences(r, start, 3))
    }

    @Test
    fun everyTwoYearsSkipsTheYearBetween() {
        val r = CustomRepeat.of(2, RepeatUnit.YEAR, start)
        assertEquals(listOf(start, start.plusYears(2)), occurrences(r, start, 4))
    }

    @Test
    fun everyThreeMonthsOnTheStartDay() {
        val r = CustomRepeat.of(3, RepeatUnit.MONTH, start)
        assertEquals(listOf(start, start.plusMonths(3), start.plusMonths(6), start.plusMonths(9)), occurrences(r, start, 1))
    }

    @Test
    fun everyNDaysAndEveryNWeeksOnTheStartWeekday() {
        assertEquals(listOf(start, start.plusDays(10), start.plusDays(20)), occurrences(CustomRepeat.of(10, RepeatUnit.DAY, start), start, 1).take(3))
        assertEquals(listOf(start, start.plusWeeks(2), start.plusWeeks(4)), occurrences(CustomRepeat.of(2, RepeatUnit.WEEK, start), start, 1).take(3))
    }

    @Test
    fun leapDayFallsBackToTheMonthEnd() {
        val r = CustomRepeat.of(1, RepeatUnit.YEAR, LocalDate.of(2028, 2, 29))
        assertTrue(Planner.occursOn(r, LocalDate.of(2029, 2, 28)))
        assertTrue(Planner.occursOn(r, LocalDate.of(2032, 2, 29)))
        assertFalse(Planner.occursOn(r, LocalDate.of(2032, 2, 28)))
    }

    @Test
    fun intervalIsClampedToASaneRange() {
        assertEquals(1, CustomRepeat.of(0, RepeatUnit.MONTH, start).interval)
        assertEquals(CustomRepeat.MAX_YEARS, CustomRepeat.yearsOf(CustomRepeat.of(500, RepeatUnit.YEAR, start)))
    }

    /** Csak a régi verziók által is ismert típusokat használja, így az 1.2.0 is ugyanazokat a napokat látja (R23). */
    @Test
    fun storedWithTypesOlderVersionsKnow() {
        val r = CustomRepeat.of(1, RepeatUnit.YEAR, start)
        assertEquals(Repeat(RepeatType.MONTHLY, "2026-12-07", interval = 12, dayOfMonth = 7), r)
        assertEquals(Repeat(RepeatType.EVERY_N_DAYS, "2026-12-07", interval = 10), CustomRepeat.of(10, RepeatUnit.DAY, start))
        assertEquals(Repeat(RepeatType.WEEKLY, "2026-12-07", interval = 2, days = listOf(1)), CustomRepeat.of(2, RepeatUnit.WEEK, start))
        val json = Json { encodeDefaults = true }
        assertTrue(json.encodeToString(Repeat.serializer(), r).contains("\"type\":\"MONTHLY\""))
    }

    @Test
    fun yearsAreRecognisedFromMonthlyMultiplesOfTwelve() {
        assertEquals(1, CustomRepeat.yearsOf(CustomRepeat.of(1, RepeatUnit.YEAR, start)))
        assertEquals(2, CustomRepeat.yearsOf(Repeat(RepeatType.MONTHLY, "2026-12-07", interval = 24, dayOfMonth = 7)))
        assertNull(CustomRepeat.yearsOf(CustomRepeat.of(3, RepeatUnit.MONTH, start)))
        assertNull(CustomRepeat.yearsOf(Repeat(RepeatType.EVERY_N_DAYS, "2026-12-07", interval = 12)))
    }

    @Test
    fun hungarianTexts() {
        assertEquals("Évente, dec. 7.", Hu.repeat(CustomRepeat.of(1, RepeatUnit.YEAR, start)))
        assertEquals("2 évente, dec. 7.", Hu.repeat(CustomRepeat.of(2, RepeatUnit.YEAR, start)))
        assertEquals("3 havonta, 7. napon", Hu.repeat(CustomRepeat.of(3, RepeatUnit.MONTH, start)))
        assertEquals("Évente, febr. 29.", Hu.repeat(CustomRepeat.of(1, RepeatUnit.YEAR, LocalDate.of(2028, 2, 29))))
    }

    @Test
    fun yearlyTasksGetTheirOwnGroup() {
        assertEquals(FreqGroup.YEARLY, FreqGroup.of(CustomRepeat.of(1, RepeatUnit.YEAR, start)))
        assertEquals(FreqGroup.MONTHLY, FreqGroup.of(CustomRepeat.of(3, RepeatUnit.MONTH, start)))
    }

    @Test
    fun nextDueLooksFarEnoughAheadForRareTasks() {
        val filter = TaskDef("f", "Vízszűrő csere", repeat = CustomRepeat.of(3, RepeatUnit.YEAR, start))
        var t = 1_000L
        val s = HomeStore(HomeData(), "A", persist = {}, now = { t++ })
        s.edit { put(filter) }
        assertEquals(start, Planner.nextDue(s.data.value, filter, start))
        s.edit { setDone(Planner.occ(data, filter, OccKind.DATED, start), true, null) }
        assertEquals(start.plusYears(3), Planner.nextDue(s.data.value, filter, start))
    }
}
