package io.music_assistant.client.data.liveactivity

import io.music_assistant.client.data.NowPlayingChannelChangeDetection
import io.music_assistant.client.data.PlayerPositionTracker
import io.music_assistant.client.data.buildNowPlayingTrack
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.activeItemId
import io.music_assistant.client.ui.compose.home.players.MainButton
import io.music_assistant.client.ui.compose.home.players.mainTransport
import io.music_assistant.client.ui.compose.home.players.transportState
import io.music_assistant.client.utils.monotonicMs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.math.abs

/**
 * A remote player shown as an iOS Live Activity (Lock Screen and Dynamic Island).
 *
 * The device's own player is not here: iOS already shows it as the system Now Playing item
 * (`NowPlayingCoordinator`), and a second surface would duplicate it. A remote player has no
 * system surface on iOS, which is the reason for this feature.
 *
 * [elapsedSec] is the position at delivery. The Live Activity animates its progress bar by
 * itself, so the position is not sent again while playback just continues. A seek or a pause
 * makes a new value (see [sameLiveActivity]).
 */
data class LiveActivityContent(
    val playerId: String,
    val playerName: String,
    /** The content identity. A new value asks for new artwork. */
    val mediaItemId: String,
    val title: String,
    val subtitle: String?,
    val artworkUrl: String?,
    val isPlaying: Boolean,
    /** Null for a stream without a known length, which gets no progress bar. */
    val durationSec: Double?,
    val elapsedSec: Double?,
    /** Media seconds for each wall second while playing, for example 1.5 for an audiobook at 1.5x. */
    val rate: Double,
    /** The main button stops instead of pausing (content that cannot pause, like a radio stream). */
    val showsStop: Boolean,
    /** The main button works. */
    val canTogglePlayback: Boolean,
    val canSkipPrevious: Boolean,
    val canSkipNext: Boolean,
    /**
     * While paused: the time that is left until the activity ends, at delivery. The Swift side
     * uses it as the stale date, because a suspended app cannot end the activity itself. Null
     * while playing. Not part of [sameLiveActivity]: it runs down within one pause.
     */
    val pauseRemainingMs: Long? = null,
)

/**
 * What the Swift side gets: [content], or null for "no activity". A null is only an answer if
 * [isConfirmed]. Before the session and the player list are ready the content is null because
 * nothing is known, and ending an activity then would be wrong (a button press can start this
 * process in the background, and the session needs seconds to connect).
 */
data class LiveActivityUpdate(val content: LiveActivityContent?, val isConfirmed: Boolean)

/** A button of the Live Activity. `KmpHelper.sendLiveActivityCommand` sends it to the player. */
enum class LiveActivityCommand { TOGGLE_PLAYBACK, NEXT, PREVIOUS }

/** The inputs of [selectLiveActivityPlayer]. */
internal data class LiveActivityInput(
    val enabled: Boolean,
    val localPlaying: Boolean,
    /** The selected player of the app, the proxy for the player that the user controls. */
    val selected: PlayerData?,
)

/** How long a paused player keeps its Live Activity. */
internal const val LIVE_ACTIVITY_PAUSED_KEEP_MS = 10 * 60 * 1000L

/**
 * The player that the Live Activity shows, or null for no activity. The rules:
 * - the setting is off, or the built-in player plays: none, because iOS shows the built-in player;
 * - the selected player must be a remote player that the server reaches and that is not idle
 *   (stopped);
 * - it needs media: a current queue item, or a source in place of the queue that names a title.
 *
 * A paused player passes here. [liveActivityFlow] ends its activity after
 * [LIVE_ACTIVITY_PAUSED_KEEP_MS].
 */
internal fun selectLiveActivityPlayer(input: LiveActivityInput): PlayerData? {
    if (!input.enabled || input.localPlaying) return null
    val data = input.selected ?: return null
    return data.takeIf { !it.isLocal && it.isShowable() }
}

/** The player is reachable, not stopped (idle), and has media to show. Local or remote. */
internal fun PlayerData.isShowable(): Boolean {
    val active = player.isPlaying || !player.isIdle
    return player.isAvailable && active && hasLiveActivityMedia()
}

internal fun PlayerData.hasLiveActivityMedia(): Boolean = when (externalSource) {
    // No queue item: only the media that the source reports can be shown.
    null -> queueInfo?.activeItemId != null
    else -> !player.currentMedia?.title.isNullOrBlank()
}

/** The content for [data], which [selectLiveActivityPlayer] accepted. Null if it has no title. */
internal fun buildLiveActivityContent(
    data: PlayerData,
    positionTracker: PlayerPositionTracker,
    chapterProgressEnabled: Boolean,
): LiveActivityContent? {
    val source = data.externalSource
    val media = data.player.currentMedia
    val title: String?
    val subtitle: String?
    val artworkUrl: String?
    val mediaItemId: String
    val durationSec: Double?
    if (source != null) {
        title = media?.title
        subtitle = media?.artist?.takeIf { it.isNotBlank() }
        artworkUrl = media?.imageUrl
        mediaItemId = media?.uri ?: source.id
        durationSec = media?.duration
    } else {
        // The track mapper has the radio stream and long-form rules of the system Now Playing surface.
        val track = buildNowPlayingTrack(data)
        title = track?.title
        subtitle = track?.artist?.takeIf { it.isNotBlank() }
        artworkUrl = track?.artworkUrl
        mediaItemId = track?.mediaItemId.orEmpty()
        durationSec = track?.duration
    }
    if (title.isNullOrBlank()) return null
    val transport = data.transportState(chapterProgressEnabled)
    val main = data.mainTransport()
    val queue = data.queueInfo
    val elapsedSec = data.positionKey?.let(positionTracker::effectiveSec) ?: queue?.elapsedTime
    return LiveActivityContent(
        playerId = data.playerId,
        playerName = data.player.name,
        mediaItemId = mediaItemId,
        title = title,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        isPlaying = data.player.isPlaying,
        durationSec = durationSec?.takeIf { it > 0 },
        elapsedSec = elapsedSec,
        rate = queue?.playbackSpeed ?: 1.0,
        showsStop = main.button == MainButton.STOP,
        canTogglePlayback = main.enabled,
        canSkipPrevious = transport.playerEnabled && transport.skipBackEnabled,
        canSkipNext = transport.playerEnabled && transport.skipForwardEnabled,
    )
}

/** A content value with the time of the Kotlin clock at which its position was read. */
internal data class AnchoredLiveActivity(val content: LiveActivityContent?, val anchorMs: Long)

/**
 * Whether the Live Activity can keep showing [old] instead of [new]. Everything but the position
 * must be equal. The position counts as equal if it is where [old] puts it by now, within the
 * drift that the progress bar tolerates, so playback that just goes on sends nothing.
 */
internal fun sameLiveActivity(old: AnchoredLiveActivity, new: AnchoredLiveActivity): Boolean {
    val oldContent = old.content
    val newContent = new.content
    if (oldContent == null || newContent == null) return oldContent == newContent
    if (oldContent.copy(elapsedSec = null, pauseRemainingMs = null) !=
        newContent.copy(elapsedSec = null, pauseRemainingMs = null)
    ) {
        return false
    }
    val oldElapsed = oldContent.elapsedSec
    val newElapsed = newContent.elapsedSec
    if (oldElapsed == null || newElapsed == null) return oldElapsed == newElapsed
    val rate = if (oldContent.isPlaying) oldContent.rate else 0.0
    val projected = oldElapsed + (new.anchorMs - old.anchorMs) / 1000.0 * rate
    return abs(projected - newElapsed) < NowPlayingChannelChangeDetection.ELAPSED_ANCHOR_EPSILON_S
}

/**
 * The Live Activity content over time, null while there is no activity.
 *
 * A paused player keeps its activity for [LIVE_ACTIVITY_PAUSED_KEEP_MS], counted from the first
 * value that shows it paused. A different player, or playing again, starts the count anew.
 * [nowMs] is a monotonic clock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun liveActivityFlow(
    inputs: Flow<LiveActivityInput>,
    positionTracker: PlayerPositionTracker,
    chapterProgressEnabled: () -> Boolean,
    nowMs: () -> Long = ::monotonicMs,
): Flow<LiveActivityContent?> = flow {
    var pausedPlayerId: String? = null
    var pausedSinceMs = 0L

    fun anchored(data: PlayerData, isPaused: Boolean): Flow<AnchoredLiveActivity> {
        // A position anchor changes at a seek, a pause or a track change, not while playback goes on.
        val anchors = data.positionKey?.let { positionTracker.observeAnchor(it) } ?: flowOf(null)
        return anchors.map {
            val content = buildLiveActivityContent(data, positionTracker, chapterProgressEnabled())
            AnchoredLiveActivity(
                content = content?.takeIf { isPaused }
                    ?.copy(pauseRemainingMs = LIVE_ACTIVITY_PAUSED_KEEP_MS - (nowMs() - pausedSinceMs))
                    ?: content,
                anchorMs = nowMs(),
            )
        }
    }

    val anchoredFlow: Flow<AnchoredLiveActivity> = inputs.flatMapLatest { input ->
        val data = selectLiveActivityPlayer(input)
        when {
            data == null -> {
                pausedPlayerId = null
                flowOf(AnchoredLiveActivity(null, nowMs()))
            }

            data.player.isPlaying -> {
                pausedPlayerId = null
                anchored(data, isPaused = false)
            }

            else -> {
                if (pausedPlayerId != data.playerId) {
                    pausedPlayerId = data.playerId
                    pausedSinceMs = nowMs()
                }
                val remainingMs = LIVE_ACTIVITY_PAUSED_KEEP_MS - (nowMs() - pausedSinceMs)
                if (remainingMs <= 0) {
                    flowOf(AnchoredLiveActivity(null, nowMs()))
                } else {
                    val expired = flow {
                        emit(false)
                        delay(remainingMs)
                        emit(true)
                    }
                    combine(anchored(data, isPaused = true), expired) { value, isExpired ->
                        if (isExpired) AnchoredLiveActivity(null, nowMs()) else value
                    }
                }
            }
        }
    }
    emitAll(anchoredFlow.distinctUntilChanged(::sameLiveActivity).map { it.content })
}
