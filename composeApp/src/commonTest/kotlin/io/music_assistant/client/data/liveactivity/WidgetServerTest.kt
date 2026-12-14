package io.music_assistant.client.data.liveactivity

import io.music_assistant.client.api.ConnectionInfo
import io.music_assistant.client.data.model.server.ServerInfo
import io.music_assistant.client.data.model.server.User
import io.music_assistant.client.utils.AuthProcessState
import io.music_assistant.client.utils.ConnectionData
import io.music_assistant.client.utils.SessionState
import io.music_assistant.client.webrtc.model.RemoteId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class WidgetServerTest {
    @Test
    fun aDirectSessionGivesTheAddressWithItsBasePathAndTheToken() {
        val state = direct(CONNECTION.copy(basePath = "ma/"), signedIn())
        assertEquals(
            WidgetServerUpdate(WidgetServer("http://192.168.1.10:8095/ma", "token-1", "server-1")),
            widgetServerOf(state),
        )
    }

    @Test
    fun aRemoteSessionAndEverySignOutTakeTheTokenAway() {
        val gone = WidgetServerUpdate(null)
        assertEquals(gone, widgetServerOf(SessionState.Connected.WebRTC(REMOTE_ID, signedIn())))
        assertEquals(gone, widgetServerOf(direct(CONNECTION, awaiting(AuthProcessState.LoggedOut))))
        assertEquals(gone, widgetServerOf(SessionState.Disconnected.ByUser))
        assertEquals(gone, widgetServerOf(SessionState.Disconnected.NoServerData))
    }

    @Test
    fun aSuspendedOrReconnectingAppKeepsTheServerOfTheWidget() {
        assertNull(widgetServerOf(SessionState.Disconnected.Backgrounded))
        assertNull(widgetServerOf(SessionState.Connecting))
        assertNull(widgetServerOf(direct(CONNECTION, ConnectionData())))
    }

    @Test
    fun aConnectionToAnotherServerTakesTheOldOneAwayBeforeTheSignIn() {
        // The app never says "signed out" here: the old server keeps its token for a later switch back.
        assertEquals(
            WidgetServerUpdate(null, unlessServerId = "server-1"),
            widgetServerOf(direct(CONNECTION, awaiting(AuthProcessState.NotStarted))),
        )
    }

    @Test
    fun theTokenIsNotInTheText() {
        assertFalse(WidgetServer("http://host", "secret", "server-1").toString().contains("secret"))
    }

    private fun direct(info: ConnectionInfo, data: ConnectionData) = SessionState.Connected.Direct(info, data)

    private fun signedIn() = ConnectionData(serverInfo = SERVER_INFO, user = User(username = "user"), token = "token-1")

    private fun awaiting(auth: AuthProcessState) = ConnectionData(serverInfo = SERVER_INFO, authProcessState = auth)

    private companion object {
        val CONNECTION = ConnectionInfo(host = "192.168.1.10", port = 8095, isTls = false)
        val SERVER_INFO = ServerInfo(serverId = "server-1")
        val REMOTE_ID = RemoteId("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
    }
}
