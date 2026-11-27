package io.music_assistant.client.data.intents

import io.music_assistant.client.api.Answer
import io.music_assistant.client.api.Request
import io.music_assistant.client.data.factory.MediaItemFactory
import io.music_assistant.client.data.model.server.StubServiceClient
import io.music_assistant.client.data.model.server.events.Event
import io.music_assistant.client.data.repository.ServiceClientMediaItemRepository
import io.music_assistant.client.utils.myJson
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals

class RecentlyPlayedForIntentsTest {
    private class FakeClient(private val answer: suspend () -> Result<Answer>) : StubServiceClient() {
        val requests = mutableListOf<Request>()
        override val events: Flow<Event<out Any>> = emptyFlow()

        override suspend fun sendRequest(request: Request): Result<Answer> {
            requests += request
            return answer()
        }
    }

    private fun result(json: String) = Result.success(
        Answer(
            buildJsonObject {
                put("message_id", "test")
                put("result", myJson.parseToJsonElement(json))
            },
        ),
    )

    private fun TestScope.repository(client: FakeClient) = ServiceClientMediaItemRepository(
        client,
        MediaItemFactory(client),
        StandardTestDispatcher(testScheduler),
    )

    @Test
    fun theRequestAsksForTenItemsWithTheWebCommand() {
        val request = Request.Library.recentlyPlayed(10)
        assertEquals("music/recently_played_items", request.command)
        assertEquals(JsonPrimitive(10), request.args?.get("limit"))
        assertEquals(setOf("limit"), request.args?.keys)
    }

    @Test
    fun theAnswerIsParsedIntoItemsThatBecomeEntities() = runTest {
        val client = FakeClient {
            result(
                """[{"item_id":"7","provider":"library","name":"Song","media_type":"track","is_playable":true,
                    "uri":"library://track/7"},
                   {"item_id":"3","provider":"library","name":"Mix","media_type":"playlist","is_playable":true,
                    "uri":"library://playlist/3"}]""",
            )
        }
        val items = repository(client).fetchRecentlyPlayedForIntents()
        assertEquals(listOf("library://track/7", "library://playlist/3"), items.map { it.uri })
        assertEquals(listOf("music/recently_played_items"), client.requests.map { it.command })
    }

    @Test
    fun aServerWithoutTheCommandOrAnErrorLeavesNoRecentItemsAndNoFailure() = runTest {
        val missing = FakeClient {
            Result.failure(IllegalStateException("Invalid command: music/recently_played_items"))
        }
        assertEquals(emptyList(), repository(missing).fetchRecentlyPlayedForIntents())
        val undecodable = FakeClient { result("""{"nope":true}""") }
        assertEquals(emptyList(), repository(undecodable).fetchRecentlyPlayedForIntents())
    }

    @Test
    fun aSlowHistoryEndsAtItsOwnDeadlineAndGivesNoRecentItems() = runTest {
        val slow = FakeClient {
            delay(60_000)
            result("[]")
        }
        val items = repository(slow).fetchRecentlyPlayedForIntents()
        assertEquals(emptyList(), items)
        // Virtual time: the deadline, not the whole 60 s, was spent. The playlists have their own budget.
        assertEquals(APP_INTENT_RECENT_TIMEOUT_MS, testScheduler.currentTime)
    }
}
