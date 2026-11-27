package io.music_assistant.client.data.liveactivity

import io.music_assistant.client.data.PlayerPositionTracker
import io.music_assistant.client.data.model.client.PlayerData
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
)

/** What the Swift side gets: [content], or null for "nothing playing". See [LiveActivityUpdate]. */
data class NowPlayingWidgetUpdate(val content: NowPlayingWidgetContent?, val isConfirmed: Boolean)

/**
 * The player that the widgets show, or null for "nothing playing": no selection, an unreachable
 * player, or one without media (no current queue item, an ended queue). A paused player stays,
 * with no timeout, and so does an idle one: some players (AirPlay) report idle as soon as they
 * pause, and the widget must still offer Play for the item. This differs from the Live Activity
 * ([isShowable]), which leaves the Lock Screen when the player stops.
 */
internal fun selectWidgetPlayer(selected: PlayerData?): PlayerData? =
    selected?.takeIf { it.player.isAvailable && it.hasLiveActivityMedia() }

/** A widget content with the time of the Kotlin clock at which its position was read. */
internal data class AnchoredWidgetContent(val widget: NowPlayingWidgetContent?, val anchorMs: Long)

/**
 * Whether the widget can keep showing [old] instead of [new]. Same rule as [sameLiveActivity]:
 * playback that just goes on is not a change, a seek, a pause or new media is.
 */
internal fun sameWidgetContent(old: AnchoredWidgetContent, new: AnchoredWidgetContent): Boolean {
    val oldWidget = old.widget
    val newWidget = new.widget
    if (oldWidget == null || newWidget == null) return oldWidget == newWidget
    if (oldWidget.isLocal != newWidget.isLocal) return false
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
                anchors.map {
                    val content = buildLiveActivityContent(data, positionTracker, chapterProgressEnabled())
                    AnchoredWidgetContent(content?.let { NowPlayingWidgetContent(it, data.isLocal) }, nowMs())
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
