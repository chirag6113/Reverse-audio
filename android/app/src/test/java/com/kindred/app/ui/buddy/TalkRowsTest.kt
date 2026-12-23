package com.kindred.app.ui.buddy

import com.kindred.app.data.BuddyMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TalkRowsTest {
    private val said = listOf(BuddyMessage(4, true, "hi"), BuddyMessage(5, false, "hello!"))

    @Test fun `both lines keep their place when the answer is done`() {
        val sent = talkRows(null, said, pending = "how are you", problem = null)
        val done = talkRows(null, said + BuddyMessage(6, true, "how are you") + BuddyMessage(7, false, "good!"), null, null)
        assertEquals(sent.map { it.key }, done.map { it.key })
        assertNull(sent.last().text)
    }

    @Test fun `every row has its own key`() {
        val rows = talkRows("Hi!", said, pending = "x", problem = "oops")
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }
}
