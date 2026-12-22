package app.muninn.capture

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class ApiConversationRepository(
    private val baseUrl: String,
    private val tokenProvider: suspend () -> String? = { null },
) : ConversationRepository {
    private val listState = MutableStateFlow<RepositoryState<List<ConversationSummary>>>(RepositoryState.Loading)
    private val detailStates = mutableMapOf<String, MutableStateFlow<RepositoryState<Conversation>>>()

    override fun observeConversations(): StateFlow<RepositoryState<List<ConversationSummary>>> = listState

    override fun observeConversation(id: String): StateFlow<RepositoryState<Conversation>> = detailStates.getOrPut(id) {
        MutableStateFlow(RepositoryState.Loading)
    }

    override suspend fun refreshConversations() {
        val previous = (listState.value as? RepositoryState.Loaded)?.value
        listState.value = if (previous == null) RepositoryState.Loading else RepositoryState.Loaded(previous)
        try {
            val response = JSONArray(request("/v1/conversations"))
            listState.value = RepositoryState.Loaded(response.asArray().map { it.toConversation().summaryView() })
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val authenticationRequired = error is ApiRequestException && error.status == HttpURLConnection.HTTP_UNAUTHORIZED
            listState.value = RepositoryState.Error(
                if (authenticationRequired) "Sign-in is required to load conversations." else error.message ?: "Unable to load conversations",
                previous,
                authenticationRequired,
            )
        }
    }

    override suspend fun refreshConversation(id: String) {
        val state = detailStates.getOrPut(id) { MutableStateFlow(RepositoryState.Loading) }
        val previous = (state.value as? RepositoryState.Loaded)?.value
        if (previous == null) state.value = RepositoryState.Loading
        try {
            val conversation = JSONObject(request("/v1/conversations/$id")).toConversation()
            state.value = RepositoryState.Loaded(loadArtifacts(conversation))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val authenticationRequired = error is ApiRequestException && error.status == HttpURLConnection.HTTP_UNAUTHORIZED
            state.value = RepositoryState.Error(
                if (authenticationRequired) "Sign-in is required to load this conversation." else error.message ?: "Unable to load conversation",
                previous,
                authenticationRequired,
            )
        }
    }

    private suspend fun loadArtifacts(conversation: Conversation): Conversation {
        var result = conversation
        try {
            val transcript = JSONObject(request("/v1/conversations/${conversation.id}/transcript"))
            result = result.copy(transcript = transcript.toTranscriptSegments())
        } catch (error: ApiRequestException) {
            if (error.status != HttpURLConnection.HTTP_NOT_FOUND) throw error
        }
        try {
            val summary = JSONObject(request("/v1/conversations/${conversation.id}/summary"))
            result = result.copy(summary = summary.toSummarySections())
        } catch (error: ApiRequestException) {
            if (error.status != HttpURLConnection.HTTP_NOT_FOUND) throw error
        }
        return result
    }

    private suspend fun request(path: String): String = withContext(Dispatchers.IO) {
        val connection = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            tokenProvider()?.let { setRequestProperty("Authorization", "Bearer $it") }
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw ApiRequestException(status, errorMessage(body))
            body
        } finally {
            connection.disconnect()
        }
    }

    private fun errorMessage(body: String): String = runCatching {
        JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "network request failed"
}

class ApiRequestException(val status: Int, message: String) : IOException(message)

private fun JSONArray.asArray(): List<JSONObject> {
    val result = mutableListOf<JSONObject>()
    for (index in 0 until length()) result += getJSONObject(index)
    return result
}

internal fun JSONObject.toConversation(): Conversation {
    val syncStatus = when (optString("sync_state").lowercase()) {
        "local_only" -> SyncStatus.LOCAL_ONLY
        "syncing" -> SyncStatus.SYNCING
        "processing" -> SyncStatus.PROCESSING
        "ready" -> SyncStatus.READY
        "failed" -> SyncStatus.FAILED
        "attention_required" -> SyncStatus.ATTENTION_REQUIRED
        else -> throw IllegalArgumentException("Unknown conversation sync state")
    }
    val availability = if (optBoolean("recording_available")) RecordingAvailability.REMOTE_ONLY else RecordingAvailability.NOT_AVAILABLE
    return Conversation(
        id = getString("id"),
        title = optString("name", "Untitled conversation"),
        occurredAt = Instant.parse(getString("occurred_at")),
        syncStatus = syncStatus,
        recordingAvailability = availability,
        cachedBytes = 0,
    )
}

internal fun JSONObject.toTranscriptSegments(): List<TranscriptSegment> {
    val segments = optJSONArray("segments") ?: JSONArray()
    return (0 until segments.length()).map { index ->
        val segment = segments.getJSONObject(index)
        TranscriptSegment(
            evidenceId = segment.getString("evidence_id"),
            speaker = segment.getString("speaker"),
            startSeconds = segment.getDouble("start_seconds"),
            endSeconds = segment.getDouble("end_seconds"),
            text = segment.getString("text"),
        )
    }
}

internal fun JSONObject.toSummarySections(): List<SummarySection> = listOf(
    "overview" to "Overview",
    "key_topics" to "Key topics",
    "decisions" to "Decisions",
    "action_items" to "Action items",
).mapNotNull { (key, heading) ->
    val values = when (val value = opt(key)) {
        is JSONObject -> listOf(value.optString("text")).filter { it.isNotBlank() }
        is JSONArray -> (0 until value.length()).map { value.getJSONObject(it).optString("text") }.filter { it.isNotBlank() }
        else -> emptyList()
    }
    values.takeIf { it.isNotEmpty() }?.let { SummarySection(heading, it) }
}

class OfflineFirstConversationRepository(
    context: Context,
    private val remote: ApiConversationRepository,
) : ConversationRepository {
    private val outbox = SQLiteRecordingOutbox(context.applicationContext)
    private val listState = MutableStateFlow<RepositoryState<List<ConversationSummary>>>(RepositoryState.Loading)
    private val detailStates = mutableMapOf<String, MutableStateFlow<RepositoryState<Conversation>>>()

    override fun observeConversations(): StateFlow<RepositoryState<List<ConversationSummary>>> = listState

    override fun observeConversation(id: String): StateFlow<RepositoryState<Conversation>> = detailStates.getOrPut(id) {
        MutableStateFlow(localConversation(id)?.let { RepositoryState.Loaded(it) } ?: RepositoryState.Loading)
    }

    override suspend fun refreshConversations() {
        val local = localConversations()
        listState.value = RepositoryState.Loaded(local.map { it.summaryView() })
        remote.refreshConversations()
        when (val remoteState = remote.observeConversations().value) {
            is RepositoryState.Loaded -> listState.value = RepositoryState.Loaded(merge(remoteState.value, local.map { it.summaryView() }))
            is RepositoryState.Error -> if (local.isEmpty()) listState.value = remoteState
            RepositoryState.Loading -> Unit
        }
    }

    override suspend fun refreshConversation(id: String) {
        val state = detailStates.getOrPut(id) { MutableStateFlow(RepositoryState.Loading) }
        val local = localConversation(id)
        if (local != null) state.value = RepositoryState.Loaded(local)
        remote.refreshConversation(id)
        when (val remoteState = remote.observeConversation(id).value) {
            is RepositoryState.Loaded -> state.value = RepositoryState.Loaded(remoteState.value.copy(cachedBytes = local?.cachedBytes ?: remoteState.value.cachedBytes))
            is RepositoryState.Error -> if (local == null) state.value = remoteState
            RepositoryState.Loading -> Unit
        }
    }

    private fun localConversations(): List<Conversation> = outbox.list().map { operation ->
        Conversation(
            id = operation.conversationId,
            title = "Local recording",
            occurredAt = operation.occurredAt,
            syncStatus = when (operation.status) {
                OutboxStatus.FAILED -> SyncStatus.FAILED
                OutboxStatus.UPLOADING -> SyncStatus.SYNCING
                OutboxStatus.ACKNOWLEDGED -> SyncStatus.READY
                OutboxStatus.QUEUED -> SyncStatus.LOCAL_ONLY
            },
            recordingAvailability = if (operation.status == OutboxStatus.ACKNOWLEDGED) RecordingAvailability.REMOTE_ONLY else RecordingAvailability.CACHED,
            cachedBytes = File(operation.filePath).length(),
            processingError = operation.lastError,
        )
    }.sortedByDescending { it.occurredAt }

    private fun localConversation(id: String): Conversation? = localConversations().firstOrNull { it.id == id }

    private fun merge(remote: List<ConversationSummary>, local: List<ConversationSummary>): List<ConversationSummary> =
        (remote + local).distinctBy { it.id }.sortedByDescending { it.occurredAt }
}
