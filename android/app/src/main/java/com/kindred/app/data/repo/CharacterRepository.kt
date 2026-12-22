package com.kindred.app.data.repo

import com.kindred.app.data.local.SeedData
import com.kindred.app.data.model.Character
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Serializable
internal data class CharacterDto(
    val id: String,
    val name: String,
    val tagline: String = "",
    val description: String = "",
    val greeting: String = "",
    val tags: List<String> = emptyList(),
    val creator: String = "@studio",
    val accentColor: String = "#E23B5A",
)

@Serializable
internal data class CharacterListDto(val characters: List<CharacterDto>)

/** What a refresh produced: the list to show, and whether it came from the backend. */
data class CharacterFeed(val characters: List<Character>, val fromBackend: Boolean)

/**
 * Characters are managed in the backend's admin panel and served at GET /characters.
 * If the backend can't be reached, the last list it sent is kept; before any
 * successful load, the built-in [SeedData] characters are shown instead.
 */
@Singleton
class CharacterRepository @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
    @Named("chatBaseUrl") private val baseUrl: String,
    @Named("offlineOnly") private val offlineOnly: Boolean,
) {
    private val lock = Mutex()
    private var cached: List<Character>? = null

    suspend fun refresh(): CharacterFeed = lock.withLock {
        if (offlineOnly) return CharacterFeed(SeedData.characters, fromBackend = false)
        val fetched = runCatching { fetch() }.getOrNull()
        if (fetched != null) {
            cached = fetched
            CharacterFeed(fetched, fromBackend = true)
        } else {
            CharacterFeed(cached ?: SeedData.characters, fromBackend = false)
        }
    }

    suspend fun character(id: String): Character? {
        val known = lock.withLock { cached }
        return (known ?: refresh().characters).firstOrNull { it.id == id } ?: SeedData.byId(id)
    }

    private suspend fun fetch(): List<Character> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$baseUrl/characters").get().build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            val body = response.body?.string().orEmpty()
            json.decodeFromString(CharacterListDto.serializer(), body).characters.map { it.toModel() }
        }
    }
}

private fun CharacterDto.toModel() = Character(
    id = id,
    name = name,
    tagline = tagline,
    description = description,
    greeting = greeting,
    tags = tags,
    creator = creator,
    chats = "",
    accentColor = parseColor(accentColor),
)

/** "#RRGGBB" -> 0xFFRRGGBB; anything else falls back to the brand red. */
internal fun parseColor(hex: String): Long {
    val digits = hex.removePrefix("#")
    return if (digits.length == 6) digits.toLongOrNull(16)?.let { 0xFF000000 or it } ?: 0xFFE23B5A
    else 0xFFE23B5A
}
