package com.kindred.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GrowingTextTest {
    private fun p(s: String) = LivePartial(dialogue = s)

    @Test fun `starting over never makes the text shorter`() {
        val t = GrowingText()
        assertEquals(p("Hello th"), t.next(p("Hello th")))
        t.startOver()
        assertNull(t.next(p("Oh")))
        assertNull(t.next(p("Oh hi y")))
        assertEquals(p("Oh hi you"), t.next(p("Oh hi you")))
        assertEquals(p("Oh hi you there"), t.next(p("Oh hi you there")))
    }

    @Test fun `text that isn't allowed is gone at once and doesn't hold back what follows`() {
        val t = GrowingText()
        t.next(p("something long")); t.clear()
        assertEquals(p("Hi"), t.next(p("Hi")))
    }
}
