package com.kindred.app.ui.foli

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kindred.app.data.FoliAction
import com.kindred.app.ui.components.spill
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val FloatSize = 104.dp
private const val SEATED_SCALE = 0.76f
/** Where Foli's feet and the top of its head are inside its square picture. */
private const val FEET = 0.945f
private const val HEAD = 0.09f

/** How fast Foli is being carried, fading out by itself when the finger stops. */
private class Carried { var v = Offset.Zero; fun next(): Offset { v *= 0.88f; return v } }

/**
 * Foli floating over the app. It hovers where the player leaves it, sits on the reply tray or a page's
 * bottom buttons when there's one to sit on, and speaks in a bubble.
 */
@Composable
fun FoliOverlay(vm: FoliViewModel, bottomBar: Dp, onAction: (FoliAction) -> Unit) {
    val place = vm.place ?: return
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val motion = rememberMotionAllowed()
    val tilt = rememberPhoneTilt(active = motion)

    DisposableEffect(Unit) { vm.guide.here = true; onDispose { vm.guide.here = false; vm.guide.toFriend = null } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val size = with(density) { FloatSize.toPx() }
        val edge = with(density) { 2.dp.toPx() }
        val statusBar = WindowInsets.statusBars.getTop(density)
        val top = statusBar + with(density) { 56.dp.toPx() }
        val bottom = h - maxOf(with(density) { bottomBar.toPx() }, WindowInsets.ime.getBottom(density).toFloat()) - size - with(density) { 6.dp.toPx() }

        val perch = vm.guide.perch
        val seated = perch != null
        val (right, height) = place
        val visit = when (vm.visiting) {
            // On the right, where the picture above the card has no words or buttons.
            Spot.Card -> vm.guide.keepClear?.let { Offset(minOf(w * 0.56f, w - size), it.top - size * (FEET - 0.03f)) }
            Spot.Side -> vm.guide.friend?.let { Offset(it.right - size * 0.32f, it.bottom - size) }
            null -> null
        }
        val home = visit ?: Offset(
            if (right) w - size - edge else edge,
            if (perch != null) perch - size * (FEET - 0.03f) else top + (bottom - top).coerceAtLeast(0f) * height,
        )
        val known = remember { vm.guide.spot }
        val pos = remember { Animatable(known ?: Offset(w + size, h * 0.45f), Offset.VectorConverter) }
        DisposableEffect(Unit) { onDispose { vm.guide.spot = pos.value } }
        val back = remember { Animatable(if (known == null || !motion) 1f else 0.5f) }
        LaunchedEffect(Unit) { back.animateTo(1f, spring(0.62f, 380f)) }
        var dragging by remember { mutableStateOf(false) }
        val carried = remember { Carried() }
        val scale by animateFloatAsState(if (seated || visit != null) SEATED_SCALE else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow), label = "foli size")
        val lift by animateFloatAsState(if (dragging) 1.10f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "foli lift")

        LaunchedEffect(home, dragging) {
            if (dragging) return@LaunchedEffect
            if (motion) pos.animateTo(home, spring(dampingRatio = 0.62f, stiffness = 130f)) else pos.snapTo(home)
        }
        val push: () -> Offset = remember(w) {
            {
                val v = if (dragging) carried.next() else Offset(pos.velocity.x / (w * 1.8f), pos.velocity.y / (w * 1.8f))
                Offset(v.x.coerceIn(-1f, 1f), v.y.coerceIn(-1f, 1f))
            }
        }
        // Each frame needs the push twice (sprite and lean); keep the last one so it isn't decayed twice.
        val lastPush = remember { mutableStateOf(Offset.Zero) }

        val lifecycle = LocalLifecycleOwner.current.lifecycle
        if (motion) LaunchedEffect(lifecycle, size, top) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.keepCompany(room = { (vm.guide.keepClear?.top ?: 0f) - size * SEATED_SCALE > top }) }
        }
        val middle = Offset(size / 2, size / 2)
        /** Where Foli looks. Works out for both where the other one is. */
        val eyes = remember(tilt, w) {
            {
                val there = vm.guide.friend?.takeIf { vm.watching }?.let { towards(pos.value + middle, it.center, w * 0.4f) }
                vm.guide.toFriend = there
                there ?: tilt()
            }
        }

        val nowHome by rememberUpdatedState(home)
        val nowSeated by rememberUpdatedState(seated)
        val range by rememberUpdatedState(top to bottom)
        Box(
            Modifier
                .offset { IntOffset(pos.value.x.roundToInt(), pos.value.y.roundToInt()) }
                .size(FloatSize)
                .graphicsLayer {
                    val s = scale * lift * back.value
                    transformOrigin = TransformOrigin(0.54f, FEET)
                    scaleX = s; scaleY = s; alpha = ((back.value - 0.5f) * 4f).coerceIn(0f, 1f)
                    rotationZ = lastPush.value.x * 16f
                }
                .semantics {
                    role = Role.Button
                    contentDescription = "Foli, your story guide"
                    onClick("Talk to Foli") { vm.openChat(); true }
                    customActions = listOf(
                        CustomAccessibilityAction("Move to the other side") { vm.putDown(!place.first, null, false); true },
                        CustomAccessibilityAction("Hide Foli") { vm.hide(); true },
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); vm.openChat() })
                }
                .pointerInput(w, h) {
                    detectDragGestures(
                        onDragStart = { dragging = true; haptics.performHapticFeedback(HapticFeedbackType.LongPress); vm.pickedUp() },
                        onDrag = { change, by ->
                            change.consume()
                            carried.v = carried.v * 0.6f + by * (0.055f / density.density)
                            scope.launch { pos.snapTo(Offset((pos.value.x + by.x).coerceIn(-size * 0.2f, w - size * 0.8f), (pos.value.y + by.y).coerceIn(range.first * 0.5f, h - size))) }
                        },
                        onDragCancel = { dragging = false; vm.place?.let { vm.putDown(it.first, null, wild = false) } },
                        onDragEnd = {
                            val wild = hypot(carried.v.x, carried.v.y) > 0.9f
                            val (a, b) = range
                            val y = if (nowSeated) null else ((pos.value.y - a) / (b - a).coerceAtLeast(1f)).coerceIn(0f, 1f)
                            val close = vm.guide.friend?.let { (it.center - pos.value - middle).getDistance() < size * 1.3f } == true
                            vm.putDown(pos.value.x + size / 2 > w / 2, y, wild, close)
                            dragging = false
                        },
                    )
                },
        ) {
            FoliSprite(
                look = vm.look,
                size = FloatSize,
                energy = { hypot(lastPush.value.x, lastPush.value.y).coerceAtMost(1f) },
                turn = eyes,
                push = { push().also { lastPush.value = it } },
                motion = motion,
            )
        }

        var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
        var last by remember { mutableStateOf<FoliBubble?>(null) }
        vm.bubble?.let { last = it }
        val onRight = nowHome.x + size / 2 > w / 2
        // What was in the way when the bubble appeared. Kept until the next one, so the bubble doesn't jump while the page scrolls.
        val inTheWay = vm.guide.keepClear != null
        val avoid = remember(last, inTheWay) { vm.guide.keepClear?.takeIf { it.height > 0f } }
        val covers = !seated && with(density) { hides(nowHome.y + size * HEAD, avoid, bottom + size, tall = 160.dp.toPx(), room = 88.dp.toPx()) }
        // Beside Foli: a passing remark while it sits on the tray, so the story stays readable, or words that would hide the buddy.
        val beside = (seated && last?.action == null && last?.step == null) || covers
        // High up on the page there's more room underneath, and the title or search box stays readable.
        val below = !beside && nowHome.y + size * HEAD - bubbleSize.height < statusBar + with(density) { 112.dp.toPx() } && nowHome.y + size + bubbleSize.height < bottom + size
        val origin = TransformOrigin(if (onRight) 0.92f else 0.08f, if (beside) 0.8f else if (below) 0f else 1f)
        AnimatedVisibility(
            visible = vm.bubble != null && !dragging,
            enter = fadeIn(tween(120)) + scaleIn(spring(0.6f, 420f), initialScale = 0.4f, transformOrigin = origin),
            exit = fadeOut(tween(110)) + scaleOut(tween(130), targetScale = 0.7f, transformOrigin = origin),
            modifier = Modifier.offset {
                val margin = 12.dp.toPx()
                if (beside) {
                    val body = size * scale
                    val x = if (onRight) pos.value.x + size * 0.54f - body * 0.5f - bubbleSize.width else pos.value.x + size * 0.54f + body * 0.46f
                    return@offset IntOffset(x.coerceIn(margin * 0.5f, (w - bubbleSize.width - margin * 0.5f).coerceAtLeast(margin * 0.5f)).roundToInt(), lower(pos.value.y + size * (FEET - 0.03f) - bubbleSize.height - 5.dp.toPx(), if (covers) avoid else null, bottom + size - bubbleSize.height).roundToInt())
                }
                val x = if (onRight) pos.value.x + size - bubbleSize.width - margin * 0.5f else pos.value.x + margin * 0.5f
                if (below) return@offset IntOffset(x.coerceIn(margin, (w - bubbleSize.width - margin).coerceAtLeast(margin)).roundToInt(), (pos.value.y + size * 0.97f).roundToInt())
                val head = pos.value.y + size * (FEET - (FEET - HEAD) * scale)
                IntOffset(
                    x.coerceIn(margin, (w - bubbleSize.width - margin).coerceAtLeast(margin)).roundToInt(),
                    (head - bubbleSize.height - 2.dp.toPx()).coerceAtLeast(statusBar + margin).roundToInt(),
                )
            }.spill(24.dp),
        ) {
            last?.let { b ->
                Bubble(b, onRight, beside, below, motion, Modifier.padding(24.dp).onSizeChanged { bubbleSize = it }, onClose = vm::dismiss, onNext = vm::nextStop) { a -> vm.dismiss(); b.run?.invoke() ?: onAction(a) }
            }
        }

        // On top of everything, so hearts drift over the bubble instead of hiding behind it.
        FoliSparkles(
            vm.burst,
            Modifier.offset { IntOffset((pos.value.x - size * 0.6f).roundToInt(), (pos.value.y - size * 0.6f).roundToInt()) }.size(FloatSize * 2.2f),
        )
        FoliSparkles(
            vm.friendBurst,
            Modifier.offset { val at = (vm.guide.friend?.center ?: Offset(-w, -h)) - middle * 2.2f; IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.size(FloatSize * 2.2f),
        )
    }
}

@Composable
private fun Bubble(
    bubble: FoliBubble,
    onRight: Boolean,
    beside: Boolean,
    below: Boolean,
    motion: Boolean,
    modifier: Modifier,
    onClose: () -> Unit,
    onNext: () -> Unit,
    onAction: (FoliAction) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var typed by remember(bubble.text) { mutableIntStateOf(if (motion) 0 else bubble.text.length) }
    LaunchedEffect(bubble.text) {
        while (typed < bubble.text.length) { delay(18); typed++ }
    }
    Surface(
        shape = if (below) RoundedCornerShape(if (onRight) 20.dp else 5.dp, if (onRight) 5.dp else 20.dp, 20.dp, 20.dp) else if (beside) RoundedCornerShape(20.dp, 20.dp, if (onRight) 5.dp else 20.dp, if (onRight) 20.dp else 5.dp) else BubbleShape(onRight),
        color = c.surfaceContainerHighest,
        contentColor = c.onSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, c.secondary.copy(alpha = 0.35f)),
        shadowElevation = 8.dp,
        modifier = modifier.widthIn(max = if (beside) 268.dp else 288.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = if (beside) 8.dp else if (below) 12.dp else 10.dp + TailHeight)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    // The rest of the sentence is there but invisible, so the bubble doesn't grow while typing.
                    buildAnnotatedString {
                        append(bubble.text.take(typed))
                        withStyle(SpanStyle(color = Color.Transparent)) { append(bubble.text.drop(typed)) }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f, fill = false).padding(top = 10.dp)
                        .clearAndSetSemantics { contentDescription = "Foli says: ${bubble.text}"; liveRegion = LiveRegionMode.Polite },
                )
                IconButton(onClick = onClose, Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Close, if (bubble.step != null) "End the tour" else "Close", Modifier.size(16.dp), tint = c.onSurfaceVariant)
                }
            }
            if (bubble.step != null) {
                Row(Modifier.padding(top = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${bubble.step} of ${bubble.steps}", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    Spacer(Modifier.width(16.dp))
                    SmallButton(if (bubble.step == bubble.steps) "Finish" else "Next", onNext)
                }
            } else bubble.action?.let { a ->
                Row(Modifier.padding(top = 6.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallButton(a.label) { onAction(a) }
                    if (a.type == "tour") TextButton(onClick = onClose) { Text("Not now", style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
}

@Composable
internal fun SmallButton(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), modifier = Modifier.heightIn(min = 40.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** The direction from one place to another, −1…1 on each axis: as far as [reach] or further is all the way. */
internal fun towards(from: Offset, to: Offset, reach: Float): Offset =
    ((to - from) / reach).let { Offset(it.x.coerceIn(-1f, 1f), it.y.coerceIn(-1f, 1f)) }

/** Whether a bubble up to [tall] above Foli's [head] would hide [avoid], with at least [room] left under it, above the [floor], to put the words instead. */
internal fun hides(head: Float, avoid: Rect?, floor: Float, tall: Float, room: Float): Boolean =
    avoid != null && avoid.top < head && avoid.bottom > head - tall && floor - avoid.bottom >= room

/** Moves the bubble down until it's clear of [avoid], but never further than [lowest]. */
internal fun lower(y: Float, avoid: Rect?, lowest: Float): Float = if (avoid == null) y else y.coerceAtLeast(avoid.bottom + 6f).coerceAtMost(maxOf(lowest, y))

private val TailHeight = 9.dp

/** A rounded speech bubble with a small tail pointing down at Foli. */
private class BubbleShape(private val tailRight: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val tail = TailHeight.toPx()
        val r = CornerRadius(20.dp.toPx())
        val body = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height - tail, r)) }
        val x = if (tailRight) size.width - 44.dp.toPx() else 44.dp.toPx()
        val point = Path().apply {
            moveTo(x - 10.dp.toPx(), size.height - tail - 1f)
            quadraticTo(x - 1.dp.toPx(), size.height - tail, x + (if (tailRight) 3 else -3).dp.toPx(), size.height)
            quadraticTo(x + 4.dp.toPx(), size.height - tail, x + 10.dp.toPx(), size.height - tail - 1f)
            close()
        }
        Outline.Generic(Path().apply { op(body, point, PathOperation.Union) })
    }
}
