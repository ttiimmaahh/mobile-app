package io.music_assistant.client.data.liveactivity

import io.music_assistant.client.data.PlayerPositionTracker
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.PlayerSource
import io.music_assistant.client.data.model.client.Queue
import io.music_assistant.client.data.model.client.QueueItems
import io.music_assistant.client.data.model.client.QueueTrack
import io.music_assistant.client.data.model.client.RepeatMode
import io.music_assistant.client.data.model.client.items.PlayableItem
import io.music_assistant.client.data.model.client.testRadio
import io.music_assistant.client.data.model.client.testTrack
import io.music_assistant.client.data.model.server.SleepTimerMode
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

/** The widget steps through these tracks while the app is suspended, so a wrong one shows a wrong title. */
class UpcomingTracksTest {
    private fun track(name: String, duration: Double? = 200.0) = testTrack().copy(name = name, duration = duration)

    private fun queueTrack(track: PlayableItem, isPlayable: Boolean = true) =
        QueueTrack(id = "", track = track, isPlayable = isPlayable, format = null, provider = null)

    private fun playing(
        items: List<QueueTrack>,
        index: Int = 0,
        repeat: RepeatMode = RepeatMode.OFF,
        base: PlayerData = remote(item = items[index].track),
    ): PlayerData {
        val info = assertNotNull(base.queueInfo).copy(currentIndex = index, repeatMode = repeat, itemCount = items.size)
        val numbered = items.mapIndexed { i, item -> item.copy(id = "qi-$i") }
        return base.copy(queue = DataState.Data(Queue(info, QueueItems.of(numbered))))
    }

    private fun PlayerData.titles(limit: Int = WIDGET_UP_NEXT_LIMIT) = upcomingTracks(limit).map { it.title }

    private val abc = listOf("A", "B", "C").map { queueTrack(track(it)) }

    @Test
    fun theItemsAfterTheCurrentOneFollowInQueueOrder() {
        assertEquals(listOf("B", "C"), playing(abc).titles())
        assertEquals(listOf("C"), playing(abc, index = 1).titles())
        assertEquals(emptyList(), playing(abc, index = 2).titles())
    }

    @Test
    fun repeatAllWrapsAndRepeatOneStays() {
        assertEquals(listOf("C", "A", "B", "C"), playing(abc, index = 1, repeat = RepeatMode.ALL).titles(limit = 4))
        assertEquals(listOf("B", "B"), playing(abc, index = 1, repeat = RepeatMode.ONE).titles(limit = 2))
    }

    @Test
    fun anItemThatTheServerSkipsIsLeftOut() {
        val items = listOf(abc[0], queueTrack(track("broken"), isPlayable = false), abc[2])
        assertEquals(listOf("C"), playing(items).titles())
    }

    @Test
    fun anItemWhoseStreamFailedIsLeftOut() {
        assertEquals(listOf("C"), playing(listOf(abc[0], abc[1].copy(isAvailable = false), abc[2])).titles())
    }

    @Test
    fun musicAfterAFasterItemPlaysAtNormalSpeed() {
        val base = playing(abc)
        val queue = assertNotNull((base.queue as? DataState.Data)?.data)
        val fast = base.copy(queue = DataState.Data(queue.copy(info = queue.info.copy(playbackSpeed = 2.0))))
        assertEquals(listOf(1.0, 1.0), fast.upcomingTracks().map { it.rate })
    }

    @Test
    fun nothingFollowsWhenTheSleepTimerStopsAtTheEndOfTheItem() {
        val data = playing(abc)
        fun withTimer(mode: SleepTimerMode) = data.copy(player = data.player.copy(sleepTimerMode = mode))
        assertEquals(emptyList(), withTimer(SleepTimerMode.END_OF_ITEM).titles())
        assertEquals(listOf("B", "C"), withTimer(SleepTimerMode.DURATION).titles())
    }

    @Test
    fun theListEndsWhereTheNextStartIsNotKnown() {
        val unknownLength = listOf(abc[0], queueTrack(track("B", duration = null)), abc[2])
        assertEquals(listOf("B"), playing(unknownLength).titles())
        assertNull(playing(unknownLength).upcomingTracks().last().durationSec)

        // Page 2 of the queue is not loaded: a gap must not be jumped over.
        val gap = playing(abc)
        val queue = assertNotNull((gap.queue as? DataState.Data)?.data)
        val loaded = gap.copy(queue = DataState.Data(queue.copy(items = queue.items.filterIndices { it != 1 })))
        assertEquals(emptyList(), loaded.titles())
    }

    @Test
    fun theEndOfASongInARadioStreamStartsNoQueueItem() {
        assertEquals(emptyList(), playing(listOf(queueTrack(testRadio()), abc[1])).titles())
    }

    @Test
    fun anExternalSourceHasNoUpcomingTracks() {
        val source = PlayerSource(id = "spotify://connect", name = "Spotify")
        val base = remote(activeSource = source.id, sources = listOf(source), media = media("Song", "Band"))
        assertEquals(emptyList(), playing(abc, base = base).titles())
    }

    @Test
    fun anotherQueueBehindTheSameTrackIsANewValue() {
        val content = buildLiveActivityContent(remote(), PlayerPositionTracker(), chapterProgressEnabled = false)
        assertNotNull(content)
        fun widget(next: List<UpcomingTrack>) = AnchoredWidgetContent(NowPlayingWidgetContent(content, false, next), 0)
        assertTrue(sameWidgetContent(widget(playing(abc).upcomingTracks()), widget(playing(abc).upcomingTracks())))
        assertFalse(sameWidgetContent(widget(playing(abc).upcomingTracks()), widget(emptyList())))
    }
}

private fun PlayerData.withElapsed(seconds: Double): PlayerData {
    val queueData = (queue as? DataState.Data)?.data ?: return this
    return copy(queue = DataState.Data(queueData.copy(info = queueData.info.copy(elapsedTime = seconds))))
}
