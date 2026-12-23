package com.kindred.app.ui.play

import androidx.compose.runtime.Immutable
import com.kindred.app.data.BuddyAside
import com.kindred.app.data.Turn

/**
 * One exchange in the story: what you said and what came back. While the answer is still being written [turn] is null.
 * [index] is the place in the story, known before the server has answered, so the row you see being written is the
 * very same row afterwards.
 */
@Immutable
data class StoryRow(val index: Int, val userText: String?, val turn: Turn?, val aside: BuddyAside? = null) {
    val writing get() = turn == null
}

internal fun storyRows(turns: List<Turn>, pending: String?, regenerating: Boolean, serverBusy: Boolean, aside: BuddyAside? = null): List<StoryRow> {
    val told = turns.mapIndexed { i, t -> StoryRow(t.index, t.userText, t, aside.takeIf { i == turns.lastIndex }) }
    val last = told.lastOrNull()
    return when {
        regenerating && last != null -> told.dropLast(1) + last.copy(turn = null)
        pending != null || serverBusy -> told + StoryRow((last?.index ?: -1) + 1, pending, null)
        else -> told
    }
}
