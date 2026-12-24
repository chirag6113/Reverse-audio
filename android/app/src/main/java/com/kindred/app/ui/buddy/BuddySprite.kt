package com.kindred.app.ui.buddy

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import com.kindred.app.ui.components.Blinker
import com.kindred.app.ui.components.DepthShader
import com.kindred.app.ui.components.LiveCanvas
import com.kindred.app.ui.components.fadedIn
import com.kindred.app.ui.components.patch
import com.kindred.app.ui.foli.rememberMotionAllowed
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** How a kind of creature carries itself, so each one feels different even before it says anything. */
internal data class Manner(val tempo: Float, val bounce: Float, val hover: Float, val sway: Float, val flutter: Float)

internal fun mannerOf(egg: String) = when (egg) {
    "dream" -> Manner(0.72f, 0.6f, 1f, 0.8f, 1.35f) // drifts as if it weighed nothing
    "nature" -> Manner(0.82f, 0.7f, 0f, 1.35f, 0.7f) // waddles
    "mystic" -> Manner(0.76f, 0.7f, 0.15f, 1.1f, 1.1f) // slow and watchful
    "sunshine" -> Manner(1.35f, 1.55f, 0f, 1.2f, 1f) // can't sit still
    "crystal" -> Manner(0.68f, 0.5f, 0f, 0.5f, 0.55f) // steady as a stone
    else -> Manner(1f, 1f, 0f, 1f, 1f)
}

/** A newborn is small, wobbly and quick; a grown one is large, sure of itself and slower. */
internal data class Age(val size: Float, val wobble: Float, val breath: Float, val turn: Float, val hop: Float)

internal fun ageOf(stage: Int) = when (stage) {
    2 -> Age(0.68f, 1.8f, 1.45f, 0.7f, 0.7f)
    3 -> Age(0.80f, 1.25f, 1.2f, 0.9f, 1.15f)
    4 -> Age(0.91f, 0.9f, 1f, 1f, 1f)
    else -> Age(1f, 0.6f, 0.85f, 1.15f, 0.8f)
}

/** The strings: screens pull them, the sprite moves. Only read while drawing, so nothing recomposes. */
@Stable
class BuddyPuppet {
    internal var frame by mutableFloatStateOf(0f)
    internal var time = Random.nextFloat() * 20f
    private var joyLeft = 0f
    private var talkLeft = 0f
    internal val lids = Blinker()
    private var nextIdea = 5f
    internal var lift = 0f // height above the ground, in body heights
    private var liftSpeed = 0f
    internal var squash = 0f
    private var squashSpeed = 0f
    internal var lean = 0f
    private var leanSpeed = 0f
    internal var turnX = 0f
    internal var turnY = 0f
    private var glance = 0f
    private var glanceLeft = 0f
    private var attentive = 0f
    internal var flutter = 0f
    internal var face = Face.Calm
    internal var before = Face.Calm
    internal var fade = 1f
    /** Where the player's finger is, −1…1 from its middle, or null. */
    var finger: Offset? = null
    var asleep = false

    fun smile(seconds: Float = 1.6f) { joyLeft = maxOf(joyLeft, seconds) }
    /** Moves its mouth for about as long as saying [text] takes. */
    fun speak(text: String) { talkLeft = (text.length * 0.045f).coerceIn(0.6f, 5f) }
    fun hop(strength: Float = 1f) { if (lift <= 0.001f) { liftSpeed = 1.5f * strength; squashSpeed -= 1.6f } }
    fun wiggle(strength: Float = 1f) { leanSpeed += (if (Random.nextBoolean()) 1f else -1f) * 90f * strength; flutter = 1f }
    /** Has eyes only for what `tilt` points at, and leans that way: no looking around or fidgeting for a while. */
    fun attend(seconds: Float) { attentive = maxOf(attentive, seconds); glanceLeft = 0f; nextIdea = maxOf(nextIdea, seconds) }
    fun startle() { squashSpeed += 3f; flutter = 1f }

    internal enum class Face { Calm, Joy, Talk }

    internal fun step(dt: Float, manner: Manner, age: Age, tilt: Offset) {
        time += dt * manner.tempo
        joyLeft -= dt; talkLeft -= dt
        lids.step(dt, asleep)
        if (!asleep && finger == null) {
            nextIdea -= dt * manner.tempo
            if (nextIdea <= 0f) {
                nextIdea = 4.5f + Random.nextFloat() * 6f
                when (Random.nextInt(5)) {
                    0, 1 -> { glance = if (Random.nextBoolean()) 0.9f else -0.9f; glanceLeft = 0.9f + Random.nextFloat() }
                    2 -> hop(0.75f)
                    3 -> wiggle(0.7f)
                    else -> flutter = 1f
                }
            }
        }
        glanceLeft -= dt
        // Up and down again, with a soft landing.
        if (lift > 0f || liftSpeed > 0f) {
            liftSpeed -= 9.5f * dt
            lift += liftSpeed * dt * age.hop * manner.bounce.coerceAtLeast(0.6f)
            if (lift <= 0f) { lift = 0f; squashSpeed += -liftSpeed * 1.5f; liftSpeed = 0f }
        }
        squashSpeed += (-squash * 240f - squashSpeed * 13f) * dt; squash = (squash + squashSpeed * dt).coerceIn(-0.22f, 0.22f)
        val f = finger
        attentive -= dt
        val wantLean = (f?.x ?: if (attentive > 0f) tilt.x * 0.8f else 0f) * 7f + if (asleep) 0f else sin(time * 1.1f) * 1.3f * age.wobble * manner.sway
        leanSpeed += ((wantLean - lean) * 80f - leanSpeed * 9f) * dt; lean = (lean + leanSpeed * dt).coerceIn(-16f, 16f)
        flutter = (flutter - dt * 0.9f).coerceAtLeast(0f)
        val lookX = when { asleep -> 0f; f != null -> f.x; glanceLeft > 0f -> glance; else -> tilt.x + sin(time * 0.5f) * 0.3f }
        val lookY = when { asleep -> 0.3f; f != null -> f.y * 0.8f; else -> tilt.y + sin(time * 0.37f + 1f) * 0.15f }
        turnX += ((lookX * age.turn).coerceIn(-1.2f, 1.2f) - turnX) * ease(dt, 5f)
        turnY += (lookY.coerceIn(-1f, 1f) - turnY) * ease(dt, 5f)

        val next = when {
            asleep -> Face.Calm
            talkLeft > 0f -> if (sin(time * 31f) + sin(time * 19f) > 0.1f) Face.Talk else Face.Calm // not Joy: its eyes are shut, they'd flicker with every syllable
            joyLeft > 0f || f != null -> Face.Joy
            else -> Face.Calm
        }
        when {
            next == face -> Unit
            next == Face.Joy -> lids.closeThen { show(Face.Joy, soft = true) } // it closes its eyes into the smile
            else -> { if (face == Face.Joy) lids.openFromShut(); show(next, soft = face == Face.Joy) }
        }
        fade = (fade + dt / 0.11f).coerceAtMost(1f)
        frame = time
    }

    private fun show(next: Face, soft: Boolean) { before = face; face = next; fade = if (soft) 0f else 1f }

    private fun ease(dt: Float, rate: Float) = 1f - exp(-rate * dt)
}

@Composable
fun rememberBuddyPuppet() = remember { BuddyPuppet() }

/**
 * A buddy, drawn and alive.
 *
 * @param size  the space it lives in; younger ones fill less of it and stand on the same ground.
 * @param white 0 normal … 1 a glowing silhouette (while it's evolving).
 */
@Composable
fun BuddySprite(
    egg: String,
    stage: Int,
    size: Dp,
    modifier: Modifier = Modifier,
    puppet: BuddyPuppet = rememberBuddyPuppet(),
    tilt: () -> Offset = { Offset.Zero },
    white: () -> Float = { 0f },
    glow: Color = Color.White,
    shadow: Boolean = true,
    fullSize: Boolean = false,
    motion: Boolean = rememberMotionAllowed(),
) {
    val frames by rememberBuddyFrames(egg, stage)
    val manner = remember(egg) { mannerOf(egg) }
    val age = remember(stage) { ageOf(stage) }
    val nowTilt by rememberUpdatedState(tilt)
    val nowAge by rememberUpdatedState(age)
    if (motion) LaunchedEffect(manner) {
        var last = 0L
        while (true) withFrameNanos { t ->
            val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.05f)
            last = t
            puppet.step(dt, manner, nowAge, nowTilt())
        }
    }
    val shader = remember { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) DepthShader() else null }
    val scale = if (fullSize) 1f else age.size

    // Hopping, leaning and hovering take it outside its square.
    Box(modifier.size(size), contentAlignment = Alignment.Center) { Box(Modifier.requiredSize(size * 1.5f).patch(), contentAlignment = Alignment.Center) {
        // Drawn once; it shrinks and fades as the buddy leaves the ground.
        if (shadow) Canvas(Modifier.requiredSize(size).graphicsLayer {
            puppet.frame
            val up = (puppet.lift + manner.hover * (0.05f + 0.02f * sin(puppet.time * 1.3f))).coerceIn(0f, 0.5f)
            transformOrigin = TransformOrigin(0.5f, 0.972f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
            scaleX = 1f - up * 0.9f; scaleY = scaleX; alpha = 1f - up
        }) {
            val w = this.size.width * 0.62f * scale; val h = w * 0.16f
            val c = Offset(this.size.width / 2f, this.size.height * 0.972f)
            softOval(Color.Black.copy(alpha = 0.5f), c, w * 1.1f, h * 1.25f)
        }
        LiveCanvas(
            clock = { puppet.frame }, Modifier.requiredSize(size),
            layer = {
                val hover = manner.hover * (0.05f + 0.02f * sin(puppet.time * 1.3f))
                translationY = -(puppet.lift * 0.42f + hover) * this.size.height * scale
                rotationZ = puppet.lean
                rotationY = puppet.turnX * if (shader != null) 8f else 14f
                rotationX = -puppet.turnY * 5f
                cameraDistance = 14f * density
                transformOrigin = TransformOrigin(0.5f, 0.97f)
                val breath = sin(puppet.time * if (puppet.asleep) 1.3f else 2.1f * age.breath) * if (puppet.asleep) 0.022f else 0.012f
                // Stretching tall makes it slim, squashing makes it wide: it never changes how much of it there is.
                val stretch = -puppet.squash + abs(puppet.lift).coerceAtMost(0.3f) * 0.12f
                scaleY = scale * (1f + breath + stretch)
                scaleX = scale * (1f - breath * 0.6f - stretch * 0.8f)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val sway = (0.0035f + 0.009f * puppet.flutter) * manner.flutter * if (motion) 1f else 0f
                    renderEffect = frames?.let { shader?.effect(it.depth, this.size.width, this.size.height, puppet.turnX, puppet.turnY, puppet.time * (1f + puppet.flutter), sway)?.asComposeRenderEffect() }
                }
            },
        ) {
            val f = frames ?: return@LiveCanvas
            val filter = white().takeIf { it > 0.01f }?.let { ColorFilter.tint(glow.copy(alpha = it.coerceAtMost(1f)), androidx.compose.ui.graphics.BlendMode.SrcAtop) }
            val lid = if (motion) puppet.lids.lid else if (puppet.asleep) 1f else 0f
            if (puppet.fade < 1f) draw(f, puppet.before, lid, filter)
            fadedIn(puppet.fade) { draw(f, puppet.face, lid, filter) }
        }
    } }
}

private fun BuddyFrames.of(face: BuddyPuppet.Face) = when (face) {
    BuddyPuppet.Face.Calm -> calm
    BuddyPuppet.Face.Joy -> joy
    BuddyPuppet.Face.Talk -> talk
}

private fun DrawScope.draw(frames: BuddyFrames, face: BuddyPuppet.Face, lid: Float, filter: ColorFilter?) {
    drawImage(frames.of(face), dstSize = IntSize(size.width.toInt(), size.height.toInt()), colorFilter = filter, filterQuality = FilterQuality.Medium)
    if (face != BuddyPuppet.Face.Joy) frames.eyes.draw(this, lid, filter)
}
