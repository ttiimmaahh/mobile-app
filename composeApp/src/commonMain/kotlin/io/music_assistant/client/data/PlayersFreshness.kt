package io.music_assistant.client.data

import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.ui.compose.common.DataState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * Whether the published player list was built from answers that the server gave in the current
 * session. After a reconnect `MainDataSource` publishes the cached players as `Data` at once and
 * fetches them again, so `Data` alone does not tell "fresh" from "cached". A reader that must act
 * on the real state (a widget button, an App Intent) waits for [fresh].
 *
 * The steps: [invalidate] when the session changes, [markFetched] with the epoch that the fetch
 * started in when `players/all` and the queues answered, and [published] when the list builder
 * has published a list from inputs that included that mark. Only then is [fresh] true.
 */
internal class PlayersFreshness {
    private val epoch = MutableStateFlow(0)
    private val _fetched = MutableStateFlow(false)
    private val _fresh = MutableStateFlow(false)

    /** True after the fetch of the current session answered. An input of the list builder. */
    val fetched: StateFlow<Boolean> = _fetched

    /** True once the published list includes the answers of the current session. */
    val fresh: StateFlow<Boolean> = _fresh

    /** The epoch of the current session. A fetch takes it when it starts, and passes it to [markFetched]. */
    val currentEpoch: Int get() = epoch.value

    /** A new session state: whatever is published is cached until the next fetch answers. */
    fun invalidate() {
        epoch.update { it + 1 }
        _fetched.value = false
        _fresh.value = false
    }

    /** The fetch that started in [fetchEpoch] answered. A fetch of an older session is ignored. */
    fun markFetched(fetchEpoch: Int) {
        if (fetchEpoch == epoch.value) _fetched.value = true
    }

    /**
     * The list builder published a list. [inputFetched] is the value of [fetched] that the inputs
     * of that list carried, [fromServerData] says the list came from `Data` and not `Stale`.
     */
    fun published(inputFetched: Boolean, fromServerData: Boolean) {
        if (inputFetched && fromServerData && _fetched.value) _fresh.value = true
    }
}

/**
 * The player list once the session is ready to take commands and the list is fresh
 * ([PlayersFreshness.fresh]). If both already hold, this returns at once. The caller bounds the wait.
 */
internal suspend fun awaitFreshPlayerList(
    ready: Flow<Boolean>,
    fresh: Flow<Boolean>,
    players: Flow<DataState<List<PlayerData>>>,
): List<PlayerData> =
    combine(ready, fresh, players) { isReady, isFresh, state ->
        if (isReady && isFresh) (state as? DataState.Data)?.data else null
    }.filterNotNull().first()
