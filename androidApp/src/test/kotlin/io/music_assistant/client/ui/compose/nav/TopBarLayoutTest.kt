package io.music_assistant.client.ui.compose.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Without a glass layout (Android, or iOS without the flag) the children of the content slot are measured one after
 * another, as the children of a column: a list that fills the room leaves none for the toast host after it, so the
 * host does not lie over the list.
 */
@RunWith(AndroidJUnit4::class)
class TopBarLayoutTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `the children of the content are measured one after another below the top bar`() {
        composeTestRule.setContent {
            TopBarLayout(topBar = { Box(Modifier.fillMaxWidth().height(BAR_HEIGHT).testTag(BAR)) }) {
                Box(Modifier.fillMaxSize().testTag(LIST))
                Box(Modifier.fillMaxSize().testTag(HOST))
            }
        }

        val bar = composeTestRule.onNodeWithTag(BAR).getUnclippedBoundsInRoot()
        val list = composeTestRule.onNodeWithTag(LIST).getUnclippedBoundsInRoot()
        val host = composeTestRule.onNodeWithTag(HOST).getUnclippedBoundsInRoot()
        assertTrue("The list starts below the bar: ${list.top} and ${bar.bottom}", list.top >= bar.bottom)
        assertTrue("The host starts after the list: ${host.top} and ${list.bottom}", host.top >= list.bottom)
        assertTrue(
            "The host has none of the room of the list: ${host.bottom - host.top}",
            (host.bottom - host.top) < (list.bottom - list.top),
        )
    }

    private companion object {
        const val BAR = "bar"
        const val LIST = "list"
        const val HOST = "host"
        val BAR_HEIGHT = 64.dp
    }
}
