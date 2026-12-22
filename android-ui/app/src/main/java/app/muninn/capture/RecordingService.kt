package app.muninn.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.UUID
import kotlin.math.ln

interface SoundHooks {
    fun playDeadlineWarning()
    fun playAutomaticStop()
}

object DeviceSoundHooks : SoundHooks {
    override fun playDeadlineWarning() = Unit
    override fun playAutomaticStop() = Unit
}

class RecordingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val machine = RecordingStateMachine()
    private var recorder: MediaRecorder? = null
    private var output: File? = null
    private var recordingId: String? = null
    private var soundHooks: SoundHooks = DeviceSoundHooks
    private lateinit var outbox: RecordingOutbox
    private val amplitudeSamples = mutableListOf<Float>()

    private val ticker = object : Runnable {
        override fun run() {
            when (machine.tick(System.currentTimeMillis())) {
                TickResult.WarningDue -> soundHooks.playDeadlineWarning()
                TickResult.DeadlineReached -> {
                    soundHooks.playAutomaticStop()
                    finalizeRecording(StopReason.DEADLINE)
                }
                else -> publish()
            }
            if (machine.state.status == CaptureStatus.RECORDING) handler.postDelayed(this, TICK_MILLIS)
        }
    }

    private val amplitudeTicker = object : Runnable {
        override fun run() {
            if (machine.state.status != CaptureStatus.RECORDING) return
            val amplitude = recorder?.maxAmplitude ?: 0
            val normalized = (ln(amplitude.coerceAtLeast(1).toDouble()) / ln(MAX_AMPLITUDE.toDouble())).toFloat().coerceIn(0f, 1f)
            amplitudeSamples += normalized
            if (amplitudeSamples.size > MAX_AMPLITUDE_SAMPLES) amplitudeSamples.removeAt(0)
            publish()
            handler.postDelayed(this, AMPLITUDE_TICK_MILLIS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        outbox = SQLiteRecordingOutbox(this)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, notification("Ready to record"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording()
            ACTION_STOP -> finalizeRecording(StopReason.USER)
            ACTION_EXTEND -> machine.extend(intent.getLongExtra(EXTRA_EXTENSION, 0L))
        }
        publish()
        return START_STICKY
    }

    private fun startRecording() {
        if (!machine.start(System.currentTimeMillis())) return
        val id = UUID.randomUUID().toString()
        val temporaryOutput = File(cacheDir, "recording-${machine.state.startedAtMillis}.mp4")
        recordingId = id
        output = temporaryOutput
        amplitudeSamples.clear()
        try {
            recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else MediaRecorder()
            recorder?.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(temporaryOutput)
                prepare()
                start()
            }
        } catch (error: Exception) {
            recorder?.runCatching { release() }
            recorder = null
            machine.stop(StopReason.RECOVERABLE_FAULT)
            machine.finalized()
            retainFailedFile(temporaryOutput)
            updateNotification("Recording needs attention")
            publish()
            return
        }
        handler.post(ticker)
        handler.post(amplitudeTicker)
        updateNotification("Recording in progress")
        publish()
    }

    private fun finalizeRecording(reason: StopReason) {
        if (machine.state.status == CaptureStatus.READY) return
        machine.stop(reason)
        publish()
        val activeRecorder = recorder
        val temporaryOutput = output
        recorder = null
        handler.removeCallbacks(amplitudeTicker)
        try {
            activeRecorder?.stop()
            activeRecorder?.release()
            if (temporaryOutput == null || !temporaryOutput.isFile || temporaryOutput.length() == 0L) throw IllegalStateException("recording output is empty")
            val durableOutput = durableFile(recordingId ?: UUID.randomUUID().toString())
            moveAtomically(temporaryOutput, durableOutput)
            val conversationId = recordingId ?: throw IllegalStateException("recording identity is missing")
            val operation = QueuedRecordingOperation(
                recordingId = conversationId,
                conversationId = conversationId,
                occurredAt = Instant.ofEpochMilli(machine.state.startedAtMillis ?: System.currentTimeMillis()),
                filePath = durableOutput.absolutePath,
                sha256 = sha256(durableOutput),
                uploadIdempotencyKey = UUID.randomUUID().toString(),
                acknowledgedBytes = 0,
                status = OutboxStatus.QUEUED,
                retryCount = 0,
                lastError = null,
            )
            outbox.enqueue(operation)
            UploadSyncWorker.schedule(this)
            machine.finalized(conversationId)
            updateNotification("Recording saved")
        } catch (error: Exception) {
            activeRecorder?.runCatching { release() }
            temporaryOutput?.takeIf { it.isFile }?.let { retainFailedFile(it) }
            machine.finalized()
            updateNotification("Recording needs attention")
        } finally {
            output = null
            recordingId = null
            handler.removeCallbacks(ticker)
            publish()
        }
    }

    private fun durableFile(id: String): File {
        val directory = File(filesDir, "recordings")
        check(directory.mkdirs() || directory.isDirectory)
        return File(directory, "$id.mp4")
    }

    private fun moveAtomically(source: File, target: File) {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun retainFailedFile(source: File) {
        if (!source.isFile) return
        runCatching { moveAtomically(source, durableFile("failed-${System.currentTimeMillis()}")) }
    }

    private fun publish() {
        CaptureCoordinator.publish(machine.state.copy(amplitudeSamples = amplitudeSamples.toList()))
    }

    private fun notification(text: String): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_btn_speak_now)
        .setContentTitle("Muninn capture")
        .setContentText(text)
        .setOngoing(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .build()

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Recording", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "app.muninn.capture.START"
        const val ACTION_STOP = "app.muninn.capture.STOP"
        const val ACTION_EXTEND = "app.muninn.capture.EXTEND"
        const val EXTRA_EXTENSION = "extensionMillis"
        private const val CHANNEL_ID = "recording"
        private const val NOTIFICATION_ID = 7
        private const val TICK_MILLIS = 1_000L
        private const val AMPLITUDE_TICK_MILLIS = 80L
        private const val MAX_AMPLITUDE = 32_767
        private const val MAX_AMPLITUDE_SAMPLES = 96
    }
}
