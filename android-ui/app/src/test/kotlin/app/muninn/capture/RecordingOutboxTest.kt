package app.muninn.capture

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingOutboxTest {
    @Test
    fun enqueueIsIdempotentByConversationId() {
        val store = TestOutbox()
        store.enqueue(operation("conversation-1", retryCount = 0))
        store.enqueue(operation("conversation-1", retryCount = 4, lastError = "timeout"))
        assertEquals(listOf(operation("conversation-1", retryCount = 0)), store.list())
    }

    @Test
    fun retryStatePersistsThroughUpdate() {
        val store = TestOutbox()
        store.enqueue(operation("conversation-1", retryCount = 0))
        store.update(operation("conversation-1", status = OutboxStatus.FAILED, retryCount = 1, lastError = "offline"))
        assertEquals(OutboxStatus.FAILED, store.list().single().status)
        assertEquals(1, store.list().single().retryCount)
        assertEquals("offline", store.list().single().lastError)
    }

    private fun operation(
        conversationId: String,
        status: OutboxStatus = OutboxStatus.QUEUED,
        retryCount: Int,
        lastError: String? = null,
    ) = QueuedRecordingOperation(
        recordingId = conversationId,
        conversationId = conversationId,
        occurredAt = Instant.parse("2026-11-28T15:30:00Z"),
        filePath = "/recordings/$conversationId.mp4",
        sha256 = "digest",
        uploadIdempotencyKey = "key-$conversationId",
        acknowledgedBytes = 0,
        status = status,
        retryCount = retryCount,
        lastError = lastError,
    )

    private class TestOutbox : RecordingOutbox {
        private val rows = linkedMapOf<String, QueuedRecordingOperation>()
        override fun enqueue(operation: QueuedRecordingOperation) { rows.putIfAbsent(operation.conversationId, operation) }
        override fun list() = rows.values.toList()
        override fun update(operation: QueuedRecordingOperation) { rows[operation.conversationId] = operation }
        override fun remove(conversationId: String) { rows.remove(conversationId) }
    }
}
