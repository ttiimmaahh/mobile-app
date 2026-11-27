package io.music_assistant.client.ui.utils

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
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

    // Two entries with a list each: "a" is scrolled and was composed first, "b" is at its top and newer.
    private var active by mutableStateOf<Any?>("a")

    private fun setTwoEntries(nestedInA: Boolean = false) {
        composeTestRule.setContent {
            ProvideGlass(enabled = true) {
                CompositionLocalProvider(LocalFloatingBarsState provides bars) {
                    ActiveScrollEntry(active)
                    CompositionLocalProvider(LocalScrollEntryKey provides "a") {
                        ReportScrollEdge(rememberLazyListState(initialFirstVisibleItemIndex = RESTORED))
                        if (nestedInA) {
                            // A list inside the screen, at its top: the outer one stays the screen's.
                            ReportScrollEdge(rememberLazyListState())
                        }
                    }
                    CompositionLocalProvider(LocalScrollEntryKey provides "b") {
                        ReportScrollEdge(rememberLazyListState())
                    }
                    TopScrollEdge()
                }
            }
        }
    }

    @Test
    fun `the reporter of the entry on top drives the band, not the newest one`() {
        setTwoEntries()

        band().assertExists()
    }

    @Test
    fun `an entry at its top that comes to the top expands the bars and ends the band`() {
        setTwoEntries()
        composeTestRule.runOnUiThread {
            bars.nestedScrollConnection.onPostScroll(Offset(0f, -COLLAPSING), Offset.Zero, NestedScrollSource.UserInput)
        }
        assertTrue(bars.collapsed)

        composeTestRule.runOnUiThread { active = "b" }
        composeTestRule.waitForIdle()

        band().assertDoesNotExist()
        assertFalse("The bars expand when an entry at its top comes to the top", bars.collapsed)
    }

    @Test
    fun `the outermost list of the entry on top is the one of the screen`() {
        // The outer list is scrolled and the nested one is at its top: the screen is scrolled.
        setTwoEntries(nestedInA = true)

        band().assertExists()
    }

    @Test
    fun `the motion of an entry that is not on top does not collapse the bars`() {
        active = "b"
        composeTestRule.setContent {
            CompositionLocalProvider(LocalFloatingBarsState provides bars, LocalScrollEntryKey provides "a") {
                ActiveScrollEntry(active)
                LazyColumn(modifier = Modifier.trackFloatingBars().testTag("list")) {
                    items(ITEMS) { BasicText("Row $it") }
                }
            }
        }

        composeTestRule.onNodeWithTag("list").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        assertFalse("An entry that is not on top does not collapse them", bars.collapsed)

        // The same list is heard once its entry is on top.
        composeTestRule.runOnUiThread { active = "a" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("list").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        assertTrue(bars.collapsed)
    }

    private companion object {
        const val ITEMS = 100
        const val RESTORED = 40
        const val COLLAPSING = 20f
    }
}
