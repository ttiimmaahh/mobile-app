package io.music_assistant.client.ui.utils

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Whether the bottom bars of the compact layout float over the content as glass, as in Apple Music: a tab
 * capsule, a round Search button and the mini player. `App` provides it, and only iOS passes true. A window
 * with a vertical bar area (iPhone Duo) has its own floating bars and ignores it, and so does a window that
 * shows the navigation rail.
 */
val LocalFloatingGlassBars = compositionLocalOf { false }

/**
 * The state of the floating bars while the navigation layout shows them, and null everywhere else. The layout
 * provides it, so the mini player and the screens find out that they float over the content.
 */
val LocalFloatingBarsState = compositionLocalOf<FloatingBarsState?> { null }

/** The sizes of the floating bars. The row is the tab capsule and the Search button. */
object FloatingBarsMetrics {
    val RowHeight = 64.dp
    val SideMargin = 16.dp

    /** Between two bars. */
    val Gap = 8.dp

    /** The width of the tab capsule while it shows the selected destination only. */
    val CollapsedTabWidth = 72.dp
    val MinBottomMargin = 12.dp

    const val COLLAPSE_MILLIS = 250
}

/** The distance from the bottom of the window to the row: the system bar, and at least [FloatingBarsMetrics.MinBottomMargin]. */
@Composable
fun floatingBarsBottomMargin(): Dp = maxOf(
    WindowInsets.systemBars.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding(),
    FloatingBarsMetrics.MinBottomMargin,
)

/**
 * Whether the row is collapsed: the tab capsule shows the selected destination only, and the mini player
 * sits in the row. Scrolling the content down collapses it, scrolling up or reaching the top expands it.
 */
@Stable
class FloatingBarsState(private val thresholdPx: Float) {
    var collapsed by mutableStateOf(false)

    // The distance since the last change of direction.
    private var travel = 0f

    /** Observes every scroll below it without consuming anything, so each screen works without code of its own. */
    val nestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            track(available.y)
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            // The content could not follow the finger down: it is at its top.
            if (available.y > 0f) collapsed = false
            return Offset.Zero
        }
    }

    // Small deltas add up, so a slow drag still counts and a tremble does not flip the bars.
    private fun track(dy: Float) {
        if (dy == 0f) return
        travel = if (travel * dy < 0f) dy else travel + dy
        when {
            travel <= -thresholdPx -> collapsed = true
            travel >= thresholdPx -> collapsed = false
        }
    }
}

@Composable
fun rememberFloatingBarsState(): FloatingBarsState {
    val threshold = with(LocalDensity.current) { 12.dp.toPx() }
    return remember(threshold) { FloatingBarsState(threshold) }
}

/** 0 while the row is expanded and 1 while it is collapsed, animated. Every reader gets the same curve. */
@Composable
fun FloatingBarsState.collapseFraction(): State<Float> = animateFloatAsState(
    targetValue = if (collapsed) 1f else 0f,
    animationSpec = tween(FloatingBarsMetrics.COLLAPSE_MILLIS),
    label = "floatingBarsCollapse",
)
