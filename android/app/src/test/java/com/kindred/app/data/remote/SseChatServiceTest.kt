package com.kindred.app.data.remote

import com.kindred.app.data.local.SeedData
import com.kindred.app.data.model.ChatMessage
import com.kindred.app.data.model.Sender
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class SseChatServiceTest {

    private lateinit var server: MockWebServer
    private val character = SeedData.characters.first()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun service(baseUrl: String = server.url("/").toString().trimEnd('/')) =
        SseChatService(OkHttpClient(), Json { ignoreUnknownKeys = true }, baseUrl)

    private fun sse(body: String) = MockResponse()
        .setHeader("Content-Type", "text/event-stream")
        .setBody(body)

    @Test
    fun `emits each token until done`() = runBlocking {
        server.enqueue(sse("data: {\"t\":\"Hello\"}\n\ndata: {\"t\":\" there\"}\n\nevent: done\ndata: {}\n\n"))

        val chunks = service().streamReply(character, emptyList(), "Hi").toList()

        assertEquals(listOf("Hello", " there"), chunks)
    }

    @Test
    fun `posts character and history without repeating the new message`() = runBlocking {
        server.enqueue(sse("event: done\ndata: {}\n\n"))
        val history = listOf(
            ChatMessage(characterId = character.id, sender = Sender.CHARACTER, text = "Greeting"),
            // The repository persists the user's message before asking for a reply,
            // so it arrives as the last history item; it must not be sent twice.
            ChatMessage(characterId = character.id, sender = Sender.USER, text = "Who are you?"),
        )

        service().streamReply(character, history, "Who are you?").toList()

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/chat/stream", req.path)
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals(character.name, body["character"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("Who are you?", body["message"]!!.jsonPrimitive.content)
        val sentHistory = body["history"]!!.jsonArray
        assertEquals(1, sentHistory.size)
        assertEquals("CHARACTER", sentHistory[0].jsonObject["sender"]!!.jsonPrimitive.content)
    }

    @Test
    fun `error event fails the flow with the backend message`() = runBlocking {
        server.enqueue(sse("event: error\ndata: {\"message\":\"model not found\"}\n\n"))

        try {
            service().streamReply(character, emptyList(), "Hi").toList()
            fail("expected ChatBackendException")
        } catch (e: ChatBackendException) {
            assertEquals("model not found", e.message)
        }
    }

    @Test
    fun `unreachable backend fails the flow with a helpful message`() = runBlocking {
        val deadUrl = server.url("/").toString().trimEnd('/')
        server.shutdown()

        try {
            service(deadUrl).streamReply(character, emptyList(), "Hi").toList()
            fail("expected ChatBackendException")
        } catch (e: ChatBackendException) {
            assertTrue(e.message!!.contains("Can't reach the chat backend"))
        }
    }
}
