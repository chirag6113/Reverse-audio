package com.kindred.app.data.remote

import com.kindred.app.data.model.Character
import com.kindred.app.data.model.ChatMessage
import kotlinx.coroutines.flow.Flow

/**
 * Abstraction over the reply source. The first slice uses [MockChatService];
 * a real implementation would open an SSE stream to the backend
 * (e.g. POST /chat/send_msg_stream) and emit tokens as they arrive.
 */
interface ChatService {
    /**
     * Streams a reply token-by-token for [userMessage], given the character
     * and the prior conversation. Each emitted String is the next chunk to append.
     */
    fun streamReply(
        character: Character,
        history: List<ChatMessage>,
        userMessage: String,
    ): Flow<String>
}
