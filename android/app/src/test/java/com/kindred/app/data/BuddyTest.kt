package com.kindred.app.data

import com.kindred.app.ui.buddy.EggCracks
import com.kindred.app.ui.buddy.ageOf
import com.kindred.app.ui.buddy.firstWords
import com.kindred.app.ui.buddy.nestCracks
import com.kindred.app.ui.buddy.nestLine
import com.kindred.app.ui.buddy.personality
import com.kindred.app.ui.buddy.timeUntil
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class BuddyTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val egg = Egg("love", "Love Egg", "Rosalet")
    private fun inNest(warmth: Warmth) = Buddy("b1", "egg", egg = egg, warmth = warmth)
    private val pip = Buddy("b1", "active", "Pip", true, egg)
    private fun hourOf(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.HOUR_OF_DAY)

    @Test fun `reads what the server really sends`() {
        val r = json.decodeFromString(
            BuddyResult.serializer(),
            """{"buddy":{"id":"c1","status":"active","name":"Pip","named":true,"egg":{"id":"love","name":"Love Egg","species":"Rosalet","tagline":"t","description":"d","colors":{"main":"#F58CA0","deep":"#7A2340","glow":"#FFC3CC","spark":"hearts"}},
              "stage":{"number":3,"name":"Little Buddy","description":"d"},"growth":{"xp":130,"from":120,"to":500,"progress":0.03,"ready":false,"next":{"number":4,"name":"Growing Buddy","story":["a","b"]}},
              "bond":{"level":2,"name":"It knows your voice","points":21,"progress":0.03,"next":"Playmates"},"traits":[{"id":"calm","name":"Calm","value":0.2}],"warmth":null,"hatchedAt":"2026-12-23T10:15:30.000Z",
              "days":1,"memories":4,"todayDone":0,"statusLine":"Hi","reminders":{"hello":["h"],"eggReady":"e"}},"milestones":[{"id":"m","title":"T","text":"x"}]}""",
        )
        assertTrue(r.buddy!!.hatched)
        assertEquals(4, r.buddy!!.growth.next!!.number)
        assertEquals("hearts", r.buddy!!.egg.colors.spark)
        assertNull(r.buddy!!.warmth)
        assertNull(json.decodeFromString(BuddyResult.serializer(), """{"buddy":null,"milestones":[]}""").buddy)
    }

    @Test fun `the offline copy survives a round trip`() {
        assertEquals(pip, json.decodeFromString(Buddy.serializer(), json.encodeToString(Buddy.serializer(), pip)))
    }

    @Test fun `server times are read as UTC`() {
        assertEquals(1_798_020_930_000L, isoMillis("2026-12-23T10:15:30.000Z"))
        assertNull(isoMillis("soon")); assertNull(isoMillis(null))
    }

    @Test fun `waiting times read naturally`() {
        val now = isoMillis("2026-12-23T10:00:00.000Z")!!
        assertEquals("any moment now", timeUntil("2026-12-23T10:00:30.000Z", now))
        assertEquals("about 5 minutes", timeUntil("2026-12-23T10:05:00.000Z", now))
        assertEquals("about 2 h", timeUntil("2026-12-23T12:00:00.000Z", now))
        assertEquals("about 2 h 10 min", timeUntil("2026-12-23T12:10:00.000Z", now))
        assertEquals("a while", timeUntil("", now))
    }

    @Test fun `reminders are three at most, in the evening, further and further apart`() {
        val now = System.currentTimeMillis()
        val times = (0..3).map { BuddyReminders.nextReminder(pip, it, now) }
        assertNull(times[3])
        times.take(3).forEach { assertEquals(18, hourOf(it!!)) }
        assertTrue(times[0]!! > now && times[1]!! > times[0]!! && times[2]!! > times[1]!!)
    }

    @Test fun `an egg reminds once, never at night`() {
        val now = System.currentTimeMillis()
        for (h in 0..23) {
            val ready = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, 30) }
            val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(ready.time)
            val at = BuddyReminders.nextReminder(inNest(Warmth(readyAt = iso)), 0, now)!!
            assertTrue("$h -> ${hourOf(at)}", hourOf(at) in 9..21)
            assertTrue(at >= ready.timeInMillis - 1_000)
        }
        assertNull(BuddyReminders.nextReminder(inNest(Warmth(readyAt = "2026-12-23T10:00:00.000Z")), 1, now))
    }

    @Test fun `only things it learned can be forgotten`() {
        assertTrue(BuddyMemory("1", "fact", "t").canForget); assertTrue(BuddyMemory("1", "daily", "t").canForget)
        listOf("hatched", "named", "wish", "bond", "evolution", "milestone", "story").forEach { assertFalse(it, BuddyMemory("1", it, "t").canForget) }
    }

    @Test fun `its first word is your name`() {
        assertEquals(listOf("L…", "Li…", "Lily!"), firstWords("Lily"))
        assertEquals(listOf("B…", "Bo!"), firstWords("Bo"))
        assertEquals("Hi!", firstWords("  ").last())
    }

    @Test fun `the egg shows its warmth step by step`() {
        val lines = listOf(0, 10, 30, 50, 70, 85).map { nestLine(Warmth(it)) } + nestLine(Warmth(100, ready = true))
        assertEquals(lines.size, lines.toSet().size)
        assertEquals(0f, nestCracks(60), 0f)
        assertTrue(nestCracks(75) > 0f && nestCracks(100) == 0.5f)
    }

    @Test fun `every age is bigger and steadier than the one before`() {
        val ages = (2..5).map(::ageOf)
        ages.zipWithNext().forEach { (a, b) -> assertTrue(b.size > a.size && b.wobble < a.wobble) }
    }

    @Test fun `personality names the two strongest sides`() {
        assertEquals("calm and curious", personality(pip.copy(traits = listOf(Trait("a", "Brave", 0.1f), Trait("b", "Calm", 0.5f), Trait("c", "Curious", 0.4f)))))
    }

    @Test fun `each egg cracks in its own way, always the same`() {
        assertEquals(EggCracks("love".hashCode()).belt, EggCracks("love".hashCode()).belt)
        assertNotEquals(EggCracks("love".hashCode()).belt, EggCracks("dream".hashCode()).belt)
    }
}
