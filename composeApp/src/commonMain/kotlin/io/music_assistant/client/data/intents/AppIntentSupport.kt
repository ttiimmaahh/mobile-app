package io.music_assistant.client.data.intents

import io.music_assistant.client.api.Request
import io.music_assistant.client.data.model.client.MediaType
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.PlayerType
import io.music_assistant.client.data.model.client.QueueOption
import io.music_assistant.client.data.model.client.items.AppMediaItem
import io.music_assistant.client.data.model.client.items.Playlist
import io.music_assistant.client.data.model.server.PlayMediaSupport
import io.music_assistant.client.data.play.PlayRequest
import io.music_assistant.client.data.repository.MediaItemRepository
import io.music_assistant.client.ui.compose.common.action.PlayerAction

/*
 * What the iOS App Intents (Shortcuts, Spotlight, Action button, Siri phrases) need from the
 * shared code. The names carry the `AppIntent` prefix because the Swift side imports them next
 * to the AppIntents framework, which has its own `Intent...` types. The Swift `KmpHelper`
 * entries are the only callers; the rules live here so they can be tested.
 */

/** What an App Intent got back. Swift maps each case to a message for the user. */
enum class AppIntentOutcome {
    DONE,
    NOT_SIGNED_IN,

    /** No speaker was named and the app has none selected. */
    NO_SPEAKER,

    /** The named speaker is not in the list, or the server cannot reach it. */
    SPEAKER_UNAVAILABLE,

    /** The speaker cannot do it, for example set the volume of the phone. */
    NOT_SUPPORTED,
    NOT_FOUND,
    TIMEOUT,
    FAILED,
}

/** The kind of a speaker, for its symbol. */
enum class AppIntentSpeakerKind { THIS_DEVICE, SPEAKER, GROUP, STEREO_PAIR }

/** A player that a Shortcut can name. [id] is the player id. */
data class AppIntentSpeaker(val id: String, val name: String, val kind: AppIntentSpeakerKind)

/**
 * The players that a Shortcut can name: the ones the app lists (its list holds the built-in
 * player of this device while it is enabled) that the server can reach, because the server drops
 * every command for another player. A player that waits for setup is selectable in the app but
 * takes no command, so it is left out.
 */
fun List<PlayerData>.toAppIntentSpeakers(): List<AppIntentSpeaker> =
    filter { it.player.isAvailable }.map { data ->
        AppIntentSpeaker(
            id = data.playerId,
            name = data.player.name,
            kind = when {
                data.isLocal -> AppIntentSpeakerKind.THIS_DEVICE
                data.player.type == PlayerType.GROUP -> AppIntentSpeakerKind.GROUP
                data.player.type == PlayerType.STEREO_PAIR -> AppIntentSpeakerKind.STEREO_PAIR
                else -> AppIntentSpeakerKind.SPEAKER
            },
        )
    }

/** The speaker of an intent: [data], or the reason that there is none. */
sealed interface AppIntentTarget {
    data class Found(val data: PlayerData) : AppIntentTarget
    data class Missing(val outcome: AppIntentOutcome) : AppIntentTarget
}

/**
 * The player that an intent acts on. A null [playerId] means the player that is selected in the
 * app, like the widgets. The player must be reachable.
 */
fun List<PlayerData>.resolveAppIntentTarget(playerId: String?, selectedId: String?): AppIntentTarget {
    val id = playerId ?: selectedId ?: return AppIntentTarget.Missing(AppIntentOutcome.NO_SPEAKER)
    val data = firstOrNull { it.playerId == id }
    return if (data == null || !data.player.isAvailable) {
        AppIntentTarget.Missing(AppIntentOutcome.SPEAKER_UNAVAILABLE)
    } else {
        AppIntentTarget.Found(data)
    }
}

// MARK: - Volume

/**
 * The volume command for "set the volume to [level] percent", or null if the player has no
 * volume control. The same choice as the slider in the app: a player with bound children takes
 * the group command. The phone has no volume control, because Sendspin leaves the volume to the
 * device buttons, so it gets null.
 */
fun appIntentVolumeSet(data: PlayerData, level: Int): PlayerAction? =
    data.takeIf { it.player.isVolumeSliderAccessible }?.let {
        val value = level.coerceIn(VOLUME_MIN, VOLUME_MAX).toDouble()
        if (it.usesGroupVolume) PlayerAction.GroupVolumeSet(value) else PlayerAction.VolumeSet(value)
    }

/**
 * The volume command for "turn the volume up or down by [step] percent points", or null if the
 * player has no volume control or no level to start from. The result stays in 0 to 100.
 */
fun appIntentVolumeStep(data: PlayerData, up: Boolean, step: Int): PlayerAction? =
    data.player.currentVolume?.let { current ->
        val delta = step.coerceAtLeast(0)
        val target = (current + if (up) delta else -delta).toInt()
        appIntentVolumeSet(data, target)
    }

private const val VOLUME_MIN = 0
private const val VOLUME_MAX = 100

// MARK: - Play media

/** The "how" choices of the Play Media intent. */
enum class AppIntentPlayChoice { PLAY_NOW, PLAY_NEXT, ADD_TO_QUEUE, SHUFFLE }

/**
 * The `play_media` request for [uri] on [queueOrPlayerId]. "Play now" is a replace, like the
 * default of the app and of the play deep link. "Shuffle" is a replace with the shuffle flag, but
 * only for a container that the app offers it for, and only on a server that has the flag: an
 * older server ignores an unknown argument, so it plays the container in order. Here that is a
 * plain "Play now".
 */
fun appIntentPlayRequest(
    queueOrPlayerId: String,
    uri: String,
    choice: AppIntentPlayChoice,
    support: PlayMediaSupport,
): PlayRequest {
    val option = when (choice) {
        AppIntentPlayChoice.PLAY_NOW, AppIntentPlayChoice.SHUFFLE -> QueueOption.REPLACE
        AppIntentPlayChoice.PLAY_NEXT -> QueueOption.NEXT
        AppIntentPlayChoice.ADD_TO_QUEUE -> QueueOption.ADD
    }
    val shuffle = choice == AppIntentPlayChoice.SHUFFLE &&
        support.shuffle &&
        appIntentMediaType(uri)?.canShuffle == true
    return PlayRequest(queueOrPlayerId = queueOrPlayerId, media = listOf(uri), option = option, shuffle = shuffle)
}

/** The media type of a media uri (`<provider>://<media type>/<id>`), or null if the uri has none. */
fun appIntentMediaType(uri: String): MediaType? =
    uri.takeIf { "://" in it }?.substringAfter("://")?.substringBefore('/')?.let(MediaType::fromServer)

/** The containers with an order worth shuffling: the set of `AppMediaItem.canPlayShuffled`. */
private val MediaType.canShuffle: Boolean
    get() = this == MediaType.ALBUM || this == MediaType.ARTIST || this == MediaType.PLAYLIST ||
        this == MediaType.GENRE || this == MediaType.COLLECTION || this == MediaType.FOLDER

// MARK: - Media entities

/** The kind of a media item, for its symbol and its type line. */
enum class AppIntentMediaKind { PLAYLIST, ALBUM, ARTIST, TRACK, RADIO, PODCAST, EPISODE, AUDIOBOOK, GENRE, OTHER }

/** A media item that a Shortcut can name. [uri] is the Music Assistant media uri. */
data class AppIntentMedia(
    val uri: String,
    val name: String,
    val subtitle: String?,
    val kind: AppIntentMediaKind,
)

/** The item as a Shortcut entity, or null if it has no uri or does not play (a folder, an external album). */
fun AppMediaItem.toAppIntentMedia(): AppIntentMedia? {
    val itemUri = mediaUri?.takeIf { it.isNotBlank() && isPlayable } ?: return null
    return AppIntentMedia(
        uri = itemUri,
        name = displayName,
        subtitle = ((this as? Playlist)?.owner ?: subtitle)?.takeIf { it.isNotBlank() },
        kind = when (mediaType) {
            MediaType.PLAYLIST -> AppIntentMediaKind.PLAYLIST
            MediaType.ALBUM -> AppIntentMediaKind.ALBUM
            MediaType.ARTIST -> AppIntentMediaKind.ARTIST
            MediaType.TRACK -> AppIntentMediaKind.TRACK
            MediaType.RADIO -> AppIntentMediaKind.RADIO
            MediaType.PODCAST -> AppIntentMediaKind.PODCAST
            MediaType.PODCAST_EPISODE -> AppIntentMediaKind.EPISODE
            MediaType.AUDIOBOOK, MediaType.COLLECTION -> AppIntentMediaKind.AUDIOBOOK
            MediaType.GENRE -> AppIntentMediaKind.GENRE
            else -> AppIntentMediaKind.OTHER
        },
    )
}

/** How many suggestions the Shortcuts picker gets from each source. */
const val APP_INTENT_SUGGESTIONS_PER_SOURCE = 10

/** The kinds that an App Intent plays from the suggestions. A genre and an episode are left out. */
private val SUGGESTED_KINDS = setOf(
    AppIntentMediaKind.PLAYLIST,
    AppIntentMediaKind.ALBUM,
    AppIntentMediaKind.ARTIST,
    AppIntentMediaKind.TRACK,
    AppIntentMediaKind.RADIO,
    AppIntentMediaKind.PODCAST,
    AppIntentMediaKind.AUDIOBOOK,
)

/**
 * The recently played items for the suggestions. An error or a server without the command gives an
 * empty list, so the suggestions are the playlists only and nothing is surfaced.
 */
suspend fun MediaItemRepository.fetchRecentlyPlayedForIntents(): List<AppMediaItem> =
    fetchMediaItems(Request.Library.recentlyPlayed(APP_INTENT_SUGGESTIONS_PER_SOURCE)).getOrNull().orEmpty()

/**
 * The suggested items of the media picker: the library playlists, then the recently played items,
 * without repeats, at most [APP_INTENT_SUGGESTIONS_PER_SOURCE] of each, and only the kinds in
 * [SUGGESTED_KINDS].
 */
fun appIntentSuggestions(playlists: List<AppMediaItem>, recent: List<AppMediaItem>): List<AppIntentMedia> {
    fun List<AppMediaItem>.rows() = mapNotNull { it.toAppIntentMedia() }
        .filter { it.kind in SUGGESTED_KINDS }
        .take(APP_INTENT_SUGGESTIONS_PER_SOURCE)
    return (playlists.rows() + recent.rows()).distinctBy { it.uri }
}
