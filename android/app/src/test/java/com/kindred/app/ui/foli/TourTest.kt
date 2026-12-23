package com.kindred.app.ui.foli

import org.junit.Assert.assertEquals
import org.junit.Test

/** Stops in order: home, explore, buddy, library, profile. */
class TourTest {
    @Test fun `on its way to a stop the pages in between don't matter`() {
        assertEquals(0, tourAt("profile", at = 0, reached = false))
        assertEquals(1, tourAt("home", at = 1, reached = false))
    }

    @Test fun `staying on the stop's page changes nothing`() = assertEquals(2, tourAt("buddy", at = 2, reached = true))

    @Test fun `opening another stop's page carries on from there`() = assertEquals(3, tourAt("library", at = 0, reached = true))

    @Test fun `opening a story ends the tour`() = assertEquals(-1, tourAt("story", at = 0, reached = true))
}
