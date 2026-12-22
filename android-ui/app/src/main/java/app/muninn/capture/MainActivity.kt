package app.muninn.capture

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationResponse

class MainActivity : ComponentActivity() {
    private val authManager by lazy { OidcAuthManager(applicationContext) }
    private val repository by lazy {
        OfflineFirstConversationRepository(
            this,
            ApiConversationRepository(
                baseUrl = BuildConfig.MUNINN_API_BASE_URL,
                tokenProvider = { authManager.accessToken() },
            ),
        )
    }
    private val microphoneRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) sendServiceIntent(RecordingService.ACTION_START)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        setContent {
            MuninnApp(
                repository = repository,
                onRecord = ::toggleRecording,
                onCloseCapture = ::finalizeRecording,
                onExtend = ::extendRecording,
                onSignIn = ::startLogin,
                onSignOut = if (authManager.hasSession()) ::signOut else null,
            )
        }
        handleAuthorizationIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAuthorizationIntent(intent)
    }

    private fun handleAuthorizationIntent(intent: Intent) {
        if (AuthorizationResponse.fromIntent(intent) == null && AuthorizationException.fromIntent(intent) == null) return
        val callbackIntent = Intent(intent)
        setIntent(Intent(this, MainActivity::class.java))
        authManager.handleAuthorizationResponse(callbackIntent, ::onSignedIn, ::showAuthError)
    }

    private fun onSignedIn() {
        UploadSyncWorker.schedule(this)
        recreate()
    }

    private fun startLogin() {
        authManager.startLogin(this, ::showAuthError)
    }

    private fun showAuthError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun signOut() {
        authManager.signOut()
        recreate()
    }

    private fun toggleRecording() {
        if (CaptureCoordinator.state.value.status == CaptureStatus.READY) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                sendServiceIntent(RecordingService.ACTION_START)
            } else microphoneRequest.launch(Manifest.permission.RECORD_AUDIO)
        } else sendServiceIntent(RecordingService.ACTION_STOP)
    }

    private fun finalizeRecording() {
        if (CaptureCoordinator.state.value.status != CaptureStatus.READY) sendServiceIntent(RecordingService.ACTION_STOP)
    }

    private fun extendRecording(extensionMillis: Long) {
        sendServiceIntent(RecordingService.ACTION_EXTEND, extensionMillis)
    }

    private fun sendServiceIntent(action: String, extensionMillis: Long? = null) {
        val intent = Intent(this, RecordingService::class.java).setAction(action)
        extensionMillis?.let { intent.putExtra(RecordingService.EXTRA_EXTENSION, it) }
        if (action == RecordingService.ACTION_START) ContextCompat.startForegroundService(this, intent)
        else startService(intent)
    }
}

private enum class AppDestination { CAPTURE, CONVERSATIONS, DETAIL }

@Composable
fun MuninnApp(
    repository: ConversationRepository,
    onRecord: () -> Unit,
    onCloseCapture: () -> Unit,
    onExtend: (Long) -> Unit,
    onSignIn: () -> Unit,
    onSignOut: (() -> Unit)?,
) {
    var destination by remember { mutableStateOf(AppDestination.CAPTURE) }
    var selectedConversationId by remember { mutableStateOf<String?>(null) }
    val openCompletedConversation: (String) -> Unit = { id ->
        selectedConversationId = id
        destination = AppDestination.DETAIL
    }
    when (destination) {
        AppDestination.CAPTURE -> Box(modifier = Modifier.fillMaxSize()) {
            CaptureScreen(onRecord, onCloseCapture, onExtend, openCompletedConversation)
            OutlinedButton(
                onClick = { destination = AppDestination.CONVERSATIONS },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            ) { Text("Open conversations") }
        }
        AppDestination.CONVERSATIONS -> ConversationListScreen(
            repository = repository,
            onOpenConversation = { id -> selectedConversationId = id; destination = AppDestination.DETAIL },
            onCapture = { destination = AppDestination.CAPTURE },
            onSignIn = onSignIn,
            onSignOut = onSignOut,
        )
        AppDestination.DETAIL -> selectedConversationId?.let { id ->
            ConversationDetailScreen(
                repository = repository,
                id = id,
                onBack = { destination = AppDestination.CONVERSATIONS },
                onCapture = { destination = AppDestination.CAPTURE },
                onSignIn = onSignIn,
                onSignOut = onSignOut,
            )
        } ?: ConversationListScreen(
            repository = repository,
            onOpenConversation = { selectedConversationId = it; destination = AppDestination.DETAIL },
            onCapture = { destination = AppDestination.CAPTURE },
            onSignIn = onSignIn,
            onSignOut = onSignOut,
        )
    }
}

@Composable
fun CaptureScreen(
    onRecord: () -> Unit,
    onClose: () -> Unit,
    onExtend: (Long) -> Unit,
    onRecordingCompleted: (String) -> Unit = {},
) {
    val state by CaptureCoordinator.state.collectAsState()
    val recording = state.status != CaptureStatus.READY
    LaunchedEffect(state.completedRecordingId) {
        state.completedRecordingId?.let(onRecordingCompleted)
    }
    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFFF8F5EF)) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("MUNINN CAPTURE", style = MaterialTheme.typography.labelLarge, color = Color(0xFF6B6258))
            Text(if (recording) formatElapsed(state.elapsedMillis) else "Ready", style = MaterialTheme.typography.displaySmall)
            if (recording) Text("Recording indicator active", modifier = Modifier.padding(8.dp), color = Color(0xFF9B2226))
            else Text("Ready for an intentional recording", modifier = Modifier.padding(8.dp), color = Color(0xFF6B6258))
            if (recording) LiveWaveform(state.amplitudeSamples)
            Button(
                onClick = onRecord,
                modifier = Modifier.size(240.dp),
                enabled = state.status != CaptureStatus.STOPPING,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = if (recording) Color(0xFF8B0000) else Color(0xFFD32F2F),
                ),
            ) { Text(if (recording) "Stop recording" else "Record") }
            if (recording) Button(onClick = onClose, modifier = Modifier.padding(top = 16.dp)) { Text("Finish and open recording") }
            if (recording) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(onClick = { onExtend(CaptureConstants.EXTENSION_15_MINUTES) }) { Text("+15m") }
                    Button(onClick = { onExtend(CaptureConstants.EXTENSION_30_MINUTES) }) { Text("+30m") }
                    Button(onClick = { onExtend(CaptureConstants.EXTENSION_1_HOUR) }) { Text("+1h") }
                }
            }
        }
    }
}

@Composable
private fun LiveWaveform(samples: List<Float>) {
    val shape = RoundedCornerShape(12.dp)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(128.dp)
            .background(Color(0xFFEDE5DA), shape)
            .border(1.dp, Color(0xFFB7A99A), shape)
            .padding(12.dp),
    ) {
        val center = size.height / 2f
        val visibleCount = 96
        val recentSamples = samples.takeLast(visibleCount)
        val leadingEmpty = visibleCount - recentSamples.size
        val slotWidth = size.width / visibleCount
        repeat(visibleCount) { index ->
            val amplitude = if (index < leadingEmpty) 0f else recentSamples[index - leadingEmpty]
            val x = slotWidth * (index + 0.5f)
            val halfHeight = (amplitude * size.height * 0.45f).coerceAtLeast(2f)
            drawLine(
                color = Color(0xFF8B5E4A),
                start = Offset(x, center - halfHeight),
                end = Offset(x, center + halfHeight),
                strokeWidth = (slotWidth * 0.7f).coerceAtLeast(2f),
                cap = StrokeCap.Round,
            )
        }
    }
}

fun formatElapsed(millis: Long): String {
    val totalSeconds = millis / 1_000
    return "%02d:%02d:%02d".format(totalSeconds / 3_600, (totalSeconds % 3_600) / 60, totalSeconds % 60)
}
