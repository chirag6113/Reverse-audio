package com.kindred.app.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class KindredApiTest {
    private lateinit var server: MockWebServer
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun api(base: String = server.url("/").toString().trimEnd('/')) = KindredApi(OkHttpClient(), json, base)

    @Test
    fun `home parses the continue and new sections`() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"firstName":"Lily","credits":{"free":15,"paid":20,"total":35},
               "continue":[{"id":"p1","storyId":"s1","storyTitle":"T","roleId":"r1","playerName":"Lily","stage":2,"chapters":4}],
               "forYou":[],"trending":[],
               "new":[{"id":"s1","title":"T","category":{"id":"mystery","name":"Mystery"},"extra":true}]}""",
        ))
        val home = api().home()
        assertEquals("Lily", home.firstName)
        assertEquals(35, home.credits.total)
        assertEquals("p1", home.continueStories.single().id)
        assertEquals("Mystery", home.newStories.single().category.name)
        assertEquals("/v1/home", server.takeRequest().path)
    }

    @Test
    fun `out of credits becomes a typed error with the balance`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(402).setBody("""{"error":"no_credits","message":"You're out of credits for now.","credits":{"total":0,"dailyFree":15}}"""))
        try {
            api().reply("p1", "Hello")
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals(402, e.code)
            assertEquals("no_credits", e.error)
            assertEquals("You're out of credits for now.", e.message)
            assertEquals(15, e.credits?.dailyFree)
        }
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1/playthroughs/p1/turns", req.path)
        assertEquals("""{"text":"Hello"}""", req.body.readUtf8())
    }

    @Test
    fun `signed out and offline are recognisable`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"signed_out","message":"Please sign in again."}"""))
        try { api().me(); fail() } catch (e: ApiException) { assertEquals(401, e.code) }

        val dead = server.url("/").toString().trimEnd('/')
        server.shutdown()
        try { api(dead).home(); fail() } catch (e: ApiException) { assertTrue(e.offline) }
    }

    @Test
    fun `image paths become absolute URLs`() {
        val a = api("http://10.0.2.2:8787")
        assertEquals("http://10.0.2.2:8787/media/characters/aria.jpg", a.imageUrl("/media/characters/aria.jpg"))
        assertEquals(null, a.imageUrl(""))
    }
}
