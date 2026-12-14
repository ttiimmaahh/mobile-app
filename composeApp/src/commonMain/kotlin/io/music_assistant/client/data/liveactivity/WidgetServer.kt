package io.music_assistant.client.data.liveactivity

import io.music_assistant.client.api.ConnectionInfo
import io.music_assistant.client.data.intents.needsSignIn
import io.music_assistant.client.utils.SessionState
import io.music_assistant.client.watchlink.WatchLinkState
import io.music_assistant.client.watchlink.linkStateOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

/**
 * The server that the iOS widget asks by itself while the app is suspended. A widget has no WebRTC,
 * so [server] is null for a remote session, and after a sign-out: the widget then forgets the token.
 *
 * [unlessServerId] is set while the app is connected to that server and has not signed in yet. The
 * widget then forgets every other server, because the user left it, and keeps this one.
 */
data class WidgetServerUpdate(val server: WidgetServer?, val unlessServerId: String? = null)

/** [webUrl] is the origin with the base path and without a slash at its end. */
data class WidgetServer(val webUrl: String, val token: String, val serverId: String) {
    /** Without the token, so that a log cannot leak it. */
    override fun toString(): String = "WidgetServer(webUrl=$webUrl, serverId=$serverId)"
}

/** The same rules as the watch link ([linkStateOf]): a reconnect or an error keeps the last value. */
internal fun widgetServerFlow(sessionState: Flow<SessionState>): Flow<WidgetServerUpdate> =
    sessionState.map(::widgetServerOf).filterNotNull().distinctUntilChanged()

/** Null when the session state says nothing new about the server. */
internal fun widgetServerOf(state: SessionState): WidgetServerUpdate? {
    if (state.needsSignIn()) return WidgetServerUpdate(null)
    return when (val link = linkStateOf(state)) {
        is WatchLinkState.Configured -> WidgetServerUpdate(
            WidgetServer(
                webUrl = ConnectionInfo(link.host, link.port, link.isTls, link.basePath).webUrl,
                token = link.token,
                serverId = link.serverId,
            ),
        )

        WatchLinkState.RemoteOnly, WatchLinkState.SignedOut -> WidgetServerUpdate(null)
        null -> (state as? SessionState.Connected)?.serverInfo?.serverId
            ?.let { WidgetServerUpdate(null, unlessServerId = it) }
    }
}
