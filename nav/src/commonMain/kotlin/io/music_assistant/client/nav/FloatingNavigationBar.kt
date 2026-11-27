package io.music_assistant.client.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import io.music_assistant.client.ui.utils.FloatingBarsMetrics
import io.music_assistant.client.ui.utils.FloatingBarsState
import io.music_assistant.client.ui.utils.collapseFraction
import io.music_assistant.client.ui.utils.floatingBarsBottomMargin
import io.music_assistant.client.ui.utils.glassBackground

/**
 * The bottom row of the compact layout as floating glass, like Apple Music: a tab capsule at the leading
 * side and the [NavigationItem.standalone] item as a round button at the trailing side. While [state] is
 * collapsed, the capsule shrinks to the icon of the selected destination, and a tap on it expands the row.
 * The mini player moves into the room between the two (see `FloatingBar`).
 */
@Composable
internal fun BoxScope.FloatingNavigationBar(items: List<NavigationItem>, state: FloatingBarsState) {
    val standalone = items.firstOrNull { it.standalone }
    val tabs = items.filterNot { it.standalone }
    val collapse by state.collapseFraction()

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(
                    start = FloatingBarsMetrics.SideMargin,
                    end = FloatingBarsMetrics.SideMargin,
                    bottom = floatingBarsBottomMargin(),
                )
                .height(FloatingBarsMetrics.RowHeight)
                .testTag(NavigationBarSemantics.TAG),
        ) {
            val expandedWidth = standalone?.let { maxWidth - FloatingBarsMetrics.RowHeight - FloatingBarsMetrics.Gap }
                ?: maxWidth
            TabCapsule(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(lerp(expandedWidth, FloatingBarsMetrics.CollapsedTabWidth, collapse)),
                tabs = tabs,
                expandedWidth = expandedWidth,
                collapse = collapse,
                onExpand = { state.collapsed = false },
            )
            standalone?.let {
                StandaloneButton(item = it, modifier = Modifier.align(Alignment.CenterEnd))
            }
        }
    }
}

@Composable
private fun TabCapsule(
    tabs: List<NavigationItem>,
    expandedWidth: Dp,
    collapse: Float,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .testTag(FloatingNavigationSemantics.TAB_CAPSULE_TAG)
            .glassBackground(CircleShape),
    ) {
        if (collapse < 1f) {
            // Keeps its full width while the capsule shrinks, so the items do not squeeze. The capsule clips it.
            NavigationBar(
                modifier = Modifier
                    .wrapContentWidth(Alignment.Start, unbounded = true)
                    .width(expandedWidth)
                    .height(FloatingBarsMetrics.RowHeight)
                    .alpha(1f - collapse),
                containerColor = Color.Transparent,
                windowInsets = WindowInsets(0, 0, 0, 0),
            ) {
                tabs.forEach { NavigationBarItem(it) }
            }
        }
        if (collapse > 0f) {
            // The menu button comes first and never is selected. With nothing selected (the Search button is),
            // the first destination stands in.
            val shown = tabs.firstOrNull { it.selected } ?: tabs.getOrElse(1) { tabs.first() }
            IconButton(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(FloatingBarsMetrics.CollapsedTabWidth)
                    .alpha(collapse)
                    .testTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG),
                onClick = onExpand,
            ) {
                Icon(
                    imageVector = shown.icon,
                    contentDescription = shown.contentDescription ?: shown.label,
                )
            }
        }
    }
}

@Composable
private fun StandaloneButton(item: NavigationItem, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(FloatingBarsMetrics.RowHeight)
            .testTag(FloatingNavigationSemantics.STANDALONE_TAG)
            .glassBackground(CircleShape)
            .clickable(role = Role.Tab, onClick = item.onClick)
            .semantics {
                selected = item.selected
                contentDescription = item.contentDescription ?: item.label
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(
                    color = if (item.selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = item.icon, contentDescription = null)
        }
    }
}

object FloatingNavigationSemantics {
    const val TAB_CAPSULE_TAG = "FloatingTabCapsule"
    const val COLLAPSED_TAB_TAG = "FloatingTabCollapsed"
    const val STANDALONE_TAG = "FloatingStandaloneButton"
}
