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
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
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
 * How far the screens below have scrolled, as far as the nested scroll tells: the motion that the content made, and
 * zero again where the finger goes down and the content cannot follow. A screen that comes back with its own scroll
 * position starts at zero, which only hides the effect until the next scroll. Only the glass layouts have it.
 */
@Stable
class ScrollEdgeState {
    private var offset by mutableFloatStateOf(0f)

    /** True once the content has scrolled under the top edge, which is where the effect shows. */
    val scrolledUnder: Boolean get() = offset > 0f

    fun reset() {
        offset = 0f
    }

    val nestedScrollConnection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            when {
                consumed.y != 0f -> offset = (offset - consumed.y).coerceAtLeast(0f)
                available.y > 0f -> offset = 0f
            }
            return Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (available.y > 0f) offset = 0f
            return Velocity.Zero
        }
    }
}

internal val LocalScrollEdge: ProvidableCompositionLocal<ScrollEdgeState?> = compositionLocalOf { null }

/** Lets the edge effect follow the scrolling of the content below this modifier. A no-op outside the glass layouts. */
@Composable
fun Modifier.trackScrollEdge(): Modifier =
    LocalScrollEdge.current?.let { nestedScroll(it.nestedScrollConnection) } ?: this

/** Starts the edge effect again at rest whenever [key] changes, for example the active screen. */
@Composable
fun ResetScrollEdgeOn(key: Any?) {
    val state = LocalScrollEdge.current
    LaunchedEffect(state, key) { state?.reset() }
}

/**
 * True while the content has scrolled under the top edge, in the glass layouts. A top bar uses it to soften the
 * edge under itself.
 */
@Composable
fun scrolledUnderTopEdge(): Boolean = LocalScrollEdge.current?.scrolledUnder == true

/** True in the glass layouts, where the screens soften the edges that content scrolls under. */
@Composable
fun inGlassLayout(): Boolean = LocalScrollEdge.current != null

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
