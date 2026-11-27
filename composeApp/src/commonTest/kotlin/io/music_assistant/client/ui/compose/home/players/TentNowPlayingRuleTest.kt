package io.music_assistant.client.ui.compose.home.players

import io.music_assistant.client.data.model.client.AppMediaItemFixtures
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.PlayerDataFixtures
import io.music_assistant.client.data.model.client.PlayerDataFixtures.toQueue
import io.music_assistant.client.data.model.client.PlayerDataFixtures.toQueueTrack
import io.music_assistant.client.ui.compose.common.DataState
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TentNowPlayingRuleTest {
    private fun playing(): PlayerData =
        PlayerDataFixtures.playerData(listOf(AppMediaItemFixtures.track().toQueueTrack()).toQueue())

    private fun PlayerData.withQueueEnded(ended: Boolean): PlayerData {
        val queue = (queue as DataState.Data).data
        return copy(queue = DataState.Data(queue.copy(info = queue.info.copy(ended = ended))))
    }

    @Test
    fun `a queue that plays shows the screen`() {
        assertTrue(playing().showsOnTentNowPlaying())
    }

    @Test
    fun `an ended queue hides the screen although the server keeps the last item as the current media`() {
        val ended = playing().withQueueEnded(true)

        // The metadata that the overlay would show is still there.
        assertTrue(ended.player.currentMedia != null)
        assertTrue(ended.queueInfo?.currentItem != null)
        assertFalse(ended.showsOnTentNowPlaying())
    }

    @Test
    fun `the screen comes back when a new queue plays after the end`() {
        assertFalse(playing().withQueueEnded(true).showsOnTentNowPlaying())
        assertTrue(playing().withQueueEnded(true).withQueueEnded(false).showsOnTentNowPlaying())
    }

    @Test
    fun `a player without media shows no screen`() {
        val noMedia = playing().let { it.copy(player = it.player.copy(currentMedia = null)) }

        assertFalse(noMedia.showsOnTentNowPlaying())
    }

    @Test
    fun `a source in place of the queue keeps its own rules and ignores a stale ended flag`() {
        val source = playing().withQueueEnded(true).let {
            it.copy(player = it.player.copy(activeSource = "spotify://connect"))
        }

        assertTrue(source.externalSource != null)
        assertTrue(source.showsOnTentNowPlaying())
    }
}
