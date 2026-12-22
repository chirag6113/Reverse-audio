package com.kindred.app.data.repo

import com.kindred.app.data.local.SeedData
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CharacterRepositoryTest {

    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun repo(baseUrl: String = server.url("/").toString().trimEnd('/'), offlineOnly: Boolean = false) =
        CharacterRepository(OkHttpClient(), Json { ignoreUnknownKeys = true }, baseUrl, offlineOnly)

    private val body = """
        {"characters":[
          {"id":"rhea","name":"Captain Rhea","tagline":"Commands an empty ship",
           "description":"A lonely captain.","greeting":"Finally, a voice.",
           "tags":["Sci-fi"],"creator":"@me","accentColor":"#123ABC","extra":"ignored"}
        ]}
    """.trimIndent()

    @Test
    fun `loads characters from the backend and parses the card colour`() = runBlocking {
        server.enqueue(MockResponse().setBody(body).setHeader("Content-Type", "application/json"))

        val result = repo().refresh()

        assertTrue(result.fromBackend)
        assertEquals(listOf("rhea"), result.characters.map { it.id })
        val c = result.characters.single()
        assertEquals("Captain Rhea", c.name)
        assertEquals(0xFF123ABC, c.accentColor)
        assertEquals("/characters", server.takeRequest().path)
    }

    @Test
    fun `looks characters up by id after a refresh`() = runBlocking {
        server.enqueue(MockResponse().setBody(body))
        val r = repo()
        r.refresh()
        assertEquals("Captain Rhea", r.character("rhea")?.name)
    }

    @Test
    fun `falls back to built-in characters when the backend is unreachable`() = runBlocking {
        val dead = server.url("/").toString().trimEnd('/')
        server.shutdown()

        val r = repo(dead)
        val result = r.refresh()

        assertFalse(result.fromBackend)
        assertEquals(SeedData.characters.map { it.id }, result.characters.map { it.id })
        assertEquals("Sora", r.character("sora")?.name)
    }

    @Test
    fun `keeps the last good list when a later refresh fails`() = runBlocking {
        server.enqueue(MockResponse().setBody(body))
        server.enqueue(MockResponse().setResponseCode(500))
        val r = repo()
        r.refresh()

        val second = r.refresh()

        assertFalse(second.fromBackend)
        assertEquals(listOf("rhea"), second.characters.map { it.id })
    }

    @Test
    fun `an empty list from the backend is respected`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"characters":[]}"""))
        val result = repo().refresh()
        assertTrue(result.fromBackend)
        assertTrue(result.characters.isEmpty())
    }

    @Test
    fun `offline-only mode never calls the network`() = runBlocking {
        val result = repo(offlineOnly = true).refresh()
        assertEquals(SeedData.characters.size, result.characters.size)
        assertEquals(0, server.requestCount)
        assertNull(repo(offlineOnly = true).character("nope"))
    }
}
