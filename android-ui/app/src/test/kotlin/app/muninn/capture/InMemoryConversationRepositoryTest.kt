package app.muninn.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class InMemoryConversationRepositoryTest {
    @Test
    fun supportsAnEmptyState() {
        val repository = InMemoryConversationRepository(emptyList())
        val state = repository.observeConversations().value as RepositoryState.Loaded
        assertTrue(state.value.isEmpty())
    }

    @Test
    fun exposesDetailAndUpdatesBothProjections() {
        val repository = InMemoryConversationRepository(emptyList())
        val conversation = Conversation(
            id = "new-id",
            title = "Updated title",
            occurredAt = Instant.parse("2026-11-28T15:30:00Z"),
            syncStatus = SyncStatus.READY,
            recordingAvailability = RecordingAvailability.REMOTE_ONLY,
            cachedBytes = 0,
        )
        repository.replace(conversation)
        val list = repository.observeConversations().value as RepositoryState.Loaded
        val detail = repository.observeConversation("new-id").value as RepositoryState.Loaded
        assertEquals("Updated title", list.value.single().title)
        assertEquals("Updated title", detail.value.title)
    }

    @Test
    fun reportsMissingConversationAsError() {
        val repository = InMemoryConversationRepository(emptyList())
        assertTrue(repository.observeConversation("missing").value is RepositoryState.Error)
    }
}
