package hu.rmz.hometodo.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import hu.rmz.hometodo.AppContainer
import hu.rmz.hometodo.AppRoot
import hu.rmz.hometodo.data.PlainKeyProtector
import hu.rmz.hometodo.model.Planner
import hu.rmz.hometodo.model.RepeatType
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
    private lateinit var app: AppState
    private lateinit var sync: NoopSync

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        val c = AppContainer(ctx, PlainKeyProtector, syncFactory = { NoopSync().also { sync = it } })
        app = AppState(c, clockToday = { today })
        rule.setContent { HomeTheme { AppRoot(app) } }
    }

    private fun tap(text: String) {
        val n = rule.onNode(hasText(text) and hasClickAction())
        runCatching { n.performScrollTo() }
        n.performClick()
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
        tapTag("check:$title")
        rule.onNodeWithTag("check:$title").assertIsOn()
        val occ = Planner.today(app.store.data.value, today, 0).today.first { it.task.title == title }
        assertTrue(occ.done)
        assertEquals(app.me, occ.doneBy)
        tapTag("check:$title")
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

    @Test
    fun shoppingQuickAddWithQuantity() {
        createHousehold()
        tapTag("tab:SHOPPING")
        rule.onNodeWithTag("shopInput").performTextInput("2 kg alma")
        tapTag("shopAdd")
        rule.onNodeWithTag("shop:alma").assertIsDisplayed()
        val item = app.store.data.value.liveShopping.single()
        assertEquals("alma" to "2 kg", item.name to item.qty)
        assertEquals(app.me, item.addedBy)
        // a bevásárlás feladat kapcsolata a listával
        rule.onNodeWithText("Következő bevásárlás: Nagybevásárlás", substring = true).assertIsDisplayed()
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
    fun settingsShowsPairingEntry() {
        createHousehold()
        tapTag("settings")
        tap("Új telefon párosítása")
        rule.onNodeWithText("Várakozás a másik telefonra…").assertIsDisplayed()
        assertEquals(hu.rmz.hometodo.sync.PairRole.HOST, sync.pairing.value.role)
    }
}
