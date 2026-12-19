package hu.rmz.hometodo.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import hu.rmz.hometodo.AppContainer
import hu.rmz.hometodo.AppRoot
import hu.rmz.hometodo.data.PlainKeyProtector
import hu.rmz.hometodo.model.Category
import hu.rmz.hometodo.model.CustomRepeat
import hu.rmz.hometodo.model.GENERAL_STORE
import hu.rmz.hometodo.model.RepeatUnit
import hu.rmz.hometodo.model.Planner
import hu.rmz.hometodo.model.TaskSort
import androidx.compose.ui.test.assert
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import hu.rmz.hometodo.model.RepeatType
import hu.rmz.hometodo.model.Stamp
import hu.rmz.hometodo.model.TaskDef
import androidx.compose.ui.test.performScrollToNode
import hu.rmz.hometodo.model.conflicts
import hu.rmz.hometodo.sync.NoopSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/** A valódi képernyők végigjárása Robolectricen, hálózat nélkül. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class AppFlowTest {
    @get:Rule
    val rule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 1) // kedd
    /** A telefon órája szerinti mai nap; a tesztek léptethetik (R29). */
    private var clock = today
    private lateinit var app: AppState
    private lateinit var sync: NoopSync

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        // Az óra a rögzített „ma” napján jár, így a kimutatás hete sem függ a valódi dátumtól.
        var t = today.atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val c = AppContainer(ctx, PlainKeyProtector, syncFactory = { NoopSync().also { sync = it } }, now = { t++ })
        app = AppState(c, clockToday = { clock })
        rule.setContent { HomeTheme { AppRoot(app) } }
    }

    private fun tap(text: String) {
        val n = rule.onNode(hasText(text) and hasClickAction())
        runCatching { n.performScrollTo() }
        n.performClick()
        rule.waitForIdle()
    }

    /** A feladatlista lusta sorához előbb odagörget. */
    private fun tapTask(title: String) {
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("task:$title"))
        // szemantikus kattintás: a görgetés után a sor a + gomb alá kerülhet
        rule.onNodeWithTag("task:$title").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    /** A Ma lista sorára: odagörget, majd szemantikus kattintás (a kész teendő a lista alján van, R41). */
    private fun tapToday(tag: String) {
        rule.onNodeWithTag("todayList").performScrollToNode(hasTestTag(tag))
        rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun tapTag(tag: String) {
        val n = rule.onNodeWithTag(tag)
        runCatching { n.performScrollTo() }
        n.performClick()
        rule.waitForIdle()
    }

    private fun createHousehold() {
        rule.onNodeWithTag("myName").performTextInput("Anna")
        rule.onNodeWithTag("partnerName").performTextInput("Béla")
        tapTag("create")
    }

    @Test
    fun setupCreatesHouseholdMembersAndSamples() {
        createHousehold()
        val d = app.store.data.value
        assertEquals(listOf("Anna", "Béla"), d.liveMembers.map { it.name })
        assertEquals(d.liveMembers.first { it.name == "Anna" }.id, app.me)
        assertNotNull(app.config.household())
        assertTrue(d.liveTasks.size >= 5)
        rule.onNodeWithTag("load:Mai teendők").assertIsDisplayed()
    }

    @Test
    fun oneTapCompletesTodayTaskAndCanUndo() {
        createHousehold()
        val title = "Mosogatás / mosogatógép"
        rule.onNodeWithTag("check:$title").assertIsOff()
        tapToday("check:$title")
        rule.onNodeWithTag("check:$title").assertIsOn()
        val occ = Planner.today(app.store.data.value, today, 0).today.first { it.task.title == title }
        assertTrue(occ.done)
        assertEquals(app.me, occ.doneBy)
        tapToday("check:$title")
        rule.onNodeWithTag("check:$title").assertIsOff()
    }

    @Test
    fun addTaskThroughEditor() {
        createHousehold()
        tapTag("tab:TASKS")
        tapTag("fab")
        rule.onNodeWithTag("title").performTextInput("Ablakpucolás")
        tapTag("repeat:WEEKLY_ANY")
        tapTag("save")
        rule.onNodeWithTag("task:Ablakpucolás").assertIsDisplayed()
        val t = app.store.data.value.liveTasks.single { it.title == "Ablakpucolás" }
        assertEquals(RepeatType.WEEKLY_ANY, t.repeat.type)
        assertEquals(app.me, t.assigneeId)
    }

    /** R27: egyéni ismétlődés a szerkesztőben, pl. vízszűrő csere évente, valami 3 havonta. */
    @Test
    fun customRepeatYearlyAndEveryThreeMonths() {
        createHousehold()
        tapTag("tab:TASKS")
        tapTag("fab")
        rule.onNodeWithTag("title").performTextInput("Vízszűrő csere")
        tapTag("repeat:CUSTOM")
        tapTag("unit:YEAR")
        rule.onNodeWithTag("customPreview").assert(hasText("Évente, dec. 1.", substring = true))
        tapTag("save")
        val filter = app.store.data.value.liveTasks.single { it.title == "Vízszűrő csere" }
        assertEquals(CustomRepeat.of(1, RepeatUnit.YEAR, today), filter.repeat)
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("group:YEARLY"))
        rule.onNodeWithTag("group:YEARLY").assertIsDisplayed()
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("task:Vízszűrő csere"))
        rule.onNodeWithTag("task:Vízszűrő csere").assert(hasText("Évente, dec. 1.", substring = true))

        // újra megnyitva az egyéni, évenkénti beállítás látszik
        tapTask("Vízszűrő csere")
        rule.onNodeWithTag("repeat:CUSTOM").assertIsSelected()
        rule.onNodeWithTag("unit:YEAR").assertIsSelected()
        rule.onNodeWithTag("interval").assert(hasText("1"))
        tapTag("save")
        assertEquals(filter.repeat, app.store.data.value.tasks[filter.id]!!.repeat)

        tapTag("fab")
        rule.onNodeWithTag("title").performTextInput("Légkondi szűrő")
        tapTag("repeat:CUSTOM")
        tapTag("unit:MONTH")
        rule.onNodeWithTag("interval").performTextReplacement("3")
        rule.onNodeWithTag("customPreview").assert(hasText("3 havonta, 1. napon", substring = true))
        tapTag("save")
        assertEquals(CustomRepeat.of(3, RepeatUnit.MONTH, today), app.store.data.value.liveTasks.single { it.title == "Légkondi szűrő" }.repeat)
    }

    @Test
    fun shoppingOneTapIntoStoreWithQuantityAndUnit() {
        createHousehold()
        tapTag("tab:SHOPPING")
        rule.onNodeWithTag("shopName").performTextInput("alma")
        rule.onNodeWithTag("shopAmount").performTextReplacement("2")
        tapTag("unit:kg")
        tapTag("addTo:Lidl")
        rule.onNodeWithTag("storeGroup:Lidl").assertIsDisplayed()
        rule.onNodeWithTag("shop:alma").assertIsDisplayed()
        val item = app.store.data.value.liveShopping.single()
        assertEquals(listOf("alma", 2.0, "kg", "Lidl"), listOf(item.name, item.amount, item.unit, app.store.data.value.store(item.storeId)?.name))
        assertEquals(app.me, item.addedBy)
        // a bevásárlás feladat kapcsolata a listával
        rule.onNodeWithText("Következő bevásárlás: Nagybevásárlás", substring = true).assertIsDisplayed()
    }

    @Test
    fun shoppingQuantityDefaultsToOnePieceAndIsRequired() {
        createHousehold()
        tapTag("tab:SHOPPING")
        // alapból 1 db
        rule.onNodeWithTag("shopAmount").assert(hasText("1"))
        rule.onNodeWithTag("shopName").performTextInput("kenyér")
        tapTag("addTo:$GENERAL_STORE")
        val bread = app.store.data.value.liveShopping.single()
        assertEquals(listOf("kenyér", 1.0, "db", null), listOf(bread.name, bread.amount, bread.unit, bread.storeId))
        rule.onNodeWithTag("shopAmount").assert(hasText("1"))
        // kitörölt mennyiséggel nem kerül fel
        rule.onNodeWithTag("shopName").performTextInput("tej")
        rule.onNodeWithTag("shopAmount").performTextReplacement("")
        tapTag("addTo:$GENERAL_STORE")
        rule.onNodeWithTag("shopError").assertIsDisplayed()
        assertEquals(1, app.store.data.value.liveShopping.size)
        rule.onNodeWithTag("shopAmount").performTextInput("3")
        tapTag("addTo:$GENERAL_STORE")
        val item = app.store.data.value.liveShopping.single { it.name == "tej" }
        assertEquals(listOf("tej", 3.0, "db", null), listOf(item.name, item.amount, item.unit, item.storeId))
        rule.onNodeWithTag("storeGroup:$GENERAL_STORE").assertIsDisplayed()
        // gyors beírás mennyiséggel együtt
        rule.onNodeWithTag("shopName").performTextInput("1,5 l kóla")
        tapTag("addTo:Penny")
        val cola = app.store.data.value.liveShopping.single { it.name == "kóla" }
        assertEquals(1.5 to "l", cola.amount to cola.unit)
    }

    @Test
    fun newStoreGetsItsOwnOneTapButton() {
        createHousehold()
        tapTag("tab:SHOPPING")
        rule.onNodeWithTag("shopName").performTextInput("sampon")
        rule.onNodeWithTag("newStore").assertIsDisplayed()
        // (A párbeszédablakok Robolectricen nem tesztelhetők; az üzlet felvétele a modelltesztekben is szerepel.)
        app.store.edit { addStore("Rossmann") }
        rule.waitForIdle()
        tapTag("addTo:Rossmann")
        rule.onNodeWithTag("storeGroup:Rossmann").assertIsDisplayed()
    }

    /** R34: kipipálva eltűnik a venni valók közül, de a listán marad, és a pipa kivételével újra kell. */
    @Test
    fun tickedItemStaysOnThePermanentListAndCanBeNeededAgain() {
        createHousehold()
        val lidl = app.store.data.value.liveStores.first { it.name == "Lidl" }.id
        app.addShop("tej", 2.0, "l", lidl, "Tejtermékek")
        app.addShop("sampon", 1.0, "db", null)
        tapTag("tab:SHOPPING")
        rule.onNodeWithTag("shopCategory:Tejtermék").assertIsDisplayed()
        tapTag("shopCheck:tej")
        rule.onNodeWithTag("shop:tej").assertDoesNotExist()
        rule.onNodeWithTag("shop:sampon").assertIsDisplayed()
        // a mai kipipáltak között megvan, ha tévedés volt
        tapTag("doneToday")
        rule.onNodeWithTag("shopCheck:tej").assertIsOn()
        tapTag("doneToday")

        tapTag("shopFull")
        rule.onNodeWithTag("shopCheck:tej").assertIsOn()
        rule.onNodeWithTag("shopCheck:sampon").assertIsOff()
        tapTag("shopCheck:tej")
        tapTag("shopNeed")
        rule.onNodeWithTag("shopCheck:tej").assertIsOff()
        rule.onNodeWithTag("shop:tej").assert(hasText("2 l", substring = true))
        assertEquals(2, app.store.data.value.liveShopping.size)
    }

    /** R34: üzletre szűrve csak annak a tételei látszanak; a szűrő fülváltás után is megmarad. */
    @Test
    fun shoppingListFiltersByStore() {
        createHousehold()
        val ids = app.store.data.value.liveStores.associate { it.name to it.id }
        app.addShop("tej", 1.0, "l", ids["Lidl"])
        app.addShop("alma", 1.0, "kg", ids["Piac"])
        app.addShop("elem", 4.0, "db", null)
        tapTag("tab:SHOPPING")
        tapTag("shopStore:Piac")
        rule.onNodeWithTag("shop:alma").assertIsDisplayed()
        rule.onNodeWithTag("shop:tej").assertDoesNotExist()
        rule.onNodeWithTag("shop:elem").assertDoesNotExist()
        tapTag("tab:TASKS")
        tapTag("tab:SHOPPING")
        rule.onNodeWithTag("shop:tej").assertDoesNotExist()
        tapTag("shopStore:$GENERAL_STORE")
        rule.onNodeWithTag("shop:elem").assertIsDisplayed()
        rule.onNodeWithTag("shop:alma").assertDoesNotExist()
        // a szűrt üzlet törlése után minden látszik
        tapTag("shopStore:Piac")
        app.store.edit { deleteStore(ids.getValue("Piac")) }
        rule.waitForIdle()
        rule.onNodeWithTag("shop:tej").assertExists()
    }

    /** R36: kategória a felvételkor, és kategória szerinti csoportosítás, ami megmarad. */
    @Test
    fun shoppingListCanBeGroupedByCategory() {
        createHousehold()
        val ids = app.store.data.value.liveStores.associate { it.name to it.id }
        app.addShop("alma", 1.0, "kg", ids["Piac"], "Gyümölcs")
        app.addShop("elem", 4.0, "db", null)
        tapTag("tab:SHOPPING")
        rule.onNodeWithTag("shopName").performTextInput("banán")
        rule.onNodeWithTag("newCategory").assertExists()
        tapTag("category:Gyümölcs")
        tapTag("addTo:Lidl")
        assertEquals("Gyümölcs", app.store.data.value.liveShopping.single { it.name == "banán" }.category)

        rule.onNodeWithTag("storeGroup:Lidl").assertExists()
        tapTag("groupByCategory")
        rule.onNodeWithTag("storeGroup:Lidl").assertDoesNotExist()
        // két üzlet gyümölcsei egy csoportban, az üzlet a soron látszik
        rule.onNodeWithTag("categoryGroup:Gyümölcs").assert(hasAnyDescendant(hasText("2 tétel")))
        rule.onNodeWithTag("shop:banán").assert(hasText("Lidl", substring = true))
        rule.onNodeWithTag("shop:alma").assert(hasText("Piac", substring = true))
        rule.onNodeWithTag("categoryGroup:").assertExists()
        assertTrue(app.config.value.value.shopByCategory)
        tapTag("groupByStore")
        rule.onNodeWithTag("storeGroup:Lidl").assertExists()
    }

    /** R8, R34: beírásra a listán lévő tétel egy érintéssel újra kell, és nem jön létre másodszor. */
    @Test
    fun typingOffersKnownItemWithItsRememberedQuantity() {
        createHousehold()
        val lidl = app.store.data.value.liveStores.first { it.name == "Lidl" }.id
        app.addShop("Bio tej", 2.0, "l", lidl)
        app.setBought(app.store.data.value.liveShopping.single(), true)
        tapTag("tab:SHOPPING")
        rule.onNodeWithTag("shopName").performTextInput("tej")
        tapTag("sugg:Bio tej")
        fun item() = app.store.data.value.liveShopping.single()
        assertEquals(listOf(false, 2.0, "l"), listOf(item().bought, item().amount, item().unit))
        // a beírt mennyiség számít, ha van
        app.setBought(item(), true)
        rule.onNodeWithTag("shopName").performTextInput("3 tej")
        tapTag("sugg:Bio tej")
        assertEquals(listOf(false, 3.0, "l"), listOf(item().bought, item().amount, item().unit))
        // teljes név, mennyiség nélkül: a megjegyzett mennyiség marad
        app.setBought(item(), true)
        rule.onNodeWithTag("shopName").performTextInput("bio tej")
        tapTag("addTo:Lidl")
        assertEquals(listOf(false, 3.0, "l"), listOf(item().bought, item().amount, item().unit))
    }

    /** R35: táblázat betöltése, és a gombja a Beállításokban. */
    @Test
    fun importedSheetAppearsInTheList() {
        createHousehold()
        assertEquals(
            "2 új tétel betöltve (1 venni való), 1 sor név nélkül kimaradt.",
            app.importShopping("pipa,mennyiség,tétel,üzlet\nTRUE,1 cs,kölesgolyó,Lidl\nFALSE,,kenyér,Pékség\nTRUE,2,,Lidl\n"),
        )
        assertEquals("0 új tétel betöltve, 1 már megvolt.", app.importShopping("tétel,üzlet\nKenyér,pékség\n"))
        tapTag("tab:SHOPPING")
        rule.onNodeWithTag("storeGroup:Pékség").assertIsDisplayed()
        rule.onNodeWithTag("shop:kölesgolyó").assertDoesNotExist()
        tapTag("shopFull")
        rule.onNodeWithTag("shop:kölesgolyó").assert(hasText("1 csomag", substring = true))
        tapTag("settings")
        rule.onNodeWithTag("shopImport").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun copyTaskAndSetPriority() {
        createHousehold()
        tapTag("tab:TASKS")
        tapTask("Porszívózás")
        tapTag("copy")
        rule.onNodeWithText("Új feladat (másolat)").assertIsDisplayed()
        tapTag("prio:1")
        tapTag("save")
        val copies = app.store.data.value.liveTasks.filter { it.title == "Porszívózás" }
        assertEquals(2, copies.size)
        assertEquals(setOf(1, 3), copies.map { it.priority }.toSet())
        assertEquals(1, copies.map { it.repeat }.distinct().size)
    }

    @Test
    fun tasksAreGroupedByFrequencyWithOneTimeSeparate() {
        createHousehold()
        tapTag("tab:TASKS")
        tapTag("fab")
        rule.onNodeWithTag("title").performTextInput("Csapcsere")
        tapTag("save")
        // az egyszeri teendők a lista elején, az ismétlődők előtt
        rule.onNodeWithTag("group:ONCE").assertIsDisplayed()
        val onceTop = rule.onNodeWithTag("group:ONCE").getUnclippedBoundsInRoot().top
        val dailyTop = rule.onNodeWithTag("group:DAILY").getUnclippedBoundsInRoot().top
        assertTrue(onceTop < dailyTop)
        rule.onNodeWithTag("group:WEEKLY_ANY").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("task:Csapcsere"))
        rule.onNodeWithTag("task:Csapcsere").assertIsDisplayed()
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("byCategory"))
        tapTag("byCategory")
        rule.onNodeWithText("🧹 Házimunka").assertIsDisplayed()
    }

    @Test
    fun statsShowWhoDidWhat() {
        createHousehold()
        tapTag("check:Mosogatás / mosogatógép")
        // a Kimutatás a felső sávból nyílik
        tapTag("stats")
        rule.onNodeWithTag("statsWeek").assertIsDisplayed()
        rule.onNode(hasTestTag("stat:Anna") and hasAnyDescendant(hasText("1 db · 15 perc"))).assertExists()
        tapTag("balance:8")
        assertEquals(8, app.config.value.value.balanceWeeks)
    }

    @Test
    fun conflictWarningAndResolution() {
        createHousehold()
        val d = app.store.data.value
        val t = d.liveTasks.first { it.title == "Porszívózás" }
        // a másik telefon ugyanezt a feladatot, ugyanarról az alapról módosította
        val other = t.copy(title = "Porszívózás (Béla)", stamp = Stamp(t.stamp.t + 10, "B"), vv = t.vv + ("B" to 1L))
        app.store.edit { put(app.store.data.value.tasks[t.id]!!.copy(minutes = 50)) }
        app.store.mergeRemote(d.copy(tasks = d.tasks + (t.id to other)))
        rule.waitForIdle()
        rule.onNodeWithTag("conflictBanner").assertIsDisplayed()
        tapTag("conflictBanner")
        rule.onNodeWithTag("conflict:${t.id}").assertIsDisplayed()
        rule.onNodeWithText("Megnevezés: Porszívózás (Béla)").assertIsDisplayed()
        // Béla változatát tartjuk meg, bárhol is van a kettő közül
        val c = app.store.data.value.conflicts().single()
        tapTag(if ((c.current as TaskDef).title == "Porszívózás (Béla)") "keepCurrent:${t.id}" else "keepOther:${t.id}")
        assertTrue(app.store.data.value.conflicts().isEmpty())
        rule.onNodeWithText("Nincs feloldatlan ütközés. ✓").assertIsDisplayed()
        assertEquals("Porszívózás (Béla)", app.store.data.value.tasks[t.id]!!.title)
    }

    @Test
    fun backupExportImportRoundTrip() {
        createHousehold()
        val json = app.backupJson()
        app.store.edit { deleteTask(app.store.data.value.liveTasks.first().id) }
        val before = app.store.data.value
        assertEquals("Nem volt új adat a mentésben.", app.importBackup(json))
        assertEquals(before, app.store.data.value)
    }

    @Test
    fun weekViewDistributesUnassigned() {
        createHousehold()
        tapTag("tab:WEEK")
        rule.onNodeWithTag("load:A hét terhelése").assertIsDisplayed()
        tapTag("distribute")
        val occs = Planner.range(app.store.data.value, today.minusDays(1), today.plusDays(5))
        assertTrue(occs.filter { it.date == null || it.date!! >= today }.none { it.assigneeId == null && !it.done })
    }

    @Test
    fun threeCategoriesInEditorTodoByDefaultAndBroomOnChores() {
        createHousehold()
        // egy régi (1.6.0 előtti) „Doktori” feladat
        app.store.edit { saveTask(TaskDef("old", "Szakirodalom olvasása", Category.DOCTORAL, repeat = hu.rmz.hometodo.model.Repeat(RepeatType.ANYTIME, today.toString()))) }
        tapTag("tab:TASKS")
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("task:Porszívózás"))
        rule.onNodeWithTag("task:Porszívózás").assert(hasText("🧹", substring = true))
        tapTag("fab")
        rule.onNodeWithTag("cat:OTHER").assertIsSelected()
        rule.onNodeWithTag("cat:CHORE").assertExists()
        rule.onNodeWithTag("cat:SHOPPING").assertExists()
        for (gone in listOf("GOAL", "DOCTORAL", "BEDTIME")) rule.onNodeWithTag("cat:$gone").assertDoesNotExist()
        rule.onNodeWithTag("title").performTextInput("Csekk feladása")
        tapTag("save")
        assertEquals(Category.OTHER, app.store.data.value.liveTasks.single { it.title == "Csekk feladása" }.category)
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("byCategory"))
        tapTag("byCategory")
        rule.onNodeWithTag("catGroup:GOAL").assertDoesNotExist()
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("catGroup:OTHER"))
        rule.onNodeWithText("📋 Teendő").assertIsDisplayed()
        // a régi kategóriájú feladat is a Teendők között van, és szerkesztve Teendőként mentődik
        tapTask("Szakirodalom olvasása")
        rule.onNodeWithTag("cat:OTHER").assertIsSelected()
        tapTag("save")
        assertEquals(Category.OTHER, app.store.data.value.tasks["old"]!!.category)
    }

    @Test
    fun taskListSortIsSelectableAndRemembered() {
        createHousehold()
        tapTag("tab:TASKS")
        // ABC szerinti rendezés nincs (1.4.0)
        rule.onNodeWithTag("sort:ALPHA").assertDoesNotExist()
        rule.onNodeWithTag("sort:PRIORITY").assertIsSelected()
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("task:Porszívózás"))
        rule.onNodeWithTag("task:Porszívózás").assert(!hasText("Következő", substring = true))
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("sort:DUE"))
        tapTag("sort:DUE")
        assertEquals(TaskSort.DUE, app.config.value.value.taskSort)
        // heti 1×, kedden kezdve: e hét vasárnapjáig esedékes
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("task:Porszívózás"))
        rule.onNodeWithTag("task:Porszívózás").assert(hasText("Következő: Vasárnap, dec. 6.", substring = true))
    }

    @Test
    fun skipOneOccurrenceFromTheSheet() {
        createHousehold()
        val title = "Mosogatás / mosogatógép"
        tapToday("occ:$title")
        tapTag("sheetSkip")
        val occ = Planner.today(app.store.data.value, today, 0).today.first { it.task.title == title }
        assertTrue(occ.skipped)
        rule.onNodeWithTag("occ:$title").assert(hasText("Kihagyva", substring = true))
        // holnap nincs kihagyva
        assertTrue(Planner.dated(app.store.data.value, today.plusDays(1), today.plusDays(1)).none { it.skipped })
        tapToday("occ:$title")
        tapTag("sheetSkip")
        assertTrue(Planner.today(app.store.data.value, today, 0).today.none { it.skipped })
    }

    /** R28: a Ma fülön más nap is megnézhető és tervezhető; alapból a mai nap. */
    @Test
    fun todayTabCanShowAndPlanAnotherDay() {
        createHousehold()
        rule.onNodeWithTag("dayPick").assert(hasText("Ma", substring = true))
        rule.onNodeWithTag("dayToday").assertDoesNotExist()
        tapTag("dayNext")
        rule.onNodeWithTag("dayPick").assert(hasText("Holnap · Szerda, dec. 2."))
        rule.onNodeWithTag("load:Teendők: Holnap · Szerda, dec. 2.").assertIsDisplayed()
        // szerdán locsolás van, a hétfő-csütörtöki szemétlevitel nincs
        rule.onNodeWithTag("occ:Növények locsolása").assertIsDisplayed()
        rule.onNodeWithTag("occ:Szemét levitele").assertDoesNotExist()
        // az új feladat a választott napra kerül
        tapTag("fab")
        rule.onNodeWithTag("title").performTextInput("Csomag átvétele")
        tapTag("save")
        assertEquals(today.plusDays(1).toString(), app.store.data.value.liveTasks.single { it.title == "Csomag átvétele" }.repeat.start)
        rule.onNodeWithTag("occ:Csomag átvétele").assertIsDisplayed()
        // a holnapi feladat előre kipipálható
        // szemantikus kattintás: a sor a + gomb alá kerülhet
        rule.onNodeWithTag("check:Csomag átvétele").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertTrue(Planner.dated(app.store.data.value, today.plusDays(1), today.plusDays(1)).single { it.task.title == "Csomag átvétele" }.done)
        tapTag("dayToday")
        rule.onNodeWithTag("dayPick").assert(hasText("Ma", substring = true))
        rule.onNodeWithTag("occ:Csomag átvétele").assertDoesNotExist()
        tapTag("dayPrev")
        rule.onNodeWithTag("dayPick").assert(hasText("Tegnap", substring = true))
    }

    /** R29: a határidőig el nem végzett egyszeri teendő a következő napra kerül. */
    @Test
    fun unfinishedOneTimeTaskMovesToTheNextDay() {
        createHousehold()
        tapTag("fab")
        rule.onNodeWithTag("title").performTextInput("Csekk befizetése")
        tapTag("save")
        clock = today.plusDays(2)
        app.refreshToday()
        rule.waitForIdle()
        val t = app.store.data.value.liveTasks.single { it.title == "Csekk befizetése" }
        assertEquals(clock.toString(), t.repeat.start)
        assertEquals(today.toString(), t.carriedFrom)
        assertEquals(1, t.priority) // két napot csúszott: 3 → 1
        rule.onNodeWithTag("occ:Csekk befizetése").assertIsDisplayed()
        rule.onNodeWithText("Lejárt").assertDoesNotExist()
        tapTag("tab:TASKS")
        rule.onNodeWithTag("taskList").performScrollToNode(hasTestTag("task:Csekk befizetése"))
        rule.onNodeWithTag("task:Csekk befizetése").assert(hasText("áthozva (dec. 1.)", substring = true))
    }

    /** R30: keresés a feladatok között, ékezet nélkül is. */
    @Test
    fun searchFiltersTheCurrentList() {
        createHousehold()
        tapTag("tab:TASKS")
        tapTag("search")
        rule.onNodeWithTag("searchField").performTextInput("porszivo")
        rule.onNodeWithTag("task:Porszívózás").assertIsDisplayed()
        rule.onNodeWithTag("task:Mosogatás / mosogatógép").assertDoesNotExist()
        rule.onNodeWithTag("searchField").performTextReplacement("nincs ilyen")
        rule.onNodeWithText("Nincs találat", substring = true).assertIsDisplayed()
        // a Ma fülön is szűr
        rule.onNodeWithTag("searchField").performTextReplacement("mosogat")
        tapTag("tab:TODAY")
        rule.onNodeWithTag("occ:Mosogatás / mosogatógép").assertIsDisplayed()
        rule.onNodeWithTag("occ:Növények locsolása").assertDoesNotExist()
        tapTag("search")
        rule.onNodeWithTag("searchField").assertDoesNotExist()
        assertEquals("", app.query)
    }

    /** R32: tömör nézetben a részletek (idő, prioritás) rejtve vannak; a beállítás megmarad. */
    @Test
    fun compactViewHidesDetails() {
        createHousehold()
        val title = "Mosogatás / mosogatógép"
        rule.onNodeWithTag("occ:$title").assert(hasText("15 perc", substring = true))
        fun height(tag: String) = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().let { it.bottom - it.top }
        val normal = height("occ:$title")
        tapTag("compact")
        // a sor alacsonyabb, és a személyenkénti összesítés helyén is teendők vannak
        assertTrue("$normal → ${height("occ:$title")}", height("occ:$title") <= 40.dp && normal >= 48.dp)
        rule.onNodeWithTag("load:Mai teendők").assertDoesNotExist()
        tapTag("check:$title")
        rule.onNodeWithTag("check:$title").assertIsOn()
        assertTrue(app.config.value.value.compact)
        rule.onNodeWithTag("occ:$title").assert(!hasText("15 perc", substring = true))
        rule.onNodeWithTag("occ:$title").assert(!hasText("P2", substring = true))
        tapTag("tab:TASKS")
        rule.onNodeWithTag("task:$title").assert(!hasText("15 perc", substring = true))
        assertTrue(height("task:$title") <= 40.dp)
        tapTag("compact")
        assertTrue(!app.config.value.value.compact)
        rule.onNodeWithTag("task:$title").assert(hasText("15 perc", substring = true))
    }

    /** R9: a Bevásárlás feladatnál kiválasztható az üzlet, és annak a tételszáma látszik. */
    @Test
    fun shoppingTaskShowsItsStoreItemCount() {
        createHousehold()
        val lidl = app.store.data.value.liveStores.first { it.name == "Lidl" }.id
        app.addShop("alma", 2.0, "kg", lidl)
        app.addShop("tej", 1.0, "l", lidl)
        app.addShop("sampon", 1.0, "db", null)
        tapTag("tab:TASKS")
        tapTask("Nagybevásárlás")
        tapTag("taskStore:Lidl")
        tapTag("save")
        assertEquals(lidl, app.store.data.value.liveTasks.single { it.title == "Nagybevásárlás" }.storeId)
        tapTag("tab:WEEK")
        rule.onNodeWithTag("weekList").performScrollToNode(hasTestTag("occ:Nagybevásárlás"))
        rule.onNodeWithTag("occ:Nagybevásárlás").assert(hasText("2 tétel (Lidl)", substring = true))
        tapTag("tab:SHOPPING")
        rule.onNodeWithText("2 tétel (Lidl)", substring = true).assertIsDisplayed()
    }

    @Test
    fun sheetOffersSendingToCalendar() {
        createHousehold()
        tapTag("occ:Mosogatás / mosogatógép")
        tapTag("sheetCalendar")
        assertEquals("Mosogatás / mosogatógép", app.calendarFor?.task?.title)
    }

    @Test
    fun settingsShowsPairingEntry() {
        createHousehold()
        tapTag("settings")
        tap("Új telefon párosítása")
        rule.onNodeWithText("Várakozás a másik telefonra…").assertIsDisplayed()
        assertEquals(hu.rmz.hometodo.sync.PairRole.HOST, sync.pairing.value.role)
    }
}
