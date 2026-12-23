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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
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

    Box(modifier.size(height * EGG_RATIO, height)) {
        Canvas(Modifier.fillMaxSize()) {
            motion.frame
            val w = size.width * 0.72f; val h = w * 0.15f; val c = Offset(size.width / 2f, size.height * 0.972f)
            drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent), c, w / 2f), Offset(c.x - w / 2f, c.y - h / 2f), Size(w, h))
        }
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                motion.frame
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
            motion.frame
            val f = frames ?: return@Canvas
            val warm = warmth()
            drawEgg(f)
            // It glows from the inside, slowly, like breathing.
            val pulse = 0.5f + 0.5f * sin(motion.time * (1.2f + warm * 2.2f))
            val inner = (warm * (0.16f + 0.16f * pulse) + motion.flash * 0.22f).coerceIn(0f, 0.6f)
            if (inner > 0.01f) drawRect(Brush.radialGradient(listOf(colors.glow.copy(alpha = inner), colors.main.copy(alpha = inner * 0.35f), Color.Transparent), Offset(size.width / 2f, size.height * 0.56f), size.height * 0.5f), blendMode = BlendMode.SrcAtop)
            lines.draw(this, cracks(), colors, 0.6f + 0.4f * pulse)
        }
    }
}

internal fun DrawScope.drawEgg(f: EggFrames, alpha: Float = 1f) =
    drawImage(f.egg, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = alpha, filterQuality = FilterQuality.Medium)

/** The cracks: a zigzag round the middle (where the egg will open) and branches growing out of it. Always the same for the same egg. */
internal class EggCracks(seed: Int) {
    private val r = Random(seed)
    /** Zigzag from left to right, in fractions of the egg's box. */
    val belt: List<Offset> = List(BELT + 1) { i ->
        val x = 0.02f + 0.96f * i / BELT
        Offset(x, 0.47f + (if (i % 2 == 0) 0.032f else -0.032f) * (0.6f + r.nextFloat() * 0.8f) + 0.03f * sin(x * 3.1f))
    }
    private val branches: List<List<Offset>> = List(9) { i ->
        val from = belt[2 + (i * 5) % (BELT - 3)]
        val up = i % 2 == 0
        var angle = (if (up) -1.57f else 1.57f) + (r.nextFloat() - 0.5f) * 1.3f
        var p = from
        buildList {
            add(p)
            repeat(3 + r.nextInt(2)) { p = Offset(p.x + cos(angle) * 0.055f, p.y + sin(angle) * 0.047f); add(p); angle += (r.nextFloat() - 0.5f) * 1.9f }
        }
    }

    private var size = Size.Zero
    private var beltPath = Path()
    private var branchPaths = emptyList<Path>()
    private val part = Path()
    private val measure = PathMeasure()

    private fun fit(s: Size) {
        if (s == size) return
        size = s
        fun path(points: List<Offset>) = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x * s.width, p.y * s.height) else lineTo(p.x * s.width, p.y * s.height) } }
        beltPath = path(belt); branchPaths = branches.map(::path)
    }

    fun draw(scope: DrawScope, level: Float, colors: BuddyColors, light: Float) {
        if (level <= 0f) return
        fit(scope.size)
        part.reset()
        // The belt opens from the middle outwards; branches follow one by one.
        measure.setPath(beltPath, false)
        val open = (level * 1.15f).coerceAtMost(1f) / 2f
        measure.getSegment(measure.length * (0.5f - open), measure.length * (0.5f + open), part, true)
        branchPaths.forEachIndexed { i, p ->
            val grown = ((level - 0.12f - i * 0.07f) / 0.25f).coerceIn(0f, 1f)
            if (grown > 0f) { measure.setPath(p, false); measure.getSegment(0f, measure.length * grown, part, true) }
        }
        val w = scope.size.width
        fun line(color: Color, width: Float) = scope.drawPath(part, color, style = Stroke(w * width, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.SrcAtop)
        // Light first: wide and soft, then a dark edge, then the bright gap itself.
        line(colors.main.copy(alpha = 0.10f * light * level + 0.05f), 0.075f)
        line(colors.glow.copy(alpha = 0.22f * light * level + 0.05f), 0.038f)
        line(Color(0xFF2A1018).copy(alpha = 0.75f), 0.014f)
        line(lerp(Color(0xFF3A1822), Color(0xFFFFF8E8), (level * 1.6f).coerceAtMost(1f)).copy(alpha = 0.55f + 0.45f * light), 0.006f + 0.005f * level)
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

    private companion object { const val BELT = 12 }
}
