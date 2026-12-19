package com.kindred.app.data.remote

import com.kindred.app.data.model.Character
import com.kindred.app.data.model.ChatMessage
import com.kindred.app.data.model.Sender
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject

/**
 * Offline stand-in for a streaming LLM backend. Emits a canned, context-aware
 * reply word-by-word with small delays so the UI's streaming path is exercised
 * exactly as it would be against real server-sent events.
 */
class MockChatService @Inject constructor() : ChatService {

    override fun streamReply(
        character: Character,
        history: List<ChatMessage>,
        userMessage: String,
    ): Flow<String> = flow {
        delay(350) // "thinking"
        val turnCount = history.count { it.sender == Sender.USER }
        val reply = composeReply(character, userMessage, turnCount)
        for (word in reply.split(" ")) {
            emit("$word ")
            delay(45)
        }
    }

    private fun composeReply(character: Character, userMessage: String, turn: Int): String {
        val trimmed = userMessage.trim()
        val opener = when {
            trimmed.endsWith("?") -> "That's a good question."
            turn == 0 -> "I'm glad you said that."
            else -> "Mm."
        }
        return "$opener ${character.name.substringBefore(' ')} considers you for a moment, " +
            "then answers in character. \u201C${reflect(trimmed)}\u201D " +
            "(This is a local mock reply — wire a real streaming model into ChatService to go live.)"
    }

    private fun reflect(message: String): String =
        if (message.isBlank()) "Say something and I'll pick up the thread."
        else "You said: '" + message.take(80) + "'. Tell me more."
}
