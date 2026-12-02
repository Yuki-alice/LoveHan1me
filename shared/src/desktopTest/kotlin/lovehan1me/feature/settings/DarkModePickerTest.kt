package lovehan1me.feature.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import lovehan1me.ui.theme.ThemeBoard
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class DarkModePickerTest {
    @Test
    fun previewCardsSelectAndReportAllThreeModes() = runComposeUiTest {
        val selected = mutableStateOf("follow_system")
        setContent {
            MaterialTheme {
                DarkModePicker(
                    selectedValue = selected.value,
                    onSelect = { selected.value = it },
                    boardId = ThemeBoard.entries.first().id,
                    contrastLevel = "standard",
                )
            }
        }

        val cards = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
        assertEquals(3, cards.fetchSemanticsNodes().size)
        cards[2].assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))

        for ((index, mode) in listOf("always_off", "always_on", "follow_system").withIndex()) {
            cards[index].performClick()
            runOnIdle { assertEquals(mode, selected.value) }
            cards[index].assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        }
    }
}
