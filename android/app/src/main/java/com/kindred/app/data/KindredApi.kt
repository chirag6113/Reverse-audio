package com.kindred.app.data

import java.io.IOException
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Something the backend refused, or couldn't be reached ([code] 0).
 * [error] is the backend's machine code (e.g. "no_credits", "signed_out", "crisis").
 */
class ApiException(val code: Int, val error: String, message: String, val credits: Credits? = null) : IOException(message) {
    val offline get() = code == 0
}

private val ZONE = Regex("[A-Za-z0-9_+\\-/]{1,64}")

/** Adds this install's token, and where in the world it is, to every request. */
class AuthInterceptor @Inject constructor(private val session: SessionStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        // OkHttp calls interceptors on its own worker threads, never the main thread.
        val token = runBlocking { session.token() }
        val req = chain.request().newBuilder()
        if (!token.isNullOrBlank()) req.header("Authorization", "Bearer $token")
        // Lets the server start a new day at the player's own midnight.
        TimeZone.getDefault().id.takeIf { ZONE.matches(it) }?.let { req.header("X-Time-Zone", it) }
        return chain.proceed(req.build())
    }
}

@Serializable private data class ErrorBody(val error: String = "", val message: String = "", val credits: Credits? = null)
@Serializable private data class OnboardingResult(val token: String, val user: User)
@Serializable private data class UserEnvelope(val user: User)
@Serializable private data class Categories(val categories: List<Category>)
@Serializable private data class Stories(val stories: List<Story>)
@Serializable private data class Playthroughs(val playthroughs: List<Playthrough>)
@Serializable private data class FavoriteBody(val on: Boolean)
@Serializable private data class FavoriteResult(val favorite: Boolean)
@Serializable private data class StartBody(val storyId: String, val roleId: String, val playerName: String, val restart: Boolean)
@Serializable private data class TextBody(val text: String)
@Serializable private data class ReportBody(val turnId: Long, val reason: String, val note: String)
@Serializable private data class ProfilePatch(val firstName: String, val lastName: String, val gender: String, val genres: List<String>, val preferredCharacters: List<String>)
@Serializable private data class HintEnvelope(val hint: FoliHint? = null)
@Serializable private data class FoliBody(val message: String, val screen: String, val history: List<FoliLine>)
@Serializable private data class QuickBody(val quick: String)

@Singleton
class KindredApi @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
    @Named("baseUrl") val baseUrl: String,
) {
    private val jsonType = "application/json".toMediaType()

    /** Absolute URL for an image path the backend returned (e.g. "/media/characters/aria.jpg"). */
    fun imageUrl(path: String): String? = path.takeIf { it.isNotBlank() }?.let { if (it.startsWith("http")) it else "$baseUrl$it" }

    /** Stories already seen in a list, so a story's page can open with its picture and words at once. */
    private val seen = ConcurrentHashMap<String, Story>()
    fun seenStory(id: String): Story? = seen[id]
    private fun remember(stories: List<Story>) = stories.forEach { s -> if (seen[s.id]?.roles.isNullOrEmpty()) seen[s.id] = s }

    suspend fun onboard(req: OnboardingRequest): Pair<String, User> {
        val r = send("POST", "/v1/onboarding", json.encodeToString(OnboardingRequest.serializer(), req), OnboardingResult.serializer())
        return r.token to r.user
    }

    suspend fun me(): User = send("GET", "/v1/me", null, UserEnvelope.serializer()).user

    suspend fun updateProfile(firstName: String, lastName: String, gender: String, genres: List<String>, characters: List<String>): User =
        send("PUT", "/v1/me", json.encodeToString(ProfilePatch.serializer(), ProfilePatch(firstName, lastName, gender, genres, characters)), UserEnvelope.serializer()).user

    suspend fun deleteAccount() {
        sendRaw("DELETE", "/v1/me", null)
    }

    suspend fun home(): Home = send("GET", "/v1/home", null, Home.serializer()).also { remember(it.forYou + it.trending + it.newStories) }

    suspend fun categories(): List<Category> = send("GET", "/v1/categories", null, Categories.serializer()).categories

    suspend fun stories(category: String? = null, query: String = ""): List<Story> {
        val params = buildList {
            if (!category.isNullOrBlank()) add("category=${enc(category)}")
            if (query.isNotBlank()) add("q=${enc(query)}")
        }.joinToString("&")
        return send("GET", "/v1/stories" + if (params.isEmpty()) "" else "?$params", null, Stories.serializer()).stories.also(::remember)
    }

    suspend fun story(id: String): StoryDetails = send("GET", "/v1/stories/${enc(id)}", null, StoryDetails.serializer()).also { seen[id] = it.story }

    suspend fun setFavorite(id: String, on: Boolean): Boolean =
        send("POST", "/v1/stories/${enc(id)}/favorite", json.encodeToString(FavoriteBody.serializer(), FavoriteBody(on)), FavoriteResult.serializer()).favorite.also { f -> seen.computeIfPresent(id) { _, s -> s.copy(favorite = f) } }

    suspend fun favorites(): List<Story> = send("GET", "/v1/favorites", null, Stories.serializer()).stories.also(::remember)

    suspend fun startStory(storyId: String, roleId: String, playerName: String, restart: Boolean): PlaySession =
        send("POST", "/v1/playthroughs", json.encodeToString(StartBody.serializer(), StartBody(storyId, roleId, playerName, restart)), PlaySession.serializer())

    suspend fun myStories(status: String): List<Playthrough> =
        send("GET", "/v1/playthroughs?status=${enc(status)}", null, Playthroughs.serializer()).playthroughs

    suspend fun playthrough(id: String): PlaySession = send("GET", "/v1/playthroughs/${enc(id)}", null, PlaySession.serializer())

    suspend fun reply(id: String, text: String): TurnResult =
        send("POST", "/v1/playthroughs/${enc(id)}/turns", json.encodeToString(TextBody.serializer(), TextBody(text)), TurnResult.serializer())

    suspend fun regenerate(id: String): TurnResult =
        send("POST", "/v1/playthroughs/${enc(id)}/regenerate", "{}", TurnResult.serializer())

    suspend fun report(turnId: Long, reason: String, note: String) {
        sendRaw("POST", "/v1/reports", json.encodeToString(ReportBody.serializer(), ReportBody(turnId, reason, note)))
    }

    suspend fun credits(): CreditsInfo = send("GET", "/v1/credits", null, CreditsInfo.serializer())

    suspend fun hint(screen: String, storyId: String? = null, playthroughId: String? = null): FoliHint? =
        send("GET", "/v1/companion/hint?screen=${enc(screen)}" + (storyId?.let { "&storyId=${enc(it)}" } ?: "") + (playthroughId?.let { "&playthroughId=${enc(it)}" } ?: ""), null, HintEnvelope.serializer()).hint

    suspend fun askFoli(message: String, screen: String, history: List<FoliLine>): FoliReply =
        send("POST", "/v1/companion/chat", json.encodeToString(FoliBody.serializer(), FoliBody(message, screen, history)), FoliReply.serializer())

    suspend fun quickFoli(kind: String): FoliReply =
        send("POST", "/v1/companion/chat", json.encodeToString(QuickBody.serializer(), QuickBody(kind)), FoliReply.serializer())

    internal fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    internal suspend fun <T> send(method: String, path: String, body: String?, serializer: KSerializer<T>): T =
        json.decodeFromString(serializer, sendRaw(method, path, body))

    internal suspend fun sendRaw(method: String, path: String, body: String?): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$baseUrl$path")
            .method(method, body?.toRequestBody(jsonType) ?: if (method == "POST" || method == "PUT") "{}".toRequestBody(jsonType) else null)
            .build()
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw ApiException(0, "offline", "Can't reach Kindred right now. Check your connection and try again.")
        }
        response.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) throw toError(it.code, text)
            text
        }
    }

    internal fun toError(code: Int, text: String): ApiException {
        val err = runCatching { json.decodeFromString(ErrorBody.serializer(), text) }.getOrNull()
        val message = err?.message?.takeIf { it.isNotBlank() } ?: when (code) {
            401 -> "Please sign in again."
            in 500..599 -> "Something went wrong on our side. Please try again."
            else -> "Something went wrong (error $code)."
        }
        return ApiException(code, err?.error?.takeIf { it.isNotBlank() } ?: "http_$code", message, err?.credits)
    }
}
