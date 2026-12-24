package com.kindred.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class BlinkerTest {
    private val frame = 1f / 60f

    @Test fun `every blink closes fully, opens fully and never jumps`() {
        repeat(20) { seed ->
            val b = Blinker(Random(seed)); var last = b.lid; var shut = 0; var wasShut = false
            repeat(60 * 60) {
                b.step(frame)
                assertTrue(b.lid in 0f..1f)
                assertTrue("jumped by ${abs(b.lid - last)}", abs(b.lid - last) < 0.32f)
                if (b.lid == 1f && !wasShut) shut++
                wasShut = b.lid == 1f; last = b.lid
            }
            assertTrue("$shut blinks a minute", shut in 9..32)
        }
    }

    @Test fun `a slow phone still sees the eyes close`() {
        val b = Blinker(Random(1)); var most = 0f
        repeat(20 * 20) { b.step(0.05f); most = maxOf(most, b.lid) }
        assertTrue(most > 0.9f)
    }

    @Test fun `asleep keeps them shut and waking opens them gently`() {
        val b = Blinker(Random(2))
        repeat(60) { b.step(frame, asleep = true) }
        repeat(600) { b.step(frame, asleep = true); assertEquals(1f, b.lid, 0f) }
        var last = 1f
        repeat(30) { b.step(frame); assertTrue(last - b.lid < 0.2f); last = b.lid }
        assertEquals(0f, b.lid, 0.001f)
    }

    @Test fun `after a laugh the eyes open from shut`() {
        val b = Blinker(Random(3)); b.openFromShut()
        assertEquals(1f, b.lid, 0f)
        b.step(frame); assertEquals(1f, b.lid, 0f)
        repeat(12) { b.step(frame) }
        assertEquals(0f, b.lid, 0.001f)
    }

    @Test fun `a new face only ever appears behind closed eyes`() {
        repeat(40) { seed ->
            val b = Blinker(Random(seed)); repeat(seed * 9) { b.step(frame) } // also in the middle of another blink
            var last = b.lid; var swapped = -1; var frames = 0
            b.closeThen(0.15f) { swapped = frames }
            while (frames < 60) {
                b.step(frame); frames++
                assertTrue("jumped by ${abs(b.lid - last)}", abs(b.lid - last) < 0.32f)
                if (swapped >= 0 && frames - 1 - swapped < 9) assertEquals("open during the fade", 1f, b.lid, 0f)
                last = b.lid
            }
            assertTrue("took $swapped frames", swapped in 0..6)
        }
    }

    @Test fun `asking for a new face twice shows the newest once`() {
        val b = Blinker(Random(4)); val shown = mutableListOf<String>()
        b.closeThen { shown += "a" }; b.step(frame); b.closeThen { shown += "b" }
        repeat(60) { b.step(frame) }
        assertEquals(listOf("b"), shown)
    }
}
