package io.music_assistant.client.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.music_assistant.client.api.ServiceClient
import io.music_assistant.client.data.model.server.ServerMediaItem
import io.music_assistant.client.support.FakeServiceClient
import io.music_assistant.client.support.Qualifiers
import io.music_assistant.client.support.ServerMediaItemFixtures
import io.music_assistant.client.support.ServerPlayerFixtures
import io.music_assistant.client.support.get
import io.music_assistant.client.support.launchLoggedInApp
import io.music_assistant.client.support.rules.createTestRuleChain
import io.music_assistant.client.ui.compose.home.players.TentNowPlayingSemantics
import io.music_assistant.client.ui.utils.DeviceChrome
import io.music_assistant.client.ui.utils.FoldRegion
import musicassistantclient.composeapp.generated.resources.Res
import musicassistantclient.composeapp.generated.resources.action_pause
import musicassistantclient.composeapp.generated.resources.action_play_now
import musicassistantclient.composeapp.generated.resources.cd_current_player
import musicassistantclient.composeapp.generated.resources.cd_tent_now_playing_close
import musicassistantclient.composeapp.generated.resources.cd_toggle_queue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent.inject
import org.robolectric.annotation.Config

/**
 * The Now Playing screen that iOS shows while an iPhone Duo stands in tent mode. The tests stand in for
 * the hinge probe with `DeviceChrome(tent = ...)`.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = Qualifiers.MEDIUM_PHONE)
class TentNowPlayingTest {
    @get:Rule
    val testRuleChain = createTestRuleChain()

    @get:Rule
    val composeTestRule = createComposeRule()

    private val serviceClient: FakeServiceClient by inject(ServiceClient::class.java)

    private var deviceChrome by mutableStateOf(DeviceChrome.None)

    private val onScreen = hasAnyAncestor(hasTestTag(TentNowPlayingSemantics.TAG))

    @Test
    fun `tent mode with media shows the title, the player picker, the transport and the queue button`() {
        playTrack()

        enterTent()

        composeTestRule.onNode(onScreen.and(hasText(TRACK_NAME))).assertIsDisplayed()
        composeTestRule.onNode(onScreen.and(hasContentDescription(Res.string.cd_current_player.get(PLAYER_NAME))))
            .assertIsDisplayed()
        composeTestRule.onNode(onScreen.and(hasContentDescription(Res.string.cd_toggle_queue.get())))
            .assertIsDisplayed()
        composeTestRule.onNode(onScreen.and(hasContentDescription(Res.string.action_pause.get())))
            .assertIsDisplayed()
    }

    @Test
    fun `without tent mode there is no screen`() {
        playTrack()

        composeTestRule.onNodeWithTag(TentNowPlayingSemantics.TAG).assertDoesNotExist()
    }

    @Test
    fun `tent mode without media shows no screen`() {
        serviceClient.addPlayers(ServerPlayerFixtures.player(name = PLAYER_NAME))
        launchLoggedInApp(composeTestRule, serviceClient) { deviceChrome }

        deviceChrome = DeviceChrome(tent = true)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(TentNowPlayingSemantics.TAG).assertDoesNotExist()
    }

    @Test
    fun `the grabber hides the screen for the rest of the tent session`() {
        playTrack()
        enterTent()

        composeTestRule.onNodeWithContentDescription(Res.string.cd_tent_now_playing_close.get()).performClick()

        composeTestRule.onNodeWithTag(TentNowPlayingSemantics.TAG).assertDoesNotExist()
        // Another geometry change that keeps tent mode does not bring it back.
        // A real geometry change that keeps tent mode: the hinge region moves.
        deviceChrome = DeviceChrome(tent = true, foldRegion = FoldRegion(start = 200.dp, end = 220.dp))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(TentNowPlayingSemantics.TAG).assertDoesNotExist()
    }

    @Test
    fun `a new tent session shows the screen again after a close`() {
        playTrack()
        enterTent()
        composeTestRule.onNodeWithContentDescription(Res.string.cd_tent_now_playing_close.get()).performClick()

        deviceChrome = DeviceChrome.None
        composeTestRule.waitForIdle()
        deviceChrome = DeviceChrome(tent = true)

        composeTestRule.onNodeWithTag(TentNowPlayingSemantics.TAG).assertIsDisplayed()
    }

    @Test
    fun `leaving tent mode removes the screen and leaves the app where it was`() {
        playTrack()
        enterTent()

        deviceChrome = DeviceChrome.None
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(TentNowPlayingSemantics.TAG).assertDoesNotExist()
        // The album page that the user was on is still there, not recreated or navigated away.
        composeTestRule.onNodeWithText(Res.string.action_play_now.get()).assertIsDisplayed()
    }

    @Test
    fun `Back with the screen showing closes it and leaves the back stack as it was`() {
        playTrack()
        enterTent()

        val activity = (composeTestRule as AndroidComposeTestRule<*, *>).activity
        composeTestRule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(TentNowPlayingSemantics.TAG).assertDoesNotExist()
        // The album page is still the open screen. Without the screen, this Back would have popped it.
        composeTestRule.onNodeWithText(Res.string.action_play_now.get()).assertIsDisplayed()
    }

    @Test
    fun `without the screen Back pops the album page, so the Back test above proves the screen took it`() {
        playTrack()

        val activity = (composeTestRule as AndroidComposeTestRule<*, *>).activity
        composeTestRule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(Res.string.action_play_now.get()).assertDoesNotExist()
    }

    private fun enterTent() {
        deviceChrome = DeviceChrome(tent = true)
        composeTestRule.waitUntil("the tent screen shows") {
            composeTestRule.onNodeWithTag(TentNowPlayingSemantics.TAG).isDisplayed()
        }
    }

    private fun playTrack(album: ServerMediaItem = ServerMediaItemFixtures.album()) {
        serviceClient.addPlayers(ServerPlayerFixtures.player(name = PLAYER_NAME))
        serviceClient.addItems(ServerMediaItemFixtures.track(name = TRACK_NAME, album = album))
        launchLoggedInApp(composeTestRule, serviceClient) { deviceChrome }
            .clickOnMedia(album)
            .clickPlay()
        composeTestRule.waitForIdle()
    }

    private companion object {
        const val PLAYER_NAME = "Kitchen"
        const val TRACK_NAME = "Song"
    }
}
