package com.kindred.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlin.random.Random

/** The live connection isn't available, and nothing was sent: use HTTP instead. */
class NotConnected : Exception("live connection not available")

/** It dropped after the message was sent, so the server may or may not have answered. */
class ConnectionLost : Exception("live connection dropped")

enum class LiveStatus { Off, Connecting, Live, Reconnecting }

/** Text that is still being written. */
data class LivePartial(val scene: String = "", val dialogue: String = "", val reply: String = "")

@Serializable
private data class LiveMessage(
    val type: String,
    val id: String = "",
    val scene: String = "",
    val dialogue: String = "",
    val reply: String = "",
    val status: Int = 0,
    val error: String = "",
    val message: String = "",
    val credits: Credits? = null,
    val result: JsonElement? = null,
    val again: Boolean = false,
)

/**
 * What to show of an answer while it's being written. When the server has to start over for a technical reason
 * (`reset` with `again`), the words stay until the new attempt has caught up, so nothing on screen vanishes.
 * A plain `reset` (the text wasn't allowed) clears it at once.
 */
internal class GrowingText {
    private var shown: LivePartial? = null
    private var keep = 0

    /** The text to show now, or null when nothing changes. */
    fun next(p: LivePartial): LivePartial? = if (p.length < keep) null else { keep = 0; shown = p; p }
    fun startOver() { keep = shown?.length ?: 0 }
    fun clear() { shown = null; keep = 0 }

    private val LivePartial.length get() = scene.length + dialogue.length + reply.length
}

/**
 * The app's one live connection (WebSocket) to the backend, shared by the story screen and Foli's chat.
 * It is open only while a chat is on screen ([open]/[close] are counted) and reconnects by itself.
 */
@Singleton
class LiveSocket @Inject constructor(client: OkHttpClient, private val json: Json, @Named("baseUrl") baseUrl: String) {
    private val client = client.newBuilder().pingInterval(20, TimeUnit.SECONDS).build()
    private val url = baseUrl.replaceFirst("http", "ws") + "/v1/ws"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val waiting = ConcurrentHashMap<String, Channel<LiveMessage>>()
    private val lock = Any()
    private var users = 0
    private var socket: WebSocket? = null
    private var attempt = 0
    private var timer: Job? = null

    private val _status = MutableStateFlow(LiveStatus.Off)
    val status: StateFlow<LiveStatus> = _status.asStateFlow()

    fun open() = synchronized(lock) {
        users++
        if (users == 1) {
            timer?.cancel()
            if (socket == null) { attempt = 0; connect() }
        }
    }

    fun close() = synchronized(lock) {
        users = (users - 1).coerceAtLeast(0)
        if (users == 0) {
            timer?.cancel()
            // A short grace period, so rotating the phone or moving between chats doesn't reconnect.
            timer = scope.launch { delay(GRACE_MS); synchronized(lock) { if (users == 0) drop() } }
        }
    }

    private fun drop() {
        socket?.close(1000, null)
        socket = null
        _status.value = LiveStatus.Off
        abandonAll()
    }

    private fun connect() {
        _status.value = if (attempt == 0) LiveStatus.Connecting else LiveStatus.Reconnecting
        socket = client.newWebSocket(Request.Builder().url(url).build(), Listener())
    }

    private fun lost(ws: WebSocket, giveUp: Boolean) = synchronized(lock) {
        if (ws !== socket) return@synchronized // an old connection we already replaced
        socket = null
        abandonAll()
        if (users == 0 || giveUp) { _status.value = LiveStatus.Off; return@synchronized }
        _status.value = LiveStatus.Reconnecting
        val wait = (FIRST_RETRY_MS shl attempt.coerceAtMost(5)).coerceAtMost(MAX_RETRY_MS) + Random.nextLong(250)
        attempt++
        timer?.cancel()
        timer = scope.launch { delay(wait); synchronized(lock) { if (users > 0 && socket == null) connect() } }
    }

    private fun abandonAll() {
        waiting.values.forEach { it.close() }
    }

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) = synchronized(lock) {
            if (webSocket === socket) { attempt = 0; _status.value = LiveStatus.Live }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val m = runCatching { json.decodeFromString(LiveMessage.serializer(), text) }.getOrNull() ?: return
            waiting[m.id]?.trySend(m)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            lost(webSocket, giveUp = code == SIGNED_OUT)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            // 401: the account is gone. Stop trying; the next HTTP call shows the sign-in screen.
            lost(webSocket, giveUp = response?.code == 401)
        }
    }

    /**
     * Sends one message and waits for its answer. [onPartial] gets the text as it's written, or null when it
     * must be cleared (see [GrowingText]). Throws [NotConnected], [ConnectionLost], or [ApiException] if the server refused.
     */
    suspend fun <T> ask(type: String, result: KSerializer<T>, fields: JsonObjectBuilder.() -> Unit, onPartial: (LivePartial?) -> Unit = {}): T {
        withTimeoutOrNull(CONNECT_WAIT_MS) { status.first { it == LiveStatus.Live } } ?: throw NotConnected()
        val id = UUID.randomUUID().toString()
        val inbox = Channel<LiveMessage>(Channel.UNLIMITED)
        waiting[id] = inbox
        val text = GrowingText()
        try {
            val body: JsonObject = buildJsonObject { put("type", type); put("id", id); fields() }
            val sent = synchronized(lock) { socket }?.send(json.encodeToString(JsonObject.serializer(), body)) ?: false
            if (!sent) throw NotConnected()
            return withTimeoutOrNull(ANSWER_WAIT_MS) {
                for (m in inbox) {
                    when (m.type) {
                        "partial" -> text.next(LivePartial(m.scene, m.dialogue, m.reply))?.let(onPartial)
                        "reset" -> if (m.again) text.startOver() else { text.clear(); onPartial(null) }
                        "done" -> return@withTimeoutOrNull json.decodeFromJsonElement(result, m.result!!)
                        "error" -> throw ApiException(m.status, m.error, m.message, m.credits)
                    }
                }
                throw ConnectionLost()
            } ?: throw ConnectionLost()
        } finally {
            waiting.remove(id)
            inbox.close()
        }
    }

    private companion object {
        const val SIGNED_OUT = 4401
        const val GRACE_MS = 4_000L
        const val FIRST_RETRY_MS = 400L
        const val MAX_RETRY_MS = 8_000L
        const val CONNECT_WAIT_MS = 2_500L
        const val ANSWER_WAIT_MS = 100_000L
    }
}
