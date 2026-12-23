package com.kindred.app.ui.components

import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil

/*
 * Things that move all the time (Foli, the buddies, the eggs) without redrawing the page they are on.
 *
 * Two habits of Compose made one small Foli breathing in a corner redraw the whole screen 60 times a second:
 *  1. a Canvas that reads a changing value has the entire window recorded and drawn again, and
 *  2. a layer that turns or grows doesn't tell Android where it ends (not even with `clip = true`).
 * So the moving thing is drawn by [LiveCanvas], which only changes its own layer, inside a [patch], which has edges.
 */

/** The edges: whatever changes in here, only this part of the screen is redrawn. Leave room for everything it draws. */
fun Modifier.patch(): Modifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) this then PatchElement else graphicsLayer { clip = true }

/**
 * A canvas for something that looks different in every frame. [clock] must read the state that changes each frame;
 * [layer] places and turns it. Use it inside a [patch].
 */
@Composable
fun LiveCanvas(clock: () -> Unit, modifier: Modifier = Modifier, layer: GraphicsLayerScope.() -> Unit = {}, onDraw: DrawScope.() -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return Canvas(modifier.graphicsLayer { clock(); layer() }) { clock(); onDraw() }
    val picture = remember { Picture() }
    val direction = LocalLayoutDirection.current
    val draw = rememberUpdatedState(onDraw)
    DisposableEffect(Unit) { onDispose { picture.node.discardDisplayList() } }
    Spacer(
        modifier.graphicsLayer {
            clock(); layer()
            picture.record(this, size, direction, draw.value)
            // Changing the layer is what asks for a new frame. This is far too little to see, and always a change.
            picture.flip = !picture.flip
            translationX += if (picture.flip) 0.002f else 0f
        }.drawBehind {
            val target = drawContext.canvas.nativeCanvas
            if (target.isHardwareAccelerated) target.drawRenderNode(picture.node) else draw.value(this)
        },
    )
}

/** Draws [content] see-through as one finished picture. Fading its parts one by one would let the lower ones shine through. */
fun DrawScope.fadedIn(alpha: Float, content: DrawScope.() -> Unit) {
    if (alpha <= 0f) return
    if (alpha >= 1f) return content()
    drawContext.canvas.saveLayer(Rect(Offset.Zero, size).inflate(size.maxDimension * 0.2f), Paint().apply { this.alpha = alpha })
    content()
    drawContext.canvas.restore()
}

/** For a large still background under moving things: drawn once, then reused as a picture until it changes. */
fun Modifier.stillPicture(): Modifier = graphicsLayer { clip = true; compositingStrategy = CompositingStrategy.Offscreen }

@RequiresApi(Build.VERSION_CODES.Q)
private class Picture {
    val node = RenderNode("live")
    var flip = false
    private val scope = CanvasDrawScope()

    fun record(density: Density, size: Size, direction: LayoutDirection, block: DrawScope.() -> Unit) {
        if (size.isEmpty()) return
        node.fit(size)
        val canvas = node.beginRecording()
        try { scope.draw(density, direction, Canvas(canvas), size, block) } finally { node.endRecording() }
    }
}

@RequiresApi(Build.VERSION_CODES.Q)
private fun RenderNode.fit(size: Size) { setPosition(0, 0, ceil(size.width).toInt(), ceil(size.height).toInt()) }

@RequiresApi(Build.VERSION_CODES.Q)
private data object PatchElement : ModifierNodeElement<PatchNode>() {
    override fun create() = PatchNode()
    override fun update(node: PatchNode) = Unit
}

@RequiresApi(Build.VERSION_CODES.Q)
private class PatchNode : Modifier.Node(), DrawModifierNode {
    private val patch = RenderNode("patch").apply { clipToBounds = true }

    override fun ContentDrawScope.draw() {
        val target = drawContext.canvas.nativeCanvas
        if (!target.isHardwareAccelerated) return drawContent() // a screenshot test or a preview
        val whole = this
        patch.fit(size)
        val inside = patch.beginRecording()
        try { draw(this, layoutDirection, Canvas(inside), size) { whole.drawContent() } } finally { patch.endRecording() }
        target.drawRenderNode(patch)
    }

    override fun onDetach() = patch.discardDisplayList()
}
