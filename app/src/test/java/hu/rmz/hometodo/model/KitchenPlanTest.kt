package hu.rmz.hometodo.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

private fun newStore(dev: String = "A", t0: Long = 1_000): HomeStore {
    var t = t0
    return HomeStore(HomeData(), dev, persist = {}, now = { t++ }).also { it.seedDefaults() }
}

private val tue = LocalDate.of(2026, 12, 1)
private val wed = tue.plusDays(1)
private val thu = tue.plusDays(2)

/** R37: automatikus tervezés napi kerettel. */
class AutoPlanTest {
    private fun household(): HomeStore = newStore().also { s ->
        s.edit {
            put(Member("anna", "Anna", 1))
            put(Member("bela", "Béla", 2))
        }
    }

    private fun HomeStore.task(id: String, minutes: Int, day: LocalDate, who: String?, prio: Int = 3, type: RepeatType = RepeatType.ONCE) =
        edit { saveTask(TaskDef(id, id, assigneeId = who, minutes = minutes, priority = prio, repeat = Repeat(type, day.toString()))) }

    private fun HomeStore.plan(from: LocalDate, to: LocalDate, cap: Int = 180, today: LocalDate = tue) = Planner.autoPlan(data.value, from, to, cap, today)

    @Test
    fun recurringStaysAndLowerPriorityOneTimeTaskIsPushedToTheNextDayWithRoom() {
        val s = household()
        s.task("napi", 120, tue, "anna", type = RepeatType.DAILY)
        s.task("fontos", 45, tue, "anna", prio = 1)
        s.task("raer", 45, tue, "anna", prio = 4)
        val moves = s.plan(tue, tue)
        // kedd: 120 + 45 = 165 ≤ 180, a második már nem fér; szerdán 120 + 45 = 165
        assertEquals(listOf(PlanMove("raer", "raer", tue, wed, "anna", 45)), moves)
        s.edit { applyPlan(moves) }
        val t = s.data.value.tasks["raer"]!!
        assertEquals(wed.toString(), t.repeat.start)
        assertEquals(tue.toString(), t.carriedFrom)
        assertEquals(RepeatType.DAILY, s.data.value.tasks["napi"]!!.repeat.type)
        assertEquals(tue.toString(), s.data.value.tasks["fontos"]!!.repeat.start)
        assertTrue(s.plan(tue, wed).isEmpty())
    }

    @Test
    fun capIsAdjustable() {
        val s = household()
        s.task("a", 120, tue, "anna")
        s.task("b", 120, tue, "anna")
        assertEquals(1, s.plan(tue, tue, cap = 180).size)
        assertTrue(s.plan(tue, tue, cap = 240).isEmpty())
        assertEquals(wed, s.plan(tue, tue, cap = 60).single().to)
    }

    @Test
    fun unassignedOneTimeTasksGoToWhoeverHasRoom() {
        val s = household()
        s.task("anna napi", 170, tue, "anna", type = RepeatType.DAILY)
        s.task("bárkié", 60, tue, null)
        val m = s.plan(tue, tue).single()
        assertEquals(listOf(tue, "bela"), listOf(m.to, m.assigneeId))
        s.edit { applyPlan(listOf(m)) }
        assertEquals("bela", s.data.value.tasks["bárkié"]!!.assigneeId)
        assertNull(s.data.value.tasks["bárkié"]!!.carriedFrom)
    }

    @Test
    fun doneAndPastTasksStayAndAFullDayGetsNothing() {
        val s = household()
        s.task("szerda1", 150, wed, "anna")
        s.task("szerda2", 150, wed, "anna")
        s.task("hetfo", 200, tue.minusDays(1), "anna") // múltbeli, azóta áthozta volna a carry-over
        s.task("kesz", 300, tue, "anna")
        s.edit { setDone(Planner.occ(data, data.tasks["kesz"]!!, OccKind.DATED, tue), true, "anna") }
        val moves = s.plan(tue.minusDays(1), thu)
        // a kész teendő a kedd terhelésébe beszámít, de nem mozdul; szerdáról csütörtökre tolódik az egyik
        assertEquals(listOf("szerda2" to thu), moves.map { it.taskId to it.to })
    }

    @Test
    fun taskLongerThanTheCapGoesToTheFirstFreeDayAndPlanCanSpillPastTheRange() {
        val s = household()
        s.edit { saveTask(TaskDef("kedd-szerda", "kedd-szerda", assigneeId = "anna", minutes = 30, repeat = Repeat(RepeatType.WEEKLY, tue.toString(), days = listOf(2, 3)))) }
        s.task("nagytakarítás", 240, tue, "anna")
        assertEquals(thu, s.plan(tue, tue).single().to)
    }

    @Test
    fun occurrenceReassignmentFoldsIntoTheMovedTask() {
        val s = household()
        s.task("x", 100, tue, "anna")
        s.task("y", 100, tue, "anna")
        s.edit { assign(Planner.occ(data, data.tasks["y"]!!, OccKind.DATED, tue), "bela") }
        s.edit { saveTask(TaskDef("bela kedd", "bela kedd", assigneeId = "bela", minutes = 120, repeat = Repeat(RepeatType.WEEKLY, tue.toString(), days = listOf(2)))) }
        val m = s.plan(tue, tue).single()
        assertEquals(listOf("y", wed, "bela"), listOf(m.taskId, m.to, m.assigneeId))
        s.edit { applyPlan(listOf(m)) }
        assertEquals("bela", s.data.value.tasks["y"]!!.assigneeId)
        assertTrue(s.data.value.assignments[occKey("y", tue.toString())]!!.deleted)
    }

    /** Napi 4 órával tervezve, majd a keretet 6 órára növelve az extra 2 órára visszajönnek a teendők. */
    @Test
    fun raisingTheCapBringsTasksForward() {
        val s = household()
        for (i in 1..4) s.task("t$i", 120, tue, "anna")
        s.edit { applyPlan(s.plan(tue, tue, cap = 240)) }
        fun start(id: String) = s.data.value.tasks[id]!!.repeat.start
        assertEquals(listOf(tue, tue, wed, wed).map { it.toString() }, (1..4).map { start("t$it") })
        val moves = s.plan(tue, tue, cap = 360)
        assertEquals(listOf(PlanMove("t3", "t3", wed, tue, "anna", 120)), moves)
        s.edit { applyPlan(moves) }
        // visszakerült az eredeti határidejére, így már nem „áthozott”
        assertNull(s.data.value.tasks["t3"]!!.carriedFrom)
        assertEquals(tue.toString(), s.data.value.tasks["t4"]!!.carriedFrom)
        assertTrue(s.plan(tue, tue, cap = 360).isEmpty())
    }

    @Test
    fun freeTimeIsFilledByPriorityWithoutExceedingTheCapOrDisplacingTheDaysOwnTasks() {
        val s = household()
        s.task("mai", 60, tue, "anna", prio = 5)
        s.task("raer", 60, wed, "anna", prio = 4)
        s.task("hosszu", 150, wed, "anna", prio = 1)
        s.task("fontos", 60, thu, "anna", prio = 2)
        s.task("becsles nelkul", 0, wed, "anna", prio = 1)
        s.task("tavoli", 10, tue.plusDays(61), "anna", prio = 1)
        s.task("napi", 10, wed, "anna", prio = 1, type = RepeatType.DAILY)
        s.task("beláé", 200, wed, "bela")
        val moves = s.plan(tue, tue, cap = 130)
        // 60 + 60 = 120; a hosszú nem fér, a következő 60 perces már túllépné a keretet
        assertEquals(listOf("fontos" to tue), moves.map { it.taskId to it.to })
        s.edit { applyPlan(moves) }
        val t = s.data.value.tasks["fontos"]!!
        assertEquals(listOf(tue.toString(), thu.toString()), listOf(t.repeat.start, t.carriedFrom))
    }

    @Test
    fun weekIsFilledDayByDayAndUnassignedTasksGoToWhoeverHasTime() {
        val s = household()
        s.task("a", 60, wed, "anna")
        s.task("b", 60, thu, "anna")
        s.task("bela napi", 60, tue, "bela", type = RepeatType.DAILY)
        s.task("barkie", 60, thu.plusDays(3), null)
        val moves = s.plan(tue, thu, cap = 60)
        // az „a” előrehozása helyet ad szerdán a „b”-nek, az pedig csütörtökön a kiosztatlannak
        assertEquals(
            listOf(Triple("a", tue, "anna"), Triple("b", wed, "anna"), Triple("barkie", thu, "anna")),
            moves.map { Triple(it.taskId, it.to, it.assigneeId) },
        )
        s.edit { applyPlan(moves) }
        assertTrue(s.plan(tue, thu, cap = 60).isEmpty())
    }

    @Test
    fun staleMoveIsIgnored() {
        val s = household()
        s.task("a", 200, tue, "anna")
        s.task("b", 100, tue, "anna")
        val m = s.plan(tue, tue)
        s.edit { saveTask(data.tasks["b"]!!.copy(repeat = Repeat(RepeatType.ONCE, thu.toString()))) }
        s.edit { applyPlan(m) }
        assertEquals(thu.toString(), s.data.value.tasks["b"]!!.repeat.start)
    }
}

/** R38: receptkönyvtár, hozzávalók soronként. */
class RecipeTest {
    @Test
    fun ingredientLinesAreParsed() {
        val list = Kitchen.parseIngredients("50 dkg csirkemell\n- 1/2 tk só\nbors\n2 ek olaj\n3 tojás\n1,5 l tej\n2 evőkanál cukor\n\n½ fej hagyma")
        assertEquals(
            listOf(
                Ingredient("csirkemell", 50.0, "dkg"), Ingredient("só", 0.5, "tk"), Ingredient("bors"), Ingredient("olaj", 2.0, "ek"),
                Ingredient("tojás", 3.0, "db"), Ingredient("tej", 1.5, "l"), Ingredient("cukor", 2.0, "ek"), Ingredient("hagyma", 0.5, "fej"),
            ),
            list,
        )
        assertEquals("50 dkg csirkemell\n0,5 tk só\nbors", Kitchen.ingredientsText(list.take(3)))
    }

    @Test
    fun recipesAreSavedValidatedAndDeleted() {
        val s = newStore()
        s.edit { assertNull(saveRecipe(Recipe("x", "  "))) }
        s.edit { saveRecipe(Recipe("r", " Lecsó ", servings = 0, ingredients = Kitchen.parseIngredients("1 kg paprika\n50 dkg paradicsom"))) }
        val r = s.data.value.recipe("r")!!
        assertEquals(listOf("Lecsó", 1, 2), listOf(r.name, r.servings, r.ingredients.size))
        s.edit { addToMenu(tue, "r"); deleteRecipe("r") }
        assertNull(s.data.value.recipe("r"))
        assertTrue(s.data.value.menuOn(tue).isEmpty())
    }

    @Test
    fun recipeConflictIsDetectedAndResolvable() {
        val a = newStore("A")
        a.edit { saveRecipe(Recipe("r", "Pörkölt")) }
        val b = newStore("B", t0 = 5_000)
        b.mergeRemote(a.data.value)
        a.edit { saveRecipe(data.recipes["r"]!!.copy(steps = "lassan")) }
        b.edit { saveRecipe(data.recipes["r"]!!.copy(steps = "gyorsan")) }
        a.mergeRemote(b.data.value)
        val c = a.data.value.conflicts().single()
        assertEquals(RecKind.RECIPE, c.kind)
        a.edit { resolve(RecKind.RECIPE, "r", useOther = false) }
        b.mergeRemote(a.data.value)
        assertTrue(b.data.value.conflicts().isEmpty())
        assertEquals(a.data.value.recipes["r"]!!.steps, b.data.value.recipes["r"]!!.steps)
    }
}

/** R39: leltár. */
class InventoryTest {
    @Test
    fun itemsAreValidatedAndAmountNeverGoesBelowZero() {
        val s = newStore()
        s.edit {
            assertNull(saveInv(InvItem("x", " ")))
            assertNull(saveInv(InvItem("x", "Ibuprofen", amount = -1.0)))
            saveInv(InvItem("ibu", "  Ibuprofen  400 ", place = "Gyógyszerek", amount = 2.0, unit = "csomag", expires = "2027-03-01"))
            saveInv(InvItem("viz", "Ásványvíz", place = "Lenti vésztartalék"))
        }
        val ibu = s.data.value.inventory["ibu"]!!
        assertEquals(listOf("Ibuprofen 400", "2 csomag", LocalDate.of(2027, 3, 1)), listOf(ibu.name, ibu.qtyText, ibu.expiryDate))
        s.edit { adjustInv("ibu", -1.0); adjustInv("ibu", -1.0); adjustInv("ibu", -1.0) }
        assertEquals(0.0, s.data.value.inventory["ibu"]!!.amount!!, 0.0)
        assertFalse(s.data.value.inventory["ibu"]!!.inStock)
        // meg nem számolt tétel: „van”, a +/- nem hat
        s.edit { adjustInv("viz", 1.0) }
        assertNull(s.data.value.inventory["viz"]!!.amount)
        assertTrue(s.data.value.inventory["viz"]!!.inStock)
        s.edit { deleteInv("viz") }
        assertEquals(listOf("ibu"), s.data.value.liveInventory.map { it.id })
    }

    @Test
    fun inventoryRecipesAndMenuSyncAndSurviveBackup() {
        val a = newStore("A")
        a.edit {
            saveInv(InvItem("i", "Rizs", place = "Kamra", amount = 1.0, unit = "kg"))
            saveRecipe(Recipe("r", "Rizottó", ingredients = listOf(Ingredient("rizs", 30.0, "dkg"))))
            addToMenu(tue, "r")
        }
        val b = newStore("B", t0 = 9_000)
        assertTrue(b.mergeRemote(a.data.value))
        assertEquals(a.data.value.inventory, b.data.value.inventory)
        assertEquals(listOf("Rizottó"), b.data.value.menuOn(tue).map { it.name })
        // összefésülés kommutatív
        b.edit { adjustInv("i", 1.0) }
        assertEquals(a.data.value.merge(b.data.value), b.data.value.merge(a.data.value))
        // mentés és visszatöltés
        val loaded = Backup.decode(Backup.encode(b.data.value, "test", 0)).data
        assertEquals(b.data.value.recipes, loaded.recipes)
        assertEquals(b.data.value.inventory, loaded.inventory)
        assertEquals(b.data.value.menu, loaded.menu)
        // régi (1.5.1) adat a három új rész nélkül is beolvasható
        val old = Backup.decode("""{"members":{},"tasks":{}}""").data
        assertTrue(old.recipes.isEmpty() && old.inventory.isEmpty() && old.menu.isEmpty())
    }
}

/** R40: heti menü a leltár alapján, hiányzók a Lidl listára. */
class MenuPlanTest {
    private val paprikas = Recipe("paprikas", "Csirkepaprikás", ingredients = Kitchen.parseIngredients("50 dkg csirkemell\n2 fej hagyma\n1 ek pirospaprika\n2 dl tejföl"))
    private val rantotta = Recipe("rantotta", "Rántotta", ingredients = Kitchen.parseIngredients("6 tojás\nsó"))
    private val omlett = Recipe("omlett", "Omlett", ingredients = Kitchen.parseIngredients("4 tojás\n10 dkg sajt"))
    private val bab = Recipe("bab", "Babgulyás", ingredients = Kitchen.parseIngredients("50 dkg bab\n1 db répa"))

    private fun kitchen(): HomeStore = newStore().also { s ->
        s.edit {
            listOf(paprikas, rantotta, omlett, bab).forEach { saveRecipe(it) }
            saveInv(InvItem("csirke", "Csirke mell", place = "Fagyasztó", amount = 0.6, unit = "kg"))
            saveInv(InvItem("hagyma", "hagyma", place = "Kamra", amount = 5.0, unit = "fej"))
            saveInv(InvItem("pp", "Pirospaprika", place = "Kamra"))
            saveInv(InvItem("tejfol", "tejföl", place = "Hűtő", amount = 100.0, unit = "ml"))
            saveInv(InvItem("tojas", "Tojás", place = "Hűtő", amount = 6.0, unit = "db", expires = "2026-12-05"))
            saveInv(InvItem("so", "só", place = "Kamra"))
        }
    }

    @Test
    fun ingredientsAreComparedWithUnitConversion() {
        val inv = kitchen().data.value.liveInventory
        val c = Kitchen.check(paprikas, inv)
        // 50 dkg csirkemell = 0,5 kg ≤ 0,6 kg; tejföl: 2 dl kell, 100 ml van → részben, hiányzik 1 dl
        assertEquals(listOf(Have.YES, Have.YES, Have.YES, Have.PARTLY), c.items.map { it.have })
        assertEquals(listOf(Ingredient("tejföl", 1.0, "dl")), c.missing)
        assertEquals(listOf(Have.NO, Have.NO), Kitchen.check(bab, inv).items.map { it.have })
        assertEquals(1.0, Kitchen.check(rantotta, inv).ratio, 0.0)
    }

    @Test
    fun suggestionPrefersAvailableIngredientsUsesUpStockAndAvoidsRepeats() {
        val s = kitchen()
        s.edit { addToMenu(thu, "bab") } // a csütörtök már be van tervezve
        val plan = Kitchen.suggest(s.data.value, listOf(tue, wed, thu, thu.plusDays(1)))
        // kedd: rántotta (minden megvan) → elfogy a 6 tojás; szerda: paprikás (3,5/4); csütörtök marad; péntek: omlett
        assertEquals(mapOf(tue to "rantotta", wed to "paprikas", thu.plusDays(1) to "omlett"), plan)
        s.edit { applyMenu(plan) }
        assertEquals(listOf("Babgulyás"), s.data.value.menuOn(thu).map { it.name })
        assertEquals(listOf("Rántotta"), s.data.value.menuOn(tue).map { it.name })
        // tele hét: nincs mit javasolni
        assertTrue(Kitchen.suggest(s.data.value, listOf(tue, wed, thu, thu.plusDays(1))).isEmpty())
    }

    @Test
    fun earlierDaysUseUpTheStockForLaterSuggestions() {
        val s = newStore()
        s.edit {
            saveRecipe(Recipe("nokedli", "Tojásos nokedli", ingredients = Kitchen.parseIngredients("6 tojás\n50 dkg liszt")))
            saveRecipe(Recipe("rantotta", "Rántotta", ingredients = Kitchen.parseIngredients("6 tojás")))
            saveRecipe(Recipe("teszta", "Krumplis tészta", ingredients = Kitchen.parseIngredients("50 dkg krumpli\n50 dkg tészta")))
            saveInv(InvItem("t", "tojás", amount = 6.0, unit = "db"))
            saveInv(InvItem("l", "liszt", amount = 1.0, unit = "kg"))
            saveInv(InvItem("k", "krumpli", amount = 1.0, unit = "kg"))
        }
        // kedden elfogy a 6 tojás, így szerdán a nokedlihez már csak a liszt van meg (½), mint a tésztához a krumpli
        assertEquals(mapOf(tue to "rantotta", wed to "teszta", thu to "nokedli"), Kitchen.suggest(s.data.value, listOf(tue, wed, thu)))
    }

    @Test
    fun missingIngredientsAreSummedOverTheWeekAndGoToLidl() {
        val s = kitchen()
        s.edit {
            addToMenu(tue, "rantotta")
            addToMenu(wed, "omlett")
            addToMenu(thu, "paprikas")
            addToMenu(thu, "bab")
        }
        val missing = Kitchen.missing(s.data.value, listOf(tue, wed, thu))
        // 6 tojás megvan a rántottára, az omletthez 4 hiányzik
        assertEquals(
            listOf(Ingredient("bab", 50.0, "dkg"), Ingredient("répa", 1.0, "db"), Ingredient("sajt", 10.0, "dkg"), Ingredient("tejföl", 1.0, "dl"), Ingredient("tojás", 4.0, "db")),
            missing,
        )
        s.edit { deleteStore("store-2") } // nincs Lidl: létrejön
        var n = 0
        s.edit { n = addMissingToShop(missing + Ingredient("olaj", 2.0, "ek"), lidlStore(), "anna") }
        assertEquals(6, n)
        val lidl = s.data.value.liveStores.single { it.name == "Lidl" }
        val items = s.data.value.openShopItems(lidl.id).associate { it.name to it.qtyText }
        assertEquals(mapOf("bab" to "50 dkg", "répa" to "1 db", "sajt" to "10 dkg", "tejföl" to "1 dl", "tojás" to "4 db", "olaj" to "1 db"), items)
    }

    @Test
    fun cookingSubtractsFromInventoryAndUndoAddsBack() {
        val s = kitchen()
        s.edit { addToMenu(tue, "paprikas") }
        s.edit { setCooked(tue, "paprikas", true) }
        val inv = s.data.value.inventory
        assertEquals(0.1, inv["csirke"]!!.amount!!, 1e-9)
        assertEquals(3.0, inv["hagyma"]!!.amount!!, 1e-9)
        assertEquals(0.0, inv["tejfol"]!!.amount!!, 1e-9)
        assertNull(inv["pp"]!!.amount)
        assertEquals(listOf("paprikas"), s.data.value.menu[tue.toString()]!!.cooked)
        // kétszer nem von le
        s.edit { setCooked(tue, "paprikas", true) }
        assertEquals(3.0, s.data.value.inventory["hagyma"]!!.amount!!, 1e-9)
        // elkészült recept nem számít a hiányzók közé
        assertTrue(Kitchen.missing(s.data.value, listOf(tue)).isEmpty())
        s.edit { setCooked(tue, "paprikas", false) }
        assertEquals(0.6, s.data.value.inventory["csirke"]!!.amount!!, 1e-9)
        assertEquals(5.0, s.data.value.inventory["hagyma"]!!.amount!!, 1e-9)
    }

    @Test
    fun menuDaysMergeAndCanBeCleared() {
        val s = kitchen()
        s.edit { addToMenu(tue, "rantotta"); addToMenu(tue, "omlett"); addToMenu(tue, "rantotta") }
        assertEquals(listOf("Rántotta", "Omlett"), s.data.value.menuOn(tue).map { it.name })
        s.edit { removeFromMenu(tue, "rantotta") }
        assertEquals(listOf("Omlett"), s.data.value.menuOn(tue).map { it.name })
        assertNotNull(s.data.value.menu[tue.toString()])
    }
}
