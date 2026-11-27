package io.music_assistant.client.ui.utils

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

/**
 * Whether the active screen is scrolled away from its top, for the edge effect and for the bars. A screen reports
 * its scroll position with [ReportScrollEdge], which is exact: it holds for a position that the screen restored and
 * for a scroll that the screen made itself. The newest reporter that is still in the composition is the active
 * screen, because a screen that comes back is composed again, and the one that leaves is disposed. A screen that
 * does not report falls back to an estimate from the motion that its content made. Only the glass layouts have it.
 */
@Stable
class ScrollEdgeState {
    private var estimate by mutableFloatStateOf(0f)
    private val reporters = mutableStateListOf<ScrollReporter>()

    /** The key of the entry that is on top, set by the navigation root. Null where there is no entry. */
    var activeEntryKey: Any? by mutableStateOf(null)

    // The reporter of the entry that is on top. With several in one entry, the first one registered wins: it is the
    // outermost, because a parent is composed before its children. Null if that entry reports nothing.
    private fun owner(): ScrollReporter? = reporters.firstOrNull { it.entryKey == activeEntryKey }

    /** True once the content has scrolled under the top edge, which is where the effect shows. */
    val scrolledUnder: Boolean get() = owner()?.scrolled?.invoke() ?: (estimate > 0f)

    internal fun register(reporter: ScrollReporter) {
        reporters += reporter
    }

    internal fun unregister(reporter: ScrollReporter) {
        reporters -= reporter
    }

    internal fun isActive(reporter: ScrollReporter) = owner() === reporter

    fun reset() {
        estimate = 0f
    }

    internal fun connectionFor(entryKey: Any?): NestedScrollConnection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (entryKey != activeEntryKey) return Offset.Zero
            when {
                consumed.y != 0f -> estimate = (estimate - consumed.y).coerceAtLeast(0f)
                available.y > 0f -> estimate = 0f
            }
            return Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (entryKey == activeEntryKey && available.y > 0f) estimate = 0f
            return Velocity.Zero
        }
    }
}

internal class ScrollReporter(val entryKey: Any?, val scrolled: () -> Boolean)

/** The key of the entry that a screen is in, from the entry decorator. A reporter belongs to that entry. */
val LocalScrollEntryKey: ProvidableCompositionLocal<Any?> = compositionLocalOf { null }

/** Tells the glass layouts which entry is on top, so the reporter of that entry drives the effects. */
@Composable
fun ActiveScrollEntry(key: Any?) {
    val edge = LocalScrollEdge.current
    val bars = LocalFloatingBarsState.current
    SideEffect {
        edge?.activeEntryKey = key
        bars?.activeEntryKey = key
    }
}

internal val LocalScrollEdge: ProvidableCompositionLocal<ScrollEdgeState?> = compositionLocalOf { null }

/** Lets the edge effect follow the scrolling of the content below this modifier. A no-op outside the glass layouts. */
@Composable
fun Modifier.trackScrollEdge(): Modifier {
    val state = LocalScrollEdge.current ?: return this
    val entryKey = LocalScrollEntryKey.current
    return nestedScroll(remember(state, entryKey) { state.connectionFor(entryKey) })
}

/** Starts the estimate of the edge effect again whenever [key] changes, for example the active screen. */
@Composable
fun ResetScrollEdgeOn(key: Any?) {
    val state = LocalScrollEdge.current
    LaunchedEffect(state, key) { state?.reset() }
}

/**
 * Reports whether the main list of a screen is scrolled, so that the edge effect and the floating bars follow the
 * real position, also after the screen restored it or scrolled itself. When the list gets to its top, by any means,
 * the floating bars expand. A no-op outside the glass layouts.
 */
@Composable
fun ReportScrollEdge(state: LazyListState) {
    ReportScrollEdge(key = state) { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
}

/** See [ReportScrollEdge] for a list. */
@Composable
fun ReportScrollEdge(state: LazyGridState) {
    ReportScrollEdge(key = state) { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
}

@Composable
private fun ReportScrollEdge(key: Any, scrolled: () -> Boolean) {
    val edge = LocalScrollEdge.current ?: return
    val bars = LocalFloatingBarsState.current
    val current by rememberUpdatedState(scrolled)
    val scrolledNow by remember(key) { derivedStateOf { current() } }
    val entryKey = LocalScrollEntryKey.current
    val reporter = remember(key, entryKey) { ScrollReporter(entryKey) { scrolledNow } }
    DisposableEffect(edge, reporter) {
        edge.register(reporter)
        onDispose { edge.unregister(reporter) }
    }
    LaunchedEffect(edge, bars, reporter) {
        // Also when the ownership changes: an entry at its top that comes to the top expands the bars.
        snapshotFlow { !scrolledNow && edge.isActive(reporter) }.collect { atTopAndActive ->
            if (atTopAndActive) bars?.expand()
        }
    }
}

/** For a draw modifier: whether the content is scrolled under the top edge, or null outside the glass layouts. */
@Composable
fun scrolledUnderTopEdgeReader(): (() -> Boolean)? {
    val edge = LocalScrollEdge.current ?: return null
    return { edge.scrolledUnder }
}

/**
 * The scroll edge effect of iOS 26 at the top of the window: a soft band behind the status bar, with a short fade
 * below it, that shows only once the content has scrolled under it. Without it the content runs under the clock
 * with nothing behind it. It is a gradient from the page background to transparent, because Haze has no masked
 * blur. Nothing outside the glass layouts.
 */
@Composable
fun TopScrollEdge(modifier: Modifier = Modifier) {
    val state = LocalScrollEdge.current ?: return
    AnimatedVisibility(
        visible = state.scrolledUnder,
        modifier = modifier,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        val background = MaterialTheme.colorScheme.background.copy(alpha = EDGE_ALPHA)
        Column(modifier = Modifier.fillMaxWidth().testTag(ScrollEdgeSemantics.TOP_TAG)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .background(background),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EDGE_FADE)
                    .background(Brush.verticalGradient(listOf(background, Color.Transparent))),
            )
        }
    }
}

object ScrollEdgeSemantics {
    const val TOP_TAG = "TopScrollEdge"
}

private val EDGE_FADE: Dp = 20.dp
private const val EDGE_ALPHA = 0.9f
