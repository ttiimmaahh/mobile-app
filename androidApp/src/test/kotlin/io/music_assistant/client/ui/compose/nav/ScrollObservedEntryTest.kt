package io.music_assistant.client.ui.compose.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The scene gives each entry its full size as the minimum, and a screen that is shorter than the scene (an AI Radio
 * page with one station) fills it. The box around an entry must keep that, with the glass off.
 */
@RunWith(AndroidJUnit4::class)
class ScrollObservedEntryTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `a short screen still fills the scene`() {
        composeTestRule.setContent {
            Box(Modifier.size(SCENE_WIDTH, SCENE_HEIGHT).testTag(SCENE), propagateMinConstraints = true) {
                // The scene gives the entry the whole size as the minimum, as NavDisplay does.
                ScrollObservedEntry(entryKey = "entry", observed = false) {
                    Box(Modifier.testTag(SCREEN))
                }
            }
        }

        val scene = composeTestRule.onNodeWithTag(SCENE).getUnclippedBoundsInRoot()
        val screen = composeTestRule.onNodeWithTag(SCREEN).getUnclippedBoundsInRoot()
        assertEquals(scene.width, screen.width)
        assertEquals(scene.height, screen.height)
    }

    private companion object {
        const val SCENE = "scene"
        const val SCREEN = "screen"
        val SCENE_WIDTH = 400.dp
        val SCENE_HEIGHT = 800.dp
    }
}
