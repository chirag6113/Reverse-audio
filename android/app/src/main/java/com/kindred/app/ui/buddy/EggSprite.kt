package com.kindred.app.ui.buddy

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.kindred.app.ui.components.DepthShader
import com.kindred.app.ui.components.LiveCanvas
import com.kindred.app.ui.components.patch
import com.kindred.app.ui.foli.rememberMotionAllowed
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Eggs are drawn 384 wide and 480 tall. */
const val EGG_RATIO = 0.8f

/** The egg's own little movements. [warmth] 0…1 makes it livelier. */
@Stable
class EggMotion {
    internal var frame by mutableFloatStateOf(0f)
    internal var time = Random.nextFloat() * 10f
    internal var tilt = 0f
    private var tiltSpeed = 0f
    internal var lift = 0f
    private var liftSpeed = 0f
    internal var squash = 0f
    private var squashSpeed = 0f
    internal var flash = 0f
    internal var turnX = 0f
    internal var turnY = 0f
    private var next = 2f

    /** Someone touched it, [x] −1 left … 1 right of its middle. */
    fun touched(x: Float) { tiltSpeed += -x * 90f - 25f * if (x >= 0f) 1f else -1f; squashSpeed += 1.4f; flash = 1f }
    fun shake(strength: Float = 1f) { tiltSpeed += (if (Random.nextBoolean()) 1f else -1f) * 150f * strength; flash = maxOf(flash, 0.7f) }

    internal fun step(dt: Float, warmth: Float, look: Offset) {
        time += dt
        next -= dt
        if (next <= 0f && warmth > 0.12f) {
            shake(0.25f + warmth * 0.75f)
            if (warmth > 0.75f && Random.nextFloat() < 0.5f && lift <= 0f) { liftSpeed = 0.55f; squashSpeed -= 1f }
            next = (7.5f - 6f * warmth) * (0.7f + Random.nextFloat() * 0.6f)
        }
        tiltSpeed += (-tilt * 190f - tiltSpeed * 5.5f) * dt; tilt = (tilt + tiltSpeed * dt).coerceIn(-20f, 20f)
        squashSpeed += (-squash * 240f - squashSpeed * 12f) * dt; squash = (squash + squashSpeed * dt).coerceIn(-0.12f, 0.12f)
        if (lift > 0f || liftSpeed > 0f) { liftSpeed -= 5f * dt; lift += liftSpeed * dt; if (lift <= 0f) { lift = 0f; liftSpeed = 0f; squashSpeed += 1.6f } }
        flash = (flash - dt * 1.7f).coerceAtLeast(0f)
        turnX += ((look.x + sin(time * 0.6f) * 0.35f) - turnX) * 5f * dt
        turnY += ((look.y + sin(time * 0.45f) * 0.2f) - turnY) * 5f * dt
        frame = time
    }
}

/**
 * An egg.
 *
 * @param warmth 0 fast asleep … 1 ready: how much it glows and moves.
 * @param cracks 0 whole … 1 cracked all the way round.
 */
@Composable
fun EggSprite(
    egg: String,
    colors: BuddyColors,
    height: Dp,
    modifier: Modifier = Modifier,
    motion: EggMotion = remember { EggMotion() },
    warmth: () -> Float = { 0f },
    cracks: () -> Float = { 0f },
    tilt: () -> Offset = { Offset.Zero },
    moving: Boolean = rememberMotionAllowed(),
) {
    val frames by rememberEggFrames(egg)
    val nowWarmth by rememberUpdatedState(warmth)
    val nowTilt by rememberUpdatedState(tilt)
    if (moving) LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { t ->
            val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.05f)
            last = t
            motion.step(dt, nowWarmth(), nowTilt())
        }
    }
    val shader = remember { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) DepthShader() else null }
    val lines = remember(egg) { EggCracks(egg.hashCode()) }

    val own = Modifier.requiredSize(height * EGG_RATIO, height)
    Box(modifier.size(height * EGG_RATIO, height), contentAlignment = Alignment.Center) { Box(Modifier.requiredSize(height * 1.5f).patch(), contentAlignment = Alignment.Center) {
        Canvas(own) { eggShadow() }
        LiveCanvas(
            clock = { motion.frame }, own,
            layer = {
                translationY = -motion.lift * size.height * 0.25f
                rotationZ = motion.tilt
                rotationY = motion.turnX * 7f
                cameraDistance = 14f * density
                transformOrigin = TransformOrigin(0.5f, 0.95f)
                scaleY = 1f - motion.squash + 0.006f * sin(motion.time * 1.8f)
                scaleX = 1f + motion.squash * 0.8f
                compositingStrategy = CompositingStrategy.Offscreen
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    renderEffect = frames?.let { shader?.effect(it.depth, size.width, size.height, motion.turnX, motion.turnY)?.asComposeRenderEffect() }
                }
            },
        ) {
            val f = frames ?: return@LiveCanvas
            val warm = warmth()
            drawEgg(f)
            // It glows from the inside, slowly, like breathing.
            val pulse = 0.5f + 0.5f * sin(motion.time * (1.2f + warm * 2.2f))
            val inner = (warm * (0.16f + 0.16f * pulse) + motion.flash * 0.22f).coerceIn(0f, 0.6f)
            if (inner > 0.01f) drawRect(Brush.radialGradient(listOf(colors.glow.copy(alpha = inner), colors.main.copy(alpha = inner * 0.35f), Color.Transparent), Offset(size.width / 2f, size.height * 0.56f), size.height * 0.5f), blendMode = BlendMode.SrcAtop)
            lines.draw(this, cracks(), colors, 0.6f + 0.4f * pulse)
        }
    } }
}

internal fun DrawScope.drawEgg(f: EggFrames, alpha: Float = 1f) =
    drawImage(f.egg, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = alpha, filterQuality = FilterQuality.Medium)

/** The cracks: a jagged gap round the middle (where the egg will open) and splits running out of it. Always the same for the same egg. */
internal class EggCracks(seed: Int) {
    private val r = Random(seed)
    /** The gap from left to right, in fractions of the egg's box. */
    val belt: List<Offset> = List(BELT + 1) { i ->
        val x = 0.02f + 0.96f * i / BELT + if (i == 0 || i == BELT) 0f else (r.nextFloat() - 0.5f) * 0.028f
        // Big teeth with small ones on top: straight lines of one size look drawn.
        val tooth = when (i % 4) { 0 -> -1f; 1 -> 0.15f; 2 -> 1f; else -> -0.1f }
        Offset(x, 0.47f + 0.030f * tooth * (0.45f + r.nextFloat() * 0.9f) + (r.nextFloat() - 0.5f) * 0.016f + 0.03f * sin(x * 3.1f))
    }
    /** How far the shell has come apart at each point, 0…1. */
    private val gap = List(BELT + 1) { 0.35f + r.nextFloat() * 0.65f }
    private val splits: List<List<Offset>> = List(8) { i ->
        val from = belt[3 + (i * 7) % (BELT - 5)]
        val up = i % 2 == 0
        val main = (if (up) -1.57f else 1.57f) + (from.x - 0.5f) * (if (up) 1.1f else -1.1f) + (r.nextFloat() - 0.5f) * 0.7f
        var p = from
        buildList {
            add(p)
            repeat(4 + r.nextInt(3)) { k ->
                val a = main + (if (k % 2 == 0) 0.55f else -0.6f) * (0.5f + r.nextFloat())
                val l = 0.026f + r.nextFloat() * 0.022f
                p = Offset(p.x + cos(a) * l, p.y + sin(a) * l * EGG_RATIO); add(p)
            }
        }
    }
    private val part = Path()

    fun draw(scope: DrawScope, level: Float, colors: BuddyColors, light: Float) {
        if (level <= 0f) return
        val w = scope.size.width; val h = scope.size.height
        val open = (level * 1.15f).coerceAtMost(1f) / 2f
        // The gap opens from the middle outwards and stays pointed at both ends; splits follow one by one.
        fun shape(extra: Float) {
            part.reset()
            val seen = belt.indices.filter { kotlin.math.abs(belt[it].x - 0.5f) <= open }
            if (seen.size > 1) {
                fun half(i: Int) = (0.0035f + 0.0125f * level) * gap[i] * ((open - kotlin.math.abs(belt[i].x - 0.5f)) / 0.16f).coerceIn(0f, 1f) + extra
                seen.forEachIndexed { n, i -> val p = belt[i]; if (n == 0) part.moveTo(p.x * w, (p.y - half(i)) * h) else part.lineTo(p.x * w, (p.y - half(i)) * h) }
                seen.asReversed().forEach { i -> val p = belt[i]; part.lineTo(p.x * w, (p.y + half(i)) * h) }
                part.close()
            }
            splits.forEachIndexed { n, s ->
                if (kotlin.math.abs(s.first().x - 0.5f) > open * 0.9f) return@forEachIndexed
                val grown = ((level - 0.1f - n * 0.06f) / 0.3f).coerceIn(0f, 1f) * (s.size - 1)
                val last = grown.toInt()
                if (grown < 0.3f) return@forEachIndexed
                val tip = if (last >= s.size - 1) s.last() else s[last] + (s[last + 1] - s[last]) * (grown - last)
                val points = s.take(last + 1).filterIndexed { k, _ -> k < s.size - 1 }
                fun half(k: Int) = (0.0025f + 0.0075f * level) * (1f - k / (grown + 0.6f)).coerceAtLeast(0.12f) + extra
                points.forEachIndexed { k, p -> if (k == 0) part.moveTo((p.x - half(k)) * w, p.y * h) else part.lineTo((p.x - half(k)) * w, p.y * h) }
                part.lineTo(tip.x * w, tip.y * h + extra * h * (if (tip.y < s.first().y) -1f else 1f))
                points.indices.reversed().forEach { k -> part.lineTo((points[k].x + half(k)) * w, points[k].y * h) }
                part.close()
            }
        }
        // Warm light spilling over the shell, then the dark broken edge, then the light in the gap itself.
        shape(0f)
        for ((width, alpha) in GLOW) scope.drawPath(part, colors.glow.copy(alpha = alpha * (0.35f + 0.65f * level) * light), style = Stroke(w * width, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.SrcAtop)
        shape(0.0045f)
        scope.drawPath(part, lerp(colors.deep, Color.Black, 0.55f).copy(alpha = 0.85f), blendMode = BlendMode.SrcAtop)
        shape(0f)
        val glow = lerp(colors.glow, colors.main, 0.25f)
        scope.drawPath(
            part,
            Brush.radialGradient(listOf(lerp(glow, Color(0xFFFFFBF0), 0.5f + 0.5f * light), glow, lerp(glow, colors.deep, 0.35f)), Offset(w / 2f, h * 0.48f), w * 0.55f),
            alpha = 0.55f + 0.45f * level, blendMode = BlendMode.SrcAtop,
        )
    }

    /** Clips to the part of the egg above or below the zigzag. */
    inline fun half(scope: DrawScope, top: Boolean, block: DrawScope.() -> Unit) {
        val s = scope.size
        val p = Path().apply {
            moveTo(-s.width * 0.2f, belt.first().y * s.height)
            belt.forEach { lineTo(it.x * s.width, it.y * s.height) }
            lineTo(s.width * 1.2f, belt.last().y * s.height)
            val edge = if (top) -s.height * 0.2f else s.height * 1.2f
            lineTo(s.width * 1.2f, edge); lineTo(-s.width * 0.2f, edge); close()
        }
        scope.clipPath(p) { block() }
    }

    private fun lerp(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

    private companion object {
        const val BELT = 28
        val GLOW = listOf(0.16f to 0.10f, 0.09f to 0.14f, 0.04f to 0.24f)
    }
}

/** What an egg, or the shell that is left of it, throws on the floor it stands on. */
internal fun DrawScope.eggShadow() {
    val w = size.width * 0.72f
    softOval(Color.Black.copy(alpha = 0.55f), Offset(size.width / 2f, size.height * 0.972f), w * 1.1f, w * 0.19f)
}
