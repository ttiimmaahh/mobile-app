package io.music_assistant.client.ui.compose.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import io.music_assistant.client.ui.utils.inGlassLayout
import io.music_assistant.client.ui.utils.scrolledUnderTopEdge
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

    Surface {
        Column(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        ) {
            Box(modifier = Modifier.collapsingTopBar(scrollBehavior)) {
                topBar()
            }
            Box {
                content()
                // The bar slides back over content that has scrolled under it: a fade softens the edge under it,
                // in the glass layouts only. It shows while the content is scrolled and while the bar is away.
                if (scrolledUnderTopEdge() || (inGlassLayout() && scrollBehavior.state.heightOffset < 0f)) {
                    val surface = MaterialTheme.colorScheme.surface
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(BAR_EDGE_FADE)
                            .background(
                                Brush.verticalGradient(
                                    0f to surface,
                                    BAR_EDGE_MIDDLE to surface.copy(alpha = BAR_EDGE_MIDDLE_ALPHA),
                                    1f to Color.Transparent,
                                ),
                            ),
                    )
                }
            }
        }
    }
}

private val BAR_EDGE_FADE = 24.dp
private const val BAR_EDGE_MIDDLE = 0.4f
private const val BAR_EDGE_MIDDLE_ALPHA = 0.7f

/**
 * Collapses the top bar slot by translating it up by the shared [scrollBehavior]'s `heightOffset`
 * and shrinking its reported height by the same amount, so the content below moves up to fill. The
 * full (non-halved) offset gives a 1:1 slide-off; overflow is clipped via [clipToBounds].
 */
@OptIn(ExperimentalMaterial3Api::class)
private fun Modifier.collapsingTopBar(scrollBehavior: TopAppBarScrollBehavior): Modifier =
    clipToBounds().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        scrollBehavior.state.heightOffsetLimit = -placeable.height.toFloat()
        val offset = scrollBehavior.state.heightOffset
        val height = (placeable.height + offset).coerceAtLeast(0f).roundToInt()
        layout(placeable.width, height) {
            placeable.place(0, offset.roundToInt())
        }
    }
