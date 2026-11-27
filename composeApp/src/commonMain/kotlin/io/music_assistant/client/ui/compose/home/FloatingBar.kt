package io.music_assistant.client.ui.compose.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.music_assistant.client.ui.utils.FloatingBarsMetrics
import io.music_assistant.client.ui.utils.LocalDeviceChrome
import io.music_assistant.client.ui.utils.LocalFloatingBarsState
import io.music_assistant.client.ui.utils.collapseFraction
import io.music_assistant.client.ui.utils.floatingBarsBottomMargin
import io.music_assistant.client.ui.utils.glassBackground
import io.music_assistant.client.ui.utils.glassSource

/**
 * The player bar. Beside a vertical bar area (iPhone Duo) the collapsed bar is a floating glass capsule that
 * keeps clear of the strip, and the expanded player is a source of the glass of the vertical bar.
 */
@Composable
fun FloatingBar(
    expanded: Boolean = false,
    onExpand: (Boolean) -> Unit = {},
    content: @Composable (expanded: Boolean, contentPadding: PaddingValues) -> Unit,
) {
    val area = LocalDeviceChrome.current.verticalBarArea
    // The floating bars of the compact layout place the capsule by themselves (see inFloatingRow).
    val floatingBars = LocalFloatingBarsState.current
    val capsule = (area != null || floatingBars != null) && !expanded
    val clip by animateDpAsState(
        when {
            expanded -> 0.dp
            area != null || floatingBars != null -> CAPSULE_CORNER
            else -> 16.dp
        },
    )
    val padding by animateDpAsState(if (expanded || area != null || floatingBars != null) 0.dp else 8.dp)
    val capsuleStart by animateDpAsState(if (area != null && capsule) CAPSULE_START + safeStartInset() else 0.dp)
    val capsuleEnd by animateDpAsState(if (area != null && capsule) area.trailingInset + CAPSULE_STRIP_GAP else 0.dp)
    val bottomInset = WindowInsets.systemBars.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    val capsuleBottom by animateDpAsState(if (area != null && capsule) maxOf(area.bottom, bottomInset) else 0.dp)
    val shape = RoundedCornerShape(clip)

    val collapse = floatingBars?.collapseFraction()
    Surface(
        modifier = Modifier
            .then(collapse?.takeUnless { expanded }?.let { Modifier.inFloatingRow(it) } ?: Modifier)
            .testTag(FloatingBarSemantics.TAG)
            .padding(PaddingValues(padding))
            .padding(start = capsuleStart, end = capsuleEnd, bottom = capsuleBottom)
            // The vertical bar blurs the expanded player, which covers the page behind it.
            .then(if (expanded) Modifier.glassSource(zIndex = 1f) else Modifier)
            .fillMaxWidth()
            .let {
                if (expanded) {
                    it.fillMaxHeight()
                } else {
                    it.wrapContentHeight().clickable(interactionSource = null, indication = null) { onExpand(true) }
                }
            },
        color = if (capsule) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = shape,
    ) {
        Column(modifier = if (capsule) Modifier.glassBackground(shape) else Modifier) {
            val contentPadding = if (expanded) {
                val windowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Bottom)
                windowInsets.asPaddingValues()
            } else {
                PaddingValues()
            }

            content(expanded, contentPadding)
        }
    }
}

@Composable
private fun safeStartInset(): Dp = WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
    .asPaddingValues().calculateStartPadding(LocalLayoutDirection.current)

/**
 * Places the capsule of the compact layout between the side margins, above the row of the floating bars while
 * they are expanded and in the row, between the tab capsule and the Search button, while they are collapsed.
 * The bar reports the height of the expanded state at any time, so the content does not move while the row
 * collapses.
 */
@Composable
private fun Modifier.inFloatingRow(collapse: State<Float>): Modifier {
    val bottomMargin = floatingBarsBottomMargin()
    return layout { measurable, constraints ->
        val fraction = collapse.value
        val side = FloatingBarsMetrics.SideMargin.roundToPx()
        val gap = FloatingBarsMetrics.Gap.roundToPx()
        val rowHeight = FloatingBarsMetrics.RowHeight.roundToPx()
        val start = lerp(side, side + FloatingBarsMetrics.CollapsedTabWidth.roundToPx() + gap, fraction)
        val end = lerp(side, side + rowHeight + gap, fraction)
        val width = (constraints.maxWidth - start - end).coerceAtLeast(0)
        val placeable = measurable.measure(
            Constraints(minWidth = width, maxWidth = width, maxHeight = constraints.maxHeight),
        )
        val margin = bottomMargin.roundToPx()
        val expandedOffset = margin + rowHeight + gap
        val height = expandedOffset + if (placeable.height > 0) FloatingCapsule.Height.roundToPx() else 0
        layout(constraints.maxWidth, height) {
            placeable.place(start, height - lerp(expandedOffset, margin, fraction) - placeable.height)
        }
    }
}

private val CAPSULE_CORNER = FloatingCapsule.Height / 2
private val CAPSULE_START = 16.dp

// Between the capsule and the strip of the vertical bar.
private val CAPSULE_STRIP_GAP = 12.dp

@Composable
fun FloatingBarLayout(
    modifier: Modifier = Modifier,
    floatingBar: @Composable () -> Unit,
    content: @Composable (PaddingValues) -> Unit = {},
) {
    SubcomposeLayout(modifier = modifier.fillMaxSize()) { constraints ->
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val floatingBarPlaceable =
            subcompose("floatingBar") { Box(modifier = Modifier.wrapContentHeight()) { floatingBar() } }
                .first()
                .measure(looseConstraints)

        val contentSubcompose = subcompose("content") {
            Box(modifier = Modifier.fillMaxSize()) {
                val floatingBarHeightDp = floatingBarPlaceable.height.toDp()
                content(PaddingValues(bottom = floatingBarHeightDp))

                // The glass capsule needs no scrim.
                if (LocalDeviceChrome.current.verticalBarArea == null && LocalFloatingBarsState.current == null) {
                    FloatingBarShadow(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .height(floatingBarHeightDp),
                    )
                }
            }
        }
        val contentPlaceable = contentSubcompose.first().measure(looseConstraints)

        val layoutWidth = constraints.maxWidth
        val layoutHeight = constraints.maxHeight
        layout(layoutWidth, layoutHeight) {
            contentPlaceable.place(0, 0)
            floatingBarPlaceable.place(0, layoutHeight - floatingBarPlaceable.height)
        }
    }
}

@Composable
private fun FloatingBarShadow(modifier: Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.6f),
                    ),
                ),
            ),
    )
}

/**
 * The proportions of the glass capsule beside a vertical bar, all derived from its [Height]: the artwork is 65% of
 * it, the vertical inset 17.5%, and the inset at the ends twice that, because a square needs more room inside a
 * semicircular end. The artwork keeps the 8 dp corners of `MediaArtwork`.
 */
private const val ARTWORK_RATIO = 0.65f
private const val VERTICAL_INSET_RATIO = 0.175f

internal object FloatingCapsule {
    val Height = 72.dp
    val ArtworkSize = artworkSize(Height)
    val VerticalInset = Height * VERTICAL_INSET_RATIO
    val EndInset = endInset(Height)

    // The capsule in the row of the floating bars is lower, with the same proportions.
    fun artworkSize(height: Dp) = height * ARTWORK_RATIO

    fun endInset(height: Dp) = height * VERTICAL_INSET_RATIO * 2

    // Between the artwork and the text.
    val ArtworkTextGap = 12.dp

    // The trailing button has an empty margin of its own, which counts toward the inset.
    val TrailingButtonMargin = 12.dp
}

object FloatingBarSemantics {
    const val TAG = "FloatingBar"
}

@Preview
@Composable
private fun PreviewFloatingBarRow() {
    FloatingBarLayout(
        floatingBar = {
            FloatingBar { _, _ ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Left")
                    Text("Right")
                }
            }
        },
    )
}

@Preview
@Composable
private fun PreviewFloatingBarColumn() {
    FloatingBarLayout(
        floatingBar = {
            FloatingBar { _, _ ->
                Column {
                    Text("Top")
                    Text("Bottom")
                }
            }
        },
    )
}

@Preview
@Composable
private fun PreviewFloatingBarExpanded() {
    FloatingBarLayout(floatingBar = {
        FloatingBar(expanded = true) { _, _ ->
            Column {
                Text("Top")
                Text("Bottom")
            }
        }
    })
}
