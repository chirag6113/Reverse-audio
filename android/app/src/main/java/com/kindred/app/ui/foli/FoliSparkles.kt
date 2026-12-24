package com.kindred.app.ui.foli

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class Sparkle { Hearts, Stars, Confetti, Zzz }

private class Bit(val kind: Sparkle, var x: Float, var y: Float, var vx: Float, var vy: Float, var spin: Float, val turn: Float, val size: Float, val color: Color, val life: Float) { var age = 0f }

private val Warm = listOf(Color(0xFFFF8F7E), Color(0xFFF2A7C0), Color(0xFFF0C46E), Color(0xFFFFE3D6))

/** Little shapes that burst out of Foli each time [burst] changes. Units are fractions of the canvas. */
@Composable
fun FoliSparkles(burst: Pair<Sparkle, Int>?, modifier: Modifier = Modifier) {
    val bits = remember { ArrayList<Bit>() }
    var tick by remember { mutableLongStateOf(0L) }
    var running by remember { mutableStateOf(false) }
    val old = remember { burst } // happened before Foli came on screen: don't replay it
    LaunchedEffect(burst) {
        if (burst == old) return@LaunchedEffect
        val kind = burst?.first ?: return@LaunchedEffect
        repeat(when (kind) { Sparkle.Hearts -> 9; Sparkle.Stars -> 10; Sparkle.Confetti -> 34; Sparkle.Zzz -> 1 }) { bits += spawn(kind) }
        running = true
    }
    LaunchedEffect(running) {
        var last = 0L
        while (running) withFrameNanos { t ->
            val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceAtMost(0.05f)
            last = t
            bits.forEach { b ->
                b.age += dt
                val gravity = when (b.kind) { Sparkle.Confetti -> 1.5f; Sparkle.Stars -> 0.5f; else -> -0.05f }
                b.vy += gravity * dt
                b.vx *= 1f - 1.4f * dt
                b.x += (b.vx + if (b.kind == Sparkle.Hearts || b.kind == Sparkle.Zzz) sin(b.age * 4f + b.turn) * 0.09f else 0f) * dt
                b.y += b.vy * dt
                b.spin += b.turn * dt * 60f
            }
            bits.removeAll { it.age >= it.life }
            tick = t
            if (bits.isEmpty()) running = false
        }
    }
    Canvas(modifier) { tick; bits.forEach { draw(it) } }
}

private fun spawn(kind: Sparkle): Bit {
    val r = Random
    fun around(spread: Float) = (r.nextFloat() - 0.5f) * spread
    return when (kind) {
        Sparkle.Hearts -> Bit(kind, 0.5f + around(0.34f), 0.52f + around(0.12f), around(0.35f), -0.28f - r.nextFloat() * 0.26f, around(30f), around(0.8f), 0.055f + r.nextFloat() * 0.05f, Warm[r.nextInt(2)], 1.2f + r.nextFloat() * 0.8f)
        Sparkle.Zzz -> Bit(kind, 0.62f, 0.42f, 0.06f, -0.075f, -8f, 0.05f, 0.05f, Color(0xFFFFE3D6), 1.9f)
        else -> {
            val a = -PI.toFloat() / 2f + around(if (kind == Sparkle.Confetti) 2.4f else 5.6f)
            val v = 0.5f + r.nextFloat() * if (kind == Sparkle.Confetti) 0.75f else 0.35f
            Bit(kind, 0.5f + around(0.1f), 0.48f, cos(a) * v, sin(a) * v, around(360f), around(8f), if (kind == Sparkle.Confetti) 0.028f + r.nextFloat() * 0.02f else 0.03f + r.nextFloat() * 0.04f, Warm[r.nextInt(Warm.size)], 0.9f + r.nextFloat() * 0.9f)
        }
    }
}

private fun DrawScope.draw(b: Bit) {
    val left = 1f - b.age / b.life
    val alpha = (left * 2.2f).coerceAtMost(1f) * (b.age * 9f).coerceAtMost(1f)
    val s = b.size * size.minDimension * (0.6f + 0.4f * (b.age * 5f).coerceAtMost(1f))
    translate(b.x * size.width, b.y * size.height) {
        rotate(b.spin, Offset.Zero) {
            when (b.kind) {
                Sparkle.Hearts -> drawPath(heart(s), b.color, alpha)
                Sparkle.Stars -> drawPath(star(s), b.color, alpha)
                Sparkle.Confetti -> drawRect(b.color, Offset(-s / 2, -s / 3), Size(s, s * 0.62f), alpha)
                Sparkle.Zzz -> drawPath(Path().apply { moveTo(-s / 2, -s / 2); lineTo(s / 2, -s / 2); lineTo(-s / 2, s / 2); lineTo(s / 2, s / 2) }, b.color, alpha * 0.85f, Stroke(s * 0.2f, cap = StrokeCap.Round))
            }
        }
    }
}

private fun heart(s: Float) = Path().apply {
    moveTo(0f, s * 0.45f)
    cubicTo(-s * 0.95f, -s * 0.15f, -s * 0.45f, -s * 0.75f, 0f, -s * 0.28f)
    cubicTo(s * 0.45f, -s * 0.75f, s * 0.95f, -s * 0.15f, 0f, s * 0.45f)
    close()
}

private fun star(s: Float) = Path().apply {
    // Four soft points, like a twinkle.
    moveTo(0f, -s); quadraticTo(s * 0.12f, -s * 0.12f, s, 0f); quadraticTo(s * 0.12f, s * 0.12f, 0f, s)
    quadraticTo(-s * 0.12f, s * 0.12f, -s, 0f); quadraticTo(-s * 0.12f, -s * 0.12f, 0f, -s); close()
}
