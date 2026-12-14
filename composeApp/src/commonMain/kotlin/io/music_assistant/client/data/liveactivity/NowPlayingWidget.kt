package io.music_assistant.client.data.liveactivity

import io.music_assistant.client.data.PlayerPositionTracker
import io.music_assistant.client.data.model.client.MediaType
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.RepeatMode
import io.music_assistant.client.data.model.client.activeItemId
import io.music_assistant.client.data.model.client.items.PlayableItem
import io.music_assistant.client.data.model.client.sleepTimerEndMode
import io.music_assistant.client.data.toNowPlayingTrack
import io.music_assistant.client.ui.compose.common.action.PlayerAction
import io.music_assistant.client.utils.SessionState
import io.music_assistant.client.utils.monotonicMs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * What the iOS Now Playing widgets show: the player that the user selected in the app, the
 * device's own player included (the Live Activity skips it, the widgets do not). The mapping is
 * the one of the Live Activity ([LiveActivityContent]), so queue items, external sources and
 * the radio and long-form rules agree on all iOS surfaces.
 *
 * [content] carries the position at delivery. A widget cannot animate by itself without a
 * timeline, so the Swift side writes it with an anchor date and the widget derives the position.
 */
data class NowPlayingWidgetContent(
    val content: LiveActivityContent,
    /** The player is the built-in one of this device, whose commands take the local path. */
    val isLocal: Boolean,
    /** What the queue plays after the current item, see [upcomingTracks]. */
    val upNext: List<UpcomingTrack> = emptyList(),
    /** When a sleep timer stops the playback, in Unix seconds, or null without one. */
    val stopsAtSec: Double? = null,
)

/**
 * An item that the queue plays later. iOS suspends the app soon after it leaves the screen, and
 * then nothing can tell the widget about the next track. So the widget gets the next tracks in
 * advance, and steps through them by itself at the end of each one.
 */
data class UpcomingTrack(
    val title: String,
    val subtitle: String?,
    val artworkUrl: String?,
    /** Null for a stream without a known length. The list ends with it, because nobody knows what follows when. */
    val durationSec: Double?,
    /** The playback speed that the item starts with. */
    val rate: Double,
)

/**
 * What the Swift side gets: [content], or null for "nothing playing". See [LiveActivityUpdate].
 * [playerId] is the selected player, also while it plays nothing, so that the widget can ask the
 * server about it later. Null without a selection and after a sign-out.
 */
data class NowPlayingWidgetUpdate(
    val content: NowPlayingWidgetContent?,
    val isConfirmed: Boolean,
    val playerId: String?,
)

/**
 * The player that the widgets show, or null for "nothing playing": no selection, an unreachable
 * player, or one without media (no current queue item, an ended queue). A paused player stays,
 * with no timeout, and so does an idle one: some players (AirPlay) report idle as soon as they
 * pause, and the widget must still offer Play for the item. This differs from the Live Activity
 * ([isShowable]), which leaves the Lock Screen when the player stops.
 */
internal fun selectWidgetPlayer(selected: PlayerData?): PlayerData? =
    selected?.takeIf { it.player.isAvailable && it.hasLiveActivityMedia() }

/** How many items the widget gets in advance. At 3 to 4 minutes a track, that is more than two hours. */
internal const val WIDGET_UP_NEXT_LIMIT = 40

/**
 * The items that the queue of this player plays after the current one, in order, as far as they
 * are loaded and as far as their start is known: an item without a length ends the list. Empty for
 * content whose end does not start the next item: a radio stream (the length there is the one of
 * the song in the stream), a source in place of the queue, and a sleep timer that stops at the
 * end of the item or the chapter.
 */
internal fun PlayerData.upcomingTracks(limit: Int = WIDGET_UP_NEXT_LIMIT): List<UpcomingTrack> {
    val info = queueInfo?.takeIf { it.activeItemId != null && externalSource == null } ?: return emptyList()
    val current = info.currentItem?.track?.takeUnless { it.isLiveStream } ?: return emptyList()
    if (player.sleepTimerEndMode != null) return emptyList()
    val speed = info.playbackSpeed ?: 1.0
    if (info.repeatMode == RepeatMode.ONE) return List(limit) { current.toUpcoming(speed) }
    val index = info.currentIndex ?: return emptyList()
    val items = queueItems?.takeUnless { it.isEmpty } ?: return emptyList()
    val following = (1..limit).asSequence().map { index + it }
    val indices = when (info.repeatMode) {
        RepeatMode.ALL -> following.map { it % items.itemCount }
        else -> following
    }
    // The server carries the speed from one spoken item to the next, and music always plays at 1x.
    var rate = if (current.hasPlaybackSpeed) speed else 1.0
    return buildList {
        for (position in indices) {
            val item = items[position] ?: break
            // The server skips an item that it cannot play.
            if (!item.isPlayable || !item.isAvailable) continue
            if (!item.track.hasPlaybackSpeed) rate = 1.0
            val track = item.track.toUpcoming(rate)
            add(track)
            if (track.durationSec == null) break
        }
    }
}

private val PlayableItem.isLiveStream: Boolean
    get() = mediaType == MediaType.RADIO || mediaType == MediaType.AUDIO_SOURCE

private val PlayableItem.hasPlaybackSpeed: Boolean
    get() = mediaType == MediaType.AUDIOBOOK || mediaType == MediaType.PODCAST_EPISODE

private fun PlayableItem.toUpcoming(rate: Double): UpcomingTrack {
    val track = toNowPlayingTrack()
    return UpcomingTrack(
        title = track.title.orEmpty(),
        subtitle = track.artist?.takeIf { it.isNotBlank() },
        artworkUrl = track.artworkUrl,
        durationSec = track.duration?.takeIf { it > 0 && !isLiveStream },
        rate = rate,
    )
}

/** A widget content with the time of the Kotlin clock at which its position was read. */
internal data class AnchoredWidgetContent(val widget: NowPlayingWidgetContent?, val anchorMs: Long)

/**
 * Whether the widget can keep showing [old] instead of [new]. Same rule as [sameLiveActivity]:
 * playback that just goes on is not a change, a seek, a pause, new media or another queue is.
 */
internal fun sameWidgetContent(old: AnchoredWidgetContent, new: AnchoredWidgetContent): Boolean {
    val oldWidget = old.widget
    val newWidget = new.widget
    if (oldWidget == null || newWidget == null) return oldWidget == newWidget
    if (oldWidget.isLocal != newWidget.isLocal) return false
    if (oldWidget.upNext != newWidget.upNext || oldWidget.stopsAtSec != newWidget.stopsAtSec) return false
    return sameLiveActivity(
        AnchoredLiveActivity(oldWidget.content, old.anchorMs),
        AnchoredLiveActivity(newWidget.content, new.anchorMs),
    )
}

/**
 * The widget content over time, null while nothing plays. [selected] is the selected player of
 * the app. [nowMs] is a monotonic clock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun nowPlayingWidgetFlow(
    selected: Flow<PlayerData?>,
    positionTracker: PlayerPositionTracker,
    chapterProgressEnabled: () -> Boolean,
    nowMs: () -> Long = ::monotonicMs,
): Flow<NowPlayingWidgetContent?> =
    selected
        .flatMapLatest { candidate ->
            val data = selectWidgetPlayer(candidate)
            if (data == null) {
                flowOf(AnchoredWidgetContent(null, nowMs()))
            } else {
                // A position anchor changes at a seek, a pause or a track change, not while playback goes on.
                val anchors = data.positionKey?.let { positionTracker.observeAnchor(it) } ?: flowOf(null)
                val upNext = data.upcomingTracks()
                // The expiry of an end-of-item timer is an estimate, and `upNext` is empty then.
                val stopsAt = data.player.sleepTimerExpiresAt.takeIf { data.player.sleepTimerEndMode == null }
                anchors.map {
                    val content = buildLiveActivityContent(data, positionTracker, chapterProgressEnabled())
                    val widget = content?.let { NowPlayingWidgetContent(it, data.isLocal, upNext, stopsAt) }
                    AnchoredWidgetContent(widget, nowMs())
                }
            }
        }
        .distinctUntilChanged(::sameWidgetContent)
        .map { it.widget }

/**
 * The user signed out or has no server configured. Only these are intent. A background or
 * error disconnect keeps the last data, and the app start (`Initial`) knows nothing yet.
 */
internal fun SessionState.isSignedOut(): Boolean =
    this == SessionState.Disconnected.ByUser || this == SessionState.Disconnected.NoServerData

/**
 * Whether "no content" is an answer ([NowPlayingWidgetUpdate.isConfirmed]): the session and the
 * player list are ready, or the user is signed out, which empties the list for good.
 */
internal fun widgetAbsenceConfirmed(hasContent: Boolean, isReady: Boolean, isSignedOut: Boolean): Boolean =
    hasContent || isReady || isSignedOut

/**
 * A button of the widget, as the widget renders it. The widget can be out of date, so a button
 * names what it shows (Play, Pause, Stop), never "toggle". [widgetPlayerAction] decides against
 * the fresh player state.
 */
enum class WidgetCommand { PLAY, PAUSE, STOP, NEXT, PREVIOUS }

/**
 * The action to send for [command] against the fresh state of [data], or null to send nothing.
 * Play does nothing to a player that plays, Pause and Stop do nothing to one that does not, so
 * a widget that shows an old state can never undo what the player does now. Pause of content
 * that cannot pause is a stop, like the main button of the player.
 */
internal fun widgetPlayerAction(data: PlayerData, command: WidgetCommand): PlayerAction? {
    val playing = data.player.isPlaying
    return when (command) {
        WidgetCommand.PLAY -> PlayerAction.Play.takeUnless { playing }
        WidgetCommand.PAUSE ->
            if (playing) (if (data.canPauseContent) PlayerAction.Pause else PlayerAction.Stop) else null
        WidgetCommand.STOP -> PlayerAction.Stop.takeIf { playing }
        WidgetCommand.NEXT -> PlayerAction.Next
        WidgetCommand.PREVIOUS -> PlayerAction.Previous
    }
}
