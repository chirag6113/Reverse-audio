package com.kindred.app.data

import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

// Shapes of the backend's buddy endpoints (backend/lib/buddy/routes.mjs). Growth, bond and ages are
// always decided by the server; the app only shows them.

/** [spark] is what floats around it: hearts, stars, leaves, runes, suns or shards. */
@Serializable
data class EggColors(val main: String = "#FF8F7E", val deep: String = "#5C1F33", val glow: String = "#FFD9DF", val spark: String = "stars")

@Serializable
data class Egg(val id: String, val name: String, val species: String = "", val tagline: String = "", val description: String = "", val colors: EggColors = EggColors())

@Serializable
data class BuddyStage(val number: Int = 2, val name: String = "", val description: String = "")

@Serializable
data class NextStage(val number: Int, val name: String, val story: List<String> = emptyList())

@Serializable
data class Growth(val xp: Int = 0, val progress: Float = 0f, val ready: Boolean = false, val next: NextStage? = null)

@Serializable
data class Bond(val level: Int = 1, val name: String = "", val points: Int = 0, val progress: Float = 0f, val next: String? = null)

@Serializable
data class Trait(val id: String, val name: String, val value: Float = 0f)

@Serializable
data class Warmth(val value: Int = 0, val touchLeft: Int = 0, val wished: Boolean = false, val storyLeft: Int = 0, val readyAt: String = "", val ready: Boolean = false)

@Serializable
data class Reminders(val hello: List<String> = emptyList(), val eggReady: String = "")

@Serializable
data class Buddy(
    val id: String,
    /** "egg" or "active". */
    val status: String,
    val name: String = "",
    val named: Boolean = false,
    val egg: Egg,
    val stage: BuddyStage = BuddyStage(),
    val growth: Growth = Growth(),
    val bond: Bond = Bond(),
    val traits: List<Trait> = emptyList(),
    val warmth: Warmth? = null,
    val hatchedAt: String? = null,
    val days: Int = 0,
    val memories: Int = 0,
    val todayDone: Int = 0,
    val statusLine: String = "",
    val reminders: Reminders = Reminders(),
) {
    val hatched get() = status == "active"
}

@Serializable
data class BuddyMilestone(val id: String, val title: String, val text: String = "")

@Serializable
data class LevelUp(val level: Int = 0, val name: String = "", val text: String = "")

@Serializable
data class Gained(val xp: Int = 0, val bond: Int = 0, val levelUp: LevelUp? = null)

@Serializable
data class BuddyResult(
    val buddy: Buddy? = null,
    val already: Boolean = false,
    val gained: Gained = Gained(),
    val milestones: List<BuddyMilestone> = emptyList(),
    val line: String = "",
)

@Serializable
data class BuddyMessage(val id: Long, val mine: Boolean, val text: String, val mood: String = "happy", val createdAt: String = "")

@Serializable
data class BuddyReply(
    val reply: String,
    val mood: String = "happy",
    val gained: Gained = Gained(),
    val milestones: List<BuddyMilestone> = emptyList(),
    val buddy: Buddy? = null,
)

@Serializable
data class BuddyMemory(
    val id: String,
    val kind: String = "",
    val title: String,
    val text: String = "",
    val stage: Int = 2,
    val favorite: Boolean = false,
    val storyId: String? = null,
    val createdAt: String = "",
) {
    /** Milestones and story moments stay; things it learned can be forgotten. */
    val canForget get() = kind == "fact" || kind == "daily"
}

/** One of today's little moments: a question, a story, a memory or a game. */
@Serializable
data class TodayItem(
    val id: String,
    val kind: String,
    val title: String,
    val done: Boolean = false,
    val text: String = "",
    val question: String? = null,
    val options: List<String> = emptyList(),
    val game: String? = null,
    val memory: BuddyMemory? = null,
    val answer: String? = null,
    val result: String? = null,
)

@Serializable
data class Today(val day: String = "", val resetsAt: String = "", val items: List<TodayItem> = emptyList())

@Serializable
data class TodayResult(
    val item: TodayItem,
    val gained: Gained = Gained(),
    val milestones: List<BuddyMilestone> = emptyList(),
    val already: Boolean = false,
    val buddy: Buddy? = null,
)

/** Comes along with a story reply when the egg or buddy noticed something. */
@Serializable
data class BuddyAside(
    val kind: String,
    val egg: String,
    val name: String = "",
    val stage: Int = 1,
    val line: String = "",
    val gained: Gained = Gained(),
    val warmth: Int? = null,
    val milestones: List<BuddyMilestone> = emptyList(),
    val ready: Boolean = false,
)

/** The server's times ("2026-12-23T10:15:30.000Z") as milliseconds. (java.time needs Android 8.) */
fun isoMillis(text: String?): Long? = text?.let {
    runCatching { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(it.take(19))?.time }.getOrNull()
}
