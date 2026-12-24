package com.kindred.app.ui.play

import com.kindred.app.data.BuddyAside
import com.kindred.app.data.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The chat used to flash because an answer changed its identity when it was done. These keep that from coming back. */
class StoryRowsTest {
    private fun turn(i: Int, text: String? = "t$i") = Turn(id = 900L + i * 7, index = i, userText = text, scene = "s$i", speaker = "Nara", dialogue = "d$i")
    private val told = listOf(turn(0, null), turn(1), turn(2))

    @Test fun `an answer keeps its row from sending to finished`() {
        val sent = storyRows(told, "hello", regenerating = false, serverBusy = false)
        val done = storyRows(told + turn(3, "hello"), null, regenerating = false, serverBusy = false)
        assertEquals(sent.map { it.index }, done.map { it.index })
        assertEquals("hello", sent.last().userText); assertTrue(sent.last().writing)
        assertEquals("hello", done.last().userText); assertEquals("d3", done.last().turn?.dialogue)
    }

    @Test fun `rows that were already there are the same objects in value`() {
        val before = storyRows(told, null, regenerating = false, serverBusy = false)
        assertEquals(before, storyRows(told, "hello", regenerating = false, serverBusy = false).dropLast(1))
    }

    @Test fun `a different answer is written in the place of the old one`() {
        val rows = storyRows(told, null, regenerating = true, serverBusy = false)
        assertEquals(listOf(0, 1, 2), rows.map { it.index })
        assertEquals("t2", rows.last().userText); assertNull(rows.last().turn)
    }

    @Test fun `coming back while the server is still writing shows that`() {
        val rows = storyRows(told, null, regenerating = false, serverBusy = true)
        assertEquals(3, rows.last().index); assertNull(rows.last().userText); assertTrue(rows.last().writing)
    }

    @Test fun `the buddy's remark belongs to the newest answer`() {
        val a = BuddyAside(kind = "buddy", egg = "nature", line = "ooh")
        assertEquals(listOf(null, null, a), storyRows(told, null, regenerating = false, serverBusy = false, aside = a).map { it.aside })
    }
}
