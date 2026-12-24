package com.kindred.app.ui.foli

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** When Foli and the buddy greet each other and play. */
class DuoTest {
    private val duo = Duo(Random(1))
    private val quiet = 10_000L

    @Test fun `a real hello once, then a glance, and nothing right after`() {
        assertEquals(Act.Hello, duo.meet(0))
        assertNull(duo.meet(10_000)) // back from another tab
        assertEquals(Act.Glance, duo.meet(60_000))
        assertEquals(Act.Hello, duo.meet(60_000 + Duo.LONG_AGO + 1))
    }

    @Test fun `they don't play before they have met`() = assertNull(duo.play(1_000_000, quiet, room = true))

    @Test fun `they play while the player rests, not while the player is busy`() {
        duo.meet(0)
        assertNull(duo.play(Duo.FIRST_PLAY - 1, quiet, room = true))
        assertNull(duo.play(Duo.FIRST_PLAY, quiet = 500, room = true))
        assertEquals(Act.Visit, duo.play(Duo.FIRST_PLAY, quiet, room = true))
    }

    @Test fun `there is a pause between two games, and they take turns`() {
        duo.meet(0)
        duo.play(Duo.FIRST_PLAY, quiet, room = true)
        assertNull(duo.play(Duo.FIRST_PLAY + Duo.PAUSE - 1, quiet, room = true))
        assertEquals(Act.Copycat, duo.play(Duo.FIRST_PLAY + Duo.PAUSE * 2, quiet, room = true))
        assertEquals(Act.Visit, duo.play(Duo.FIRST_PLAY + Duo.PAUSE * 4, quiet, room = true))
    }

    @Test fun `after the player played with them they take a break`() {
        duo.meet(0)
        duo.played(Duo.FIRST_PLAY)
        assertNull(duo.play(Duo.FIRST_PLAY + quiet, quiet, room = true))
        assertEquals(Act.Visit, duo.play(Duo.FIRST_PLAY + Duo.PAUSE, quiet, room = true))
    }

    @Test fun `without room on the card Foli stays where it is`() {
        duo.meet(0)
        assertEquals(Act.Copycat, duo.play(Duo.FIRST_PLAY, quiet, room = false))
    }

    @Test fun `every scene runs in order, has a part for the buddy, and leaves time for the last moment`() = Act.entries.forEach { act ->
        val times = act.beats.map { it.at }
        assertEquals(act.name, times.sorted(), times)
        assertTrue(act.name, act.beats.any { it.buddy != null })
        assertTrue(act.name, act.ms - times.last() >= 1_000)
        assertTrue(act.name, act.ms <= 6_000)
        // A pose needs time to be seen before the next one.
        act.beats.filter { it.foli != null }.zipWithNext { a, b -> assertTrue(act.name, b.at - a.at >= 600) }
    }

    @Test fun `looking towards the other one`() {
        assertEquals(Offset(-1f, -0.5f), towards(Offset(600f, 1200f), Offset(100f, 1050f), 300f))
        assertEquals(Offset(0f, 0f), towards(Offset(5f, 5f), Offset(5f, 5f), 300f))
    }
}
