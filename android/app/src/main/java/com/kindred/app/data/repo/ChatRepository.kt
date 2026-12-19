package com.kindred.app.data.repo

import com.kindred.app.data.local.MessageDao
import com.kindred.app.data.local.MessageEntity
import com.kindred.app.data.model.Character
import com.kindred.app.data.model.ChatMessage
import com.kindred.app.data.model.Sender
import com.kindred.app.data.remote.ChatService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChatRepository @Inject constructor(
    private val dao: MessageDao,
    private val chatService: ChatService,
) {
    fun messages(characterId: String): Flow<List<ChatMessage>> =
        dao.messagesFor(characterId).map { list -> list.map { it.toModel() } }

    suspend fun persist(message: ChatMessage): Long =
        dao.insert(message.toEntity())

    suspend fun clear(characterId: String) = dao.clear(characterId)

    /** Streams reply chunks from the service, given current persisted history. */
    suspend fun streamReply(character: Character, userMessage: String): Flow<String> {
        val history = dao.historyFor(character.id).map { it.toModel() }
        return chatService.streamReply(character, history, userMessage)
    }
}

private fun MessageEntity.toModel() = ChatMessage(
    id = id,
    characterId = characterId,
    sender = Sender.valueOf(sender),
    text = text,
    timestamp = timestamp,
)

private fun ChatMessage.toEntity() = MessageEntity(
    characterId = characterId,
    sender = sender.name,
    text = text,
    timestamp = timestamp,
)
