package com.kindred.app.data

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** The live connection and what happens around it: streaming, backup over HTTP, and dropped replies. */
class LiveChatTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val http = CopyOnWriteArrayList<String>()
    private val upgrades = AtomicInteger()

    /** What the server does with a WebSocket message (its text and id); null = no live connection at all. */
    private var live: ((WebSocket, String, String) -> Unit)? = null
    /** Answers to plain HTTP calls, by "METHOD /path". */
    private var rest: (String) -> MockResponse = { MockResponse().setResponseCode(404) }

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/v1/ws") {
                    upgrades.incrementAndGet()
                    val handler = live ?: return MockResponse().setResponseCode(503)
                    return MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("""{"type":"ready"}""") }
                        override fun onMessage(webSocket: WebSocket, text: String) = handler(webSocket, text, json.parseToJsonElement(text).jsonObject["id"]!!.jsonPrimitive.content)
                    })
                }
                val key = "${request.method} ${request.path}"
                http += key
                return rest(key)
            }
        }
        server.start()
    }
    @After fun tearDown() { runCatching { server.shutdown() } }

    private fun repo(): Pair<ChatRepository, LiveSocket> {
        val base = server.url("/").toString().trimEnd('/')
        val client = OkHttpClient()
        val socket = LiveSocket(client, json, base)
        return ChatRepository(KindredApi(client, json, base), socket) to socket
    }

    private val play = """{"id":"p1","storyId":"s1","storyTitle":"T","roleId":"r1","playerName":"Lily","stage":1,"chapters":4}"""
    private fun turn(id: Int, text: String?, at: String = "t$id") = """{"id":$id,"index":${id - 1},${if (text != null) "\"userText\":\"$text\"," else ""}"scene":"Scene.","speaker":"A","dialogue":"Line $id","suggestions":["x","y"],"createdAt":"$at"}"""
    private fun session(busy: Boolean, vararg turns: String) = """{"playthrough":$play,"turns":[${turns.joinToString()}],"credits":{"total":9},"busy":$busy}"""
    private fun result(t: String) = """{"turn":$t,"playthrough":$play,"credits":{"total":9}}"""
    private val before = PlaySession(Playthrough("p1", "s1", "T", roleId = "r1", playerName = "Lily"), listOf(Turn(1, 0, null, "Scene.", "A", "Line 1", createdAt = "t1")), Credits(total = 10))
    private suspend fun LiveSocket.ready() { open(); withTimeout(3_000) { status.first { it == LiveStatus.Live } } }

    @Test fun `a reply streams in over the live connection`() = runBlocking {
        live = { ws, text, id ->
            assertTrue(text.contains("\"type\":\"turn\"") && text.contains("\"playthroughId\":\"p1\"") && text.contains("\"text\":\"Hello\""))
            ws.send("""{"type":"working","id":"$id"}""")
            ws.send("""{"type":"partial","id":"$id","scene":"He turns"}""")
            ws.send("""{"type":"reset","id":"$id"}""")
            ws.send("""{"type":"partial","id":"$id","scene":"He turns.","dialogue":"Oh, it's"}""")
            ws.send("""{"type":"done","id":"$id","result":${result(turn(2, "Hello"))}}""")
        }
        val (chat, socket) = repo()
        socket.ready()
        val seen = mutableListOf<LivePartial?>()
        val r = chat.turn(before, "Hello") { seen += it }
        assertEquals("Line 2", r.turn.dialogue)
        assertEquals(9, r.credits.total)
        assertEquals(listOf("He turns", null, "He turns."), seen.map { it?.scene })
        assertEquals("Oh, it's", seen.last()?.dialogue)
        assertTrue(http.isEmpty())
        socket.close()
    }

    @Test fun `refusals arrive as the same typed errors as HTTP`() = runBlocking {
        live = { ws, _, id -> ws.send("""{"type":"error","id":"$id","status":402,"error":"no_credits","message":"You're out of credits for now.","credits":{"total":0,"dailyFree":15}}""") }
        val (chat, socket) = repo()
        socket.ready()
        try { chat.turn(before, "Hello") {}; fail() } catch (e: ApiException) {
            assertEquals(402, e.code); assertEquals("no_credits", e.error); assertEquals(15, e.credits?.dailyFree)
        }
        socket.close()
    }

    @Test fun `without a live connection it falls back to HTTP`() = runBlocking {
        live = null
        rest = { if (it == "POST /v1/playthroughs/p1/turns") MockResponse().setResponseCode(201).setBody(result(turn(2, "Hello"))) else MockResponse().setResponseCode(500) }
        val (chat, socket) = repo()
        socket.open()
        assertEquals("Line 2", chat.turn(before, "Hello") {}.turn.dialogue)
        assertEquals(listOf("POST /v1/playthroughs/p1/turns"), http)
        socket.close()
    }

    @Test fun `if it drops after sending, the saved answer is picked up and nothing is sent twice`() = runBlocking {
        live = { ws, _, _ -> ws.cancel() }
        var looks = 0
        rest = { MockResponse().setBody(if (++looks == 1) session(true, turn(1, null)) else session(false, turn(1, null), turn(2, "Hello"))) }
        val (chat, socket) = repo()
        socket.ready()
        val r = withTimeout(9_000) { chat.turn(before, "Hello") {} }
        assertEquals("Line 2", r.turn.dialogue)
        assertTrue(http.all { it == "GET /v1/playthroughs/p1" })
        socket.close()
    }

    @Test fun `if it drops and the server never answered, the player is told and can retry`() = runBlocking {
        live = { ws, _, _ -> ws.cancel() }
        rest = { MockResponse().setBody(session(false, turn(1, null))) }
        val (chat, socket) = repo()
        socket.ready()
        try { chat.turn(before, "Hello") {}; fail() } catch (e: ApiException) { assertEquals("dropped", e.error) }
        socket.close()
    }

    @Test fun `a dropped different-reply request is recognised by its new time`() = runBlocking {
        live = { ws, _, _ -> ws.cancel() }
        rest = { MockResponse().setBody(session(false, turn(1, null, at = "later"))) }
        val (chat, socket) = repo()
        socket.ready()
        assertEquals("later", chat.turn(before, null) {}.turn.createdAt)
        socket.close()
    }

    @Test fun `it reconnects by itself`() = runBlocking {
        var first = true
        live = { ws, _, id -> if (first) { first = false; ws.cancel() } else ws.send("""{"type":"done","id":"$id","result":{"reply":"Hi!","mood":"happy","left":3}}""") }
        val (chat, socket) = repo()
        socket.ready()
        try { chat.askFoli("hi", "home", emptyList()) {}; fail() } catch (e: ApiException) { assertTrue(e.offline) }
        withTimeout(5_000) { socket.status.first { it == LiveStatus.Live } }
        val r = async { chat.askFoli("hi again", "home", listOf(FoliLine("me", "hi"))) {} }.await()
        assertEquals("Hi!", r.reply)
        assertNull(r.action)
        assertEquals(2, upgrades.get())
        socket.close()
    }
}
