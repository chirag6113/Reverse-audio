package com.kindred.app.data.model

/** A companion character shown in the feed and chatted with. */
data class Character(
    val id: String,
    val name: String,
    val tagline: String,
    val description: String,
    val greeting: String,
    val tags: List<String>,
    val creator: String,
    val chats: String,
    val accentColor: Long,
)

enum class Sender { USER, CHARACTER }

/** A single chat message as shown in the UI. */
data class ChatMessage(
    val id: Long = 0,
    val characterId: String,
    val sender: Sender,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val streaming: Boolean = false,
)
