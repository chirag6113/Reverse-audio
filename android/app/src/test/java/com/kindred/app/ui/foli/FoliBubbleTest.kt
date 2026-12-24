package com.kindred.app.ui.foli

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Foli's words don't cover the buddy on Home. Foli floats at the bottom; its head is at 1160 and the tab bar starts at 1350. */
class FoliBubbleTest {
    private fun hides(card: Rect?) = hides(head = 1160f, avoid = card, floor = 1350f, tall = 300f, room = 165f)

    @Test fun `words above Foli would hide a card there`() = assertTrue(hides(Rect(40f, 950f, 680f, 1165f)))

    @Test fun `nothing to keep clear, or the card is somewhere else`() {
        assertFalse(hides(null))
        assertFalse(hides(Rect(40f, 300f, 680f, 520f))) // scrolled up
        assertFalse(hides(Rect(40f, 1200f, 680f, 1420f))) // lower than Foli's head
    }

    @Test fun `without room under the card the words stay above`() = assertFalse(hides(Rect(40f, 1000f, 680f, 1240f)))

    @Test fun `the bubble moves under the card but not over the tab bar`() {
        assertEquals(1171f, lower(1100f, Rect(40f, 950f, 680f, 1165f), lowest = 1200f), 0f)
        assertEquals(1200f, lower(1100f, Rect(40f, 950f, 680f, 1230f), lowest = 1200f), 0f)
        assertEquals(1190f, lower(1190f, null, lowest = 1200f), 0f)
    }
}
