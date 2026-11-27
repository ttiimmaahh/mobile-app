package io.music_assistant.client.data.liveactivity

import io.music_assistant.client.data.PlayerPositionTracker
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.PlayerSource
import io.music_assistant.client.data.model.client.testTrack
import io.music_assistant.client.ui.compose.common.DataState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelectWidgetPlayerTest {
    @Test
    fun theSelectedLocalPlayerIsShown() {
        val local = remote(id = "local", isLocal = true)
        assertEquals(local, selectWidgetPlayer(local))
    }

    @Test
    fun theSelectedRemotePlayerIsShown() {
        val data = remote()
        assertEquals(data, selectWidgetPlayer(data))
    }

    @Test
    fun noSelectionMeansNothingPlaying() {
        assertNull(selectWidgetPlayer(null))
    }

    @Test
    fun aPausedPlayerStaysWithoutATimeout() {
        assertNotNull(selectWidgetPlayer(remote(playing = false)))
        assertNotNull(selectWidgetPlayer(remote(playing = false, isLocal = true)))
    }

    @Test
    fun anIdlePlayerWithAnItemStaysSoPlayCanResumeIt() {
        // AirPlay players report idle as soon as they pause.
        assertNotNull(selectWidgetPlayer(remote(playing = false, idle = true)))
        assertNotNull(selectWidgetPlayer(remote(playing = false, idle = true, isLocal = true)))
    }

    @Test
    fun anUnreachablePlayerIsNothingPlaying() {
        assertNull(selectWidgetPlayer(remote(available = false)))
    }

    @Test
    fun aPlayerWithoutMediaIsNothingPlaying() {
        assertNull(selectWidgetPlayer(remote(withItem = false)))
        assertNull(selectWidgetPlayer(remote(ended = true, playing = false)))
    }

    @Test
    fun anExternalSourceNeedsATitle() {
        val source = PlayerSource(id = "spotify://connect", name = "Spotify")
        val titled = remote(activeSource = source.id, sources = listOf(source), media = media("Song", "Band"))
        val untitled = remote(activeSource = source.id, sources = listOf(source), media = media(title = null))
        assertNotNull(selectWidgetPlayer(titled))
        assertNull(selectWidgetPlayer(untitled))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingWidgetFlowTest {
    private val tracker = PlayerPositionTracker()

    private fun collectInto(
        scope: TestScope,
        selected: MutableStateFlow<PlayerData?>,
        out: MutableList<NowPlayingWidgetContent?>,
    ) = scope.backgroundScope.launch(UnconfinedTestDispatcher(scope.testScheduler)) {
        nowPlayingWidgetFlow(
            selected = selected,
            positionTracker = tracker,
            chapterProgressEnabled = { false },
            nowMs = { scope.testScheduler.currentTime },
        ).collect { out.add(it) }
    }

    @Test
    fun theLocalPlayerCarriesItsFlag() = runTest {
        val selected = MutableStateFlow<PlayerData?>(remote(id = "local", isLocal = true))
        val out = mutableListOf<NowPlayingWidgetContent?>()
        collectInto(this, selected, out)

        assertEquals(true, out.last()?.isLocal)
        assertEquals("local", out.last()?.content?.playerId)
    }

    @Test
    fun aRemotePlayerIsNotFlaggedLocal() = runTest {
        val selected = MutableStateFlow<PlayerData?>(remote())
        val out = mutableListOf<NowPlayingWidgetContent?>()
        collectInto(this, selected, out)

        assertEquals(false, out.last()?.isLocal)
    }

    @Test
    fun noSelectionGivesNullAndIdleKeepsTheItem() = runTest {
        val selected = MutableStateFlow<PlayerData?>(remote())
        val out = mutableListOf<NowPlayingWidgetContent?>()
        collectInto(this, selected, out)
        assertNotNull(out.last())

        selected.value = remote(playing = false, idle = true)
        assertEquals(false, out.last()?.content?.isPlaying)
        selected.value = remote()
        assertNotNull(out.last())
        selected.value = null
        assertNull(out.last())
    }

    @Test
    fun aPausedPlayerIsKeptForever() = runTest {
        val selected = MutableStateFlow<PlayerData?>(remote(playing = false))
        val out = mutableListOf<NowPlayingWidgetContent?>()
        collectInto(this, selected, out)

        advanceTimeBy(60 * 60_000)
        assertNotNull(out.last())
        assertEquals(false, out.last()?.content?.isPlaying)
        assertNull(out.last()?.content?.pauseRemainingMs)
    }

    @Test
    fun playbackThatJustGoesOnIsNotANewValue() = runTest {
        val selected = MutableStateFlow<PlayerData?>(remote())
        val out = mutableListOf<NowPlayingWidgetContent?>()
        collectInto(this, selected, out)
        val before = out.size

        // 30 s later the server reports a position that is 30 s further: the same playback.
        advanceTimeBy(30_000)
        selected.value = remote().withElapsed(60.0)
        assertEquals(before, out.size)
    }

    @Test
    fun aSeekPauseOrNewTrackIsANewValue() = runTest {
        val selected = MutableStateFlow<PlayerData?>(remote())
        val out = mutableListOf<NowPlayingWidgetContent?>()
        collectInto(this, selected, out)
        var count = out.size

        selected.value = remote().withElapsed(150.0)
        assertEquals(++count, out.size, "a seek")
        assertEquals(150.0, out.last()?.content?.elapsedSec)

        selected.value = remote(playing = false).withElapsed(150.0)
        assertEquals(++count, out.size, "a pause")
        assertFalse(out.last()?.content?.isPlaying ?: true)

        selected.value = remote(playing = false, item = testTrack().copy(name = "Other")).withElapsed(0.0)
        assertEquals(++count, out.size, "a new track")
        assertEquals("Other", out.last()?.content?.title)
    }

    @Test
    fun theLocalFlagAloneIsANewValue() {
        val content = buildLiveActivityContent(remote(), PlayerPositionTracker(), chapterProgressEnabled = false)
        assertNotNull(content)
        val local = AnchoredWidgetContent(NowPlayingWidgetContent(content, isLocal = true), 0)
        val remoteOne = AnchoredWidgetContent(NowPlayingWidgetContent(content, isLocal = false), 0)
        assertFalse(sameWidgetContent(local, remoteOne))
        assertTrue(sameWidgetContent(local, local))
    }
}

private fun PlayerData.withElapsed(seconds: Double): PlayerData {
    val queueData = (queue as? DataState.Data)?.data ?: return this
    return copy(queue = DataState.Data(queueData.copy(info = queueData.info.copy(elapsedTime = seconds))))
}
