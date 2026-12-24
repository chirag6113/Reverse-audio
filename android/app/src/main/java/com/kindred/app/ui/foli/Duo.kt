package com.kindred.app.ui.foli

import kotlin.random.Random

/** The buddy's half of something it does with Foli. */
enum class Move { Hop, Joy, Wiggle }

/** One moment in an [Act], [at] ms after it began. */
internal class Beat(val at: Long, val foli: FoliLook? = null, val foliSparkle: Sparkle? = null, val buddy: Move? = null, val buddySparkle: Sparkle? = null)

/** Where Foli goes for an [Act]: on the edge of the buddy's card, or right next to the buddy. */
enum class Spot { Card, Side }

/** Something Foli and the buddy do together, like a tiny scene. Without a [spot] each stays where it is. */
internal enum class Act(val ms: Long, val spot: Spot?, vararg val beats: Beat) {
    /** They meet again after a while: the buddy sees Foli first, Foli waves. */
    Hello(
        3_000, null,
        Beat(0, buddy = Move.Hop),
        Beat(350, foli = FoliLook.Wave),
        Beat(1_100, buddy = Move.Joy, buddySparkle = Sparkle.Hearts),
    ),

    /** They saw each other a moment ago. */
    Glance(1_500, null, Beat(250, buddy = Move.Hop)),

    /** One jumps, the other does the same, then both at once. */
    Copycat(
        4_000, null,
        Beat(0, buddy = Move.Hop),
        Beat(650, foli = FoliLook.Cheer),
        Beat(1_600, foli = FoliLook.Laugh, buddy = Move.Wiggle),
        Beat(2_500, foli = FoliLook.Cheer, foliSparkle = Sparkle.Stars, buddy = Move.Joy, buddySparkle = Sparkle.Stars),
    ),

    /** Foli drops by, they are happy about it, and it says goodbye. */
    Visit(
        5_200, Spot.Card,
        Beat(0, foli = FoliLook.Laugh),
        Beat(900, buddy = Move.Joy),
        Beat(1_500, foli = FoliLook.Love, foliSparkle = Sparkle.Hearts),
        Beat(2_300, buddy = Move.Wiggle, buddySparkle = Sparkle.Hearts),
        Beat(3_600, foli = FoliLook.Wave, buddy = Move.Hop),
    ),

    /** The player put Foli down next to the buddy. Afterwards it flies back to its own place. */
    Cuddle(
        3_400, Spot.Side,
        Beat(0, foli = FoliLook.Love, buddy = Move.Joy, buddySparkle = Sparkle.Hearts),
        Beat(900, foliSparkle = Sparkle.Hearts, buddy = Move.Wiggle),
    ),
}

/** Decides when the two do something, so that it stays a small surprise. Kept apart from the UI so it can be tested. Times are in ms. */
internal class Duo(private val random: Random = Random) {
    private var met: Long? = null
    private var nextPlay = Long.MAX_VALUE
    private var last: Act? = null

    /** The player opened the page they are both on. */
    fun meet(now: Long): Act? {
        val before = met
        met = now
        return when {
            before == null || now - before > LONG_AGO -> Act.Hello.also { nextPlay = now + FIRST_PLAY }
            now - before > JUST_NOW -> Act.Glance.also { nextPlay = maxOf(nextPlay, now + FIRST_PLAY / 2) }
            else -> null
        }
    }

    /** What to play now, if it's time. [quiet]: how long the player hasn't touched the screen. [room]: Foli can sit on the buddy's card. */
    fun play(now: Long, quiet: Long, room: Boolean): Act? {
        if (now < nextPlay || quiet < LEFT_ALONE) return null
        nextPlay = now + PAUSE + random.nextLong(PAUSE)
        // Never the same twice, as long as there's a choice.
        return (if (room && last != Act.Visit) Act.Visit else Act.Copycat).also { last = it }
    }

    /** The player just played with them, so that was the surprise for now. */
    fun played(now: Long) { nextPlay = maxOf(nextPlay, now + PAUSE) }

    companion object {
        const val LONG_AGO = 20 * 60_000L
        const val JUST_NOW = 30_000L
        const val FIRST_PLAY = 20_000L
        const val PAUSE = 60_000L
        const val LEFT_ALONE = 6_000L
    }
}
