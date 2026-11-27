package io.music_assistant.client.ui.utils

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The edge effect and the floating bars follow the position that the screen reports, not an estimate from the motion
 * of the content. So they are right for a position that the screen restored and for a scroll that it made itself.
 */
@RunWith(AndroidJUnit4::class)
class ScrollEdgeReportTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val bars = FloatingBarsState(thresholdPx = 12f)
    private lateinit var scope: CoroutineScope
    private var scrollTo: suspend (Int) -> Unit = {}

    private fun setContent(initialIndex: Int = 0) {
        composeTestRule.setContent {
            run {
                ProvideGlass(enabled = true) {
                    CompositionLocalProvider(LocalFloatingBarsState provides bars) {
                        scope = rememberCoroutineScope()
                        val state = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
                        scrollTo = { state.scrollToItem(it) }
                        ReportScrollEdge(state)
                        LazyColumn(state = state, modifier = Modifier.trackScrollEdge()) {
                            items(ITEMS) { BasicText("Row $it") }
                        }
                        TopScrollEdge()
                    }
                }
            }
        }
    }

    private fun band() = composeTestRule.onNodeWithTag(ScrollEdgeSemantics.TOP_TAG)

    @Test
    fun `a list at its top shows no band`() {
        setContent()

        band().assertDoesNotExist()
    }

    @Test
    fun `a position that the screen restored shows the band before any scroll`() {
        setContent(initialIndex = RESTORED)

        band().assertExists()
    }

    @Test
    fun `a scroll that the screen makes itself moves the band and expands the bars at the top`() {
        setContent()

        composeTestRule.runOnUiThread { scope.launch { scrollTo(RESTORED) } }
        composeTestRule.waitForIdle()
        band().assertExists()

        // The bars were collapsed by a scroll, and the screen scrolls itself back to the top.
        composeTestRule.runOnUiThread {
            bars.nestedScrollConnection.onPostScroll(Offset(0f, -COLLAPSING), Offset.Zero, NestedScrollSource.UserInput)
        }
        assertTrue(bars.collapsed)
        composeTestRule.runOnUiThread { scope.launch { scrollTo(0) } }
        composeTestRule.waitForIdle()

        band().assertDoesNotExist()
        assertFalse("The bars expand when the list gets to its top", bars.collapsed)
    }

    private companion object {
        const val ITEMS = 100
        const val RESTORED = 40
        const val COLLAPSING = 20f
    }
}
