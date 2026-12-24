package com.kindred.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kindred.app.ui.foli.rememberMotionAllowed
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The conversation in all three chats (story, Foli, buddy).
 *
 * It is laid out from the bottom up, so the newest message stays where it is while it grows, the keyboard opens or
 * the reply tray changes size: nothing has to be scrolled after the fact, which is what used to make it flash.
 * Somebody reading further up is left alone; only [follow] (you just sent something) always goes to the newest.
 *
 * [key] must stay the same from the moment a message is sent until long after it has been answered.
 */
@Composable
fun <T> ChatColumn(
    rows: List<T>,
    key: (T) -> Any,
    follow: Boolean,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    spacing: Dp = 10.dp,
    list: LazyListState = rememberLazyListState(),
    row: @Composable (T) -> Unit,
) {
    val motion = rememberMotionAllowed()
    val known = remember { rows.mapTo(HashSet()) { key(it) } } // what was there when the chat opened doesn't need an entrance
    val seen = remember { arrayOf(rows.lastOrNull()?.let(key)) }
    val newest = rows.lastOrNull()?.let(key)
    SideEffect {
        if (newest != seen[0]) {
            if (follow || list.atNewest()) list.requestScrollToItem(0) // applied in this same frame
            seen[0] = newest
        }
    }
    val above = PaddingValues(
        start = contentPadding.calculateStartPadding(LocalLayoutDirection.current), end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
        top = contentPadding.calculateTopPadding() + SPARE, bottom = contentPadding.calculateBottomPadding(),
    )
    LazyColumn(modifier.softTop(20.dp).then(SlideElement(list, motion)), list, above, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(spacing, Alignment.Top)) {
        items(rows.size, key = { key(rows[rows.lastIndex - it]) }) { i ->
            val r = rows[rows.lastIndex - i]
            val fresh = remember { motion && known.add(key(r)) }
            Box(Modifier.fillMaxWidth().appear(fresh)) { row(r) }
        }
    }
}

private fun LazyListState.atNewest() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset < 200

/** Fades in once, when [on] was true the first time it was shown. */
@Composable
fun Modifier.appear(on: Boolean): Modifier {
    val alpha = remember { Animatable(if (on) 0f else 1f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(180)) }
    return graphicsLayer { this.alpha = alpha.value }
}

/** The list is this much taller than what you see, upwards, so that sliding it down never uncovers an empty strip. */
private val SPARE = 240.dp

/**
 * When a new line or message pushes the conversation up, everything slides there together instead of jumping. Only
 * the picture moves: the rows are laid out once, in their final place, so they can't overlap and nothing is
 * measured again on the way.
 */
private data class SlideElement(val list: LazyListState, val on: Boolean) : ModifierNodeElement<SlideNode>() {
    override fun create() = SlideNode(list, on)
    override fun update(node: SlideNode) { node.list = list; node.on = on }
}

private class SlideNode(var list: LazyListState, var on: Boolean) : Modifier.Node(), LayoutModifierNode {
    private val behind = Behind()
    private var job: Job? = null
    private var tops = HashMap<Any, Int>() // the upper edge of each row, counted from the bottom
    private var height = 0

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val spare = SPARE.roundToPx()
        val tall = constraints.maxHeight + spare
        val p = measurable.measure(constraints.copy(minHeight = tall, maxHeight = tall))
        Snapshot.withoutReadObservation { rowsMoved(constraints.maxHeight, spare) }
        return layout(p.width, constraints.maxHeight) { p.placeWithLayer(0, 0) { translationY = behind.px.roundToInt().toFloat() - spare } }
    }

    private fun rowsMoved(newHeight: Int, spare: Int) {
        val rows = list.layoutInfo.visibleItemsInfo
        val same = rows.firstOrNull { it.key in tops }
        if (on && !list.isScrollInProgress && same != null) {
            // The keyboard or the reply tray may resize the list at the same time; that already moves smoothly by itself.
            val up = pushedUp(same.offset + same.size - tops.getValue(same.key), newHeight - height)
            if (up != 0) { behind.changed(up, spare); catchUp() }
        }
        tops.clear()
        rows.forEach { tops[it.key] = it.offset + it.size }
        height = newHeight
    }

    private fun catchUp() {
        if (job?.isActive == true) return
        job = coroutineScope.launch {
            var before = 0L
            while (behind.px != 0f) withFrameNanos { t -> behind.step(if (before == 0L) 0.016f else ((t - before) / 1e9f).coerceIn(0f, 0.03f)); before = t }
        }
    }
}

/**
 * For the row with the text field under a chat. Sending a message of several lines empties the field, and the lines
 * it no longer needs would let the whole conversation drop for one frame before it slides up. They are given back
 * softly instead. Growing stays immediate: the field and the conversation then move together.
 */
@Composable
fun Modifier.shrinksSoftly(): Modifier = then(ShrinkElement(rememberMotionAllowed()))

private data class ShrinkElement(val on: Boolean) : ModifierNodeElement<ShrinkNode>() {
    override fun create() = ShrinkNode(on)
    override fun update(node: ShrinkNode) { node.on = on }
}

private class ShrinkNode(var on: Boolean) : Modifier.Node(), LayoutModifierNode {
    private var extra by mutableFloatStateOf(0f) // room above the row that is still to be given back
    private var height = -1
    private var job: Job? = null

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val p = measurable.measure(constraints)
        if (p.height != height) {
            if (height >= 0 && on) Snapshot.withoutReadObservation { giveBack(stillToGive(extra, height - p.height)) }
            height = p.height
        }
        val room = extra.roundToInt()
        return layout(p.width, p.height + room) { p.place(0, room) }
    }

    private fun giveBack(px: Float) {
        job?.cancel()
        extra = px
        if (px > 0f) job = coroutineScope.launch { animate(px, 0f, animationSpec = tween(240)) { now, _ -> extra = now } }
    }
}

/** What is left to give back after the row became [smaller] (or taller, when negative) while [extra] was still open. */
internal fun stillToGive(extra: Float, smaller: Int): Float = (extra + smaller).coerceAtLeast(0f)

/**
 * How far a row was pushed up by its neighbours. [fromBottom] is how much further from the bottom edge it is now,
 * [taller] how much the list grew. A full list hangs on its bottom edge and a short one on its top edge, so when only
 * the list's size changed one of the two is zero.
 */
internal fun pushedUp(fromBottom: Int, taller: Int): Int = if (abs(fromBottom) <= abs(fromBottom - taller)) fromBottom else fromBottom - taller

/** How far the picture is behind the real place; it catches up fast at first and then gently. */
internal class Behind {
    var px by mutableFloatStateOf(0f)
        private set

    fun changed(by: Int, most: Int = Int.MAX_VALUE) { px = (px + by).coerceIn(-most.toFloat(), most.toFloat()) }
    fun step(dt: Float) { px *= exp(-RATE * dt); if (abs(px) < 0.75f) px = 0f }

    private companion object { const val RATE = 13f }
}
