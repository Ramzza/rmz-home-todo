package hu.rmz.hometodo.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import hu.rmz.hometodo.AppContainer
import hu.rmz.hometodo.AppRoot
import hu.rmz.hometodo.data.PlainKeyProtector
import hu.rmz.hometodo.model.InvItem
import hu.rmz.hometodo.model.Kitchen
import hu.rmz.hometodo.model.OccGroup
import hu.rmz.hometodo.model.OccSort
import hu.rmz.hometodo.model.Planner
import hu.rmz.hometodo.model.Recipe
import hu.rmz.hometodo.model.Repeat
import hu.rmz.hometodo.model.RepeatType
import hu.rmz.hometodo.model.TaskDef
import hu.rmz.hometodo.sync.NoopSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Automatikus tervezés (R37), receptek (R38), leltár (R39) és heti menü (R40) a valódi képernyőkön. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class HomeFlowTest {
    @get:Rule
    val rule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 1) // kedd
    private lateinit var app: AppState

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        var t = today.atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val c = AppContainer(ctx, PlainKeyProtector, syncFactory = { NoopSync() }, now = { t++ })
        app = AppState(c, clockToday = { today })
        rule.setContent { HomeTheme { AppRoot(app) } }
        rule.onNodeWithTag("myName").performTextInput("Anna")
        rule.onNodeWithTag("partnerName").performTextInput("Béla")
        tapTag("create")
    }

    private fun tapTag(tag: String) {
        val n = rule.onNodeWithTag(tag)
        runCatching { n.performScrollTo() }
        n.performClick()
        rule.waitForIdle()
    }

    /** Lusta lista sora: odagörget, majd szemantikus kattintás. */
    private fun tapIn(list: String, tag: String) {
        rule.onNodeWithTag(list).performScrollToNode(hasTestTag(tag))
        rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private val anna get() = app.store.data.value.liveMembers.first { it.name == "Anna" }.id
    private fun task(title: String) = app.store.data.value.liveTasks.single { it.title == title }

    @Test
    fun dayPlanPushesOneTimeTasksOverTheCapAfterConfirmation() {
        app.store.edit {
            saveTask(TaskDef("a", "Ablakpucolás", assigneeId = anna, minutes = 120, repeat = Repeat(RepeatType.ONCE, today.toString()), priority = 1))
            saveTask(TaskDef("b", "Szekrény rendezése", assigneeId = anna, minutes = 90, repeat = Repeat(RepeatType.ONCE, today.toString())))
        }
        tapTag("autoPlanDay")
        rule.onNodeWithText("Napi keret: 3 óra/fő", substring = true).assertIsDisplayed()
        // Anna mai ismétlődő teendője (mosogatás, 15 perc) marad; a kevésbé fontos egyszeri holnapra kerül
        rule.onNodeWithTag("move:Szekrény rendezése").assertIsDisplayed()
        assertEquals(today.toString(), task("Szekrény rendezése").repeat.start) // jóváhagyás előtt nem változik
        tapTag("applyPlan")
        assertEquals(today.plusDays(1).toString(), task("Szekrény rendezése").repeat.start)
        assertEquals(today.toString(), task("Ablakpucolás").repeat.start)
        assertEquals(RepeatType.DAILY, task("Mosogatás / mosogatógép").repeat.type)
    }

    /** Több szabad idő: a későbbi egyszeri teendők előre jönnek; ami ki van véve a javaslatból, marad. */
    @Test
    fun planBringsLaterTasksForwardExceptTheUnticked() {
        app.store.edit {
            saveTask(TaskDef("a", "Ablakpucolás", assigneeId = anna, minutes = 60, repeat = Repeat(RepeatType.ONCE, today.plusDays(3).toString())))
            saveTask(TaskDef("b", "Fogorvos", assigneeId = anna, minutes = 30, repeat = Repeat(RepeatType.ONCE, today.plusDays(5).toString())))
        }
        tapTag("autoPlanDay")
        rule.onNodeWithTag("move:Ablakpucolás").assertIsDisplayed()
        tapTag("move:Fogorvos")
        tapTag("applyPlan")
        assertEquals(today.toString(), task("Ablakpucolás").repeat.start)
        assertEquals(today.plusDays(5).toString(), task("Fogorvos").repeat.start)
    }

    /** A tervezés a fejlécben van, a szinkronizálás nem; múltbeli napra és más fülön nincs tervezés. */
    @Test
    fun headerHasPlanningInsteadOfSync() {
        rule.onNodeWithContentDescription("Nap tervezése").assertIsEnabled()
        rule.onNodeWithContentDescription("Szinkronizálás").assertDoesNotExist()
        tapTag("dayPrev")
        rule.onNodeWithTag("autoPlanDay").assertIsNotEnabled()
        tapTag("tab:WEEK")
        rule.onNodeWithContentDescription("Hét tervezése").assertIsEnabled()
        tapTag("tab:TASKS")
        rule.onNodeWithTag("autoPlanDay").assertDoesNotExist()
        rule.onNodeWithTag("autoPlanWeek").assertDoesNotExist()
    }

    /** R41: alapból kategóriák szerint, a menüből átállítható, és megmarad. */
    @Test
    fun dayViewGroupingAndSortingCanBeChanged() {
        rule.onNodeWithTag("occGroup:Ma:🧹 Házimunka").assertIsDisplayed()
        tapTag("arrange")
        tapTag("occGroupBy:DURATION")
        tapTag("occSortBy:DURATION")
        assertEquals(listOf(OccGroup.DURATION, OccSort.DURATION), app.config.value.value.let { listOf(it.occGroup, it.occSort) })
        rule.onNodeWithTag("occGroup:Ma:🧹 Házimunka").assertDoesNotExist()
        rule.onNodeWithTag("occGroup:Ma:Legfeljebb 15 perc").assertExists()
    }

    /** R41: a kész teendő a Ma lista legvégére kerül, a többi rész (pl. a heti teendők) után. */
    @Test
    fun doneTaskMovesBelowEveryOtherSection() {
        val title = "Mosogatás / mosogatógép"
        tapTag("compact") // így minden rész kifér a képernyőre
        fun top(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().top
        assertTrue(top("occ:$title") < top("occ:Porszívózás"))
        tapTag("check:$title")
        assertTrue(top("occ:$title") > top("occ:Porszívózás"))
        rule.onNodeWithText(Planner.DONE_TITLE).assertIsDisplayed()
        rule.onNodeWithText("Mára nincs több teendő. 🎉").assertIsDisplayed()
        tapTag("check:$title")
        rule.onNodeWithText(Planner.DONE_TITLE).assertDoesNotExist()
        assertTrue(top("occ:$title") < top("occ:Porszívózás"))
    }

    @Test
    fun weekPlanUsesTheCapFromSettings() {
        tapTag("settings")
        tapTag("cap:60")
        assertEquals(60, app.config.value.value.dailyCapMinutes)
        app.back()
        rule.waitForIdle()
        app.store.edit {
            saveTask(TaskDef("x", "Kerti munka", assigneeId = anna, minutes = 45, repeat = Repeat(RepeatType.ONCE, today.toString()), priority = 1))
            saveTask(TaskDef("y", "Csempézés", assigneeId = anna, minutes = 45, repeat = Repeat(RepeatType.ONCE, today.toString())))
        }
        tapTag("tab:WEEK")
        tapTag("autoPlanWeek")
        rule.onNodeWithText("Napi keret: 1 óra/fő", substring = true).assertIsDisplayed()
        tapTag("applyPlan")
        // kedden Annának 15 perc mosogatása van: 15 + 45 belefér az 1 órába, a második 45 perc már nem;
        // szerdán locsolás is van (15 + 10 + 45 > 60), így csütörtökre kerül
        assertEquals(today.toString(), task("Kerti munka").repeat.start)
        assertEquals(today.plusDays(2).toString(), task("Csempézés").repeat.start)
    }

    @Test
    fun recipeIsAddedComparedWithInventoryAndPutOnTheMenu() {
        app.store.edit { saveInv(InvItem("t", "Tojás", place = "Hűtő", amount = 10.0, unit = "db")) }
        tapTag("tab:HOME")
        tapTag("home:RECIPES")
        tapTag("fab")
        rule.onNodeWithTag("recipeName").performTextInput("Rántotta")
        rule.onNodeWithTag("recipeIngredients").performTextInput("4 tojás\n2 dkg vaj")
        tapTag("recipeSave")
        val r = app.store.data.value.liveRecipes.single()
        assertEquals(listOf("tojás", "vaj"), r.ingredients.map { it.name })
        rule.onNodeWithTag("recipe:Rántotta").assert(hasText("1/2 hozzávaló megvan", substring = true))
        tapIn("homeList", "recipe:Rántotta")
        rule.onNodeWithTag("ing:tojás").assert(hasText("✓", substring = true))
        rule.onNodeWithTag("ing:vaj").assert(hasText("✗", substring = true))
        tapTag("toMenu:$today")
        assertEquals(listOf("Rántotta"), app.store.data.value.menuOn(today).map { it.name })
    }

    @Test
    fun inventoryItemIsAddedByPlaceAndCounted() {
        tapTag("tab:HOME")
        tapTag("home:INVENTORY")
        tapTag("fab")
        rule.onNodeWithTag("invName").performTextInput("Algopyrin")
        tapTag("place:Gyógyszerek")
        rule.onNodeWithTag("invAmount").performTextInput("2")
        tapTag("invSave")
        val i = app.store.data.value.liveInventory.single()
        assertEquals(listOf("Algopyrin", "Gyógyszerek", 2.0), listOf(i.name, i.place, i.amount))
        rule.onNodeWithTag("invGroup:Gyógyszerek").assertIsDisplayed()
        tapTag("invPlus:Algopyrin")
        assertEquals(3.0, app.store.data.value.liveInventory.single().amount!!, 0.0)
        tapTag("invMinus:Algopyrin")
        assertEquals(2.0, app.store.data.value.liveInventory.single().amount!!, 0.0)
        // lejárt tétel figyelmeztetés
        app.store.edit { saveInv(InvItem("v", "Konzerv", place = "Lenti vésztartalék", expires = today.minusDays(3).toString())) }
        rule.onNodeWithTag("invExpiring").assertIsDisplayed()
        rule.onNodeWithTag("invMeta:Konzerv", useUnmergedTree = true).assert(hasText("lejárt", substring = true))
    }

    @Test
    fun weeklyMenuIsSuggestedFromInventoryAndMissingGoToLidl() {
        app.store.edit {
            saveRecipe(Recipe("r1", "Rántotta", ingredients = Kitchen.parseIngredients("6 tojás")))
            saveRecipe(Recipe("r2", "Lecsó", ingredients = Kitchen.parseIngredients("1 kg paprika\n2 db tojás")))
            saveInv(InvItem("t", "Tojás", place = "Hűtő", amount = 6.0, unit = "db"))
        }
        tapTag("tab:HOME")
        tapTag("menuSuggest")
        val d = app.store.data.value
        // kedd–vasárnap: elöl a rántotta (minden megvan), utána a lecsó
        assertEquals(listOf("Rántotta"), d.menuOn(today).map { it.name })
        assertEquals(listOf("Lecsó"), d.menuOn(today.plusDays(1)).map { it.name })
        assertTrue((0..5L).all { d.menuOn(today.plusDays(it)).isNotEmpty() })
        tapTag("menuMissing")
        rule.onNodeWithTag("missing:paprika").assertIsDisplayed()
        tapTag("missingAdd")
        val lidl = app.store.data.value.liveStores.single { it.name == "Lidl" }.id
        val names = app.store.data.value.openShopItems(lidl).map { it.name }.toSet()
        assertTrue(names.containsAll(setOf("paprika", "tojás")))
        // elkészült: levonás a leltárból
        tapIn("homeList", "cooked:$today:Rántotta")
        assertEquals(0.0, app.store.data.value.inventory["t"]!!.amount!!, 0.0)
    }
}
