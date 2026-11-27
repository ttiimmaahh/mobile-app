package io.music_assistant.client.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.music_assistant.client.api.ServiceClient
import io.music_assistant.client.nav.FloatingNavigationSemantics
import io.music_assistant.client.nav.NavigationBarSemantics
import io.music_assistant.client.support.FakeServiceClient
import io.music_assistant.client.support.Qualifiers
import io.music_assistant.client.support.ServerMediaItemFixtures
import io.music_assistant.client.support.ServerPlayerFixtures
import io.music_assistant.client.support.get
import io.music_assistant.client.support.launchApp
import io.music_assistant.client.support.launchLoggedInApp
import io.music_assistant.client.support.pages.HomePage
import io.music_assistant.client.support.pages.assertPlayer
import io.music_assistant.client.support.pages.clickAlbums
import io.music_assistant.client.support.pages.clickSearch
import io.music_assistant.client.support.rules.createTestRuleChain
import io.music_assistant.client.support.withinTag
import io.music_assistant.client.ui.compose.home.FloatingBarSemantics
import io.music_assistant.client.ui.compose.home.HomeScreenSemantics
import io.music_assistant.client.ui.utils.DeviceChrome
import io.music_assistant.client.ui.utils.FloatingBarsMetrics
import io.music_assistant.client.ui.utils.ScrollEdgeSemantics
import io.music_assistant.client.ui.utils.VerticalBarArea
import musicassistantclient.composeapp.generated.resources.Res
import musicassistantclient.composeapp.generated.resources.action_pause
import musicassistantclient.composeapp.generated.resources.common_back
import musicassistantclient.composeapp.generated.resources.media_action_next
import musicassistantclient.composeapp.generated.resources.nav_discover
import musicassistantclient.composeapp.generated.resources.nav_explore
import musicassistantclient.composeapp.generated.resources.nav_menu
import musicassistantclient.composeapp.generated.resources.nav_navigation_collapsed
import musicassistantclient.composeapp.generated.resources.nav_search
import musicassistantclient.composeapp.generated.resources.nav_show_navigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent.inject
import org.robolectric.annotation.Config

/**
 * The floating glass bars of the compact layout, which iOS asks for with `App(floatingGlassBars = true)`. Each
 * test starts with the usual layout, because the page objects expect the bottom bar, and then sets the flag.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = Qualifiers.MEDIUM_PHONE)
class FloatingGlassBarsTest {
    @get:Rule
    val testRuleChain = createTestRuleChain()

    @get:Rule
    val composeTestRule = createComposeRule()

    private val serviceClient: FakeServiceClient by inject(ServiceClient::class.java)

    private var floatingGlassBars by mutableStateOf(true)
    private var deviceChrome by mutableStateOf(DeviceChrome.None)
    private var reduceMotion by mutableStateOf(false)

    @Test
    fun `the bottom bar is a tab capsule, a Search button of its own and the player as a capsule above them`() {
        playTrack()

        val root = composeTestRule.onRoot().getUnclippedBoundsInRoot()
        val tabs = bounds(FloatingNavigationSemantics.TAB_CAPSULE_TAG)
        val search = bounds(FloatingNavigationSemantics.STANDALONE_TAG)
        val player = bounds(FloatingBarSemantics.TAG)

        assertEquals("The tab capsule has the height of the row", ROW, tabs.height.value, TOLERANCE)
        assertEquals(
            "The Search button is as high as the tab capsule",
            tabs.height.value,
            search.height.value,
            TOLERANCE,
        )
        assertEquals("The Search button is round", search.height.value, search.width.value, TOLERANCE)
        assertEquals("The tab capsule keeps to the leading side", MARGIN, tabs.left.value, TOLERANCE)
        assertEquals(
            "The Search button keeps to the trailing side",
            (root.right - MARGIN.dp).value,
            search.right.value,
            TOLERANCE,
        )
        assertEquals("The capsule and the button share a baseline", tabs.bottom.value, search.bottom.value, TOLERANCE)
        assertTrue("The tab capsule does not overlap the Search button", tabs.right <= search.left)
        assertEquals(
            "The player spans the width between the margins",
            (root.width - (MARGIN * 2).dp).value,
            player.width.value,
            TOLERANCE,
        )
        assertTrue("The player floats above the row", player.bottom <= tabs.top)
        assertTrue("The player floats above the bottom edge", player.bottom < root.bottom - ROW.dp)
        composeTestRule.onNode(inPlayer(hasContentDescription(Res.string.action_pause.get()))).assertIsDisplayed()
        composeTestRule.onNode(inPlayer(hasContentDescription(Res.string.media_action_next.get()))).assertIsDisplayed()
    }

    @Test
    fun `the tab capsule keeps every destination of the bottom bar but Search, which has its own button`() {
        playTrack()

        listOf(Res.string.nav_menu.get(), Res.string.nav_discover.get()).forEach {
            composeTestRule.onNode(inTabCapsule(hasContentDescription(it))).assertIsDisplayed()
        }
        composeTestRule.onNode(inTabCapsule(hasText(PLAYER_NAME)), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNode(inTabCapsule(hasContentDescription(Res.string.nav_search.get()))).assertDoesNotExist()
        // The button itself carries the label, not a descendant.
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.STANDALONE_TAG)
            .assertIsDisplayed()
            .assert(hasContentDescription(Res.string.nav_search.get()))
    }

    @Test
    fun `the Search button opens Search and shows that it is selected`() {
        playTrack().clickSearch()
    }

    @Test
    fun `scrolling down collapses the row and scrolling up expands it`() {
        openAlbums(LIST_SIZE)
        val expandedPlayer = bounds(FloatingBarSemantics.TAG)
        val expandedTabs = bounds(FloatingNavigationSemantics.TAB_CAPSULE_TAG)

        scrollContent(up = true)

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertIsDisplayed()
        // Only the selected destination is left in the capsule.
        composeTestRule.onNode(inTabCapsule(hasContentDescription(Res.string.nav_menu.get()))).assertDoesNotExist()
        val tabs = bounds(FloatingNavigationSemantics.TAB_CAPSULE_TAG)
        val search = bounds(FloatingNavigationSemantics.STANDALONE_TAG)
        val player = bounds(FloatingBarSemantics.TAG)
        assertEquals(
            "The capsule shrinks to its small width",
            FloatingBarsMetrics.CollapsedTabWidth.value,
            tabs.width.value,
            TOLERANCE,
        )
        assertEquals("The player sits in the row", tabs.bottom.value, player.bottom.value, TOLERANCE)
        assertEquals("The player is as high as the row", ROW, player.height.value, TOLERANCE)
        assertEquals("The row keeps its place", expandedTabs.bottom.value, tabs.bottom.value, TOLERANCE)
        assertTrue("The player starts after the tab capsule", player.left >= tabs.right)
        assertTrue("The player ends before the Search button", player.right <= search.left)
        assertTrue("The player moved down into the row", player.top > expandedPlayer.top)
        // Title and Play only.
        composeTestRule.onNode(inPlayer(hasContentDescription(Res.string.action_pause.get()))).assertIsDisplayed()
        composeTestRule.onNode(inPlayer(hasContentDescription(Res.string.media_action_next.get()))).assertDoesNotExist()

        scrollContent(up = false)

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertDoesNotExist()
        assertEquals(
            expandedTabs.width.value,
            bounds(FloatingNavigationSemantics.TAB_CAPSULE_TAG).width.value,
            TOLERANCE,
        )
        assertEquals(expandedPlayer.top.value, bounds(FloatingBarSemantics.TAG).top.value, TOLERANCE)
        composeTestRule.onNode(inPlayer(hasContentDescription(Res.string.media_action_next.get()))).assertIsDisplayed()
    }

    @Test
    fun `the collapsed capsule says that it shows the navigation and that it is collapsed`() {
        openAlbums(LIST_SIZE)
        scrollContent(up = true)

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG)
            .assert(hasContentDescription(Res.string.nav_show_navigation.get()))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    Res.string.nav_navigation_collapsed.get(),
                ),
            )
        // The tabs are not there to be announced or tapped while the capsule is collapsed.
        composeTestRule.onNode(inTabCapsule(hasContentDescription(Res.string.nav_discover.get()))).assertDoesNotExist()
    }

    @Test
    fun `a touch on the small tab capsule expands the row`() {
        openAlbums(LIST_SIZE)
        scrollContent(up = true)

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).performTouchInput { click() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertDoesNotExist()
        composeTestRule.onNode(inTabCapsule(hasContentDescription(Res.string.nav_menu.get()))).assertIsDisplayed()
    }

    @Test
    fun `a list that does not scroll leaves the row expanded`() {
        openAlbums(2)

        scrollContent(up = true)

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertDoesNotExist()
        composeTestRule.onNode(inTabCapsule(hasContentDescription(Res.string.nav_menu.get()))).assertIsDisplayed()
    }

    @Test
    fun `a release with velocity collapses the row that the drag alone did not`() {
        openAlbums(LIST_SIZE)

        // Fast and short: past the touch slop, the content moves less than the distance that collapses the row.
        holdFastDrag(startY = 0.65f, up = true, beyondSlop = 10f)
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertDoesNotExist()

        composeTestRule.onRoot().performTouchInput { up() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertIsDisplayed()
    }

    @Test
    fun `a fling up expands the row`() {
        openAlbums(LIST_SIZE)
        scrollContent(up = true)
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertIsDisplayed()

        // Under the distance that expands the row by itself, and fast.
        holdFastDrag(startY = 0.3f, up = false, beyondSlop = 6f)
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertIsDisplayed()

        composeTestRule.onRoot().performTouchInput { up() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertDoesNotExist()
    }

    @Test
    fun `a tap on the small capsule in the middle of a fling is not undone by the rest of the fling`() {
        openAlbums(LIST_SIZE)
        composeTestRule.mainClock.autoAdvance = false
        startFling()
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertIsDisplayed()
        val before = firstTileTop()

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG)
            .performSemanticsAction(SemanticsActions.OnClick)
        // The animation takes about twenty frames, and the fling lasts longer than that.
        stepFrames(EXPAND_FRAMES)

        // The list still flings, and the row stays expanded.
        val moving = firstTileTop()
        stepFrames(2)
        assertTrue("The fling goes on", firstTileTop() != moving && moving != before)
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertDoesNotExist()
    }

    @Test
    fun `a screen that opens in the middle of a fling starts expanded and the list that leaves cannot collapse it`() {
        openAlbums(LIST_SIZE)
        composeTestRule.mainClock.autoAdvance = false
        startFling()
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertIsDisplayed()

        // A touch on a tile would stop the fling, and the tiles have no click action to run without one, so another
        // screen opens by the Search button. (That switch has no slide, so the guard for a list that is on screen but
        // not on top is proven by ScrollEdgeReportTest, with a real swipe on a list whose entry is not on top.)
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.STANDALONE_TAG)
            .performSemanticsAction(SemanticsActions.OnClick)
        stepFrames(DETAIL_FRAMES)

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertDoesNotExist()
        composeTestRule.onNode(inTabCapsule(hasContentDescription(Res.string.nav_menu.get()))).assertIsDisplayed()
    }

    @Test
    fun `back from a detail page shows the soft band at once for the list that was restored`() {
        openAlbums(LIST_SIZE)
        scrollContent(up = true)
        composeTestRule.onNodeWithTag(ScrollEdgeSemantics.TOP_TAG).assertExists()

        clickVisibleTile()
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithContentDescription(
            Res.string.common_back.get(),
        ).performSemanticsAction(SemanticsActions.OnClick)

        // While the list comes back, and with no scroll since, the band is there for as long as the list is.
        var framesWithList = 0
        val trace = mutableListOf<String>()
        repeat(MAX_FRAMES) {
            composeTestRule.mainClock.advanceTimeByFrame()
            composeTestRule.waitForIdle()
            if (composeTestRule.onAllNodes(isAlbumTile).fetchSemanticsNodes().any { it.layoutInfo.isPlaced }) {
                framesWithList++
                trace += composeTestRule.onAllNodes(hasTestTag(ScrollEdgeSemantics.TOP_TAG)).fetchSemanticsNodes().size.toString()
            }
        }
        assertTrue("The list came back", framesWithList > 2)
        // The reporter registers when the list has composed, so the first frame can lag by one. After that, always.
        assertTrue("The band is there while the list is: $trace", trace.drop(1).all { it == "1" })
        // It is the position that was restored: the first album is still above the screen.
        val firstAlbum = composeTestRule.onAllNodes(hasContentDescription("Album \"Album 01\"", substring = true))
        assertTrue(firstAlbum.fetchSemanticsNodes().none { it.layoutInfo.isPlaced && it.boundsInRoot.top >= 0f })
    }

    @Test
    @Config(qualifiers = "w390dp-h844dp")
    fun `the artwork stays through the whole collapse at 390 dp`() {
        openAlbums(LIST_SIZE)
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onRoot().performTouchInput {
            swipeUp(
                startY = height * 0.5f,
                endY = height * 0.5f - viewConfiguration.touchSlop - COLLAPSE_DRAG_PX,
                durationMillis = 30,
            )
        }

        var frames = 0
        repeat(MAX_FRAMES) {
            composeTestRule.mainClock.advanceTimeByFrame()
            composeTestRule.waitForIdle()
            val player = composeTestRule.onAllNodes(hasTestTag(FloatingBarSemantics.TAG)).fetchSemanticsNodes()
            if (player.isNotEmpty()) {
                frames++
                composeTestRule.onNode(inPlayer(hasContentDescription(TRACK_NAME)), useUnmergedTree = true)
                    .assertExists("The artwork is there in frame $frames")
            }
        }
        assertTrue(frames > 2)
        // The collapse did happen and ended in the row: the capsule is beside the small tab capsule.
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertIsDisplayed()
        val tabs = bounds(FloatingNavigationSemantics.TAB_CAPSULE_TAG)
        val player = bounds(FloatingBarSemantics.TAG)
        assertEquals("The capsule moved into the row", tabs.bottom.value, player.bottom.value, TOLERANCE)
        assertEquals(ROW, player.height.value, TOLERANCE)
    }

    // A drag of four quick steps that does not let go: the velocity of a release needs several samples.
    private fun holdFastDrag(startY: Float, up: Boolean, beyondSlop: Float) {
        composeTestRule.onRoot().performTouchInput {
            down(Offset(center.x, height * startY))
            val step = (viewConfiguration.touchSlop + beyondSlop) / FAST_STEPS * if (up) -1f else 1f
            repeat(FAST_STEPS) { moveBy(Offset(0f, step), delayMillis = FAST_MILLIS) }
        }
    }

    // A drag that ends in a fling that lasts a while (it ends well before the end of the list), then a few frames.
    private fun startFling() {
        composeTestRule.onRoot().performTouchInput {
            swipeUp(startY = height * 0.65f, endY = height * 0.45f, durationMillis = FLING_SWIPE_MILLIS)
        }
        stepFrames(FLING_FRAMES)
    }

    // A tile that is entirely on the screen, tapped with a touch.
    private fun clickVisibleTile() {
        val rootHeight = composeTestRule.onRoot().fetchSemanticsNode().boundsInRoot.height
        val index = composeTestRule.onAllNodes(isAlbumTile).fetchSemanticsNodes()
            .indexOfFirst { it.layoutInfo.isPlaced && it.boundsInRoot.top >= 0f && it.boundsInRoot.bottom <= rootHeight / 2 }
        composeTestRule.onAllNodes(isAlbumTile)[index].performTouchInput { click() }
    }

    private fun stepFrames(count: Int) {
        repeat(count) {
            composeTestRule.mainClock.advanceTimeByFrame()
            composeTestRule.waitForIdle()
        }
    }

    // Where the tiles are, added up: it changes while the list moves.
    private fun firstTileTop(): Float = composeTestRule.onAllNodes(isAlbumTile).fetchSemanticsNodes()
        .filter { it.layoutInfo.isPlaced }
        .sumOf { it.boundsInRoot.top.toDouble() }
        .toFloat()

    @Test
    fun `a new screen starts with the row expanded`() {
        openAlbums(LIST_SIZE)
        scrollContent(up = true)
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertIsDisplayed()

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.STANDALONE_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertDoesNotExist()
        composeTestRule.onNode(inTabCapsule(hasContentDescription(Res.string.nav_menu.get()))).assertIsDisplayed()
    }

    @Test
    fun `the bars never overlap while they collapse or expand`() {
        openAlbums(LIST_SIZE)
        composeTestRule.mainClock.autoAdvance = false

        // A short drag just past the distance that collapses the row, so the animation is still to come.
        composeTestRule.onRoot().performTouchInput {
            swipeUp(
                startY = height * 0.5f,
                endY = height * 0.5f - viewConfiguration.touchSlop - COLLAPSE_DRAG_PX,
                durationMillis = 30,
            )
        }
        val collapsing = stepFramesAssertingDisjoint()
        assertTrue("The bars were seen between the two states: $collapsing", collapsing.size > 2)
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertIsDisplayed()

        // The fling of the swipe has run out, or it would collapse the row again.
        composeTestRule.mainClock.advanceTimeBy(FLING_SETTLE_MILLIS)
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG)
            .performSemanticsAction(SemanticsActions.OnClick)
        val expanding = stepFramesAssertingDisjoint()
        assertTrue("The bars were seen between the two states: $expanding", expanding.size > 2)
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertDoesNotExist()
    }

    @Test
    fun `reduced motion collapses at once`() {
        reduceMotion = true
        openAlbums(LIST_SIZE)
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.onRoot().performTouchInput {
            swipeUp(
                startY = height * 0.5f,
                endY = height * 0.5f - viewConfiguration.touchSlop - COLLAPSE_DRAG_PX,
                durationMillis = 30,
            )
        }
        repeat(REDUCED_MOTION_FRAMES) { composeTestRule.mainClock.advanceTimeByFrame() }

        // A few frames are enough, where the animation takes about twenty.
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertIsDisplayed()
        assertEquals(
            FloatingBarsMetrics.CollapsedTabWidth.value,
            bounds(FloatingNavigationSemantics.TAB_CAPSULE_TAG).width.value,
            TOLERANCE,
        )
    }

    @Test
    fun `the content runs under the bars and its last item scrolls clear of the expanded bars`() {
        openAlbums(LIST_SIZE)
        // The player when the row is expanded, with the margin of the production layout (12 dp at least).
        val expandedPlayerTop = bounds(FloatingBarSemantics.TAG).top
        val lastTile = hasContentDescription("Album \"Album ${"%02d".format(LIST_SIZE)}\"", substring = true)
        repeat(MAX_SCROLLS) {
            if (composeTestRule.onAllNodes(
                    lastTile,
                ).fetchSemanticsNodes().isEmpty()
            ) {
                    scrollContent(up = true, fling = true)
                }
        }
        // The list is at its end now: one more drag moves nothing.
        scrollContent(up = true)
        composeTestRule.onNode(lastTile).assertExists()

        val last = composeTestRule.onNode(lastTile).getUnclippedBoundsInRoot()
        assertTrue(
            "The last album ends at ${last.bottom}, the expanded player starts at $expandedPlayerTop",
            last.bottom <= expandedPlayerTop,
        )
        // Edge to edge: the first items reach the bars, so the list is not cut above them.
        repeat(MAX_SCROLLS) { scrollContent(up = false, fling = true) }
        assertTrue("Items run under the bars", albumBottoms().max() > expandedPlayerTop)
    }

    @Test
    fun `a soft band shows behind the status bar once the content has scrolled under it`() {
        openAlbums(LIST_SIZE)
        composeTestRule.onNodeWithTag(ScrollEdgeSemantics.TOP_TAG).assertDoesNotExist()

        scrollContent(up = true)
        composeTestRule.onNodeWithTag(ScrollEdgeSemantics.TOP_TAG).assertExists()

        // Back at the top it is gone again.
        repeat(MAX_SCROLLS) { scrollContent(up = false, fling = true) }
        composeTestRule.onNodeWithTag(ScrollEdgeSemantics.TOP_TAG).assertDoesNotExist()
    }

    @Test
    fun `the soft band shows beside a vertical bar area too`() {
        openAlbums(LIST_SIZE)
        deviceChrome = DeviceChrome(verticalBarArea = BAR)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ScrollEdgeSemantics.TOP_TAG).assertDoesNotExist()

        scrollContent(up = true)

        composeTestRule.onNodeWithTag(ScrollEdgeSemantics.TOP_TAG).assertExists()
    }

    @Test
    fun `without the flag there is no soft band`() {
        floatingGlassBars = false
        openAlbums(LIST_SIZE)

        scrollContent(up = true)

        composeTestRule.onNodeWithTag(ScrollEdgeSemantics.TOP_TAG).assertDoesNotExist()
    }

    @Test
    fun `without the flag the bottom bar is the opaque bar and the player sits above it`() {
        floatingGlassBars = false
        playTrack()

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.TAB_CAPSULE_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.STANDALONE_TAG).assertDoesNotExist()
        val root = composeTestRule.onRoot().getUnclippedBoundsInRoot()
        val bar = bounds(NavigationBarSemantics.TAG)
        val player = bounds(FloatingBarSemantics.TAG)
        assertEquals("The bar spans the window", root.width.value, bar.width.value, TOLERANCE)
        assertEquals("The player keeps its margin", (root.width - 16.dp).value, player.width.value, TOLERANCE)
        composeTestRule.onNode(inBar(Res.string.nav_search.get())).assertIsDisplayed()
        composeTestRule.onNode(inBar(Res.string.nav_menu.get())).assertIsDisplayed()
    }

    @Test
    fun `the iPhone Duo layout stays as it is with the flag on`() {
        playTrack()

        deviceChrome = DeviceChrome(verticalBarArea = BAR)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.TAB_CAPSULE_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.STANDALONE_TAG).assertDoesNotExist()
        val bar = bounds(NavigationBarSemantics.TAG)
        assertEquals(VERTICAL_BAR_WIDTH, bar.width.value, TOLERANCE)
        assertTrue("The bar is vertical", bar.height > bar.width)
        composeTestRule.onNode(inBar(Res.string.nav_search.get())).assertIsDisplayed()
        val root = composeTestRule.onRoot().getUnclippedBoundsInRoot()
        val player = bounds(FloatingBarSemantics.TAG)
        assertTrue("The player keeps clear of the strip", player.right <= root.right - BAR.trailingInset)
        assertTrue("The player keeps its own height", player.height.value > ROW)
    }

    @Test
    @Config(qualifiers = Qualifiers.WIDE_PHONE)
    fun `a wide window keeps the rail with the flag on`() {
        serviceClient.addItems(ServerMediaItemFixtures.album())
        serviceClient.addPlayers(ServerPlayerFixtures.player(name = PLAYER_NAME))
        // The page objects of the home page expect a bottom bar, so log in by hand.
        launchApp(composeTestRule, floatingGlassBars = { floatingGlassBars }).connect()
        composeTestRule.onNodeWithText("Username").performTextReplacement(serviceClient.username)
        composeTestRule.onNodeWithText("Password").performTextReplacement(serviceClient.password)
        composeTestRule.onNodeWithText("Login").performClick()
        composeTestRule.waitUntil("the home list is displayed") {
            composeTestRule.onNodeWithTag(HomeScreenSemantics.rowTag("recently_added_albums")).isDisplayed()
        }

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.TAB_CAPSULE_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.STANDALONE_TAG).assertDoesNotExist()
        // The rail shows a destination (a closed drawer would not be displayed).
        composeTestRule.onNodeWithText(Res.string.nav_explore.get()).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ar-w412dp-h915dp")
    fun `in a right-to-left layout the player keeps clear of the tab capsule and the Search button`() {
        openAlbums(LIST_SIZE)
        scrollContent(up = true)

        val tabs = bounds(FloatingNavigationSemantics.TAB_CAPSULE_TAG)
        val search = bounds(FloatingNavigationSemantics.STANDALONE_TAG)
        val player = bounds(FloatingBarSemantics.TAG)
        // The tab capsule is at the leading side, which is the right one.
        assertTrue("The tab capsule is right of the Search button", tabs.left > search.right)
        assertTrue(
            "The gap to the tab capsule: ${tabs.left} - ${player.right}",
            tabs.left - player.right >= GAP - TOLERANCE.dp,
        )
        assertTrue(
            "The gap to Search: ${player.left} - ${search.right}",
            player.left - search.right >= GAP - TOLERANCE.dp,
        )
    }

    @Test
    @Config(qualifiers = "w320dp-h915dp")
    fun `a narrow window keeps the title and the Play button in the collapsed capsule`() {
        openAlbums(LIST_SIZE)
        scrollContent(up = true)

        val play = composeTestRule.onNode(inPlayer(hasContentDescription(Res.string.action_pause.get())))
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val title = composeTestRule.onNode(
            inPlayer(hasContentDescription(TRACK_NAME, substring = true)),
            useUnmergedTree = true,
        )
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("The Play target is at least 48 dp: ${play.width}", play.width >= 48.dp - TOLERANCE.dp)
        assertTrue("The title has room: ${title.width}", title.width >= MIN_TITLE_DP.dp)
    }

    private val isAlbumTile = hasContentDescription("Album \"Album ", substring = true)

    // A drag over a distance of the screen that scrolls a long list, or a quick one that ends in a fling.
    private fun scrollContent(up: Boolean, fling: Boolean = false, settle: Boolean = true) {
        composeTestRule.onRoot().performTouchInput {
            val from = height * 0.65f
            val to = height * 0.25f
            val millis = if (fling) FLING_MILLIS else DRAG_MILLIS
            if (up) {
                swipeUp(startY = from, endY = to, durationMillis = millis)
            } else {
                swipeDown(startY = to, endY = from, durationMillis = millis)
            }
        }
        if (settle) composeTestRule.waitForIdle()
    }

    // Steps the clock frame by frame until the animation is over and checks the bars at each of them. Returns the
    // widths of the tab capsule that it saw.
    private fun stepFramesAssertingDisjoint(): Set<Int> {
        val widths = mutableSetOf<Int>()
        repeat(MAX_FRAMES) {
            composeTestRule.mainClock.advanceTimeByFrame()
            composeTestRule.waitForIdle()
            val rects = listOf(
                FloatingNavigationSemantics.TAB_CAPSULE_TAG,
                FloatingNavigationSemantics.STANDALONE_TAG,
                FloatingBarSemantics.TAG,
            ).map { tag ->
                composeTestRule.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()?.boundsInRoot
            }
            val (tabs, search, player) = rects
            if (tabs != null && search != null && player != null) {
                assertTrue("The player $player overlaps the tab capsule $tabs", !player.overlaps(tabs))
                assertTrue("The player $player overlaps the Search button $search", !player.overlaps(search))
                assertTrue("The tab capsule $tabs overlaps the Search button $search", !tabs.overlaps(search))
                widths += tabs.width.toInt()
            }
        }
        return widths
    }

    // The bottom edges of the album tiles that are placed.
    private fun albumBottoms(): List<Dp> = composeTestRule.onAllNodes(isAlbumTile)
        .fetchSemanticsNodes()
        .filter { it.layoutInfo.isPlaced }
        .map { with(composeTestRule.density) { it.boundsInRoot.bottom.toDp() } }

    private fun bounds(tag: String) = composeTestRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun playTrack(): HomePage {
        val album = ServerMediaItemFixtures.album()
        serviceClient.addItems(ServerMediaItemFixtures.track(name = TRACK_NAME, album = album))
        serviceClient.addPlayers(ServerPlayerFixtures.player(name = PLAYER_NAME))
        val home = launchLoggedInApp(
            composeTestRule,
            serviceClient,
            deviceChrome = { deviceChrome },
            floatingGlassBars = { floatingGlassBars },
            reduceMotion = { reduceMotion },
        )
        home.clickOnMedia(album).clickPlay().assertPlayer(PLAYER_NAME, playing = true, item = TRACK_NAME)
        return home
    }

    // Plays a track, so the player shows, and opens the list of [count] albums.
    private fun openAlbums(count: Int): HomePage {
        val home = playTrack()
        val albums = (1..count).map { ServerMediaItemFixtures.album(name = "Album %02d".format(it)) }
        serviceClient.addItems(*albums.toTypedArray())
        serviceClient.addToLibrary(*albums.toTypedArray())
        home.clickAlbums()
        composeTestRule.waitUntil("the list is displayed") {
            composeTestRule.onAllNodes(isAlbumTile).fetchSemanticsNodes().isNotEmpty()
        }
        return home
    }

    private fun inPlayer(matcher: SemanticsMatcher) =
        withinTag(FloatingBarSemantics.TAG).and(matcher)

    private fun inTabCapsule(matcher: SemanticsMatcher) =
        withinTag(FloatingNavigationSemantics.TAB_CAPSULE_TAG).and(matcher)

    private fun inBar(contentDescription: String) =
        withinTag(NavigationBarSemantics.TAG).and(hasContentDescription(contentDescription))

    private companion object {
        const val PLAYER_NAME = "Kitchen"
        const val TRACK_NAME = "Song"
        const val LIST_SIZE = 60
        const val MAX_SCROLLS = 30
        const val ROW = 64f
        const val MARGIN = 16f
        const val VERTICAL_BAR_WIDTH = 56f
        const val TOLERANCE = 1f
        const val MIN_TITLE_DP = 56
        const val FLING_MILLIS = 60L
        const val DRAG_MILLIS = 400L
        const val MAX_FRAMES = 40
        const val SHORT_DRAG_PX = 40f
        const val SMALL_DRAG_PX = 6f
        const val FAST_MILLIS = 8L
        const val FAST_STEPS = 4
        const val FLING_SWIPE_MILLIS = 100L
        const val STILL_MILLIS = 300L
        const val FLING_FRAMES = 6
        const val DETAIL_FRAMES = 25
        const val OVERLAP_FRAMES = 4
        const val EXPAND_FRAMES = 22
        const val FLING_SETTLE_MILLIS = 3000L
        const val REDUCED_MOTION_FRAMES = 8

        const val COLLAPSE_DRAG_PX = 40f
        val GAP = 8.dp
        val BAR = VerticalBarArea(trailingInset = 64.dp, top = 120.dp, bottom = 24.dp, end = 4.dp)
    }
}
