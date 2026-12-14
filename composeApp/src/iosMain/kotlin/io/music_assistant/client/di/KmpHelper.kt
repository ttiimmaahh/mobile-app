@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.music_assistant.client.di

import androidx.compose.ui.graphics.toArgb
import co.touchlab.kermit.Logger
import io.music_assistant.client.api.DeepLinkBus
import io.music_assistant.client.api.Request
import io.music_assistant.client.api.ServiceClient
import io.music_assistant.client.api.fetchAllPages
import io.music_assistant.client.auth.AuthenticationManager
import io.music_assistant.client.auth.OAuthCallback
import io.music_assistant.client.carplay.CarPlayAccent
import io.music_assistant.client.carplay.CarPlayQueueRow
import io.music_assistant.client.carplay.CarPlayStrings
import io.music_assistant.client.carplay.toCarPlayQueueRow
import io.music_assistant.client.data.MainDataSource
import io.music_assistant.client.data.NowPlayingLike
import io.music_assistant.client.data.NowPlayingModes
import io.music_assistant.client.data.NowPlayingTrack
import io.music_assistant.client.data.NowPlayingTransport
import io.music_assistant.client.data.executeLocalPlayerDispatch
import io.music_assistant.client.data.intents.APP_INTENT_SUGGESTIONS_PER_SOURCE
import io.music_assistant.client.data.intents.AppIntentMedia
import io.music_assistant.client.data.intents.AppIntentOutcome
import io.music_assistant.client.data.intents.AppIntentPlayChoice
import io.music_assistant.client.data.intents.AppIntentSpeaker
import io.music_assistant.client.data.intents.AppIntentTarget
import io.music_assistant.client.data.intents.appIntentPlayRequest
import io.music_assistant.client.data.intents.appIntentPlayTarget
import io.music_assistant.client.data.intents.appIntentSuggestions
import io.music_assistant.client.data.intents.appIntentVolumeSet
import io.music_assistant.client.data.intents.appIntentVolumeStep
import io.music_assistant.client.data.intents.fetchRecentlyPlayedForIntents
import io.music_assistant.client.data.intents.needsSignIn
import io.music_assistant.client.data.intents.resolveAppIntentMedia
import io.music_assistant.client.data.intents.resolveAppIntentTarget
import io.music_assistant.client.data.intents.toAppIntentMedia
import io.music_assistant.client.data.intents.toAppIntentSpeakers
import io.music_assistant.client.data.liveactivity.LiveActivityCommand
import io.music_assistant.client.data.liveactivity.LiveActivityUpdate
import io.music_assistant.client.data.liveactivity.NowPlayingWidgetUpdate
import io.music_assistant.client.data.liveactivity.WidgetCommand
import io.music_assistant.client.data.liveactivity.WidgetServerUpdate
import io.music_assistant.client.data.liveactivity.widgetPlayerAction
import io.music_assistant.client.data.liveactivity.widgetServerFlow
import io.music_assistant.client.data.model.client.MediaType
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.QueueOption
import io.music_assistant.client.data.model.client.SortConfig
import io.music_assistant.client.data.model.client.SubItemContext
import io.music_assistant.client.data.model.client.byId
import io.music_assistant.client.data.model.client.clientSorted
import io.music_assistant.client.data.model.client.items.Album
import io.music_assistant.client.data.model.client.items.AppMediaItem
import io.music_assistant.client.data.model.client.items.Artist
import io.music_assistant.client.data.model.client.items.PlayableItem
import io.music_assistant.client.data.model.client.items.Playlist
import io.music_assistant.client.data.model.client.items.Podcast
import io.music_assistant.client.data.model.client.items.PodcastEpisode
import io.music_assistant.client.data.model.client.items.RecommendationFolder
import io.music_assistant.client.data.model.client.items.Track
import io.music_assistant.client.data.model.client.items.isAiRadioShow
import io.music_assistant.client.data.model.client.toItemKind
import io.music_assistant.client.data.model.server.ServerAiRadioStation
import io.music_assistant.client.data.model.server.aiRadioStationUri
import io.music_assistant.client.data.planLocalPlayerDispatch
import io.music_assistant.client.data.play.PlayDispatcher
import io.music_assistant.client.data.repository.AiRadioRepository
import io.music_assistant.client.data.repository.MediaItemRepository
import io.music_assistant.client.data.repository.fetchRecommendationFolders
import io.music_assistant.client.discovery.IosMdnsBrowser
import io.music_assistant.client.discovery.NativeServiceBrowser
import io.music_assistant.client.imageloader.ArtworkRepository
import io.music_assistant.client.imageloader.ArtworkToken
import io.music_assistant.client.input.VolumeButtonService
import io.music_assistant.client.settings.CarPlatform
import io.music_assistant.client.settings.DefaultClickOption
import io.music_assistant.client.settings.SettingsRepository
import io.music_assistant.client.settings.carBulkActions
import io.music_assistant.client.settings.carTapAction
import io.music_assistant.client.settings.planCarItemDispatch
import io.music_assistant.client.settings.toCarDispatch
import io.music_assistant.client.ui.compose.common.action.PlayerAction
import io.music_assistant.client.ui.compose.home.systemQueueRows
import io.music_assistant.client.ui.compose.home.upNext
import io.music_assistant.client.ui.compose.home.visibleHomeFolders
import io.music_assistant.client.ui.compose.library.reconcileCarTabs
import io.music_assistant.client.ui.compose.library.visibleCategories
import io.music_assistant.client.ui.theme.accentPrimary
import io.music_assistant.client.utils.HasConnectionData
import io.music_assistant.client.utils.LocalNetworkPermissionGate
import io.music_assistant.client.utils.LocalNetworkPermissionProber
import io.music_assistant.client.utils.currentTimeMillis
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.koin.mp.KoinPlatform
import platform.Foundation.NSData
import platform.Foundation.create

private val log = Logger.withTag("KmpHelper")

/** Swift-callable cancellation handle for coroutine subscriptions. */
fun interface Cancellable { fun cancel() }

/** CarPlay round-trip budget before a fetch surfaces a disconnected affordance. */
private const val FETCH_TIMEOUT_MS = 5_000L

/** The media types of the CarPlay and Siri search. */
private val SEARCH_TYPES = listOf(
    MediaType.ARTIST,
    MediaType.ALBUM,
    MediaType.TRACK,
    MediaType.PLAYLIST,
    MediaType.AUDIOBOOK,
    MediaType.RADIO,
)

/** The picker of the App Intents also finds podcasts, which it plays like the other containers. */
private val INTENT_SEARCH_TYPES = SEARCH_TYPES + MediaType.PODCAST

/** One budget for an App Intent: the session, the player list and the request. */
private const val APP_INTENT_TIMEOUT_MS = 15_000L

/** Budget of an App Intent lookup (suggestions, search, a saved entity): the picker must not hang. */
private const val APP_INTENT_LOOKUP_TIMEOUT_MS = 10_000L

/** One budget for a Live Activity button: the session, the player list and the request. */
private const val LIVE_ACTIVITY_COMMAND_TIMEOUT_MS = 15_000L

/** Short, because the widget asks the server by itself if the app cannot reach it. */
private const val WIDGET_REFRESH_TIMEOUT_MS = 6_000L

private const val SAVED_TOKENS_SETTLE_MS = 1_000L

/**
 * KmpHelper - Bridge for accessing Koin dependencies from Swift
 */
object KmpHelper : KoinComponent {
    val mainDataSource: MainDataSource by inject()
    val serviceClient: ServiceClient by inject()
    val authManager: AuthenticationManager by inject()
    private val deepLinkBus: DeepLinkBus by inject()
    private val mediaItemRepository: MediaItemRepository by inject()
    private val aiRadioRepository: AiRadioRepository by inject()
    private val playDispatcher: PlayDispatcher by inject()
    private val settingsRepository: SettingsRepository by inject()
    private val volumeButtonService: VolumeButtonService by inject()

    // Resolve per request so the active Koin graph supplies the current repository.
    private val artworkRepository: ArtworkRepository
        get() = KoinPlatform.getKoin().get()

    /**
     * Local Network permission gate; iOS replaces the default prober at bootstrap
     * with the Swift NWBrowser probe (see `LocalNetworkProbe.swift`).
     */
    val localNetworkPermissionGate: LocalNetworkPermissionGate by inject()

    fun setLocalNetworkPermissionProber(prober: LocalNetworkPermissionProber) {
        localNetworkPermissionGate.setProber(prober)
    }

    private val mdnsBrowser: IosMdnsBrowser by inject()

    /** Server discovery on the connect screen; Swift gives a new `NWBrowser` session for each browse. */
    fun setServiceBrowserFactory(factory: () -> NativeServiceBrowser) {
        mdnsBrowser.setFactory(factory)
    }

    // Provide a scope for Swift to launch coroutines if needed
    val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * The connected MA server's stable identifier (UUID-style, e.g.
     * "70e548..."). Available once the server has sent its handshake;
     * null while the connection is still being established.
     */
    fun getServerId(): String? {
        return (serviceClient.sessionState.value as? HasConnectionData)
            ?.connectionData
            ?.serverInfo
            ?.serverId
    }

    /**
     * Route a `musicassistant://app/<page>` URL into the navigation deep-link
     * bus. Parsing/validation lives in [DeepLinkBus]; non-matching URLs are
     * silently ignored.
     */
    fun handleDeepLink(urlString: String) = deepLinkBus.handle(urlString)

    /**
     * Callback scheme for `ASWebAuthenticationSession`, so Swift does not hold its own
     * copy that could drift from the redirect URL the server is given. Bare scheme, not
     * a URL: the session matches on the scheme alone.
     */
    fun oauthCallbackScheme(): String = OAuthCallback.SCHEME

    fun onPlatformVolumeButtonPressed() {
        volumeButtonService.onPlatformVolumeButtonPressed()
    }

    // MARK: - External Consumer Lifecycle (CarPlay)

    /**
     * Resolve CarPlay UI strings for the current locale off the shared Compose
     * catalog. Async because the resource read is suspending; CarPlay defers
     * building its first template until [completion] fires so immutable
     * template titles are never blank.
     */
    fun loadCarPlayStrings(completion: (CarPlayStrings) -> Unit) {
        mainScope.launch { completion(CarPlayStrings.load()) }
    }

    /** Whether the local player is enabled; CarPlay gates attachment on this. */
    fun isLocalPlayerEnabled(): Boolean = settingsRepository.sendspinEnabled.value

    /** The accent primary for the CarPlay icon tint. CarPlay reads it on each connect. */
    fun carPlayAccent(): CarPlayAccent = settingsRepository.accentColor.value.let { accent ->
        CarPlayAccent(
            lightArgb = accentPrimary(accent, darkTheme = false).toArgb(),
            darkArgb = accentPrimary(accent, darkTheme = true).toArgb(),
        )
    }

    fun onExternalConsumerActive() = serviceClient.onExternalConsumerActive()
    fun onExternalConsumerInactive() = serviceClient.onExternalConsumerInactive()
    fun refreshCarPlayNowPlayingState() = mainDataSource.refreshPlayersAndQueues()

    // MARK: - Artwork loader (Swift-callable)
    /** Resolves a fresh token before probing Swift’s decoded-image cache. */
    fun loadArtwork(
        urlString: String,
        completion: (NativeArtworkResult?) -> Unit,
    ): Cancellable = loadArtwork(urlString, null, completion)

    fun loadArtwork(
        urlString: String,
        cachedVersion: ((ArtworkToken) -> Boolean)?,
        completion: (NativeArtworkResult?) -> Unit,
    ): Cancellable = loadArtworkWithScope(urlString, cachedVersion, mainScope, completion)

    internal fun loadArtworkWithScope(
        urlString: String,
        cachedVersion: ((ArtworkToken) -> Boolean)?,
        scope: CoroutineScope,
        completion: (NativeArtworkResult?) -> Unit,
    ): Cancellable {
        val job = scope.launch {
            // Hashing and byte copies run off main; only [completion] runs on [scope]. The
            // [cachedVersion] probe runs off main too: Swift backs it with a thread-safe NSCache.
            val result = withContext(Dispatchers.Default) {
                try {
                    val freshToken = artworkRepository.resolveFreshToken(urlString)
                    if (freshToken != null && cachedVersion?.invoke(freshToken) == true) {
                        null
                    } else {
                        artworkRepository.load(urlString).let {
                            NativeArtworkResult(it.bytes.toNSData(), it.mimeType, it.token, it.reusable)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    log.w { "Artwork pre-flight failed (${e::class.simpleName ?: "Throwable"})" }
                    null
                }
            }
            completion(result)
        }
        return Cancellable { job.cancel() }
    }

    fun invalidateArtwork(token: ArtworkToken) {
        mainScope.launch {
            try {
                artworkRepository.invalidate(token)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Invalidation is best-effort for the native bridge.
            }
        }
    }

    private fun ByteArray.toNSData(): NSData {
        if (isEmpty()) return NSData()
        return usePinned { pinned ->
            NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
        }
    }

    // MARK: - Readiness observation

    /**
     * Subscribe to transport command-readiness. Fires with the current value
     * on subscribe and on every change.
     */
    fun observeReadiness(onChanged: (Boolean) -> Unit): Cancellable {
        val job = mainScope.launch {
            serviceClient.isReadyForCommands.collect { onChanged(it) }
        }
        return Cancellable { job.cancel() }
    }

    // MARK: - Now Playing channels
    //
    // Per-concern state for the system media UI (lock screen / Control Center /
    // CarPlay). Each observer replays the current value on subscribe — late
    // subscribers (CarPlay connecting mid-playback, foreground return) catch up
    // immediately. Callbacks arrive on the main thread; Swift needs no dispatch
    // hop. `null` means "nothing to present" (no current track).

    /**
     * Subscribe to track metadata changes (identity, titles, artwork URL,
     * duration, long-form flag).
     */
    fun observeNowPlayingTrack(onChanged: (NowPlayingTrack?) -> Unit): Cancellable {
        val job = mainScope.launch {
            mainDataSource.nowPlayingTrack.collect { onChanged(it) }
        }
        return Cancellable { job.cancel() }
    }

    /**
     * Subscribe to transport anchor changes (playing state, position anchor,
     * rate). The anchor timestamp is only meaningful on the Kotlin side;
     * Swift re-stamps arrival with its own clock.
     */
    fun observeNowPlayingTransport(onChanged: (NowPlayingTransport?) -> Unit): Cancellable {
        val job = mainScope.launch {
            mainDataSource.nowPlayingTransport.collect { onChanged(it) }
        }
        return Cancellable { job.cancel() }
    }

    /** Subscribe to queue-mode changes (shuffle, repeat, toggle availability). */
    fun observeNowPlayingModes(onChanged: (NowPlayingModes?) -> Unit): Cancellable {
        val job = mainScope.launch {
            mainDataSource.nowPlayingModes.collect { onChanged(it) }
        }
        return Cancellable { job.cancel() }
    }

    /** Subscribe to the like button state of the current item. Replays on subscribe. */
    fun observeNowPlayingLike(onChanged: (NowPlayingLike) -> Unit): Cancellable {
        val job = mainScope.launch {
            mainDataSource.nowPlayingLike.collect { onChanged(it) }
        }
        return Cancellable { job.cancel() }
    }

    /** A tap on the CarPlay like button. See [NowPlayingLike] for what it does. */
    fun toggleNowPlayingLike() = mainDataSource.toggleNowPlayingLike()

    // MARK: - Live Activity

    /**
     * Subscribe to the Live Activity: the selected remote player while it plays or recently
     * paused. Replays on subscribe. An update without content ends the activity only if it
     * [LiveActivityUpdate.isConfirmed]: before the session and the player list are ready, "no
     * content" means "unknown". A position is only sent again after a seek or a pause, because
     * the Live Activity animates its progress by itself.
     */
    fun observeLiveActivity(onChanged: (LiveActivityUpdate) -> Unit): Cancellable {
        val job = mainScope.launch {
            mainDataSource.liveActivityContent.collect { onChanged(it) }
        }
        return Cancellable { job.cancel() }
    }

    /**
     * A button of the Live Activity, from an App Intent that may run in a process that just
     * started. Wakes the command session, waits for it and for fresh player data, checks the
     * target there, and sends the command through the same awaitable path as the volume keys
     * (`MainDataSource.sendRemotePlayerAction`). One budget ([LIVE_ACTIVITY_COMMAND_TIMEOUT_MS])
     * covers all of it, and [completion] is always called, with true only if the server took
     * the command.
     */
    fun sendLiveActivityCommand(
        playerId: String,
        command: LiveActivityCommand,
        completion: (Boolean) -> Unit,
    ) = sendPlayerCommand(playerId, allowLocal = false, completion) { command.toPlayerAction(it) }

    /**
     * Subscribe to the Now Playing widgets: the selected player of the app, local or remote,
     * paused included. Replays on subscribe. An update without content means "nothing
     * playing" only if it [NowPlayingWidgetUpdate.isConfirmed]. A position is only sent again
     * after a seek or a pause, because the widget derives it from the anchor.
     */
    fun observeNowPlayingWidget(onChanged: (NowPlayingWidgetUpdate) -> Unit): Cancellable {
        val job = mainScope.launch {
            mainDataSource.nowPlayingWidgetContent.collect { onChanged(it) }
        }
        return Cancellable { job.cancel() }
    }

    /**
     * Subscribe to the server that the widget may ask by itself. Replays the last known value only if the
     * session says something about it, so Swift keeps what it has until then.
     */
    fun observeWidgetServer(onChanged: (WidgetServerUpdate) -> Unit): Cancellable {
        val job = mainScope.launch {
            widgetServerFlow(serviceClient.sessionState).collect { onChanged(it) }
        }
        return Cancellable { job.cancel() }
    }

    /**
     * Fires at the start and after each change of the saved sign-ins. The widget holds a copy of one token,
     * and "forget server" needs no session, so Swift checks the copy with [isTokenSaved] then. The wait
     * lets a sign-in that rewrites its token finish.
     */
    fun observeSavedTokens(onChanged: () -> Unit): Cancellable {
        val job = mainScope.launch {
            settingsRepository.tokenRevision.collectLatest {
                delay(SAVED_TOKENS_SETTLE_MS)
                onChanged()
            }
        }
        return Cancellable { job.cancel() }
    }

    fun isTokenSaved(serverId: String, token: String): Boolean =
        settingsRepository.isTokenSaved(serverId, token)

    /**
     * The refresh button of the widget and of the Live Activity, from an intent that may run in a process
     * that just started: wakes the session and fetches the players again. The content flows of both
     * surfaces then send what changed. [completion] gets false after [WIDGET_REFRESH_TIMEOUT_MS].
     */
    fun refreshNowPlaying(completion: (Boolean) -> Unit) {
        mainScope.launch {
            val fresh = try {
                withTimeoutOrNull(WIDGET_REFRESH_TIMEOUT_MS) {
                    serviceClient.requestCommandRecovery()
                    mainDataSource.refetchPlayers()
                } != null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.w(e) { "Now Playing refresh failed" }
                false
            }
            completion(fresh)
        }
    }

    /**
     * A button of a Now Playing widget, from an `AudioPlaybackIntent` that may run in a process
     * that just started. The button names what it shows ([WidgetCommand]), and the action comes
     * from the fresh player state (`widgetPlayerAction`), so an old widget cannot pause a player
     * that plays now or start one that was paused. Like [sendLiveActivityCommand], but the
     * built-in player of the device is a valid target too: it takes the local command path (`MainDataSource.playerAction`),
     * the one that the lock screen buttons and CarPlay use, which owns the optimistic state,
     * the hold of the audio and the offline queue. That path does not report back, so for the
     * local player [completion] only means that the command was handed over.
     */
    fun sendWidgetCommand(
        playerId: String,
        command: WidgetCommand,
        completion: (Boolean) -> Unit,
    ) = sendPlayerCommand(playerId, allowLocal = true, completion) { widgetPlayerAction(it, command) }

    /**
     * [resolve] picks the action from the fresh state of the target, or null to send nothing,
     * which counts as taken: the player is already where the command wants it.
     */
    private fun sendPlayerCommand(
        playerId: String,
        allowLocal: Boolean,
        completion: (Boolean) -> Unit,
        resolve: (PlayerData) -> PlayerAction?,
    ) {
        mainScope.launch {
            val taken = try {
                withTimeoutOrNull(LIVE_ACTIVITY_COMMAND_TIMEOUT_MS) {
                    val players = awaitPlayers()
                    val target = players.byId(playerId)
                        // The Live Activity shows a remote player. Never turn a tap into a local command.
                        ?.takeIf { (allowLocal || !it.isLocal) && it.player.isAvailable }
                    val action = target?.let(resolve)
                    when {
                        target == null -> false
                        action == null -> true
                        target.isLocal -> {
                            mainDataSource.playerAction(target, action)
                            true
                        }
                        else -> mainDataSource.sendRemotePlayerAction(target, action)
                    }
                } ?: false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.w(e) { "Player command for $playerId failed" }
                false
            }
            completion(taken)
        }
    }

    /**
     * Wakes the command session and waits for it and for a fresh player list: one that was built
     * from answers of the current session, not the cached `Data` that a reconnect republishes
     * (`MainDataSource.awaitFreshPlayers`). No wait if the list is already fresh. The caller bounds
     * the wait.
     */
    private suspend fun awaitPlayers(): List<PlayerData> {
        serviceClient.requestCommandRecovery()
        return mainDataSource.awaitFreshPlayers()
    }

    // MARK: - App Intents (Shortcuts, Spotlight, Action button, Siri phrases)

    /**
     * Runs [block] on the fresh player list for an App Intent, in one [APP_INTENT_TIMEOUT_MS]
     * budget that covers the session and the list. A user who signed out gets
     * [AppIntentOutcome.NOT_SIGNED_IN] at once, and after a timeout. [completion] is always called.
     */
    private fun runAppIntent(
        completion: (AppIntentOutcome) -> Unit,
        block: suspend (List<PlayerData>) -> AppIntentOutcome,
    ) {
        mainScope.launch {
            val outcome = if (serviceClient.sessionState.value.needsSignIn()) {
                AppIntentOutcome.NOT_SIGNED_IN
            } else {
                try {
                    withTimeoutOrNull(APP_INTENT_TIMEOUT_MS) { block(awaitPlayers()) }
                        ?: if (serviceClient.sessionState.value.needsSignIn()) {
                            AppIntentOutcome.NOT_SIGNED_IN
                        } else {
                            AppIntentOutcome.TIMEOUT
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.w(e) { "App Intent failed" }
                    AppIntentOutcome.FAILED
                }
            }
            completion(outcome)
        }
    }

    /** The speaker of an intent, or the outcome that says why there is none. [playerId] null is the selected player. */
    private suspend fun List<PlayerData>.intentTarget(
        playerId: String?,
        use: suspend (PlayerData) -> AppIntentOutcome,
    ): AppIntentOutcome =
        when (val target = resolveAppIntentTarget(playerId, mainDataSource.userSelectedPlayerId())) {
            is AppIntentTarget.Found -> use(target.data)
            is AppIntentTarget.Missing -> target.outcome
        }

    /**
     * The speakers that a Shortcut can name, for the suggestions and the lookups. The list is null if
     * it did not come in time, with [AppIntentOutcome.TIMEOUT], or if the user has to sign in, with
     * [AppIntentOutcome.NOT_SIGNED_IN], so the picker can say so instead of showing nothing.
     */
    fun appIntentSpeakers(completion: (List<AppIntentSpeaker>?, AppIntentOutcome) -> Unit) {
        mainScope.launch {
            val (speakers, outcome) = if (serviceClient.sessionState.value.needsSignIn()) {
                null to AppIntentOutcome.NOT_SIGNED_IN
            } else {
                try {
                    withTimeoutOrNull(APP_INTENT_LOOKUP_TIMEOUT_MS) { awaitPlayers().toAppIntentSpeakers() }
                        ?.let { it to AppIntentOutcome.DONE }
                        ?: (null to AppIntentOutcome.TIMEOUT)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.w(e) { "App Intent speakers failed" }
                    null to AppIntentOutcome.FAILED
                }
            }
            completion(speakers, outcome)
        }
    }

    /**
     * Subscribe to the speakers that a Shortcut can name. Replays on subscribe and fires only when the
     * list changes, so Swift can refresh the App Shortcut parameters.
     */
    fun observeAppIntentSpeakers(onChanged: (List<AppIntentSpeaker>) -> Unit): Cancellable {
        val job = mainScope.launch {
            mainDataSource.displayedPlayers
                .map { it.toAppIntentSpeakers() }
                .distinctUntilChanged()
                .collect { onChanged(it) }
        }
        return Cancellable { job.cancel() }
    }

    /** Play, pause, next or previous on [playerId] (null: the selected player), like a widget button. */
    fun appIntentPlaybackCommand(
        playerId: String?,
        command: WidgetCommand,
        completion: (AppIntentOutcome) -> Unit,
    ) = runAppIntent(completion) { players ->
        players.intentTarget(playerId) { target ->
            val action = widgetPlayerAction(target, command)
            when {
                action == null -> AppIntentOutcome.DONE
                target.isLocal -> {
                    mainDataSource.playerAction(target, action)
                    AppIntentOutcome.DONE
                }
                mainDataSource.sendRemotePlayerAction(target, action) -> AppIntentOutcome.DONE
                else -> AppIntentOutcome.FAILED
            }
        }
    }

    /**
     * Plays the media [uri] on [playerId] (null: the selected player) through [PlayDispatcher], like the
     * play deep link. Returns once the dispatcher has the request, because the server answers only after
     * playback starts.
     */
    fun appIntentPlayMedia(
        uri: String,
        playerId: String?,
        choice: AppIntentPlayChoice,
        completion: (AppIntentOutcome) -> Unit,
    ) = runAppIntent(completion) { players ->
        players.intentTarget(playerId) { target ->
            val request = appIntentPlayRequest(
                // The named speaker's own player id: the server applies its group rules. See appIntentPlayTarget.
                queueOrPlayerId = appIntentPlayTarget(target, speakerNamed = playerId != null),
                uri = uri,
                choice = choice,
                support = mainDataSource.playMediaSupport.value,
            )
            log.i { "App Intent: uri=$uri choice=$choice queue=${request.queueOrPlayerId}" }
            playDispatcher.play(request)
            // Like the play deep link: the app and the widgets follow the speaker that plays.
            mainDataSource.selectPlayer(target.player)
            AppIntentOutcome.DONE
        }
    }

    /** Sets the volume of [playerId] (null: the selected player) to [level] percent, like the slider. */
    fun appIntentSetVolume(playerId: String?, level: Int, completion: (AppIntentOutcome) -> Unit) =
        sendIntentVolume(playerId, completion) { appIntentVolumeSet(it, level) }

    /** Turns the volume of [playerId] up or down by [step] percent points, like the slider. */
    fun appIntentChangeVolume(playerId: String?, up: Boolean, step: Int, completion: (AppIntentOutcome) -> Unit) =
        sendIntentVolume(playerId, completion) { appIntentVolumeStep(it, up, step) }

    private fun sendIntentVolume(
        playerId: String?,
        completion: (AppIntentOutcome) -> Unit,
        action: (PlayerData) -> PlayerAction?,
    ) = runAppIntent(completion) { players ->
        players.intentTarget(playerId) { target ->
            val volume = action(target)
            when {
                // The built-in player has no volume of its own: the device buttons set it.
                volume == null || target.isLocal -> AppIntentOutcome.NOT_SUPPORTED
                mainDataSource.sendRemotePlayerAction(target, volume) -> AppIntentOutcome.DONE
                else -> AppIntentOutcome.FAILED
            }
        }
    }

    /** Makes [playerId] the selected player, so the app and the widgets follow it. */
    fun appIntentSelectSpeaker(playerId: String, completion: (AppIntentOutcome) -> Unit) =
        runAppIntent(completion) { players ->
            players.intentTarget(playerId) { target ->
                mainDataSource.selectPlayer(target.player)
                AppIntentOutcome.DONE
            }
        }

    /** Suggestions for the media picker: library playlists, then recently played. Null on a timeout. */
    fun appIntentSuggestedMedia(completion: (List<AppIntentMedia>?, AppIntentOutcome) -> Unit) =
        fetchIntentMedia(completion) {
            coroutineScope {
                val recent = async { mediaItemRepository.fetchRecentlyPlayedForIntents() }
                val playlists = async {
                    mediaItemRepository.fetchMediaItems(
                        Request.Playlist.listLibrary(limit = APP_INTENT_SUGGESTIONS_PER_SOURCE * 2),
                    ).getOrNull().orEmpty()
                }
                appIntentSuggestions(playlists.await(), recent.await())
            }
        }

    /** The playable items that match [query] on the server, like the search of CarPlay and Siri. */
    fun appIntentSearchMedia(query: String, completion: (List<AppIntentMedia>?, AppIntentOutcome) -> Unit) =
        fetchIntentMedia(completion) {
            searchLibraryItems(query, INTENT_SEARCH_TYPES).mapNotNull { it.toAppIntentMedia() }.distinctBy { it.uri }
        }

    /**
     * The items for [uris], to turn the ids of a saved Shortcut back into entities. Each entity keeps the id
     * that was asked for, and the found item only gives its display. Items that are gone are left out.
     */
    fun appIntentResolveMedia(uris: List<String>, completion: (List<AppIntentMedia>?, AppIntentOutcome) -> Unit) =
        fetchIntentMedia(completion) {
            resolveAppIntentMedia(uris) { uri ->
                mediaItemRepository.fetchMediaItem(Request.Library.itemByUri(uri)).getOrNull()
            }
        }

    private fun fetchIntentMedia(
        completion: (List<AppIntentMedia>?, AppIntentOutcome) -> Unit,
        fetch: suspend () -> List<AppIntentMedia>,
    ) {
        mainScope.launch {
            val (items, outcome) = if (serviceClient.sessionState.value.needsSignIn()) {
                null to AppIntentOutcome.NOT_SIGNED_IN
            } else {
                try {
                    withTimeoutOrNull(APP_INTENT_LOOKUP_TIMEOUT_MS) {
                        serviceClient.requestCommandRecovery()
                        serviceClient.isReadyForCommands.first { it }
                        withContext(Dispatchers.Default) { fetch() }
                    }?.let { it to AppIntentOutcome.DONE } ?: (null to AppIntentOutcome.TIMEOUT)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.w(e) { "App Intent media lookup failed" }
                    null to AppIntentOutcome.FAILED
                }
            }
            completion(items, outcome)
        }
    }

    private fun LiveActivityCommand.toPlayerAction(data: PlayerData): PlayerAction = when (this) {
        LiveActivityCommand.NEXT -> PlayerAction.Next
        LiveActivityCommand.PREVIOUS -> PlayerAction.Previous
        // Stop for content that cannot pause, like the main button of the player.
        LiveActivityCommand.TOGGLE_PLAYBACK ->
            if (data.player.isPlaying && !data.canPauseContent) PlayerAction.Stop else PlayerAction.TogglePlayPause
    }

    // MARK: - CarPlay Up Next

    /**
     * Subscribe to the Up Next rows of the local player: the current item, the chapters of a
     * current audiobook, then the next items, at most [limit] (`CPListTemplate.maximumItemCount`).
     * Replays on subscribe. Empty without a local player or a queue. Fires only when a row
     * changes, so a position tick does not rebuild the list.
     */
    fun observeCarPlayQueue(limit: Int, onChanged: (List<CarPlayQueueRow>) -> Unit): Cancellable {
        val job = mainScope.launch {
            mainDataSource.localPlayer
                .map { data ->
                    val currentId = data?.queueInfo?.currentItem?.id
                    // Only the window around the current item is loaded (`QueueWindow.system`).
                    data?.systemQueueRows().orEmpty()
                        .upNext(currentId, limit)
                        .mapNotNull { it.toCarPlayQueueRow(currentId) }
                }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .collect { onChanged(it) }
        }
        return Cancellable { job.cancel() }
    }

    /**
     * A tap on an Up Next row ([CarPlayQueueRow.key]): a queue item plays, a chapter seeks.
     * False when the row is gone (the queue changed after the list was drawn).
     */
    fun playCarPlayQueueRow(key: String): Boolean {
        val data = mainDataSource.localPlayer.value ?: return false
        val row = data.systemQueueRows().find { it.key == key } ?: return false
        mainDataSource.selectQueueRow(data, row)
        return true
    }

    // MARK: - Swift Helpers for Data Fetching
    //
    // Every fetcher returns a nullable list. `null` means the round trip
    // exceeded FETCH_TIMEOUT_MS — Swift renders a disconnected affordance.
    // An empty list means the server answered with nothing.

    private inline fun <T> launchFetch(
        label: String,
        crossinline completion: (List<T>?) -> Unit,
        crossinline fetch: suspend () -> List<T>,
    ) {
        val startMs = currentTimeMillis()
        log.i { "fetch[$label] start" }
        mainScope.launch {
            // Decode, mapping and post-processing run off main; [completion] stays on main for Swift.
            val items: List<T>? = withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                withContext(Dispatchers.Default) { fetch() }
            }
            val elapsed = currentTimeMillis() - startMs
            if (items == null) {
                log.i { "fetch[$label] timeout after ${elapsed}ms" }
            } else {
                log.i { "fetch[$label] returned ${items.size} items in ${elapsed}ms" }
            }
            completion(items)
        }
    }

    /** Stations of the optional `ai_radio` plugin. Empty until the user authors one. */
    fun fetchAiRadioStations(completion: (List<ServerAiRadioStation>?) -> Unit) {
        launchFetch("aiRadioStations", completion) {
            aiRadioRepository.stations().getOrNull() ?: emptyList()
        }
    }

    /**
     * Plays an AI Radio show on the local player through [dispatchLocal]: a CarPlay tap wants
     * audio out of the head unit, never mirrored to a house player. A show is a Radio item.
     *
     * Returns false when there is no local player to play it on, so Swift can say so instead
     * of pushing a Now Playing screen that never fills.
     */
    fun startAiRadioStation(stationId: String): Boolean =
        dispatchLocal(
            mediaUris = listOf(aiRadioStationUri(stationId)),
            option = QueueOption.REPLACE,
            endlessMixMode = false,
        )

    fun fetchRecommendations(completion: (List<AppMediaItem>?) -> Unit) {
        launchFetch("recommendations", completion) {
            mediaItemRepository.fetchRecommendationFolders().getOrNull()
                ?: emptyList()
        }
    }

    /** The home rows the app shows: filtered and ordered by the user's Discover config. */
    fun fetchRecommendationFolders(
        completion: (List<RecommendationFolder>?) -> Unit,
    ) {
        launchFetch("recommendationFolders", completion) {
            mediaItemRepository.fetchRecommendationFolders().getOrNull()
                ?.let { visibleHomeFolders(it, mainDataSource.userPreferences.discoverRows.value) }
                ?: emptyList()
        }
    }

    fun fetchPlaylists(completion: (List<AppMediaItem>?) -> Unit) {
        launchFetch("playlists", completion) {
            Request.Playlist.listLibrary().fetchAllPages { mediaItemRepository.fetchMediaItems(it).getOrNull() }
                ?: emptyList()
        }
    }

    fun fetchAlbums(completion: (List<AppMediaItem>?) -> Unit) {
        launchFetch("albums", completion) {
            Request.Album.listLibrary().fetchAllPages { mediaItemRepository.fetchMediaItems(it).getOrNull() }
                ?: emptyList()
        }
    }

    fun fetchArtists(completion: (List<AppMediaItem>?) -> Unit) {
        launchFetch("artists", completion) {
            Request.Artist.listLibrary().fetchAllPages { mediaItemRepository.fetchMediaItems(it).getOrNull() }
                ?: emptyList()
        }
    }

    fun fetchAudiobooks(completion: (List<AppMediaItem>?) -> Unit) {
        launchFetch("audiobooks", completion) {
            Request.Audiobook.listLibrary().fetchAllPages { mediaItemRepository.fetchMediaItems(it).getOrNull() }
                ?: emptyList()
        }
    }

    fun fetchTracks(completion: (List<AppMediaItem>?) -> Unit) {
        launchFetch("tracks", completion) {
            Request.Track.list().fetchAllPages { mediaItemRepository.fetchMediaItems(it).getOrNull() }
                ?: emptyList()
        }
    }

    fun fetchPodcasts(completion: (List<AppMediaItem>?) -> Unit) {
        launchFetch("podcasts", completion) {
            Request.Podcast.listLibrary().fetchAllPages { mediaItemRepository.fetchMediaItems(it).getOrNull() }
                ?: emptyList()
        }
    }

    fun fetchRadioStations(completion: (List<AppMediaItem>?) -> Unit) {
        launchFetch("radioStations", completion) {
            Request.RadioStation.listLibrary().fetchAllPages { mediaItemRepository.fetchMediaItems(it).getOrNull() }
                ?.filterNot { it.isAiRadioShow }
                ?: emptyList()
        }
    }

    fun search(query: String, completion: (List<AppMediaItem>?) -> Unit) {
        launchFetch("search:$query", completion) { searchLibraryItems(query) }
    }

    private suspend fun searchLibraryItems(
        query: String,
        mediaTypes: List<MediaType> = SEARCH_TYPES,
    ): List<AppMediaItem> {
        val result = mediaItemRepository.search(
            Request.Library.search(
                query = query,
                mediaTypes = mediaTypes,
                limit = 10,
                libraryOnly = false,
            ),
        ).getOrNull()
        return buildList {
            result ?: return@buildList
            addAll(result.artists)
            addAll(result.albums)
            addAll(result.tracks)
            addAll(result.playlists)
            addAll(result.podcasts)
            addAll(result.audiobooks)
            addAll(result.radios)
            addAll(result.genres)
        }
    }

    // MARK: - Drilldown fetchers (same nullable-on-timeout contract)

    fun fetchAlbumsByArtist(
        artist: Artist,
        completion: (List<AppMediaItem>?) -> Unit,
    ) {
        launchFetch("albumsByArtist:${artist.itemId}", completion) {
            mediaItemRepository.fetchMediaItems(
                Request.Artist.getAlbums(
                    itemId = artist.itemId,
                    providerInstanceIdOrDomain = artist.provider,
                ),
            ).getOrNull()
                ?.filterIsInstance<Album>()
                ?: emptyList()
        }
    }

    fun fetchTracksByAlbum(
        album: Album,
        completion: (List<AppMediaItem>?) -> Unit,
    ) {
        launchFetch("tracksByAlbum:${album.itemId}", completion) {
            mediaItemRepository.fetchAllMediaItems(
                Request.Album.getTracks(
                    itemId = album.itemId,
                    providerInstanceIdOrDomain = album.provider,
                ),
            )
                ?.filterIsInstance<Track>()
                ?: emptyList()
        }
    }

    fun fetchTracksByPlaylist(
        playlist: Playlist,
        completion: (List<AppMediaItem>?) -> Unit,
    ) {
        launchFetch("tracksByPlaylist:${playlist.itemId}", completion) {
            mediaItemRepository.fetchAllMediaItems(
                Request.Playlist.getTracks(
                    itemId = playlist.itemId,
                    providerInstanceIdOrDomain = playlist.provider,
                    forceRefresh = null,
                ),
            )
                // A playlist also holds radio stations, podcast episodes and audiobooks.
                ?.filter { it is PlayableItem }
                ?: emptyList()
        }
    }

    fun fetchEpisodesByPodcast(
        podcast: Podcast,
        completion: (List<AppMediaItem>?) -> Unit,
    ) {
        launchFetch("episodesByPodcast:${podcast.itemId}", completion) {
            mediaItemRepository.fetchAllMediaItems(
                Request.Podcast.getEpisodes(
                    itemId = podcast.itemId,
                    providerInstanceIdOrDomain = podcast.provider,
                ),
            )
                ?.filterIsInstance<PodcastEpisode>()
                ?.clientSorted(
                    SortConfig.defaultFor(SubItemContext.PODCAST_EPISODES),
                    SubItemContext.PODCAST_EPISODES,
                )
                ?: emptyList()
        }
    }

    // MARK: - Playback

    /**
     * Play, replace, or append [item] on the iOS local Sendspin player —
     * never the group it may be synced to. When the local player is currently
     * a sync-group child we always detach first, regardless of [option]:
     * being in CarPlay means the user wants audio out of the phone they're
     * holding, and there's no plausible scenario where they want the same
     * audio mirrored to another player as well.
     *
     * Returns false on no-local-player or no-URI; callers use this to skip
     * Siri donation and respond with `.failure`.
     */
    fun playOnLocalPlayer(item: AppMediaItem, option: QueueOption): Boolean =
        dispatchLocal(item, option, endlessMixMode = false)

    private fun dispatchLocal(
        item: AppMediaItem,
        option: QueueOption,
        endlessMixMode: Boolean,
        shuffle: Boolean = false,
    ): Boolean {
        return dispatchLocal(
            mediaUris = listOfNotNull(item.mediaUri),
            option = option,
            endlessMixMode = endlessMixMode,
            shuffle = shuffle,
        )
    }

    private fun dispatchLocal(
        mediaUris: List<String>,
        option: QueueOption,
        endlessMixMode: Boolean,
        startItem: String? = null,
        shuffle: Boolean = false,
    ): Boolean {
        val player = mainDataSource.localPlayer.value?.player
        val plan = planLocalPlayerDispatch(
            localPlayerId = player?.id,
            localPlayerSyncedTo = player?.syncedTo,
            mediaUris = mediaUris,
            option = option,
            endlessMixMode = endlessMixMode,
            startItem = startItem,
            shuffle = shuffle,
        ) ?: return false
        plan.detachFrom?.let { syncedToId ->
            log.i { "dispatchLocal($option, endlessMix=$endlessMixMode): detaching ${plan.playerId} from $syncedToId" }
        }
        mainScope.launch {
            executeLocalPlayerDispatch(serviceClient, playDispatcher, plan) { label, error ->
                log.w(error) { "$label RPC failed: ${error.message}" }
            }
        }
        return true
    }

    // MARK: - Configurable Car actions (shared with Android Auto via SettingsRepository)

    /**
     * The ordered, CarPlay-supported bulk-action names (DefaultClickAction.name) configured for
     * [item]'s browsable kind. Empty when the item isn't a browsable container. Swift maps each
     * name to a localized title (CarPlayStrings.bulkActionTitle) and dispatches via [playCarAction].
     */
    fun carBulkActionNames(item: AppMediaItem): List<String> {
        val kind = item.mediaType.toItemKind() ?: return emptyList()
        return settingsRepository.carBrowsableBulkActions.value
            .carBulkActions(kind, CarPlatform.CARPLAY)
            .map { it.name }
    }

    /** Dispatch a named [DefaultClickOption] (a bulk button) onto [item]. False if invalid/no-op. */
    fun playCarAction(item: AppMediaItem, actionName: String): Boolean {
        val action = runCatching { DefaultClickOption.valueOf(actionName) }.getOrNull() ?: return false
        val dispatch = action.toCarDispatch()
        return dispatchLocal(item, dispatch.option, dispatch.endlessMixMode, dispatch.shuffle)
    }

    /**
     * Dispatch the per-kind tap action configured for [item] (a plain item tap). Returns the
     * dispatched DefaultClickAction.name so Swift can decide whether to push Now Playing, or null
     * on failure / no playable URI.
     */
    fun playCarDefaultTap(item: AppMediaItem, parent: AppMediaItem?): String? {
        val action = item.mediaType.toItemKind()
            ?.let { settingsRepository.carPlayableClickActions.value.carTapAction(it) }
            ?: DefaultClickOption.PLAY_NOW
        val dispatch = planCarItemDispatch(
            action = action,
            itemUri = item.mediaUri,
            itemId = item.itemId,
            parentUri = parent?.mediaUri,
        ) ?: return null
        return if (
            dispatchLocal(
                mediaUris = dispatch.mediaUris,
                option = dispatch.option,
                endlessMixMode = dispatch.endlessMixMode,
                startItem = dispatch.startItem,
                shuffle = dispatch.shuffle,
            )
        ) {
            action.name
        } else {
            null
        }
    }

    /**
     * The ordered, enabled CarPlay browse-grid categories from the user's Car Tabs setting.
     * Returns LibraryCategory.name strings (e.g. "ARTISTS", "ALBUMS") so Swift can map each
     * to its fetcher and icon. Falls back to the car-supported set when no config is stored.
     * Tracks and Genres are excluded because they are not car tabs.
     *
     * AI_RADIO is dropped while its plugin is absent or the user lacks its scope, so the grid
     * never offers a category whose every tap would fail.
     */
    fun carBrowseCategories(): List<String> = visibleCategories(
        reconcileCarTabs(settingsRepository.carTabsConfig.value),
        mainDataSource.aiRadioAvailable.value,
    ).filter { (_, enabled) -> enabled }.map { (category, _) -> category.name }

    // MARK: - Library Actions (Siri)

    /**
     * Set the favorite flag on an [AppMediaItem]. Drives `INMediaAffinityIntent`
     * mapping from Swift: `like` ⇒ `favorite = true`, `dislike` ⇒ `favorite = false`.
     * From server 2.11 ([MainDataSource.dislikeSupported]) a dislike is recorded as one;
     * an older server has no dislike, so there it removes an existing favorite. Writes
     * go through [MainDataSource.setFavorite], so the now-playing heart follows at once.
     * A like and a dislike need a URI ([AppMediaItem.mediaUri]); removal works by
     * id+mediaType.
     *
     * Returns `true` synchronously when the request was dispatched, `false` when
     * the user's role lacks `library.write` or we couldn't form a valid request
     * (a like or dislike for an item with no URI). Network outcome is fire-and-forget —
     * Swift uses the synchronous return to avoid lying to Siri about success.
     */
    fun setFavorite(item: AppMediaItem, favorite: Boolean): Boolean {
        if (!mainDataSource.grantedScopes.value.canEditLibrary) return false
        val state = when {
            favorite -> true
            mainDataSource.dislikeSupported.value -> false
            else -> null
        }
        if (state != null && item.mediaUri == null) return false
        mainDataSource.setFavorite(item, state)
        return true
    }
}
