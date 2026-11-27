package io.music_assistant.client.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.music_assistant.client.api.ServiceClient
import io.music_assistant.client.data.model.server.ServerPlayer
import io.music_assistant.client.nav.NavigationBarSemantics
import io.music_assistant.client.nav.NavigationDrawerSemantics
import io.music_assistant.client.support.FakeServiceClient
import io.music_assistant.client.support.Qualifiers
import io.music_assistant.client.support.ServerMediaItemFixtures
import io.music_assistant.client.support.ServerPlayerFixtures
import io.music_assistant.client.support.get
import io.music_assistant.client.support.launchApp
import io.music_assistant.client.support.launchLoggedInApp
import io.music_assistant.client.support.pages.HomePage
import io.music_assistant.client.support.pages.assertPlayer
import io.music_assistant.client.support.pages.expandPlayer
import io.music_assistant.client.support.rules.createTestRuleChain
import io.music_assistant.client.support.withinTag
import io.music_assistant.client.ui.compose.home.FloatingBarSemantics
import io.music_assistant.client.ui.compose.home.HomeScreenSemantics
import io.music_assistant.client.ui.compose.home.players.FullPlayerSemantics
import io.music_assistant.client.ui.utils.DeviceChrome
import io.music_assistant.client.ui.utils.FoldRegion
import io.music_assistant.client.ui.utils.VerticalBarArea
import musicassistantclient.composeapp.generated.resources.Res
import musicassistantclient.composeapp.generated.resources.action_pause
import musicassistantclient.composeapp.generated.resources.cd_more
import musicassistantclient.composeapp.generated.resources.media_action_next
import musicassistantclient.composeapp.generated.resources.nav_menu
import musicassistantclient.composeapp.generated.resources.nav_search
import musicassistantclient.composeapp.generated.resources.players_group_settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent.inject
import org.robolectric.annotation.Config

/**
 * The layouts for the geometry that iOS reports on iPhone Duo. Each test starts with the usual
 * layout, because the page objects expect the bottom bar, and then sets the geometry.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = Qualifiers.MEDIUM_PHONE)
class DeviceChromeTest {
    @get:Rule
    val testRuleChain = createTestRuleChain()

    @get:Rule
    val composeTestRule = createComposeRule()

    private val serviceClient: FakeServiceClient by inject(ServiceClient::class.java)

    private var deviceChrome by mutableStateOf(DeviceChrome.None)

    @Test
    fun `a vertical bar area moves the navigation bar into the strip at the trailing edge`() {
        playTrack()

        deviceChrome = DeviceChrome(verticalBarArea = BAR)

        composeTestRule.onNode(inBar(Res.string.nav_menu.get())).assertIsDisplayed()
        val root = composeTestRule.onRoot().getUnclippedBoundsInRoot()
        val bar = composeTestRule.onNodeWithTag(NavigationBarSemantics.TAG).getUnclippedBoundsInRoot()
        assertEquals(VERTICAL_BAR_WIDTH_DP, bar.width.value, TOLERANCE_DP)
        assertTrue("The bar is taller than it is wide", bar.height > bar.width)
        assertEquals((root.right - BAR.end).value, bar.right.value, TOLERANCE_DP)
        assertEquals((root.bottom - BAR.bottom).value, bar.bottom.value, TOLERANCE_DP)
    }

    @Test
    fun `the vertical bar carries navigation only and the floating player carries the transport`() {
        playTrack()

        deviceChrome = DeviceChrome(verticalBarArea = BAR)

        // Playback is not on the bar, so the bar does not offer a second Play button.
        composeTestRule.onNode(inBar(Res.string.action_pause.get())).assertDoesNotExist()
        composeTestRule.onNode(inBar(Res.string.media_action_next.get())).assertDoesNotExist()
        composeTestRule.onNode(inFloatingPlayer(hasContentDescription(Res.string.action_pause.get())))
            .assertIsDisplayed()
        composeTestRule.onNode(inFloatingPlayer(hasContentDescription(Res.string.media_action_next.get())))
            .assertIsDisplayed()
    }

    @Test
    fun `the floating player is a capsule that stays clear of the strip`() {
        playTrack()

        deviceChrome = DeviceChrome(verticalBarArea = BAR)

        val root = composeTestRule.onRoot().getUnclippedBoundsInRoot()
        val player = composeTestRule.onNodeWithTag(FloatingBarSemantics.TAG).getUnclippedBoundsInRoot()
        val bar = composeTestRule.onNodeWithTag(NavigationBarSemantics.TAG).getUnclippedBoundsInRoot()
        assertTrue(
            "The player ends at ${player.right}, the strip starts at ${root.right - BAR.trailingInset}",
            player.right <= root.right - BAR.trailingInset,
        )
        assertTrue("The player does not overlap the bar", player.right <= bar.left || player.top >= bar.bottom)
        assertTrue(
            "The player floats above the bottom edge",
            player.bottom <= root.bottom - BAR.bottom + TOLERANCE_DP.dp,
        )
        assertTrue("The player has a margin at the leading edge", player.left > root.left)
        assertTrue("The player does not fill the window", player.width < root.width)
    }

    @Test
    fun `a card row runs under the strip while the actions of the page stay clear of it`() {
        serviceClient.addItems(ServerMediaItemFixtures.album())
        serviceClient.addPlayers(ServerPlayerFixtures.player(name = PLAYER_NAME))
        launchLoggedInApp(composeTestRule, serviceClient) { deviceChrome }
        val rowTag = HomeScreenSemantics.rowTag("recently_added_albums")
        composeTestRule.waitUntil("the row is displayed") {
            composeTestRule.onNodeWithTag(rowTag).isDisplayed()
        }
        val root = composeTestRule.onRoot().getUnclippedBoundsInRoot()
        val rowClear = composeTestRule.onNodeWithTag(rowTag).getUnclippedBoundsInRoot()
        assertEquals(
            "Without a strip the row ends at the window",
            (root.right - ROW_END_WITHOUT_STRIP).value,
            rowClear.right.value,
            TOLERANCE_DP,
        )

        deviceChrome = DeviceChrome(verticalBarArea = BAR)
        composeTestRule.waitForIdle()

        val row = composeTestRule.onNodeWithTag(rowTag).getUnclippedBoundsInRoot()
        assertEquals(
            "The row reaches the end of the window",
            root.right.value,
            row.right.value,
            TOLERANCE_DP,
        )
        val refresh = composeTestRule.onNodeWithContentDescription("Refresh").getUnclippedBoundsInRoot()
        assertTrue(
            "The action ends at ${refresh.right}, the strip starts at ${root.right - BAR.trailingInset}",
            refresh.right <= root.right - BAR.trailingInset,
        )
    }

    @Test
    fun `without a vertical bar area the player is the usual bar and the layout stays`() {
        playTrack()

        val root = composeTestRule.onRoot().getUnclippedBoundsInRoot()
        val player = composeTestRule.onNodeWithTag(FloatingBarSemantics.TAG).getUnclippedBoundsInRoot()
        assertEquals((root.width - PLAYER_BAR_MARGIN * 2).value, player.width.value, TOLERANCE_DP)
        composeTestRule.onNode(inFloatingPlayer(hasContentDescription(Res.string.action_pause.get())))
            .assertIsDisplayed()
        composeTestRule.onNode(inBar(Res.string.nav_search.get())).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = Qualifiers.WIDE_PHONE)
    fun `a wide window with a vertical bar area has no permanent sidebar and opens it from the menu`() {
        serviceClient.addItems(ServerMediaItemFixtures.album())
        serviceClient.addPlayers(ServerPlayerFixtures.player(name = PLAYER_NAME))
        deviceChrome = DeviceChrome(verticalBarArea = BAR)
        // The page objects of the home page expect a bottom bar or a rail, so log in by hand.
        launchApp(composeTestRule) { deviceChrome }.connect()
        composeTestRule.onNodeWithText("Username").performTextReplacement(serviceClient.username)
        composeTestRule.onNodeWithText("Password").performTextReplacement(serviceClient.password)
        composeTestRule.onNodeWithText("Login").performClick()
        composeTestRule.waitUntil("the home list is displayed") {
            composeTestRule.onNodeWithTag(HomeScreenSemantics.rowTag("recently_added_albums")).isDisplayed()
        }

        val drawer = composeTestRule.onNodeWithTag(NavigationDrawerSemantics.TAG)
        drawer.assertIsNotDisplayed()
        val root = composeTestRule.onRoot().getUnclippedBoundsInRoot()
        val content = composeTestRule.onNodeWithTag(HomeScreenSemantics.LIST_TAG).getUnclippedBoundsInRoot()
        assertEquals("The content starts at the leading edge", root.left.value, content.left.value, TOLERANCE_DP)

        composeTestRule.onNode(inBar(Res.string.nav_menu.get())).performClick()
        drawer.assertIsDisplayed()
    }

    @Test
    fun `a short vertical bar area puts the buttons that do not fit into the More menu`() {
        launch()
        val rootHeight = composeTestRule.onRoot().getUnclippedBoundsInRoot().height

        // Room for two buttons: one item and the More button.
        deviceChrome = DeviceChrome(
            verticalBarArea = BAR.copy(top = rootHeight - BAR.bottom - VERTICAL_BAR_WIDTH_DP.dp * 2.5f),
        )

        composeTestRule.onNode(inBar(Res.string.cd_more.get())).assertIsDisplayed().performClick()
        composeTestRule.onNode(hasAnyAncestor(isPopup()).and(hasText(Res.string.nav_search.get()))).assertIsDisplayed()
    }

    @Test
    fun `a group keeps its count in overflow and on the group button`() {
        assertPlayerSelectionLabels(
            player = ServerPlayerFixtures.player(id = "kitchen", name = PLAYER_NAME).copy(
                type = "group",
                groupMembers = setOf("a", "b", "c"),
            ),
            overflowLabel = "Kitchen (3)",
            badge = "3",
        )
    }

    @Test
    fun `a sync leader keeps its bound count in overflow and on the group button`() {
        assertPlayerSelectionLabels(
            player = ServerPlayerFixtures.player(id = "kitchen", name = PLAYER_NAME).copy(
                groupMembers = setOf("kitchen", "a", "b"),
                canGroupWith = listOf("spare"),
            ),
            overflowLabel = "Kitchen + 2",
            badge = "+2",
        )
    }

    @Test
    fun `a solo player keeps its plain name in overflow and bottom navigation`() {
        assertPlayerSelectionLabels(
            player = ServerPlayerFixtures.player(id = "kitchen", name = PLAYER_NAME),
            overflowLabel = "Kitchen",
            badge = null,
        )
    }

    @Test
    fun `a horizontal fold keeps the artwork of the full player above the fold`() {
        playTrack().expandPlayer(PLAYER_NAME, playing = true, item = TRACK_NAME)
        val flat = artworkInWindow()
        // A fold through the middle of the artwork.
        val foldTop = flat.top + flat.height / 2

        deviceChrome = DeviceChrome(
            horizontalFoldRegion = with(composeTestRule.density) {
                FoldRegion(start = foldTop.toDp(), end = foldTop.toDp() + 20.dp)
            },
        )
        composeTestRule.waitForIdle()
        val folded = artworkInWindow()
        assertTrue("Artwork ends at ${folded.bottom}, the fold starts at $foldTop", folded.bottom <= foldTop + 1)
        assertTrue("The artwork keeps a size", folded.height > 0)

        deviceChrome = DeviceChrome.None
        composeTestRule.waitForIdle()
        assertEquals(flat.bottom, artworkInWindow().bottom, 1f)
    }

    private fun assertPlayerSelectionLabels(player: ServerPlayer, overflowLabel: String, badge: String?) {
        val members = player.groupMembers.orEmpty().filter { it != player.playerId }.map {
            ServerPlayerFixtures.player(id = it, name = "Member $it")
        }
        serviceClient.addPlayers(
            player,
            *members.toTypedArray(),
            ServerPlayerFixtures.player(id = "spare", name = "Spare"),
        )
        launchLoggedInApp(composeTestRule, serviceClient) { deviceChrome }

        // The bottom bar keeps the plain name. The count is on the group button of the collapsed player.
        val nameInBar = withinTag(NavigationBarSemantics.TAG).and(hasText(PLAYER_NAME))
        composeTestRule.waitUntil("the selected player appears in bottom navigation") {
            composeTestRule.onNode(nameInBar, useUnmergedTree = true).isDisplayed()
        }
        listOf("3", "+2").forEach {
            composeTestRule.onNode(
                withinTag(NavigationBarSemantics.TAG).and(hasText(it)),
                useUnmergedTree = true,
            ).assertDoesNotExist()
        }
        badge?.let {
            // The button merges its icon and its badge.
            composeTestRule.onNode(
                hasContentDescription(Res.string.players_group_settings.get()).and(hasText(it)),
            ).assertIsDisplayed()
        }

        val rootHeight = composeTestRule.onRoot().getUnclippedBoundsInRoot().height
        deviceChrome = DeviceChrome(
            verticalBarArea = BAR.copy(top = rootHeight - BAR.bottom - VERTICAL_BAR_WIDTH_DP.dp * 2.5f),
        )
        composeTestRule.onNode(inBar(Res.string.cd_more.get())).assertIsDisplayed().performClick()
        composeTestRule.onNode(
            hasAnyAncestor(isPopup()).and(hasText(overflowLabel)),
        ).assertIsDisplayed()
    }

    private fun launch(): HomePage {
        serviceClient.addPlayers(ServerPlayerFixtures.player(name = PLAYER_NAME))
        return launchLoggedInApp(composeTestRule, serviceClient) { deviceChrome }
    }

    private fun playTrack(): HomePage {
        val album = ServerMediaItemFixtures.album()
        serviceClient.addItems(ServerMediaItemFixtures.track(name = TRACK_NAME, album = album))
        val home = launch()
        home.clickOnMedia(album).clickPlay().assertPlayer(PLAYER_NAME, playing = true, item = TRACK_NAME)
        return home
    }

    private fun inFloatingPlayer(matcher: SemanticsMatcher) = withinTag(FloatingBarSemantics.TAG).and(matcher)

    private fun inBar(contentDescription: String) =
        withinTag(NavigationBarSemantics.TAG).and(hasContentDescription(contentDescription))

    private fun artworkInWindow(): Rect =
        composeTestRule.onNodeWithTag(FullPlayerSemantics.ARTWORK_TAG).fetchSemanticsNode().boundsInWindow

    private companion object {
        const val PLAYER_NAME = "Kitchen"
        const val TRACK_NAME = "Song"
        const val VERTICAL_BAR_WIDTH_DP = 56f
        const val TOLERANCE_DP = 0.5f
        val PLAYER_BAR_MARGIN = 8.dp

        // The scaffold padding of a home row without a strip is the row padding.
        val ROW_END_WITHOUT_STRIP = 0.dp
        val BAR = VerticalBarArea(trailingInset = 64.dp, top = 120.dp, bottom = 24.dp, end = 4.dp)
    }
}
