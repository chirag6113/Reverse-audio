package com.kindred.app.data

import kotlinx.serialization.Serializable

// Shapes of the backend's /v1 API (backend/lib/api.mjs).

@Serializable
data class Credits(
    val free: Int = 0,
    val paid: Int = 0,
    val total: Int = 0,
    val dailyFree: Int = 0,
    val resetsAt: String = "",
    val premium: Boolean = false,
    val premiumUntil: String? = null,
)

@Serializable
data class User(
    val id: String,
    val firstName: String,
    val lastName: String = "",
    val gender: String = "",
    val birthDate: String = "",
    val age: Int? = null,
    val adult: Boolean = false,
    val genres: List<String> = emptyList(),
    val preferredCharacters: List<String> = emptyList(),
    val language: String = "en",
    val credits: Credits = Credits(),
)

@Serializable
data class CategoryRef(val id: String, val name: String)

@Serializable
data class Category(val id: String, val name: String, val stories: Int = 0)

@Serializable
data class Role(
    val id: String,
    val label: String,
    val playerRole: String,
    val characterName: String,
    val characterImage: String = "",
    val characterBio: String = "",
)

@Serializable
data class Story(
    val id: String,
    val title: String,
    val tagline: String = "",
    val intro: String = "",
    val cover: String = "",
    val category: CategoryRef,
    val mature: Boolean = false,
    val premium: Boolean = false,
    val featured: Boolean = false,
    val plays: Int = 0,
    val chapters: Int = 0,
    // Only on the details endpoint:
    val background: String = "",
    val milestones: List<String> = emptyList(),
    val roles: List<Role> = emptyList(),
    val favorite: Boolean = false,
)

@Serializable
data class Playthrough(
    val id: String,
    val storyId: String,
    val storyTitle: String,
    val cover: String = "",
    val roleId: String,
    val roleLabel: String = "",
    val characterName: String = "",
    val characterImage: String = "",
    val playerName: String,
    val stage: Int = 1,
    val chapters: Int = 1,
    val chapterTitle: String = "",
    val completed: Boolean = false,
    val turnCount: Int = 0,
    val updatedAt: String = "",
)

@Serializable
data class Turn(
    val id: Long,
    val index: Int,
    val userText: String? = null,
    val scene: String,
    val speaker: String,
    val dialogue: String,
    val suggestions: List<String> = emptyList(),
    val createdAt: String = "",
)

@Serializable
data class Home(
    val firstName: String,
    val credits: Credits,
    @kotlinx.serialization.SerialName("continue") val continueStories: List<Playthrough> = emptyList(),
    val forYou: List<Story> = emptyList(),
    val trending: List<Story> = emptyList(),
    @kotlinx.serialization.SerialName("new") val newStories: List<Story> = emptyList(),
)

@Serializable
data class StoryDetails(val story: Story, val progress: Playthrough? = null, val locked: Boolean = false)

@Serializable
data class PlaySession(
    val playthrough: Playthrough,
    val turns: List<Turn>,
    val credits: Credits,
    /** The server is still writing the last reply (e.g. you left mid-answer and came back). */
    val busy: Boolean = false,
)

@Serializable
data class TurnResult(
    val turn: Turn,
    val playthrough: Playthrough,
    val credits: Credits,
    /** What the player's egg or buddy made of it, now and then. */
    val buddy: BuddyAside? = null,
)

@Serializable
data class CreditsInfo(
    val credits: Credits,
    val productIds: List<String> = emptyList(),
    val purchasesEnabled: Boolean = false,
    val rewardedAdsEnabled: Boolean = false,
)

/** Onboarding answers sent to POST /v1/onboarding. */
@Serializable
data class OnboardingRequest(
    val firstName: String,
    val lastName: String,
    val gender: String,
    val birthDate: String,
    val genres: List<String>,
    val preferredCharacters: List<String>,
)

// ----- Foli, the guide -----

/** Something Foli offers to do: open_story, continue_story (with [id]), explore, credits, profile or chat. */
@Serializable
data class FoliAction(val type: String, val label: String, val id: String = "")

@Serializable
data class FoliHint(val id: String, val mood: String = "happy", val text: String, val action: FoliAction? = null)

@Serializable
data class FoliReply(val reply: String, val mood: String = "happy", val action: FoliAction? = null, val left: Int = 0)

/** One line of the chat with Foli. [from] is "me" or "foli". */
@Serializable
data class FoliLine(val from: String, val text: String)
