package com.kindred.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Serializable private data class Eggs(val eggs: List<Egg>)
@Serializable private data class Messages(val messages: List<BuddyMessage>)
@Serializable private data class Memories(val memories: List<BuddyMemory>)
@Serializable private data class MemoryEnvelope(val memory: BuddyMemory)
@Serializable private data class ItemEnvelope(val item: TodayItem)

/** The buddy part of the backend. */
@Singleton
class BuddyApi @Inject constructor(private val api: KindredApi, private val json: Json) {
    suspend fun eggs(): List<Egg> = api.send("GET", "/v1/buddy/eggs", null, Eggs.serializer()).eggs
    suspend fun buddy(): BuddyResult = api.send("GET", "/v1/buddy", null, BuddyResult.serializer())

    suspend fun choose(eggId: String) = post("egg") { put("eggId", eggId) }
    suspend fun putBack() = post("egg/return")
    suspend fun touch(count: Int) = post("egg/touch") { put("count", count) }
    suspend fun wish(text: String) = post("egg/wish") { put("text", text) }
    suspend fun hatch() = post("hatch")
    suspend fun name(name: String) = post("name") { put("name", name) }
    suspend fun evolve(to: Int) = post("evolve") { put("to", to) }
    suspend fun care() = post("care")
    suspend fun goodbye(name: String) = post("goodbye") { put("name", name) }

    suspend fun messages(): List<BuddyMessage> = api.send("GET", "/v1/buddy/messages", null, Messages.serializer()).messages
    suspend fun chat(message: String): BuddyReply = api.send("POST", "/v1/buddy/chat", body { put("message", message) }, BuddyReply.serializer())

    suspend fun today(): Today = api.send("GET", "/v1/buddy/today", null, Today.serializer())
    suspend fun open(id: String): TodayItem = api.send("POST", "/v1/buddy/today/${api.enc(id)}/open", "{}", ItemEnvelope.serializer()).item
    suspend fun finish(id: String, answer: String?): TodayResult =
        api.send("POST", "/v1/buddy/today/${api.enc(id)}/finish", body { answer?.let { put("answer", it) } }, TodayResult.serializer())

    suspend fun memories(): List<BuddyMemory> = api.send("GET", "/v1/buddy/memories", null, Memories.serializer()).memories
    suspend fun favorite(id: String, on: Boolean): BuddyMemory =
        api.send("POST", "/v1/buddy/memories/${api.enc(id)}/favorite", body { put("on", on) }, MemoryEnvelope.serializer()).memory
    suspend fun revisit(id: String) = post("memories/${api.enc(id)}/revisit")
    suspend fun forget(id: String) { api.sendRaw("DELETE", "/v1/buddy/memories/${api.enc(id)}", null) }

    /** Counts something for the statistics. It never matters to the player whether this arrives. */
    suspend fun event(name: String, egg: String? = null) {
        try { api.sendRaw("POST", "/v1/events", body { put("name", name); egg?.let { put("egg", it) } }) } catch (_: ApiException) { }
    }

    private suspend fun post(path: String, fields: JsonObjectBuilder.() -> Unit = {}): BuddyResult =
        api.send("POST", "/v1/buddy/$path", body(fields), BuddyResult.serializer())

    private fun body(fields: JsonObjectBuilder.() -> Unit) = json.encodeToString(JsonObject.serializer(), buildJsonObject(fields))
}
