package io.music_assistant.client.ui.compose.home.players

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.music_assistant.client.data.model.client.AppMediaItemFixtures
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.PlayerDataFixtures
import io.music_assistant.client.data.model.client.PlayerDataFixtures.toQueue
import io.music_assistant.client.data.model.client.PlayerDataFixtures.toQueueTrack
import io.music_assistant.client.support.get
import io.music_assistant.client.support.rules.createTestRuleChain
import io.music_assistant.client.ui.compose.common.DataState
import io.music_assistant.client.ui.compose.common.rememberToastState
import io.music_assistant.client.ui.compose.home.HomeScreenViewModel
import io.music_assistant.client.ui.utils.DeviceChrome
import io.music_assistant.client.ui.utils.LocalDeviceChrome
import io.music_assistant.client.ui.utils.VerticalBarArea
import musicassistantclient.composeapp.generated.resources.Res
import musicassistantclient.composeapp.generated.resources.queue_label
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.compose.viewmodel.koinViewModel
import org.robolectric.annotation.Config

/** The collapsed player of a wide window beside a vertical bar area, which is a glass capsule. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w950dp-h650dp-land")
class PlayersPagerWideCapsuleTest {
    @get:Rule
    val testRuleChain = createTestRuleChain()

    @get:Rule
    val composeTestRule = createComposeRule()

    private var expandCalls = 0

    @Test
    fun `the queue button opens the full player and shows only where the full player has a queue`() {
        val track = AppMediaItemFixtures.track(name = "Song")
        val withQueue = PlayerDataFixtures.playerData(listOf(track.toQueueTrack()).toQueue())

        setCapsule(withQueue)
        composeTestRule.onNodeWithContentDescription(Res.string.queue_label.get()).assertIsDisplayed().performClick()
        assertEquals("The queue button opens the full player", 1, expandCalls)
    }

    @Test
    fun `there is no queue button while the queue is not loaded`() {
        val track = AppMediaItemFixtures.track(name = "Song")
        val loading = PlayerDataFixtures.playerData(listOf(track.toQueueTrack()).toQueue())
            .copy(queue = DataState.Loading())

        setCapsule(loading)

        composeTestRule.onNodeWithContentDescription(Res.string.queue_label.get()).assertDoesNotExist()
    }

    private fun setCapsule(player: PlayerData) {
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalDeviceChrome provides DeviceChrome(
                    verticalBarArea = VerticalBarArea(trailingInset = 64.dp, top = 120.dp, bottom = 24.dp, end = 4.dp),
                ),
            ) {
                PlayersPager(
                    playerPagerState = rememberPagerState(pageCount = { 1 }),
                    state = HomeScreenViewModel.PlayersState.Data(listOf(player)),
                    homeScreenViewModel = koinViewModel(),
                    actionsViewModel = koinViewModel(),
                    dspSettingsViewModel = koinViewModel(),
                    providerViewModel = koinViewModel(),
                    queueDjViewModel = koinViewModel(),
                    expanded = false,
                    onClose = {},
                    onExpand = { expandCalls++ },
                    contentPadding = PaddingValues(),
                    toastState = rememberToastState(),
                    navigateToItem = {},
                    onSelectPlayer = {},
                    onGroupPlayer = {},
                )
            }
        }
    }
}
