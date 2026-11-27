package io.music_assistant.client.data

import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.PlayerDataFixtures
import io.music_assistant.client.ui.compose.common.DataState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PlayersFreshnessTest {
    private val cached = listOf(PlayerDataFixtures.playerData(name = "Cached"))
    private val fresh = listOf(PlayerDataFixtures.playerData(name = "Fresh"))

    private fun players(list: List<PlayerData>) = MutableStateFlow<DataState<List<PlayerData>>>(DataState.Data(list))

    @Test
    fun cachedDataAfterAReconnectIsNotReturnedUntilTheFreshListIsPublished() = runTest {
        val freshness = PlayersFreshness()
        val ready = MutableStateFlow(true)
        val list = players(cached)
        val result = async { awaitFreshPlayerList(ready, freshness.fresh, list) }
        advanceUntilIdle()
        assertFalse(result.isCompleted, "cached Data must not count")

        freshness.markFetched(freshness.currentEpoch)
        advanceUntilIdle()
        assertFalse(result.isCompleted, "the answer alone is not enough: the list must be rebuilt from it")

        list.value = DataState.Data(fresh)
        freshness.published(inputFetched = true, fromServerData = true)
        advanceUntilIdle()
        assertEquals("Fresh", result.await().single().player.name)
    }

    @Test
    fun anAlreadyFreshListReturnsWithoutWaiting() = runTest {
        val freshness = PlayersFreshness()
        freshness.markFetched(freshness.currentEpoch)
        freshness.published(inputFetched = true, fromServerData = true)
        val result = async { awaitFreshPlayerList(MutableStateFlow(true), freshness.fresh, players(fresh)) }
        // No time passes and nothing is emitted: the first run of the scheduler is enough.
        advanceUntilIdle()
        assertTrue(result.isCompleted)
        assertEquals(fresh, result.await())
    }

    @Test
    fun aSessionThatIsNotReadyWaitsEvenWithAFreshList() = runTest {
        val freshness = PlayersFreshness()
        freshness.markFetched(freshness.currentEpoch)
        freshness.published(inputFetched = true, fromServerData = true)
        val ready = MutableStateFlow(false)
        val result = async { awaitFreshPlayerList(ready, freshness.fresh, players(fresh)) }
        advanceUntilIdle()
        assertFalse(result.isCompleted)
        ready.value = true
        advanceUntilIdle()
        assertTrue(result.isCompleted)
    }

    @Test
    fun aNewSessionMakesTheListStaleAgain() {
        val freshness = PlayersFreshness()
        freshness.markFetched(freshness.currentEpoch)
        freshness.published(inputFetched = true, fromServerData = true)
        assertTrue(freshness.fresh.value)
        freshness.invalidate()
        assertFalse(freshness.fresh.value)
        assertFalse(freshness.fetched.value)
    }

    @Test
    fun theAnswerOfAFetchThatStartedInAnOlderSessionIsIgnored() {
        val freshness = PlayersFreshness()
        val oldEpoch = freshness.currentEpoch
        freshness.invalidate()
        freshness.markFetched(oldEpoch)
        assertFalse(freshness.fetched.value)
    }

    @Test
    fun aListBuiltFromInputsBeforeTheAnswerOrFromStaleRowsIsNotFresh() {
        val freshness = PlayersFreshness()
        freshness.markFetched(freshness.currentEpoch)
        freshness.published(inputFetched = false, fromServerData = true)
        assertFalse(freshness.fresh.value)
        freshness.published(inputFetched = true, fromServerData = false)
        assertFalse(freshness.fresh.value)
        freshness.published(inputFetched = true, fromServerData = true)
        assertTrue(freshness.fresh.value)
    }

    @Test
    fun aListPublishedForAnInvalidatedSessionDoesNotBecomeFresh() {
        val freshness = PlayersFreshness()
        freshness.markFetched(freshness.currentEpoch)
        freshness.invalidate()
        // The builder still processes an input that carried the old mark.
        freshness.published(inputFetched = true, fromServerData = true)
        assertFalse(freshness.fresh.value)
    }
}
