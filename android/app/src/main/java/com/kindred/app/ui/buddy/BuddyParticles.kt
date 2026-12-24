package com.kindred.app.ui.buddy

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.kindred.app.ui.components.LiveCanvas
import com.kindred.app.ui.components.patch
import com.kindred.app.ui.foli.rememberMotionAllowed
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private class Mote(var x: Float, var y: Float, var vx: Float, var vy: Float, val size: Float, val life: Float, val tone: Int, val spin: Float, val drag: Float, val gravity: Float, val soft: Boolean) { var age = 0f; var angle = Random.nextFloat() * 360f }

/** Lets a screen throw a handful of the creature's own shapes into the air. Positions are fractions of the canvas. */
@Stable
class Sparks {
    internal val pending = ArrayList<Triple<Offset, Int, Float>>()
    internal var asked by mutableLongStateOf(0L)
    fun burst(at: Offset = Offset(0.5f, 0.5f), count: Int = 12, force: Float = 1f) { pending += Triple(at, count, force); asked++ }
}

/** A few of its shapes drifting past all the time, plus bursts from [sparks]. Nothing at all when animations are off. */
@Composable
fun BuddyParticles(colors: BuddyColors, sparks: Sparks, modifier: Modifier = Modifier, drifting: Int = 9) {
    if (!rememberMotionAllowed()) return
    val motes = remember { ArrayList<Mote>() }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(colors, drifting) {
        var last = 0L
        var wait = 0f
        while (true) withFrameNanos { t ->
            val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.05f)
            last = t
            wait -= dt
            if (wait <= 0f && motes.count { it.soft } < drifting) { motes += drift(colors); wait = 0.45f }
            if (sparks.pending.isNotEmpty()) { sparks.pending.forEach { (at, n, force) -> repeat(n) { motes += fling(at, force) } }; sparks.pending.clear() }
            val each = motes.iterator()
            while (each.hasNext()) {
                val m = each.next()
                m.age += dt
                if (m.age >= m.life) { each.remove(); continue }
                m.vy += m.gravity * dt; m.vx *= 1f - m.drag * dt; m.vy *= 1f - m.drag * dt
                m.x += (m.vx + if (m.soft) sin(m.age * 1.3f + m.size * 90f) * 0.02f else 0f) * dt
                m.y += m.vy * dt
                m.angle += m.spin * dt
            }
            tick = t
        }
    }
    val shape = remember(colors.spark) { SparkShape(colors.spark) }
    val tones = remember(colors) { listOf(colors.main, colors.glow, Color(0xFFFFF4DC)) }
    LiveCanvas(clock = { tick }, modifier.patch()) { motes.forEach { m -> shape.draw(this, m.x, m.y, m.size, m.angle, tones[m.tone], fade(m)) } }
}

private fun fade(m: Mote): Float { val u = m.age / m.life; return (u * 5f).coerceAtMost(1f) * ((1f - u) * 2.5f).coerceAtMost(1f) * if (m.soft) 0.5f else 1f }

private fun drift(c: BuddyColors): Mote {
    val falls = c.spark == "leaves"
    return Mote(
        Random.nextFloat(), if (falls) -0.03f else 0.35f + Random.nextFloat() * 0.65f, (Random.nextFloat() - 0.5f) * 0.03f, if (falls) 0.07f + Random.nextFloat() * 0.03f else -0.03f - Random.nextFloat() * 0.045f,
        0.012f + Random.nextFloat() * 0.018f, 5f + Random.nextFloat() * 5f, Random.nextInt(2), (Random.nextFloat() - 0.5f) * 50f, 0f, 0f, true,
    )
}

private fun fling(at: Offset, force: Float): Mote {
    val a = -PI.toFloat() / 2f + (Random.nextFloat() - 0.5f) * 5.2f
    val v = (0.25f + Random.nextFloat() * 0.5f) * force
    return Mote(at.x, at.y, cos(a) * v, sin(a) * v, 0.018f + Random.nextFloat() * 0.028f, 0.8f + Random.nextFloat() * 0.9f, Random.nextInt(3), (Random.nextFloat() - 0.5f) * 400f, 1.7f, 0.35f, false)
}

/** hearts, stars, leaves, runes, suns or shards. Paths are made once and scaled. */
internal class SparkShape(private val kind: String) {
    private val path = Path().apply {
        when (kind) {
            "hearts" -> { moveTo(0f, 0.9f); cubicTo(-1.9f, -0.3f, -0.9f, -1.5f, 0f, -0.55f); cubicTo(0.9f, -1.5f, 1.9f, -0.3f, 0f, 0.9f); close() }
            "leaves" -> { moveTo(0f, -1f); cubicTo(0.95f, -0.45f, 0.8f, 0.6f, 0f, 1f); cubicTo(-0.8f, 0.6f, -0.95f, -0.45f, 0f, -1f); close() }
            "shards" -> { moveTo(0f, -1.1f); lineTo(0.5f, -0.15f); lineTo(0.18f, 1.05f); lineTo(-0.42f, 0.25f); close() }
            "runes" -> { moveTo(-0.45f, 1f); lineTo(-0.45f, -1f); lineTo(0.55f, -0.35f); lineTo(-0.45f, 0.2f); lineTo(0.55f, 1f) }
            else -> { // stars, and the core of a sun
                val points = if (kind == "suns") 8 else 4; val dip = if (kind == "suns") 0.52f else 0.26f
                repeat(points * 2) { i -> val r = if (i % 2 == 0) 1f else dip; val a = PI.toFloat() * i / points; if (i == 0) moveTo(sin(a) * r, -cos(a) * r) else lineTo(sin(a) * r, -cos(a) * r) }
                close()
            }
        }
    }

    fun draw(scope: DrawScope, x: Float, y: Float, size: Float, angle: Float, color: Color, alpha: Float, halo: Color = color) = with(scope) {
        val s = size * this.size.minDimension
        val c = Offset(x * this.size.width, y * this.size.height)
        drawCircle(Brush.radialGradient(listOf(halo.copy(alpha = alpha * (if (halo == color) 0.35f else 0.75f)), halo.copy(alpha = 0f)), c, s * 2.6f), s * 2.6f, c)
        withTransform({ translate(c.x, c.y); rotate(angle, Offset.Zero); scale(s, s, Offset.Zero) }) {
            if (kind == "runes") drawPath(path, color, alpha, Stroke(0.32f, cap = StrokeCap.Round)) else drawPath(path, color, alpha)
        }
    }
}
