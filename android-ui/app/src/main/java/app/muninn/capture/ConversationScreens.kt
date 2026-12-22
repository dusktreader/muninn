package app.muninn.capture

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val conversationDateFormatter = DateTimeFormatter.ofPattern("EEE, MMM d · HH:mm", Locale.US)

@Composable
fun ConversationListScreen(
    repository: ConversationRepository,
    onOpenConversation: (String) -> Unit,
    onCapture: () -> Unit,
    onSignIn: () -> Unit = {},
    onSignOut: (() -> Unit)? = null,
) {
    val state by repository.observeConversations().collectAsState()
    LaunchedEffect(repository) { repository.refreshConversations() }
    ConversationScaffold(title = "Conversations", onCapture = onCapture, onSignOut = onSignOut) {
        when (val current = state) {
            RepositoryState.Loading -> LoadingState()
            is RepositoryState.Error -> ErrorState(current.message, current.authenticationRequired, onSignIn)
            is RepositoryState.Loaded -> {
                if (current.value.isEmpty()) EmptyConversationsState()
                else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item { CacheSummary(current.value) }
                        items(current.value, key = { it.id }) { conversation ->
                            ConversationCard(conversation, onClick = { onOpenConversation(conversation.id) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ConversationDetailScreen(
    repository: ConversationRepository,
    id: String,
    onBack: () -> Unit,
    onCapture: () -> Unit,
    onSignIn: () -> Unit = {},
    onSignOut: (() -> Unit)? = null,
) {
    val state by repository.observeConversation(id).collectAsState()
    LaunchedEffect(repository, id) {
        while (isActive) {
            repository.refreshConversation(id)
            delay(3_000)
        }
    }
    ConversationScaffold(title = "Review", onBack = onBack, onCapture = onCapture, onSignOut = onSignOut) {
        when (val current = state) {
            RepositoryState.Loading -> LoadingState()
            is RepositoryState.Error -> ErrorState(current.message, current.authenticationRequired, onSignIn)
            is RepositoryState.Loaded -> ConversationDetail(current.value)
        }
    }
}

@Composable
private fun ConversationScaffold(
    title: String,
    onCapture: () -> Unit,
    onBack: (() -> Unit)? = null,
    onSignOut: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFFF8F5EF)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                onBack?.let {
                    OutlinedButton(onClick = it) { Text("Back") }
                    Spacer(Modifier.width(12.dp))
                }
                Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                onSignOut?.let { OutlinedButton(onClick = it) { Text("Sign out") } }
                OutlinedButton(onClick = onCapture) { Text("Capture") }
            }
            content()
        }
    }
}

@Composable
private fun ConversationCard(conversation: ConversationSummary, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(conversation.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(formatConversationDate(conversation.occurredAt), style = MaterialTheme.typography.bodyMedium)
            StatusRow(conversation.syncStatus.label, conversation.recordingAvailability.label)
            conversation.processingError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun CacheSummary(conversations: List<ConversationSummary>) {
    val totalBytes = conversations.sumOf { it.cachedBytes }
    Text("Cached recordings: ${formatBytes(totalBytes)}", style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun ConversationDetail(conversation: Conversation) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("RECORDING REVIEW", style = MaterialTheme.typography.labelMedium, color = Color(0xFF6D7E74), fontWeight = FontWeight.Bold)
                    Text(conversation.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color(0xFF243A32))
                    Text(formatConversationDate(conversation.occurredAt), style = MaterialTheme.typography.bodyMedium, color = Color(0xFF718078))
                    StatusRow(conversation.syncStatus.label, conversation.recordingAvailability.label)
                    Text(
                        if (conversation.cachedBytes > 0) "Stored on this device · ${formatBytes(conversation.cachedBytes)}"
                        else "Recording is not cached on this device",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF53635B),
                    )
                    conversation.processingError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        item { SyncStatusCard(conversation) }
        item { SectionTitle("Summary") }
        if (conversation.summary.isEmpty()) item { EmptySection("Summary is not available yet.") }
        else items(conversation.summary) { section -> SummarySectionView(section) }
        item { SectionTitle("Transcript") }
        if (conversation.transcript.isEmpty()) item { EmptySection("Transcript is not available yet.") }
        else items(conversation.transcript) { segment -> TranscriptSegmentView(segment) }
    }
}

@Composable
private fun SyncStatusCard(conversation: Conversation) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Sync status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color(0xFF31423C))
            StatusLine("Upload", conversation.syncStatus.label)
            StatusLine("Recording", conversation.recordingAvailability.label)
            StatusLine("Transcript", if (conversation.transcript.isEmpty()) "Not available yet" else "Available")
            StatusLine("Summary", if (conversation.summary.isEmpty()) "Not available yet" else "Available")
        }
    }
}

@Composable
private fun StatusLine(label: String, status: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), color = Color(0xFF718078), style = MaterialTheme.typography.bodyMedium)
        StatusPill(status)
    }
}

@Composable
private fun StatusPill(status: String) {
    Surface(color = Color(0xFFE8F0EA), shape = androidx.compose.foundation.shape.RoundedCornerShape(50)) {
        Text(status, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = Color(0xFF31594D), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EmptySection(message: String) {
    Text(message, modifier = Modifier.padding(horizontal = 4.dp), color = Color(0xFF718078), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun SummarySectionView(section: SummarySection) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(section.heading, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            section.items.forEach { Text("• $it") }
        }
    }
}

@Composable
private fun TranscriptSegmentView(segment: TranscriptSegment) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(segment.speaker, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(formatOffset(segment.startSeconds), style = MaterialTheme.typography.labelMedium)
        }
        Text(segment.text)
        HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun StatusRow(syncStatus: String, recordingStatus: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(syncStatus, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("·", style = MaterialTheme.typography.labelLarge)
        Text(recordingStatus, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun LoadingState() {
    Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator()
        Spacer(Modifier.height(12.dp))
        Text("Loading conversations…")
    }
}

@Composable
private fun EmptyConversationsState() {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("No conversations yet", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("Completed recordings will appear here after capture and sync.")
    }
}

@Composable
private fun ErrorState(message: String, authenticationRequired: Boolean, onSignIn: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("Could not load conversations", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(message, color = MaterialTheme.colorScheme.error)
        if (authenticationRequired) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onSignIn) { Text("Sign in") }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

private fun formatConversationDate(occurredAt: java.time.Instant): String = occurredAt
    .atZone(ZoneId.systemDefault())
    .format(conversationDateFormatter)

private fun formatOffset(seconds: Double): String {
    val totalSeconds = seconds.toLong()
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(Locale.US, bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.1f KB".format(Locale.US, bytes / 1_000.0)
    else -> "$bytes B"
}
