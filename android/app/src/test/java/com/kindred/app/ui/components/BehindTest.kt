package com.kindred.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BehindTest {
    @Test fun `catches up without overshooting, also when more arrives on the way`() {
        val b = Behind(); b.changed(60); var last = b.px
        repeat(10) { b.step(1f / 60); assertTrue(b.px in 0f..last); last = b.px }
        b.changed(60); last = b.px
        var frames = 0
        while (b.px != 0f) { b.step(1f / 60); assertTrue(b.px in 0f..last); last = b.px; frames++ }
        assertTrue("took $frames frames", frames in 5..30)
    }

    @Test fun `getting smaller is soft too`() {
        val b = Behind(); b.changed(-80); b.step(1f / 60)
        assertTrue(b.px > -80f && b.px < -50f)
        repeat(60) { b.step(1f / 60) }
        assertEquals(0f, b.px, 0f)
    }

    @Test fun `only what the neighbours did counts, not the keyboard`() {
        assertEquals(60, pushedUp(fromBottom = 60, taller = 0))      // a new line in a full chat
        assertEquals(0, pushedUp(fromBottom = 0, taller = -500))     // the keyboard opens under a full chat
        assertEquals(0, pushedUp(fromBottom = -500, taller = -500))  // and under a short one
        assertEquals(60, pushedUp(fromBottom = 60, taller = -300))   // both at once
        assertEquals(0, pushedUp(fromBottom = 0, taller = 0))
    }

    @Test fun `a sent message gives its lines back softly, typing takes them at once`() {
        assertEquals(45f, stillToGive(0f, 45), 0f)   // two lines sent, one left
        assertEquals(60f, stillToGive(15f, 45), 0f)  // again, before the first was done
        assertEquals(0f, stillToGive(20f, -45), 0f)  // a new line while shrinking: no gap above it
        assertEquals(0f, stillToGive(0f, -45), 0f)
    }
}
