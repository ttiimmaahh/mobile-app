package io.music_assistant.client.data.intents

import io.music_assistant.client.api.ConnectionInfo
import io.music_assistant.client.data.model.client.MediaType
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.PlayerDataFixtures
import io.music_assistant.client.data.model.client.PlayerType
import io.music_assistant.client.data.model.client.QueueOption
import io.music_assistant.client.data.model.client.testAlbum
import io.music_assistant.client.data.model.client.testGenre
import io.music_assistant.client.data.model.client.testPlaylist
import io.music_assistant.client.data.model.client.testPodcastEpisode
import io.music_assistant.client.data.model.client.testTrack
import io.music_assistant.client.data.model.server.PlayMediaSupport
import io.music_assistant.client.data.model.server.ServerInfo
import io.music_assistant.client.ui.compose.common.action.PlayerAction
import io.music_assistant.client.utils.AuthProcessState
import io.music_assistant.client.utils.ConnectionData
import io.music_assistant.client.utils.SavedToken
import io.music_assistant.client.utils.SessionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun speaker(
    id: String,
    name: String = id,
    available: Boolean = true,
    type: PlayerType = PlayerType.PLAYER,
    local: Boolean = false,
    volume: Float? = 50f,
    canSetVolume: Boolean = true,
    bound: Boolean = false,
): PlayerData {
    val base = PlayerDataFixtures.playerData(name = name, playerType = type)
    return base.copy(
        player = base.player.copy(
            id = id,
            name = name,
            isAvailable = available,
            volumeLevel = volume,
            canSetVolume = canSetVolume,
        ),
        isLocal = local,
        childrenBinds = if (bound) listOf(PlayerDataFixtures.bind().copy(isBound = true)) else emptyList(),
    )
}

class AppIntentSpeakersTest {
    @Test
    fun listsReachablePlayersWithTheirKindAndKeepsThePhoneAsThisDevice() {
        val players = listOf(
            speaker("phone", "My iPhone", local = true),
            speaker("kitchen", "Kitchen"),
            speaker("all", "Everywhere", type = PlayerType.GROUP),
            speaker("pair", "Desk", type = PlayerType.STEREO_PAIR),
        )
        assertEquals(
            listOf(
                AppIntentSpeaker("phone", "My iPhone", AppIntentSpeakerKind.THIS_DEVICE),
                AppIntentSpeaker("kitchen", "Kitchen", AppIntentSpeakerKind.SPEAKER),
                AppIntentSpeaker("all", "Everywhere", AppIntentSpeakerKind.GROUP),
                AppIntentSpeaker("pair", "Desk", AppIntentSpeakerKind.STEREO_PAIR),
            ),
            players.toAppIntentSpeakers(),
        )
    }

    @Test
    fun leavesOutAnUnreachablePlayerBecauseTheServerDropsItsCommands() {
        val players = listOf(speaker("on"), speaker("off", available = false))
        assertEquals(listOf("on"), players.toAppIntentSpeakers().map { it.id })
    }
}

class AppIntentTargetTest {
    private val players = listOf(speaker("a"), speaker("b"), speaker("gone", available = false))

    @Test
    fun noSpeakerNamedUsesTheChoiceOfTheUser() {
        assertEquals("b", (players.resolveAppIntentTarget(null, "b") as AppIntentTarget.Found).data.playerId)
    }

    @Test
    fun theChoiceJustMadeWinsEvenIfItIsNotTheFirstPlayer() {
        // Switch Speaker writes the choice synchronously; the next intent must read it, not the old one.
        assertEquals("b", (players.resolveAppIntentTarget(null, "b") as AppIntentTarget.Found).data.playerId)
        assertEquals("a", (players.resolveAppIntentTarget(null, "a") as AppIntentTarget.Found).data.playerId)
    }

    @Test
    fun noChoiceFallsBackToTheFirstListedPlayerLikeTheApp() {
        assertEquals("a", (players.resolveAppIntentTarget(null, null) as AppIntentTarget.Found).data.playerId)
        assertEquals("a", (players.resolveAppIntentTarget(null, "not-listed") as AppIntentTarget.Found).data.playerId)
    }

    @Test
    fun aNamedSpeakerWinsOverTheChoice() {
        assertEquals("a", (players.resolveAppIntentTarget("a", "b") as AppIntentTarget.Found).data.playerId)
    }

    @Test
    fun noPlayersAtAllIsNoSpeaker() {
        assertEquals(
            AppIntentTarget.Missing(AppIntentOutcome.NO_SPEAKER),
            emptyList<PlayerData>().resolveAppIntentTarget(null, "a"),
        )
    }

    @Test
    fun anUnknownOrUnreachableNamedSpeakerIsUnavailable() {
        val missing = AppIntentTarget.Missing(AppIntentOutcome.SPEAKER_UNAVAILABLE)
        assertEquals(missing, players.resolveAppIntentTarget("nope", "a"))
        assertEquals(missing, players.resolveAppIntentTarget("gone", "a"))
    }
}

class AppIntentPlayTargetTest {
    private fun member(syncedTo: String? = null, activeGroup: String? = null): PlayerData {
        val base = speaker("kitchen")
        return base.copy(
            player = base.player.copy(syncedTo = syncedTo, activeGroup = activeGroup, queueId = "leader-queue"),
        )
    }

    private val standalone = speaker("solo")

    @Test
    fun aNamedMemberGetsItsOwnPlayerIdSoTheServerAppliesItsGroupRules() {
        assertEquals("kitchen", appIntentPlayTarget(member(syncedTo = "leader"), speakerNamed = true))
    }

    @Test
    fun aNamedStandalonePlayerAlsoGetsItsPlayerId() {
        assertEquals("solo", appIntentPlayTarget(standalone, speakerNamed = true))
    }

    @Test
    fun theDefaultSpeakerThatIsAMemberGetsItsPlayerIdNotTheLeadersQueue() {
        assertEquals("kitchen", appIntentPlayTarget(member(syncedTo = "leader"), speakerNamed = false))
        assertEquals("kitchen", appIntentPlayTarget(member(activeGroup = "group"), speakerNamed = false))
    }

    @Test
    fun theDefaultSpeakerThatLeadsOrStandsAloneUsesItsQueueLikeTheApp() {
        assertEquals(standalone.queueOrPlayerId, appIntentPlayTarget(standalone, speakerNamed = false))
    }
}

class AppIntentResolveMediaTest {
    @Test
    fun theEntityKeepsTheRequestedIdWhenTheServerAnswersAnotherUri() = runTest {
        val found = testTrack().copy(uri = "library://track/7", name = "Song")
        val result = resolveAppIntentMedia(listOf("spotify://track/abc")) { found }
        assertEquals(listOf("spotify://track/abc"), result.map { it.uri })
        assertEquals("Song", result.single().name)
    }

    @Test
    fun repeatedIdsAreLookedUpOnceAndTheOrderStays() = runTest {
        val asked = mutableListOf<String>()
        val result = resolveAppIntentMedia(listOf("u2", "u1", "u2", "u3")) { uri ->
            asked += uri
            testTrack().copy(uri = uri, name = uri)
        }
        assertEquals(listOf("u2", "u1", "u3"), asked)
        assertEquals(listOf("u2", "u1", "u3"), result.map { it.uri })
    }

    @Test
    fun anIdThatFindsNothingOrNothingPlayableIsLeftOut() = runTest {
        val result = resolveAppIntentMedia(listOf("gone", "ok", "dead")) { uri ->
            when (uri) {
                "ok" -> testTrack()
                "dead" -> testTrack(isPlayable = false)
                else -> null
            }
        }
        assertEquals(listOf("ok"), result.map { it.uri })
    }

    @Test
    fun atMostThreeLookupsRunTogether() = runTest {
        var running = 0
        var peak = 0
        resolveAppIntentMedia((1..10).map { "u$it" }) { uri ->
            running++
            peak = maxOf(peak, running)
            delay(10)
            running--
            testTrack().copy(uri = uri)
        }
        assertEquals(3, peak)
    }
}

class NeedsSignInTest {
    /** A connected session whose login is at [auth]; null auth is a session that has no server info yet. */
    private fun connected(auth: AuthProcessState?) = SessionState.Connected.Direct(
        connectionInfo = ConnectionInfo(host = "h", port = 8095, isTls = false),
        connectionData = ConnectionData(
            serverInfo = auth?.let { ServerInfo(serverId = "test", schemaVersion = 100) },
            authProcessState = auth ?: AuthProcessState.NotStarted,
        ),
    )

    @Test
    fun theSignedOutAndNoServerStatesNeedSignIn() {
        assertTrue(SessionState.Disconnected.ByUser.needsSignIn())
        assertTrue(SessionState.Disconnected.NoServerData.needsSignIn())
    }

    @Test
    fun aSessionThatWaitsForALoginThatTheUserEndedNeedsSignIn() {
        assertTrue(connected(AuthProcessState.LoggedOut).needsSignIn())
    }

    @Test
    fun aRefusedLoginNeedsSignInButAFailureThatKeepsTheTokenDoesNot() {
        assertTrue(connected(AuthProcessState.Failed("refused", SavedToken.CLEAR)).needsSignIn())
        assertFalse(connected(AuthProcessState.Failed("network", SavedToken.KEEP_AND_RETRY)).needsSignIn())
    }

    @Test
    fun statesThatWillRecoverDoNotNeedSignIn() {
        assertFalse(SessionState.Disconnected.Initial.needsSignIn())
        assertFalse(SessionState.Disconnected.Backgrounded.needsSignIn())
        assertFalse(SessionState.Connecting.needsSignIn())
        assertFalse(connected(AuthProcessState.InProgress).needsSignIn())
        assertFalse(connected(AuthProcessState.NotStarted).needsSignIn())
        assertFalse(connected(null).needsSignIn())
    }
}

class AppIntentVolumeTest {
    @Test
    fun setClampsToZeroAndOneHundred() {
        val p = speaker("a")
        assertEquals(PlayerAction.VolumeSet(100.0), appIntentVolumeSet(p, 250))
        assertEquals(PlayerAction.VolumeSet(0.0), appIntentVolumeSet(p, -5))
        assertEquals(PlayerAction.VolumeSet(35.0), appIntentVolumeSet(p, 35))
    }

    @Test
    fun aGroupWithBoundChildrenTakesTheGroupCommandLikeTheSlider() {
        assertEquals(PlayerAction.GroupVolumeSet(40.0), appIntentVolumeSet(speaker("g", bound = true), 40))
    }

    private fun step(volume: Float, up: Boolean, step: Int = 10) =
        appIntentVolumeStep(speaker("a", volume = volume), up = up, step = step)

    @Test
    fun stepGoesUpAndDownFromTheCurrentLevelAndStaysInRange() {
        assertEquals(PlayerAction.VolumeSet(60.0), step(50f, up = true))
        assertEquals(PlayerAction.VolumeSet(40.0), step(50f, up = false))
        assertEquals(PlayerAction.VolumeSet(100.0), step(95f, up = true))
        assertEquals(PlayerAction.VolumeSet(0.0), step(4f, up = false))
    }

    @Test
    fun aNegativeStepNeverReversesTheDirection() {
        assertEquals(PlayerAction.VolumeSet(50.0), step(50f, up = true, step = -20))
    }

    @Test
    fun aPlayerWithoutVolumeControlGetsNothing() {
        assertNull(appIntentVolumeSet(speaker("a", canSetVolume = false), 30))
        assertNull(appIntentVolumeStep(speaker("a", volume = null), up = true, step = 10))
    }
}

class AppIntentPlayRequestTest {
    private val playlist = "library://playlist/1"

    private fun request(
        choice: AppIntentPlayChoice,
        uri: String = playlist,
        support: PlayMediaSupport = PlayMediaSupport.ALL,
    ) = appIntentPlayRequest("q", uri, choice, support)

    @Test
    fun playNowReplacesTheQueueLikeTheDefaultOfTheApp() {
        assertEquals(QueueOption.REPLACE, request(AppIntentPlayChoice.PLAY_NOW).option)
        assertEquals(false, request(AppIntentPlayChoice.PLAY_NOW).shuffle)
    }

    @Test
    fun nextAndAddMapToTheirQueueOptions() {
        assertEquals(QueueOption.NEXT, request(AppIntentPlayChoice.PLAY_NEXT).option)
        assertEquals(QueueOption.ADD, request(AppIntentPlayChoice.ADD_TO_QUEUE).option)
    }

    @Test
    fun shuffleReplacesWithTheFlagForAContainer() {
        val r = request(AppIntentPlayChoice.SHUFFLE)
        assertEquals(QueueOption.REPLACE, r.option)
        assertTrue(r.shuffle)
        assertEquals(listOf(playlist), r.media)
        assertEquals("q", r.queueOrPlayerId)
    }

    @Test
    fun shuffleFallsBackToPlainPlayOnAServerWithoutTheFlag() {
        val r = request(AppIntentPlayChoice.SHUFFLE, support = PlayMediaSupport.NONE)
        assertEquals(QueueOption.REPLACE, r.option)
        assertEquals(false, r.shuffle)
    }

    @Test
    fun shuffleFallsBackForItemsThatAreNotShuffledInTheApp() {
        assertEquals(false, request(AppIntentPlayChoice.SHUFFLE, "spotify://track/9").shuffle)
        assertEquals(false, request(AppIntentPlayChoice.SHUFFLE, "library://podcast/9").shuffle)
        assertEquals(false, request(AppIntentPlayChoice.SHUFFLE, "library://audiobook/9").shuffle)
        assertTrue(request(AppIntentPlayChoice.SHUFFLE, "spotify://album/9").shuffle)
    }

    @Test
    fun audiobookRequestsAreRecognisedSoTheDispatcherResetsRepeat() {
        assertTrue(request(AppIntentPlayChoice.PLAY_NOW, "library://audiobook/9").playsAudiobook)
    }

    @Test
    fun mediaTypeComesFromTheUri() {
        assertEquals(MediaType.PLAYLIST, appIntentMediaType(playlist))
        assertNull(appIntentMediaType("nonsense"))
    }

    @Test
    fun theChoicesMatchTheCasesOfTheSwiftPlayModeEnum() {
        // PlayModeEnum (Swift) maps its cases to these by a switch; a new choice here needs a Swift case.
        assertEquals(
            listOf("PLAY_NOW", "PLAY_NEXT", "ADD_TO_QUEUE", "SHUFFLE"),
            AppIntentPlayChoice.entries.map { it.name },
        )
    }
}

class AppIntentMediaTest {
    @Test
    fun anItemBecomesAnEntityWithUriNameSubtitleAndKind() {
        val track = testTrack().copy(uri = "spotify://track/1", name = "Song")
        assertEquals(
            AppIntentMedia("spotify://track/1", "Song", null, AppIntentMediaKind.TRACK),
            track.toAppIntentMedia(),
        )
        assertEquals(AppIntentMediaKind.ALBUM, testAlbum().copy(uri = "library://album/1").toAppIntentMedia()?.kind)
    }

    @Test
    fun aPlaylistSubtitleIsItsOwner() {
        val playlist = testPlaylist().copy(uri = "library://playlist/1", owner = "Tim")
        assertEquals("Tim", playlist.toAppIntentMedia()?.subtitle)
        assertNull(playlist.copy(owner = " ").toAppIntentMedia()?.subtitle)
    }

    @Test
    fun anItemWithoutUriOrThatDoesNotPlayIsNoEntity() {
        assertNull(testTrack().toAppIntentMedia())
        assertNull(testTrack(isPlayable = false).copy(uri = "spotify://track/1").toAppIntentMedia())
    }

    @Test
    fun suggestionsListPlaylistsFirstBoundedPerSourceWithoutRepeats() {
        val recent = (1..15).map { testTrack().copy(uri = "library://track/$it") }
        val lists = (5..30).map { testPlaylist().copy(uri = "library://playlist/$it") } +
            testTrack().copy(uri = "library://track/1")
        val suggestions = appIntentSuggestions(lists, recent)
        assertEquals(20, suggestions.size)
        assertEquals(suggestions.map { it.uri }.distinct(), suggestions.map { it.uri })
        assertEquals(AppIntentMediaKind.PLAYLIST, suggestions.first().kind)
        assertEquals(10, suggestions.count { it.kind == AppIntentMediaKind.PLAYLIST })
        assertEquals("library://track/1", suggestions[10].uri)
    }

    @Test
    fun aRecentItemThatIsAlsoAPlaylistRowAppearsOnce() {
        val shared = testPlaylist().copy(uri = "library://playlist/1")
        val uris = appIntentSuggestions(listOf(shared), listOf(shared)).map { it.uri }
        assertEquals(listOf("library://playlist/1"), uris)
    }

    @Test
    fun noRecentItemsLeavesJustThePlaylists() {
        val lists = listOf(testPlaylist().copy(uri = "library://playlist/1"))
        assertEquals(listOf("library://playlist/1"), appIntentSuggestions(lists, emptyList()).map { it.uri })
    }

    @Test
    fun genresAndEpisodesAreNotSuggested() {
        val recent = listOf(
            testGenre().copy(uri = "library://genre/1"),
            testPodcastEpisode().copy(uri = "library://podcast_episode/1"),
            testAlbum().copy(uri = "library://album/1"),
        )
        assertEquals(listOf("library://album/1"), appIntentSuggestions(emptyList(), recent).map { it.uri })
    }
}
