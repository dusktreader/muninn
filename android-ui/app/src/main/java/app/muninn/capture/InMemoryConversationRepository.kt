package app.muninn.capture

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class InMemoryConversationRepository(
    initialConversations: List<Conversation> = emptyList(),
) : ConversationRepository {
    private val conversations = initialConversations.associateBy { it.id }.toMutableMap()
    private val listState = MutableStateFlow<RepositoryState<List<ConversationSummary>>>(
        RepositoryState.Loaded(sortedSummaries()),
    )
    private val detailStates = mutableMapOf<String, MutableStateFlow<RepositoryState<Conversation>>>()

    override fun observeConversations(): StateFlow<RepositoryState<List<ConversationSummary>>> = listState

    override fun observeConversation(id: String): StateFlow<RepositoryState<Conversation>> =
        detailStates.getOrPut(id) {
            MutableStateFlow(
                conversations[id]?.let { RepositoryState.Loaded(it) }
                    ?: RepositoryState.Error("Conversation not found"),
            )
        }

    override suspend fun refreshConversations() = Unit

    override suspend fun refreshConversation(id: String) = Unit

    fun replace(conversation: Conversation) {
        conversations[conversation.id] = conversation
        listState.value = RepositoryState.Loaded(sortedSummaries())
        detailStates[conversation.id]?.value = RepositoryState.Loaded(conversation)
    }

    private fun sortedSummaries(): List<ConversationSummary> = conversations.values
        .sortedByDescending { it.occurredAt }
        .map(Conversation::summaryView)
}
