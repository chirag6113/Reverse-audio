package com.kindred.app.data.remote

import com.kindred.app.data.model.Character
import com.kindred.app.data.model.ChatMessage
import com.kindred.app.data.model.Sender
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import javax.inject.Inject
import javax.inject.Named

/** The chat backend reported an error, or could not be reached. */
class ChatBackendException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

@Serializable
internal data class ChatRequest(
    val character: CharacterDto,
    val history: List<HistoryItem>,
    val message: String,
)

@Serializable
internal data class CharacterDto(val id: String, val name: String, val description: String, val greeting: String)

@Serializable
internal data class HistoryItem(val sender: String, val text: String)

/**
 * Live [ChatService]: POSTs the conversation to the Kindred backend's
 * `/chat/stream` endpoint and turns its Server-Sent Events into a token flow.
 * See ../backend/server.mjs for the event contract.
 */
class SseChatService @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
    @Named("chatBaseUrl") private val baseUrl: String,
) : ChatService {

    override fun streamReply(
        character: Character,
        history: List<ChatMessage>,
        userMessage: String,
    ): Flow<String> = callbackFlow {
        val message = userMessage.trim()
        // The new message is already persisted as the last history item; send it once, as `message`.
        val prior = history.dropLastWhile { it.sender == Sender.USER && it.text.trim() == message }
        val payload = ChatRequest(
            character = CharacterDto(character.id, character.name, character.description, character.greeting),
            history = prior.map { HistoryItem(it.sender.name, it.text) },
            message = message,
        )
        val request = Request.Builder()
            .url("$baseUrl/chat/stream")
            .header("Accept", "text/event-stream")
            .post(json.encodeToString(payload).toRequestBody("application/json".toMediaType()))
            .build()

        val listener = object : EventSourceListener() {
            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                when (type) {
                    null, "message" -> {
                        val token = runCatching {
                            json.parseToJsonElement(data).jsonObject["t"]?.jsonPrimitive?.content
                        }.getOrNull()
                        if (token != null) trySend(token)
                    }
                    "done" -> close()
                    "error" -> {
                        val msg = runCatching {
                            json.parseToJsonElement(data).jsonObject["message"]?.jsonPrimitive?.content
                        }.getOrNull() ?: "The chat backend reported an error."
                        close(ChatBackendException(msg))
                    }
                }
            }

            override fun onClosed(eventSource: EventSource) {
                close()
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                val detail = when {
                    response != null && !response.isSuccessful ->
                        "The chat backend returned HTTP ${response.code}."
                    else -> "Can't reach the chat backend at $baseUrl. Is it running?"
                }
                close(ChatBackendException(detail, t))
            }
        }

        val eventSource = EventSources.createFactory(client).newEventSource(request, listener)
        awaitClose { eventSource.cancel() }
    }
}
