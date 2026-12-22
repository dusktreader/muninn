package app.muninn.capture

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.Instant

enum class OutboxStatus { QUEUED, UPLOADING, FAILED, ACKNOWLEDGED }

data class QueuedRecordingOperation(
    val recordingId: String,
    val conversationId: String,
    val occurredAt: Instant,
    val filePath: String,
    val sha256: String,
    val uploadIdempotencyKey: String,
    val acknowledgedBytes: Long,
    val status: OutboxStatus,
    val retryCount: Int,
    val lastError: String?,
)

interface RecordingOutbox {
    fun enqueue(operation: QueuedRecordingOperation)
    fun list(): List<QueuedRecordingOperation>
    fun update(operation: QueuedRecordingOperation)
    fun remove(conversationId: String)
}

class SQLiteRecordingOutbox(context: Context) : SQLiteOpenHelper(context, "muninn-outbox.db", null, 2), RecordingOutbox {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE recording_outbox (recording_id TEXT PRIMARY KEY NOT NULL, conversation_id TEXT NOT NULL UNIQUE, occurred_at TEXT NOT NULL, file_path TEXT NOT NULL, sha256 TEXT NOT NULL, upload_idempotency_key TEXT NOT NULL UNIQUE, acknowledged_bytes INTEGER NOT NULL, status TEXT NOT NULL, retry_count INTEGER NOT NULL, last_error TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE recording_outbox ADD COLUMN recording_id TEXT")
            db.execSQL("ALTER TABLE recording_outbox ADD COLUMN occurred_at TEXT")
            db.execSQL("ALTER TABLE recording_outbox ADD COLUMN sha256 TEXT")
            db.execSQL("ALTER TABLE recording_outbox ADD COLUMN upload_idempotency_key TEXT")
            db.execSQL("UPDATE recording_outbox SET recording_id = conversation_id, occurred_at = '1970-01-01T00:00:00Z', sha256 = digest, upload_idempotency_key = conversation_id WHERE recording_id IS NULL")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS recording_outbox_recording_id ON recording_outbox(recording_id)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS recording_outbox_upload_key ON recording_outbox(upload_idempotency_key)")
        }
    }

    override fun enqueue(operation: QueuedRecordingOperation) {
        writableDatabase.insertWithOnConflict("recording_outbox", null, operation.values(), SQLiteDatabase.CONFLICT_IGNORE)
    }

    override fun list(): List<QueuedRecordingOperation> = readableDatabase.query(
        "recording_outbox", null, null, null, null, null, "rowid ASC",
    ).use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.toOperation()) }
    }

    override fun update(operation: QueuedRecordingOperation) {
        writableDatabase.update("recording_outbox", operation.values(), "recording_id = ?", arrayOf(operation.recordingId))
    }

    override fun remove(conversationId: String) {
        writableDatabase.delete("recording_outbox", "conversation_id = ?", arrayOf(conversationId))
    }

    private fun QueuedRecordingOperation.values() = ContentValues().apply {
        put("recording_id", recordingId)
        put("conversation_id", conversationId)
        put("occurred_at", occurredAt.toString())
        put("file_path", filePath)
        put("sha256", sha256)
        put("upload_idempotency_key", uploadIdempotencyKey)
        put("acknowledged_bytes", acknowledgedBytes)
        put("status", status.name)
        put("retry_count", retryCount)
        put("last_error", lastError)
    }

    private fun android.database.Cursor.toOperation() = QueuedRecordingOperation(
        recordingId = getString(getColumnIndexOrThrow("recording_id")),
        conversationId = getString(getColumnIndexOrThrow("conversation_id")),
        occurredAt = Instant.parse(getString(getColumnIndexOrThrow("occurred_at"))),
        filePath = getString(getColumnIndexOrThrow("file_path")),
        sha256 = getString(getColumnIndexOrThrow("sha256")),
        uploadIdempotencyKey = getString(getColumnIndexOrThrow("upload_idempotency_key")),
        acknowledgedBytes = getLong(getColumnIndexOrThrow("acknowledged_bytes")),
        status = OutboxStatus.valueOf(getString(getColumnIndexOrThrow("status"))),
        retryCount = getInt(getColumnIndexOrThrow("retry_count")),
        lastError = getString(getColumnIndexOrThrow("last_error")),
    )
}
