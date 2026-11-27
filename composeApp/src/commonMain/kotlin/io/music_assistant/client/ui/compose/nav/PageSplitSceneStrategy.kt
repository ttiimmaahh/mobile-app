package io.music_assistant.client.ui.compose.nav

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import io.music_assistant.client.ui.utils.FoldRegion
import io.music_assistant.client.ui.utils.LocalInSplitPage
import io.music_assistant.client.ui.utils.LocalReduceMotion
import musicassistantclient.composeapp.generated.resources.Res
import musicassistantclient.composeapp.generated.resources.split_pick_item
import org.jetbrains.compose.resources.stringResource

/** What an entry is on a window with two pages. An entry without a role always takes the whole window. */
enum class PaneRole { LIST, DETAIL }

/** The page of the split scene that an entry is shown on. Null outside the split scene. */
enum class SplitPage { LEFT, RIGHT }

/** Which page the entry that reads it is on. Null while the screen is single-pane. */
val LocalSplitPage = compositionLocalOf<SplitPage?> { null }

private const val PANE_ROLE_KEY = "pageSplitPaneRole"

/** Metadata that gives a [NavEntry] its [PaneRole]. */
fun paneRole(role: PaneRole): Map<String, Any> = mapOf(PANE_ROLE_KEY to role)

private val NavEntry<*>.paneRole: PaneRole? get() = metadata[PANE_ROLE_KEY] as? PaneRole

/** The scene key of a split scene, named after its list so that it cannot match a single-pane key. */
internal data class SplitSceneKey(val listContentKey: Any)

/** The entries of a split scene. [detail] is null while nothing is open, and the right page is a placeholder. */
internal class SplitPlan<T : Any>(val list: NavEntry<T>, val detail: NavEntry<T>?)

/**
 * The split scene for [entries], or null if they take one page. The last LIST entry must be followed by DETAIL
 * entries only. The scene shows that list and the top entry, if it is a detail.
 */
internal fun <T : Any> planPageSplit(entries: List<NavEntry<T>>): SplitPlan<T>? {
    val listIndex = entries.indexOfLast { it.paneRole == PaneRole.LIST }
    if (listIndex < 0) return null
    val above = entries.subList(listIndex + 1, entries.size)
    if (above.any { it.paneRole != PaneRole.DETAIL }) return null
    return SplitPlan(list = entries[listIndex], detail = above.lastOrNull())
}

/**
 * Makes the padding of a page. The end strip (the vertical bar) belongs to the page on the left, the start edge
 * belongs to the page on the right, and each page keeps the top and the bottom. Null leaves [this] as it is.
 */
fun PaddingValues.forSplitPage(page: SplitPage?, layoutDirection: LayoutDirection): PaddingValues = when (page) {
    null -> this
    SplitPage.LEFT -> PaddingValues(
        start = calculateStartPadding(layoutDirection),
        top = calculateTopPadding(),
        end = 0.dp,
        bottom = calculateBottomPadding(),
    )

    SplitPage.RIGHT -> PaddingValues(
        start = 0.dp,
        top = calculateTopPadding(),
        end = calculateEndPadding(layoutDirection),
        bottom = calculateBottomPadding(),
    )
}

/**
 * Shows a library list on the left page and the opened item on the right page of a book-style window.
 * [pageSplit] is the hinge. Without it, or if the entries do not fit the rule of [planPageSplit], the strategy gives
 * no scene and the entries take one page as usual.
 */
class PageSplitSceneStrategy<T : Any>(private val pageSplit: FoldRegion?) : SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? = buildScene(entries)

    internal fun buildScene(entries: List<NavEntry<T>>): Scene<T>? {
        val hinge = pageSplit ?: return null
        val plan = planPageSplit(entries) ?: return null
        return PageSplitScene(
            key = SplitSceneKey(plan.list.contentKey),
            entries = listOfNotNull(plan.list, plan.detail),
            previousEntries = entries.dropLast(1),
            hinge = hinge,
        )
    }
}

private class PageSplitScene<T : Any>(
    override val key: Any,
    override val entries: List<NavEntry<T>>,
    override val previousEntries: List<NavEntry<T>>,
    private val hinge: FoldRegion,
) : Scene<T> {
    // The list is the first entry. A detail is the second one, and only if the top entry is a detail.
    override val content: @Composable () -> Unit = {
        val list = entries.first()
        val detail = entries.getOrNull(1)
        Box(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.width(hinge.start).fillMaxHeight()) {
                CompositionLocalProvider(
                    LocalSplitPage provides SplitPage.LEFT,
                    LocalInSplitPage provides true,
                ) { list.Content() }
            }
            Box(modifier = Modifier.fillMaxSize().padding(start = hinge.end)) {
                CompositionLocalProvider(
                    LocalSplitPage provides SplitPage.RIGHT,
                    LocalInSplitPage provides true,
                ) {
                    val reduceMotion = LocalReduceMotion.current()
                    AnimatedContent(
                        targetState = detail,
                        contentKey = { it?.contentKey },
                        transitionSpec = {
                            when {
                                reduceMotion -> EnterTransition.None togetherWith ExitTransition.None
                                else -> fadeIn() togetherWith fadeOut()
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        label = "pageSplitDetail",
                    ) { shown ->
                        shown?.Content() ?: SplitPlaceholder()
                    }
                }
            }
        }
    }
}

@Composable
private fun SplitPlaceholder() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(Res.string.split_pick_item),
            modifier = Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
