package io.music_assistant.client.data.liveactivity

import io.music_assistant.client.data.PlayerPositionTracker
import io.music_assistant.client.data.model.client.Player
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.PlayerMedia
import io.music_assistant.client.data.model.client.PlayerSource
import io.music_assistant.client.data.model.client.PlayerType
import io.music_assistant.client.data.model.client.Queue
import io.music_assistant.client.data.model.client.QueueInfo
import io.music_assistant.client.data.model.client.QueueItems
import io.music_assistant.client.data.model.client.QueueTrack
import io.music_assistant.client.data.model.client.RepeatMode
import io.music_assistant.client.data.model.client.testRadio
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

private const val QUEUE = "queue-1"

internal fun remote(
    id: String = "remote",
    playing: Boolean = true,
    idle: Boolean = false,
    available: Boolean = true,
    withItem: Boolean = true,
    ended: Boolean = false,
    activeSource: String? = null,
    sources: List<PlayerSource> = emptyList(),
    media: PlayerMedia? = null,
    isLocal: Boolean = false,
    item: io.music_assistant.client.data.model.client.items.PlayableItem = testTrack(),
): PlayerData {
    val info = QueueInfo(
        id = QUEUE,
        available = true,
        currentIndex = 0,
        shuffleEnabled = false,
        repeatMode = RepeatMode.OFF,
        autoPlayEnabled = null,
        elapsedTime = 30.0,
        elapsedTimeLastUpdated = null,
        currentItem = QueueTrack(id = "qi", track = item, isPlayable = true, format = null, provider = "test")
            .takeIf { withItem },
        radioSource = emptyList(),
        ended = ended,
    )
    return PlayerData(
        player = Player(
            id = id,
            name = "Office",
            provider = "test",
            type = PlayerType.PLAYER,
            isListed = true,
            isAvailable = available,
            needsSetup = false,
            canSetVolume = false,
            canPower = false,
            isPowered = true,
            volumeLevel = null,
            volumeControl = null,
            volumeMuted = false,
            canMute = false,
            queueId = QUEUE,
            isPlaying = playing,
            isAnnouncing = false,
            canGroupWith = null,
            groupMembers = null,
            staticGroupMembers = null,
            activeGroup = null,
            syncedTo = null,
            groupVolume = null,
            groupVolumeMuted = false,
            currentMedia = media,
            activeSource = activeSource,
            sources = sources,
            isIdle = idle,
        ),
        queue = DataState.Data(Queue(info, QueueItems.none(null))),
        parentBind = null,
        childrenBinds = emptyList(),
        isLocal = isLocal,
    )
}

internal fun media(title: String?, artist: String? = null) = PlayerMedia(
    title = title,
    artist = artist,
    album = null,
    imageUrl = null,
    duration = 200.0,
    queueId = null,
    queueItemId = null,
    mediaType = null,
    uri = "spotify://x",
)

private fun input(
    selected: PlayerData?,
    enabled: Boolean = true,
    localPlaying: Boolean = false,
) = LiveActivityInput(enabled = enabled, localPlaying = localPlaying, selected = selected)

class SelectLiveActivityPlayerTest {
    @Test
    fun remotePlayingPlayerIsShown() {
        val data = remote()
        assertEquals(data, selectLiveActivityPlayer(input(data)))
    }

    @Test
    fun localPlayingMeansNoActivityBecauseIosShowsTheLocalPlayer() {
        assertNull(selectLiveActivityPlayer(input(remote(), localPlaying = true)))
    }

    @Test
    fun settingOffMeansNoActivity() {
        assertNull(selectLiveActivityPlayer(input(remote(), enabled = false)))
    }

    @Test
    fun noSelectedPlayerMeansNoActivity() {
        assertNull(selectLiveActivityPlayer(input(null)))
    }

    @Test
    fun theLocalPlayerIsNeverShownEvenWhenPaused() {
        assertNull(selectLiveActivityPlayer(input(remote(isLocal = true, playing = false))))
    }

    @Test
    fun pausedPlayerWithMediaPassesSelection() {
        assertNotNull(selectLiveActivityPlayer(input(remote(playing = false))))
    }

    @Test
    fun idleStoppedPlayerIsNotShown() {
        assertNull(selectLiveActivityPlayer(input(remote(playing = false, idle = true))))
    }

    @Test
    fun unreachablePlayerIsNotShown() {
        assertNull(selectLiveActivityPlayer(input(remote(available = false))))
    }

    @Test
    fun playerWithoutCurrentItemIsNotShown() {
        assertNull(selectLiveActivityPlayer(input(remote(withItem = false))))
    }

    @Test
    fun endedQueueIsNotShown() {
        assertNull(selectLiveActivityPlayer(input(remote(playing = false, ended = true))))
    }

    @Test
    fun externalSourceWithTitleIsShown() {
        val source = PlayerSource(id = "spotify://connect", name = "Spotify")
        val data = remote(activeSource = source.id, sources = listOf(source), media = media("Song", "Band"))
        assertNotNull(selectLiveActivityPlayer(input(data)))
    }

    @Test
    fun externalSourceWithoutTitleIsNotShown() {
        val source = PlayerSource(id = "spotify://connect", name = "Spotify")
        assertNull(
            selectLiveActivityPlayer(
                input(remote(activeSource = source.id, sources = listOf(source), media = media(title = null))),
            ),
        )
        assertNull(
            selectLiveActivityPlayer(
                input(remote(activeSource = source.id, sources = listOf(source), media = media(title = " "))),
            ),
        )
    }
}

class BuildLiveActivityContentTest {
    private val tracker = PlayerPositionTracker()

    @Test
    fun externalSourceShowsTheMediaOfTheSource() {
        val source = PlayerSource(
            id = "spotify://connect",
            name = "Spotify",
            canPlayPause = true,
            canNextPrevious = true,
        )
        val data = remote(activeSource = source.id, sources = listOf(source), media = media("Song", "Band"))
        val content = buildLiveActivityContent(data, tracker, chapterProgressEnabled = false)
        assertEquals("Song", content?.title)
        assertEquals("Band", content?.subtitle)
        assertEquals("Office", content?.playerName)
        assertEquals(200.0, content?.durationSec)
        assertEquals(true, content?.canSkipNext)
    }

    @Test
    fun externalSourceFlagsFollowTheSource() {
        val source = PlayerSource(id = "tv://hdmi", name = "TV")
        val data = remote(activeSource = source.id, sources = listOf(source), media = media("Show"))
        val content = buildLiveActivityContent(data, tracker, chapterProgressEnabled = false)
        assertEquals(false, content?.canSkipNext)
        assertEquals(false, content?.canSkipPrevious)
    }

    @Test
    fun radioStreamStopsInsteadOfPausing() {
        val data = remote(
            item = testRadio(),
            media = media("Song", "Band").copy(mediaType = io.music_assistant.client.data.model.client.MediaType.RADIO),
        )
        val content = buildLiveActivityContent(data, tracker, chapterProgressEnabled = false)
        assertEquals(true, content?.showsStop)
    }

    @Test
    fun queueTrackCarriesPositionFromTheTracker() {
        tracker.setAnchor(QUEUE, elapsedSec = 42.0, isPlaying = false)
        val content = buildLiveActivityContent(remote(playing = false), tracker, chapterProgressEnabled = false)
        assertEquals(42.0, content?.elapsedSec)
        assertEquals(false, content?.isPlaying)
        assertEquals(true, content?.canTogglePlayback)
    }
}

class SameLiveActivityTest {
    private val base = LiveActivityContent(
        playerId = "p",
        playerName = "Office",
        mediaItemId = "t1",
        title = "Song",
        subtitle = null,
        artworkUrl = null,
        isPlaying = true,
        durationSec = 200.0,
        elapsedSec = 10.0,
        rate = 1.0,
        showsStop = false,
        canTogglePlayback = true,
        canSkipPrevious = true,
        canSkipNext = true,
    )

    private fun at(content: LiveActivityContent?, ms: Long) = AnchoredLiveActivity(content, ms)

    @Test
    fun steadyPlaybackIsTheSameActivity() {
        assertTrue(sameLiveActivity(at(base, 0), at(base.copy(elapsedSec = 40.5), 30_000)))
    }

    @Test
    fun aSeekIsANewValue() {
        assertFalse(sameLiveActivity(at(base, 0), at(base.copy(elapsedSec = 100.0), 1_000)))
    }

    @Test
    fun aPausedPositionDoesNotDrift() {
        val paused = base.copy(isPlaying = false)
        assertFalse(sameLiveActivity(at(paused, 0), at(paused.copy(elapsedSec = 40.0), 30_000)))
        assertTrue(sameLiveActivity(at(paused, 0), at(paused.copy(elapsedSec = 10.5), 30_000)))
    }

    @Test
    fun theRunningDownPauseTimeIsNotAChange() {
        val paused = base.copy(isPlaying = false, pauseRemainingMs = 600_000)
        assertTrue(sameLiveActivity(at(paused, 0), at(paused.copy(pauseRemainingMs = 480_000), 0)))
    }

    @Test
    fun aNewTitleIsANewValue() {
        assertFalse(sameLiveActivity(at(base, 0), at(base.copy(title = "Other"), 0)))
    }

    @Test
    fun nullEqualsNullOnly() {
        assertTrue(sameLiveActivity(at(null, 0), at(null, 5)))
        assertFalse(sameLiveActivity(at(null, 0), at(base, 0)))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LiveActivityFlowTest {
    private val tracker = PlayerPositionTracker()

    private fun collectInto(
        scope: TestScope,
        inputs: MutableStateFlow<LiveActivityInput>,
        out: MutableList<LiveActivityContent?>,
    ) = scope.backgroundScope.launch(UnconfinedTestDispatcher(scope.testScheduler)) {
        liveActivityFlow(
            inputs = inputs,
            positionTracker = tracker,
            chapterProgressEnabled = { false },
            nowMs = { scope.testScheduler.currentTime },
        ).collect { out.add(it) }
    }

    @Test
    fun pausedPlayerKeepsItsActivityForTenMinutesThenEnds() = runTest {
        val inputs = MutableStateFlow(input(remote(playing = false)))
        val out = mutableListOf<LiveActivityContent?>()
        collectInto(this, inputs, out)

        assertEquals(1, out.size)
        assertNotNull(out.last())
        advanceTimeBy(LIVE_ACTIVITY_PAUSED_KEEP_MS - 1_000)
        assertNotNull(out.last())
        advanceTimeBy(2_000)
        assertNull(out.last())
    }

    @Test
    fun playingAgainRestartsTheCount() = runTest {
        val inputs = MutableStateFlow(input(remote(playing = false)))
        val out = mutableListOf<LiveActivityContent?>()
        collectInto(this, inputs, out)

        advanceTimeBy(LIVE_ACTIVITY_PAUSED_KEEP_MS - 1_000)
        inputs.value = input(remote(playing = true))
        advanceTimeBy(5 * 60_000)
        inputs.value = input(remote(playing = false))
        advanceTimeBy(LIVE_ACTIVITY_PAUSED_KEEP_MS - 1_000)
        assertNotNull(out.last())
        advanceTimeBy(2_000)
        assertNull(out.last())
    }

    @Test
    fun localPlaybackEndsAnExistingActivity() = runTest {
        val inputs = MutableStateFlow(input(remote()))
        val out = mutableListOf<LiveActivityContent?>()
        collectInto(this, inputs, out)
        assertNotNull(out.last())

        inputs.value = input(remote(), localPlaying = true)
        assertNull(out.last())
    }

    @Test
    fun idleEndsAPausedActivityAtOnce() = runTest {
        val inputs = MutableStateFlow(input(remote(playing = false)))
        val out = mutableListOf<LiveActivityContent?>()
        collectInto(this, inputs, out)
        assertNotNull(out.last())

        inputs.value = input(remote(playing = false, idle = true))
        assertNull(out.last())
    }

    @Test
    fun unrelatedPlayerChangeDoesNotEmitAgain() = runTest {
        val first = remote()
        val inputs = MutableStateFlow(input(first))
        val out = mutableListOf<LiveActivityContent?>()
        collectInto(this, inputs, out)
        val before = out.size

        // A real upstream change (the volume) that the activity does not show: the content is equal.
        inputs.value = input(first.copy(player = first.player.copy(volumeLevel = 0.5f)))
        assertEquals(before, out.size)

        // A change that it shows does emit.
        inputs.value = input(first.copy(player = first.player.copy(name = "Kitchen")))
        assertEquals(before + 1, out.size)
        assertEquals("Kitchen", out.last()?.playerName)
    }

    @Test
    fun pausedContentCarriesTheTimeLeftAndPlayingContentDoesNot() = runTest {
        val inputs = MutableStateFlow(input(remote(playing = true)))
        val out = mutableListOf<LiveActivityContent?>()
        collectInto(this, inputs, out)
        assertNull(out.last()?.pauseRemainingMs)

        advanceTimeBy(60_000)
        inputs.value = input(remote(playing = false))
        assertEquals(LIVE_ACTIVITY_PAUSED_KEEP_MS, out.last()?.pauseRemainingMs)

        // A later change inside the same pause reports what is left then.
        advanceTimeBy(120_000)
        inputs.value = input(remote(playing = false).let { it.copy(player = it.player.copy(name = "Kitchen")) })
        assertEquals(LIVE_ACTIVITY_PAUSED_KEEP_MS - 120_000, out.last()?.pauseRemainingMs)
    }
}
