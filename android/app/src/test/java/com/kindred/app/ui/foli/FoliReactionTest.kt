package com.kindred.app.ui.foli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoliReactionTest {
    private fun react(e: FoliEvent) = reactionTo(e) { it.first() }

    @Test fun `hearting a story gets hearts and a line`() {
        val r = react(FoliEvent.Hearted("Lab Partners"))!!
        assertEquals(FoliLook.Love, r.look)
        assertEquals(Sparkle.Hearts, r.sparkle)
        assertNotNull(r.line)
    }

    @Test fun `while the story is written Foli reads along quietly`() {
        val r = react(FoliEvent.Writing)!!
        assertEquals(FoliLook.Read, r.look)
        assertNull(r.line)
        assertTrue("longer than the longest answer", r.ms >= 60_000)
    }

    @Test fun `chapters and endings are celebrated by name`() {
        assertEquals("Chapter 2! “A walk in the garden”", react(FoliEvent.NewChapter(2, "A walk in the garden"))!!.line)
        assertEquals(Sparkle.Confetti, react(FoliEvent.StoryFinished("T"))!!.sparkle)
        // The buddy is whispering about it: confetti, but no words over its note.
        val quiet = react(FoliEvent.NewChapter(2, "A walk in the garden", quiet = true))!!
        assertNull(quiet.line)
        assertEquals(Sparkle.Confetti, quiet.sparkle)
    }

    @Test fun `nothing playful when something serious is on screen`() {
        for (e in listOf(FoliEvent.Hush, FoliEvent.OutOfCredits)) {
            val r = react(e)!!
            assertEquals(FoliLook.Worried, r.look)
            assertNull(r.line)
            assertNull(r.sparkle)
        }
    }

    @Test fun `backend moods map to looks, unknown ones to happy`() {
        assertEquals(FoliLook.Laugh, FoliLook.of("excited"))
        assertEquals(FoliLook.Love, FoliLook.of("love"))
        assertEquals(FoliLook.Happy, FoliLook.of("grumpy"))
    }
}
