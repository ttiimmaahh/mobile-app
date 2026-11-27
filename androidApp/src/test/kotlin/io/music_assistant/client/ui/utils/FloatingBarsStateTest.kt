package io.music_assistant.client.ui.utils

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule that collapses and expands the floating bars. Only the motion that the content really made counts, so a
 * list that does not scroll never collapses them, and any way to the top expands them.
 */
class FloatingBarsStateTest {
    private val state = FloatingBarsState(thresholdPx = THRESHOLD, expandThresholdPx = EXPAND_THRESHOLD)
    private val connection = state.nestedScrollConnection

    private fun scroll(consumed: Float, available: Float = 0f) {
        connection.onPostScroll(Offset(0f, consumed), Offset(0f, available), NestedScrollSource.UserInput)
    }

    @Test
    fun `content that moves down by the threshold collapses the bars`() {
        scroll(consumed = -5f)
        scroll(consumed = -5f)
        assertFalse("Not yet", state.collapsed)

        scroll(consumed = -5f)

        assertTrue(state.collapsed)
    }

    @Test
    fun `a drag that moves nothing does not collapse the bars`() {
        // A short list: the finger offers 100 px and the content takes none of them.
        scroll(consumed = 0f, available = -100f)
        scroll(consumed = 0f, available = -100f)

        assertFalse(state.collapsed)
    }

    @Test
    fun `any motion towards the top expands the bars, also a short one that ends exactly at the top`() {
        scroll(consumed = -THRESHOLD)
        assertTrue(state.collapsed)

        scroll(consumed = 1f)

        assertFalse(state.collapsed)
    }

    @Test
    fun `a drag down that the content cannot follow expands the bars`() {
        scroll(consumed = -THRESHOLD)

        scroll(consumed = 0f, available = 20f)

        assertFalse(state.collapsed)
    }

    @Test
    fun `an expansion forgets the distance of the scroll before it`() {
        scroll(consumed = -THRESHOLD)
        state.expand()

        // A few pixels would collapse the bars again if the old distance still counted.
        scroll(consumed = -2f)

        assertFalse(state.collapsed)
    }

    @Test
    fun `a fling that has leftover velocity at the top expands the bars`() = runBlocking {
        scroll(consumed = -THRESHOLD)

        connection.onPostFling(Velocity.Zero, Velocity(0f, 900f))

        assertFalse(state.collapsed)
    }

    @Test
    fun `a fling that ends at the bottom does not move the bars`() = runBlocking {
        connection.onPostFling(Velocity.Zero, Velocity(0f, -900f))

        assertFalse(state.collapsed)
    }

    @Test
    fun `a drag towards the top expands the bars although the page header takes all of it`() {
        scroll(consumed = -THRESHOLD)
        assertTrue(state.collapsed)

        // The header slides back in before the content moves: the content consumes nothing.
        repeat(3) { connection.onPreScroll(Offset(0f, 4f), NestedScrollSource.UserInput) }

        assertFalse(state.collapsed)
    }

    @Test
    fun `a small drag towards the top does not expand the bars`() {
        scroll(consumed = -THRESHOLD)

        connection.onPreScroll(Offset(0f, EXPAND_THRESHOLD - 1f), NestedScrollSource.UserInput)

        assertTrue(state.collapsed)
    }

    @Test
    fun `a change of direction starts the distance towards the top again`() {
        scroll(consumed = -THRESHOLD)
        connection.onPreScroll(Offset(0f, EXPAND_THRESHOLD - 1f), NestedScrollSource.UserInput)
        connection.onPreScroll(Offset(0f, -3f), NestedScrollSource.UserInput)

        connection.onPreScroll(Offset(0f, EXPAND_THRESHOLD - 1f), NestedScrollSource.UserInput)

        assertTrue(state.collapsed)
    }

    @Test
    fun `a fling towards the top expands the bars and a fling down does not`() = runBlocking {
        scroll(consumed = -THRESHOLD)
        connection.onPreFling(Velocity(0f, -900f))
        assertTrue(state.collapsed)

        connection.onPreFling(Velocity(0f, 900f))

        assertFalse(state.collapsed)
    }

    private companion object {
        const val THRESHOLD = 12f
        const val EXPAND_THRESHOLD = 8f
    }
}
