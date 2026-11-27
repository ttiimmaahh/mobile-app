package io.music_assistant.client.ui.compose.nav

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import io.music_assistant.client.ui.utils.FoldRegion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class PageSplitSceneStrategyTest {
    private fun entry(key: String, role: PaneRole?) =
        NavEntry(key, metadata = role?.let { paneRole(it) } ?: emptyMap()) {}

    private fun keys(plan: SplitPlan<String>?) = plan?.let { listOfNotNull(it.list.contentKey, it.detail?.contentKey) }

    private fun scene(vararg entries: NavEntry<String>, hinge: FoldRegion? = FoldRegion(100.dp, 120.dp)) =
        PageSplitSceneStrategy<String>(hinge).buildScene(entries.toList())

    @Test
    fun `list alone is a split with no detail`() {
        val plan = planPageSplit(listOf(entry("home", null), entry("list", PaneRole.LIST)))
        assertEquals(listOf<Any>("list"), keys(plan))
        assertNull(plan?.detail)
    }

    @Test
    fun `list with a detail shows both`() {
        val plan = planPageSplit(listOf(entry("list", PaneRole.LIST), entry("d1", PaneRole.DETAIL)))
        assertEquals(listOf<Any>("list", "d1"), keys(plan))
    }

    @Test
    fun `list with several details shows the list and the top detail`() {
        val plan = planPageSplit(
            listOf(entry("list", PaneRole.LIST), entry("d1", PaneRole.DETAIL), entry("d2", PaneRole.DETAIL)),
        )
        assertEquals(listOf<Any>("list", "d2"), keys(plan))
    }

    @Test
    fun `detail without a list below is single pane`() {
        assertNull(planPageSplit(listOf(entry("home", null), entry("d1", PaneRole.DETAIL))))
    }

    @Test
    fun `an entry without a role on top is single pane`() {
        assertNull(planPageSplit(listOf(entry("list", PaneRole.LIST), entry("home", null))))
    }

    @Test
    fun `an entry without a role between the list and the top is single pane`() {
        assertNull(
            planPageSplit(listOf(entry("list", PaneRole.LIST), entry("home", null), entry("d1", PaneRole.DETAIL))),
        )
    }

    @Test
    fun `the last list wins`() {
        val plan = planPageSplit(
            listOf(entry("l1", PaneRole.LIST), entry("d1", PaneRole.DETAIL), entry("l2", PaneRole.LIST)),
        )
        assertEquals(listOf<Any>("l2"), keys(plan))
    }

    @Test
    fun `no page split gives no scene`() {
        assertNull(scene(entry("list", PaneRole.LIST), hinge = null))
    }

    @Test
    fun `previous entries drop only the top entry`() {
        val list = entry("list", PaneRole.LIST)
        val d1 = entry("d1", PaneRole.DETAIL)
        val d2 = entry("d2", PaneRole.DETAIL)
        val home = entry("home", null)
        assertEquals(listOf(home, list, d1), assertNotNull(scene(home, list, d1, d2)).previousEntries)
        assertEquals(listOf(home), assertNotNull(scene(home, list)).previousEntries)
        assertSame(list, assertNotNull(scene(home, list, d1)).entries.first())
    }

    @Test
    fun `the scene key stays while details open and close`() {
        val list = entry("list", PaneRole.LIST)
        val alone = assertNotNull(scene(list)).key
        val withDetail = assertNotNull(scene(list, entry("d1", PaneRole.DETAIL))).key
        val withTwo = assertNotNull(scene(list, entry("d1", PaneRole.DETAIL), entry("d2", PaneRole.DETAIL))).key
        assertEquals(alone, withDetail)
        assertEquals(alone, withTwo)
        assertEquals(SplitSceneKey("list"), alone)
    }

    @Test
    fun `a different list has a different scene key`() {
        val a = assertNotNull(scene(entry("a", PaneRole.LIST))).key
        val b = assertNotNull(scene(entry("b", PaneRole.LIST))).key
        assertNotEquals(a, b)
    }

    @Test
    fun `left page drops the end padding`() {
        val padding = PaddingValues(start = 1.dp, top = 2.dp, end = 3.dp, bottom = 4.dp)
            .forSplitPage(SplitPage.LEFT, LayoutDirection.Ltr)
        assertEquals(1.dp, padding.calculateStartPadding(LayoutDirection.Ltr))
        assertEquals(0.dp, padding.calculateEndPadding(LayoutDirection.Ltr))
        assertEquals(2.dp, padding.calculateTopPadding())
        assertEquals(4.dp, padding.calculateBottomPadding())
    }

    @Test
    fun `right page drops the start padding`() {
        val padding = PaddingValues(start = 1.dp, top = 2.dp, end = 3.dp, bottom = 4.dp)
            .forSplitPage(SplitPage.RIGHT, LayoutDirection.Ltr)
        assertEquals(0.dp, padding.calculateStartPadding(LayoutDirection.Ltr))
        assertEquals(3.dp, padding.calculateEndPadding(LayoutDirection.Ltr))
        assertEquals(2.dp, padding.calculateTopPadding())
        assertEquals(4.dp, padding.calculateBottomPadding())
    }

    @Test
    fun `in right to left the left page drops the start padding as its physical right side`() {
        // The strip of the vertical bar is on the trailing side (physical left), so the left page keeps it.
        val padding = PaddingValues(start = 1.dp, top = 2.dp, end = 3.dp, bottom = 4.dp)
            .forSplitPage(SplitPage.LEFT, LayoutDirection.Rtl)
        assertEquals(0.dp, padding.calculateStartPadding(LayoutDirection.Rtl))
        assertEquals(3.dp, padding.calculateEndPadding(LayoutDirection.Rtl))
    }

    @Test
    fun `in right to left the right page drops the end padding as its physical left side`() {
        val padding = PaddingValues(start = 1.dp, top = 2.dp, end = 3.dp, bottom = 4.dp)
            .forSplitPage(SplitPage.RIGHT, LayoutDirection.Rtl)
        assertEquals(1.dp, padding.calculateStartPadding(LayoutDirection.Rtl))
        assertEquals(0.dp, padding.calculateEndPadding(LayoutDirection.Rtl))
    }

    @Test
    fun `no page leaves the padding unchanged`() {
        val padding = PaddingValues(start = 1.dp, top = 2.dp, end = 3.dp, bottom = 4.dp)
        assertSame(padding, padding.forSplitPage(null, LayoutDirection.Ltr))
    }
}
