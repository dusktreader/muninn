package app.muninn.capture

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

fun sha256(file: File): String = file.inputStream().use { input ->
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
    }
    digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

data class UploadResponse(val statusCode: Int, val body: String)

enum class RequestDisposition { SUCCESS, RETRY, PERMANENT_FAILURE }

fun classifyUploadResponse(statusCode: Int): RequestDisposition = when {
    statusCode in 200..299 -> RequestDisposition.SUCCESS
    statusCode >= 500 -> RequestDisposition.RETRY
    statusCode in 400..499 -> RequestDisposition.PERMANENT_FAILURE
    else -> RequestDisposition.RETRY
}

class UploadSyncWorker @JvmOverloads constructor(
    context: Context,
    params: WorkerParameters,
    private val tokenProvider: () -> String? = { OidcAuthManager(context.applicationContext).accessTokenBlocking() },
    private val outbox: RecordingOutbox = SQLiteRecordingOutbox(context),
    private val baseUrl: String = BuildConfig.MUNINN_API_BASE_URL,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (tokenProvider() == null) return@withContext Result.success()
        var shouldRetry = false
        outbox.list().filter { it.status != OutboxStatus.ACKNOWLEDGED }.forEach { operation ->
            val file = File(operation.filePath)
            if (!file.isFile) {
                outbox.update(operation.copy(status = OutboxStatus.FAILED, lastError = "durable recording file is missing"))
                return@forEach
            }
            outbox.update(operation.copy(status = OutboxStatus.UPLOADING, lastError = null))
            try {
                val conversation = postConversation(operation)
                when (classifyUploadResponse(conversation.statusCode)) {
                    RequestDisposition.SUCCESS -> Unit
                    RequestDisposition.RETRY -> {
                        markRetry(operation, "conversation request returned ${conversation.statusCode}")
                        shouldRetry = true
                        return@forEach
                    }
                    RequestDisposition.PERMANENT_FAILURE -> {
                        markFailed(operation, "conversation request returned ${conversation.statusCode}")
                        return@forEach
                    }
                }
                val recording = postRecording(operation, file)
                when (classifyUploadResponse(recording.statusCode)) {
                    RequestDisposition.SUCCESS -> {
                        outbox.update(operation.copy(status = OutboxStatus.ACKNOWLEDGED, acknowledgedBytes = file.length(), lastError = null))
                        file.delete()
                    }
                    RequestDisposition.RETRY -> {
                        markRetry(operation, "recording request returned ${recording.statusCode}")
                        shouldRetry = true
                    }
                    RequestDisposition.PERMANENT_FAILURE -> markFailed(operation, "recording request returned ${recording.statusCode}")
                }
            } catch (error: IOException) {
                markRetry(operation, error.message ?: "network request failed")
                shouldRetry = true
            }
        }
        if (shouldRetry) Result.retry() else Result.success()
    }

    private fun postConversation(operation: QueuedRecordingOperation): UploadResponse {
        val connection = open("/v1/conversations", "application/json")
        connection.setRequestProperty("X-Idempotency-Key", operation.uploadIdempotencyKey)
        val payload = JSONObject()
            .put("id", operation.conversationId)
            .put("name", "Untitled conversation")
            .put("occurred_at", operation.occurredAt.toString())
        return execute(connection, payload.toString().toByteArray(StandardCharsets.UTF_8))
    }

    private fun postRecording(operation: QueuedRecordingOperation, file: File): UploadResponse {
        val boundary = "Muninn-${UUID.randomUUID()}"
        val connection = open("/v1/conversations/${operation.conversationId}/recording", "multipart/form-data; boundary=$boundary")
        connection.setRequestProperty("X-Idempotency-Key", operation.uploadIdempotencyKey)
        connection.setRequestProperty("X-Content-SHA256", operation.sha256)
        connection.doOutput = true
        val prefix = "--$boundary\r\nContent-Disposition: form-data; name=\"recording\"; filename=\"recording.mp4\"\r\nContent-Type: audio/mp4\r\n\r\n".toByteArray(StandardCharsets.UTF_8)
        val suffix = "\r\n--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8)
        connection.setFixedLengthStreamingMode(prefix.size.toLong() + file.length() + suffix.size)
        connection.outputStream.use { output ->
            output.write(prefix)
            file.inputStream().use { input -> input.copyTo(output, 64 * 1024) }
            output.write(suffix)
        }
        return readResponse(connection)
    }

    private fun open(path: String, contentType: String): HttpURLConnection = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 30_000
        readTimeout = 120_000
        setRequestProperty("Content-Type", contentType)
        tokenProvider()?.let { setRequestProperty("Authorization", "Bearer $it") }
    }

    private fun execute(connection: HttpURLConnection, body: ByteArray): UploadResponse {
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(body.size)
        connection.outputStream.use { it.write(body) }
        return readResponse(connection)
    }

    private fun readResponse(connection: HttpURLConnection): UploadResponse {
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299 || status == HttpURLConnection.HTTP_CONFLICT) connection.inputStream else connection.errorStream
            UploadResponse(status, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }

    private fun markRetry(operation: QueuedRecordingOperation, error: String) {
        outbox.update(operation.copy(status = OutboxStatus.QUEUED, retryCount = operation.retryCount + 1, lastError = error))
    }

    private fun markFailed(operation: QueuedRecordingOperation, error: String) {
        outbox.update(operation.copy(status = OutboxStatus.FAILED, retryCount = operation.retryCount + 1, lastError = error))
    }

    companion object {
        const val WORK_NAME = "muninn-upload-sync"

        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<UploadSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, androidx.work.ExistingWorkPolicy.KEEP, request)
        }
    }
}
