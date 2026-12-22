package com.kindred.app.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.model.Character
import com.kindred.app.data.model.ChatMessage
import com.kindred.app.data.model.Sender
import com.kindred.app.data.repo.CharacterRepository
import com.kindred.app.data.repo.ChatRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChatUiState(
    val character: Character? = null,
    val messages: List<ChatMessage> = emptyList(),
    val streamingText: String? = null,
    val sending: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val chatRepository: ChatRepository,
    private val characterRepository: CharacterRepository,
) : ViewModel() {

    private var character: Character? = null
    private val streaming = MutableStateFlow<String?>(null)
    private val sending = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private var loading = false

    fun load(characterId: String) {
        if (character != null || loading) return
        loading = true
        viewModelScope.launch {
            val c = characterRepository.character(characterId) ?: return@launch
            character = c
            // Seed the greeting as the first message if this is a fresh conversation.
            if (chatRepository.messages(c.id).first().isEmpty()) {
                chatRepository.persist(
                    ChatMessage(characterId = c.id, sender = Sender.CHARACTER, text = c.greeting),
                )
            }
            combine(chatRepository.messages(c.id), streaming, sending, error) { msgs, stream, isSending, err ->
                ChatUiState(
                    character = c,
                    messages = msgs,
                    streamingText = stream,
                    sending = isSending,
                    error = err,
                )
            }.collect { _uiState.value = it }
        }
    }

    fun send(text: String) {
        val c = character ?: return
        if (text.isBlank() || sending.value) return
        viewModelScope.launch {
            sending.value = true
            error.value = null
            chatRepository.persist(
                ChatMessage(characterId = c.id, sender = Sender.USER, text = text.trim()),
            )
            val builder = StringBuilder()
            streaming.value = ""
            try {
                chatRepository.streamReply(c, text.trim()).collect { chunk ->
                    builder.append(chunk)
                    streaming.value = builder.toString()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = e.message ?: "Something went wrong getting a reply."
            } finally {
                // Keep whatever arrived, even if the stream broke part-way.
                val reply = builder.toString().trim()
                if (reply.isNotEmpty()) {
                    withContext(NonCancellable) {
                        chatRepository.persist(
                            ChatMessage(characterId = c.id, sender = Sender.CHARACTER, text = reply),
                        )
                    }
                }
                streaming.value = null
                sending.value = false
            }
        }
    }

    fun dismissError() {
        error.value = null
    }
}
