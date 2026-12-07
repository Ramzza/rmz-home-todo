package hu.rmz.hometodo.ui

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** R33: a dátumválasztóban a hét hétfővel kezdődik, angol nyelvű telefonon is. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h891dp")
class DatePickerLocaleTest {
    @get:Rule
    val rule = createComposeRule()

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun weekStartsOnMonday() {
        Locale.setDefault(Locale.US)
        val millis = LocalDate.of(2026, 12, 7).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        rule.setContent {
            HomeTheme { DatePicker(remember { DatePickerState(locale = HuLocale, initialSelectedDateMillis = millis) }) }
        }
        // A fejléc napjai: a hétfő balra van a vasárnaptól.
        val headers = rule.onAllNodesWithText("hétfő", substring = true, ignoreCase = true, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("nincs magyar hétfő a fejlécben", headers.isNotEmpty())
        val monday = headers.minOf { it.boundsInRoot.left }
        val sunday = rule.onAllNodesWithText("vasárnap", substring = true, ignoreCase = true, useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.left }
        assertTrue("hétfő ($monday) a vasárnap ($sunday) előtt", monday < sunday)
    }
}
