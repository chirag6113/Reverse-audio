package com.kindred.app.data

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Both chats go through here: live over the WebSocket when it's up, plain HTTP when it isn't.
 * A story reply costs a credit, so after a dropped connection we ask the server what happened
 * instead of sending the reply again.
 */
@Singleton
class ChatRepository @Inject constructor(private val api: KindredApi, private val live: LiveSocket) {
    val status get() = live.status
    fun open() = live.open()
    fun close() = live.close()

    /** Sends [text], or asks for a different last reply when it's null. */
    suspend fun turn(session: PlaySession, text: String?, onPartial: (LivePartial?) -> Unit): TurnResult {
        val id = session.playthrough.id
        return try {
            live.ask(if (text != null) "turn" else "regenerate", TurnResult.serializer(), { put("playthroughId", id); text?.let { put("text", it) } }, onPartial)
        } catch (e: NotConnected) {
            if (text != null) api.reply(id, text) else api.regenerate(id)
        } catch (e: ConnectionLost) {
            findAnswer(session, text) // what was already written stays on screen meanwhile
        }
    }

    private suspend fun findAnswer(before: PlaySession, text: String?): TurnResult {
        val last = before.turns.lastOrNull()
        repeat(RECOVER_TRIES) {
            val now = try {
                api.playthrough(before.playthrough.id)
            } catch (e: ApiException) {
                if (!e.offline) throw e
                null // still no connection: keep waiting
            }
            if (now != null && !now.busy) {
                val answer = now.turns.lastOrNull()
                val isNew = if (text != null) answer != null && answer.index > (last?.index ?: -1) && answer.userText == text
                else answer != null && answer.createdAt != last?.createdAt
                if (isNew) return TurnResult(answer!!, now.playthrough, now.credits)
                throw ApiException(0, "dropped", "The connection dropped before the story could answer. Nothing was charged.")
            }
            delay(RECOVER_EVERY_MS)
        }
        throw ApiException(0, "offline", "Can't reach Kindred right now. Check your connection and try again.")
    }

    suspend fun askFoli(message: String, screen: String, history: List<FoliLine>, onPartial: (LivePartial?) -> Unit): FoliReply = try {
        live.ask(
            "foli", FoliReply.serializer(),
            {
                put("message", message)
                put("screen", screen)
                put("history", JsonArray(history.map { buildJsonObject { put("from", it.from); put("text", it.text) } }))
            },
            onPartial,
        )
    } catch (e: NotConnected) {
        api.askFoli(message, screen, history)
    } catch (e: ConnectionLost) {
        throw ApiException(0, "offline", "I lost you for a moment. Can you say that again?")
    }

    suspend fun quickFoli(kind: String): FoliReply = api.quickFoli(kind)
    suspend fun hint(screen: String, storyId: String?, playthroughId: String?): FoliHint? = api.hint(screen, storyId, playthroughId)

    private companion object {
        const val RECOVER_TRIES = 25
        const val RECOVER_EVERY_MS = 2_000L
    }
}
