package io.music_assistant.client.data.liveactivity

import io.music_assistant.client.data.model.client.MediaType
import io.music_assistant.client.data.model.client.testRadio
import io.music_assistant.client.ui.compose.common.action.PlayerAction
import io.music_assistant.client.utils.SessionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetPlayerActionTest {
    private fun radio(playing: Boolean) = remote(
        playing = playing,
        item = testRadio(),
        media = media("Song", "Band").copy(mediaType = MediaType.RADIO),
    )

    @Test
    fun playOnAPlayingPlayerSendsNothing() {
        assertNull(widgetPlayerAction(remote(playing = true), WidgetCommand.PLAY))
    }

    @Test
    fun playOnAPausedPlayerPlays() {
        assertEquals(PlayerAction.Play, widgetPlayerAction(remote(playing = false), WidgetCommand.PLAY))
    }

    @Test
    fun pauseOnAPausedPlayerSendsNothing() {
        assertNull(widgetPlayerAction(remote(playing = false), WidgetCommand.PAUSE))
    }

    @Test
    fun pauseOnAPlayingPlayerPauses() {
        assertEquals(PlayerAction.Pause, widgetPlayerAction(remote(playing = true), WidgetCommand.PAUSE))
    }

    @Test
    fun pauseOfContentThatCannotPauseStops() {
        assertEquals(PlayerAction.Stop, widgetPlayerAction(radio(playing = true), WidgetCommand.PAUSE))
    }

    @Test
    fun stopOnlyStopsAPlayingPlayer() {
        assertEquals(PlayerAction.Stop, widgetPlayerAction(radio(playing = true), WidgetCommand.STOP))
        assertNull(widgetPlayerAction(radio(playing = false), WidgetCommand.STOP))
    }

    @Test
    fun skipsAlwaysGoOut() {
        assertEquals(PlayerAction.Next, widgetPlayerAction(remote(playing = false), WidgetCommand.NEXT))
        assertEquals(PlayerAction.Previous, widgetPlayerAction(remote(playing = true), WidgetCommand.PREVIOUS))
    }
}

class WidgetSignOutTest {
    @Test
    fun onlyUserIntentStatesAreSignedOut() {
        assertTrue(SessionState.Disconnected.ByUser.isSignedOut())
        assertTrue(SessionState.Disconnected.NoServerData.isSignedOut())
        assertFalse(SessionState.Disconnected.Initial.isSignedOut())
        assertFalse(SessionState.Disconnected.Backgrounded.isSignedOut())
    }

    @Test
    fun signOutConfirmsAnAbsenceThatAnOrdinaryDisconnectDoesNot() {
        assertTrue(widgetAbsenceConfirmed(hasContent = false, isReady = false, isSignedOut = true))
        assertFalse(widgetAbsenceConfirmed(hasContent = false, isReady = false, isSignedOut = false))
        assertTrue(widgetAbsenceConfirmed(hasContent = false, isReady = true, isSignedOut = false))
    }
}
