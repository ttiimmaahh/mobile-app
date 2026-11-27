package io.music_assistant.client.ui.compose.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.music_assistant.client.ui.utils.scrolledUnderTopEdgeReader
import kotlin.math.roundToInt

/**
 * Layout for content with collapsing [topBar] (which doesn't need to be a
 * [androidx.compose.material3.TopAppBar]).
 *
 * The top bar collapses as one unit: the whole [topBar] slot translates up at the same speed as the
 * scrolling content (a 1:1 slide-off) and the content below rises to fill. This is centralized here
 * — a [androidx.compose.material3.TopAppBar] passed to [topBar] must NOT take a
 * [TopAppBarScrollBehavior] themselves, otherwise they'd collapse a second time on top of this.
 *
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBarLayout(
    topBar: @Composable () -> Unit,
    topAppBarState: TopAppBarState = rememberTopAppBarState(),
    content: @Composable () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(state = topAppBarState)
    // Where the bar ends, for the fade under it. Read while drawing only, and written only where the fade exists.
    var barBottom by remember { mutableIntStateOf(0) }
    val fadeUnderBar = scrolledUnderTopEdgeReader() != null

    Surface {
        Column(
            modifier = Modifier
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .softEdgeUnderBar(scrollBehavior, { barBottom }),
        ) {
            Box(modifier = Modifier.collapsingTopBar(scrollBehavior) { if (fadeUnderBar) barBottom = it }) {
                topBar()
            }
            content()
        }
    }
}

/**
 * Collapses the top bar slot by translating it up by the shared [scrollBehavior]'s `heightOffset`
 * and shrinking its reported height by the same amount, so the content below moves up to fill. The
 * full (non-halved) offset gives a 1:1 slide-off; overflow is clipped via [clipToBounds].
 */
@OptIn(ExperimentalMaterial3Api::class)
private fun Modifier.collapsingTopBar(scrollBehavior: TopAppBarScrollBehavior, onBottom: (Int) -> Unit): Modifier =
    clipToBounds().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        scrollBehavior.state.heightOffsetLimit = -placeable.height.toFloat()
        val offset = scrollBehavior.state.heightOffset
        val height = (placeable.height + offset).coerceAtLeast(0f).roundToInt()
        onBottom(height)
        layout(placeable.width, height) {
            placeable.place(0, offset.roundToInt())
        }
    }

/**
 * In the glass layouts, a fade under the bar, over the content that has scrolled under it: the bar slides back over
 * that content, and without the fade the cards end flat at its edge. It is drawn over the existing children, so the
 * content keeps its place and its size, and it is a plain modifier with no effect outside the glass layouts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Modifier.softEdgeUnderBar(scrollBehavior: TopAppBarScrollBehavior, barBottom: () -> Int): Modifier {
    val scrolledUnder = scrolledUnderTopEdgeReader() ?: return this
    val surface = MaterialTheme.colorScheme.surface
    val fadePx = with(LocalDensity.current) { BAR_EDGE_FADE.toPx() }
    return drawWithContent {
        drawContent()
        // While the content is scrolled and while the bar is away.
        if (scrolledUnder() || scrollBehavior.state.heightOffset < 0f) {
            translate(top = barBottom().toFloat()) {
                // The gradient runs over the fade only, not over the whole column.
                val brush = Brush.verticalGradient(
                    BAR_EDGE_START to surface,
                    BAR_EDGE_MIDDLE to surface.copy(alpha = BAR_EDGE_MIDDLE_ALPHA),
                    1f to Color.Transparent,
                    startY = 0f,
                    endY = fadePx,
                )
                drawRect(brush = brush, size = Size(size.width, fadePx))
            }
        }
    }
}

private val BAR_EDGE_FADE = 24.dp
private const val BAR_EDGE_START = 0f
private const val BAR_EDGE_MIDDLE = 0.4f
private const val BAR_EDGE_MIDDLE_ALPHA = 0.7f
