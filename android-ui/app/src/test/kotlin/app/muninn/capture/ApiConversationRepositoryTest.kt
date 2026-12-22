package app.muninn.capture

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiConversationRepositoryTest {
    @Test
    fun mapsConversationAndTranscriptWithoutLosingTimestampData() {
        val conversation = JSONObject(
            """
            {
              "id":"conversation-1",
              "name":"Planning",
              "occurred_at":"2026-11-28T15:30:00Z",
              "sync_state":"ready",
              "recording_available":true
            }
            """.trimIndent(),
        ).toConversation()
        val transcript = JSONObject(
            """
            {
              "segments":[{
                "evidence_id":"e-1",
                "speaker":"Speaker 2",
                "start_seconds":42.5,
                "end_seconds":48.25,
                "text":"The recording is ready."
              }]
            }
            """.trimIndent(),
        ).toTranscriptSegments()

        assertEquals("conversation-1", conversation.id)
        assertEquals(SyncStatus.READY, conversation.syncStatus)
        assertEquals(RecordingAvailability.REMOTE_ONLY, conversation.recordingAvailability)
        assertEquals("e-1", transcript.single().evidenceId)
        assertEquals(42.5, transcript.single().startSeconds, 0.001)
        assertEquals(48.25, transcript.single().endSeconds, 0.001)
    }

    @Test
    fun mapsSummarySections() {
        val summary = JSONObject(
            """
            {
              "overview":{"text":"The team aligned."},
              "key_topics":[{"text":"Status visibility"}],
              "decisions":[],
              "action_items":[{"text":"Update the copy."}]
            }
            """.trimIndent(),
        ).toSummarySections()

        assertEquals(listOf("Overview", "Key topics", "Action items"), summary.map { it.heading })
        assertEquals("Update the copy.", summary.last().items.single())
    }

    @Test
    fun cancellationIsNotConvertedToRepositoryError() = runBlocking {
        val repository = ApiConversationRepository("http://127.0.0.1:1")
        val job = launch { repository.refreshConversations() }
        job.cancel()
        job.join()
        assertTrue(repository.observeConversations().value is RepositoryState.Loading)
    }

    @Test
    fun reportsNetworkFailureAsError() = runBlocking {
        val repository = ApiConversationRepository("http://127.0.0.1:1")
        repository.refreshConversations()
        val state = repository.observeConversations().value
        assertTrue(state is RepositoryState.Error)
        assertEquals(null, (state as RepositoryState.Error).previous)
    }
}
