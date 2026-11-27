package io.music_assistant.client.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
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
import io.music_assistant.client.ui.utils.VerticalBarArea
import musicassistantclient.composeapp.generated.resources.Res
import musicassistantclient.composeapp.generated.resources.action_pause
import musicassistantclient.composeapp.generated.resources.media_action_next
import musicassistantclient.composeapp.generated.resources.nav_discover
import musicassistantclient.composeapp.generated.resources.nav_menu
import musicassistantclient.composeapp.generated.resources.nav_search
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
        composeTestRule.onNode(
            withinTag(
                FloatingNavigationSemantics.STANDALONE_TAG,
            ).and(hasContentDescription(Res.string.nav_search.get())),
        )
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.STANDALONE_TAG).assertIsDisplayed()
    }

    @Test
    fun `the Search button opens Search and shows that it is selected`() {
        playTrack().clickSearch()
    }

    @Test
    fun `scrolling down collapses the row and scrolling up expands it`() {
        playTrackAndOpenLongList()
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
        assertTrue("The capsule is smaller than it was", tabs.width < expandedTabs.width)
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
    fun `a tap on the small tab capsule expands the row`() {
        playTrackAndOpenLongList()
        scrollContent(up = true)

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(FloatingNavigationSemantics.COLLAPSED_TAB_TAG).assertDoesNotExist()
        composeTestRule.onNode(inTabCapsule(hasContentDescription(Res.string.nav_menu.get()))).assertIsDisplayed()
    }

    @Test
    fun `the content runs under the bars and its last item scrolls clear of them`() {
        playTrackAndOpenLongList()
        repeat(SCROLLS_TO_END) { scrollContent(up = true) }
        // The row is collapsed now, and the content padding does not depend on it.
        val barsTop =
            minOf(bounds(FloatingBarSemantics.TAG).top, bounds(FloatingNavigationSemantics.TAB_CAPSULE_TAG).top)
        val expandedBarsTop = composeTestRule.onRoot().getUnclippedBoundsInRoot().bottom -
            (FloatingBarsMetrics.RowHeight + FloatingBarsMetrics.Gap * 2 + 72.dp)

        val lastBottom = albumBottoms().max()
        assertTrue("The last item ends at $lastBottom, the bars start at $barsTop", lastBottom <= barsTop)
        assertTrue(
            "The content keeps clear of the expanded bars too: $lastBottom, $expandedBarsTop",
            lastBottom <= expandedBarsTop + TOLERANCE.dp,
        )
        // Edge to edge: the first items reach the bottom bars, so the list is not cut above them.
        scrollContent(up = false)
        assertTrue("Items run under the bars", albumBottoms().max() > barsTop)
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
    }

    private val isAlbumTile = hasContentDescription("Album \"Album ", substring = true)

    private fun scrollContent(up: Boolean) {
        composeTestRule.onRoot().performTouchInput {
            val from = height * 0.65f
            val to = height * 0.25f
            if (up) swipeUp(startY = from, endY = to) else swipeDown(startY = to, endY = from)
        }
        composeTestRule.waitForIdle()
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
        )
        home.clickOnMedia(album).clickPlay().assertPlayer(PLAYER_NAME, playing = true, item = TRACK_NAME)
        return home
    }

    private fun playTrackAndOpenLongList(): HomePage {
        val home = playTrack()
        val albums = (1..LIST_SIZE).map { ServerMediaItemFixtures.album(name = "Album %02d".format(it)) }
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
        const val SCROLLS_TO_END = 12
        const val ROW = 64f
        const val MARGIN = 16f
        const val VERTICAL_BAR_WIDTH = 56f
        const val TOLERANCE = 1f
        val BAR = VerticalBarArea(trailingInset = 64.dp, top = 120.dp, bottom = 24.dp, end = 4.dp)
    }
}
