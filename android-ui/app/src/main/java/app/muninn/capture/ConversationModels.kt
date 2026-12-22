package app.muninn.capture

import java.time.Instant

enum class SyncStatus(val label: String) {
    LOCAL_ONLY("Queued locally"),
    SYNCING("Uploading"),
    PROCESSING("Processing"),
    READY("Uploaded"),
    FAILED("Upload failed"),
    ATTENTION_REQUIRED("Needs attention"),
}

enum class RecordingAvailability(val label: String) {
    NOT_AVAILABLE("Recording unavailable"),
    REMOTE_ONLY("Available remotely"),
    CACHED("Cached on this device"),
}

data class TranscriptSegment(
    val evidenceId: String,
    val speaker: String,
    val startSeconds: Double,
    val endSeconds: Double,
    val text: String,
)

data class SummarySection(
    val heading: String,
    val items: List<String>,
)

data class Conversation(
    val id: String,
    val title: String,
    val occurredAt: Instant,
    val syncStatus: SyncStatus,
    val recordingAvailability: RecordingAvailability,
    val cachedBytes: Long,
    val transcript: List<TranscriptSegment> = emptyList(),
    val summary: List<SummarySection> = emptyList(),
    val processingError: String? = null,
)

data class ConversationSummary(
    val id: String,
    val title: String,
    val occurredAt: Instant,
    val syncStatus: SyncStatus,
    val recordingAvailability: RecordingAvailability,
    val cachedBytes: Long,
    val processingError: String? = null,
)

fun Conversation.summaryView(): ConversationSummary = ConversationSummary(
    id = id,
    title = title,
    occurredAt = occurredAt,
    syncStatus = syncStatus,
    recordingAvailability = recordingAvailability,
    cachedBytes = cachedBytes,
    processingError = processingError,
)

sealed interface RepositoryState<out T> {
    data object Loading : RepositoryState<Nothing>
    data class Loaded<T>(val value: T) : RepositoryState<T>
    data class Error(
        val message: String,
        val previous: Any? = null,
        val authenticationRequired: Boolean = false,
    ) : RepositoryState<Nothing>
}

interface ConversationRepository {
    fun observeConversations(): kotlinx.coroutines.flow.StateFlow<RepositoryState<List<ConversationSummary>>>
    fun observeConversation(id: String): kotlinx.coroutines.flow.StateFlow<RepositoryState<Conversation>>
    suspend fun refreshConversations()
    suspend fun refreshConversation(id: String)
}
