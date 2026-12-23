package com.kindred.app.ui.foli

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kindred.app.R
import com.kindred.app.ui.components.Blinker
import com.kindred.app.ui.components.DepthShader
import com.kindred.app.ui.components.Eyes
import com.kindred.app.ui.components.LiveCanvas
import com.kindred.app.ui.components.fadedIn
import com.kindred.app.ui.components.patch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * How Foli looks. Looks with a [face] use the layered rig (body + flapping wings + swaying antennae);
 * looks with a [pose] are one full-body picture. Every look with open [eyes] can blink.
 */
enum class FoliLook(@DrawableRes val face: Int = 0, @DrawableRes val pose: Int = 0, @DrawableRes val depth: Int = R.drawable.foli_rig_depth, @DrawableRes val eyes: Int = 0) {
    Happy(face = R.drawable.foli_body_happy, eyes = R.drawable.foli_eyes_happy),
    Laugh(face = R.drawable.foli_body_laugh),
    Surprised(face = R.drawable.foli_body_surprised, eyes = R.drawable.foli_eyes_surprised),
    Curious(face = R.drawable.foli_body_curious, eyes = R.drawable.foli_eyes_curious),
    Worried(face = R.drawable.foli_body_worried, eyes = R.drawable.foli_eyes_worried),
    Wave(pose = R.drawable.foli_pose_wave, depth = R.drawable.foli_pose_wave_depth, eyes = R.drawable.foli_eyes_wave),
    Point(pose = R.drawable.foli_pose_point, depth = R.drawable.foli_pose_point_depth, eyes = R.drawable.foli_eyes_point),
    Cheer(pose = R.drawable.foli_pose_cheer, depth = R.drawable.foli_pose_cheer_depth),
    Read(pose = R.drawable.foli_pose_read, depth = R.drawable.foli_pose_read_depth, eyes = R.drawable.foli_eyes_read),
    Sleep(pose = R.drawable.foli_pose_sleep, depth = R.drawable.foli_pose_sleep_depth),
    Love(pose = R.drawable.foli_pose_love, depth = R.drawable.foli_pose_love_depth);

    val layered get() = face != 0

    companion object {
        /** The mood words the backend uses. */
        fun of(mood: String) = when (mood) {
            "excited" -> Laugh
            "curious" -> Curious
            "worried" -> Worried
            "love" -> Love
            else -> Happy
        }
    }
}

/** Foli's pictures, decoded once off the main thread and shared by every Foli on screen. */
internal object FoliArt {
    private val images = mutableStateMapOf<Int, ImageBitmap>()
    private val depths = mutableStateMapOf<Int, Bitmap>()
    private val lids = mutableStateMapOf<Int, Eyes>()
    private val rig = listOf(R.drawable.foli_wing_l, R.drawable.foli_wing_r, R.drawable.foli_ant_l, R.drawable.foli_ant_r, R.drawable.foli_body_happy)

    operator fun get(@DrawableRes id: Int): ImageBitmap? = images[id]
    fun depth(look: FoliLook): Bitmap? = depths[look.depth]
    fun eyes(look: FoliLook): Eyes? = lids[look.eyes]

    suspend fun load(res: Resources, look: FoliLook) = withContext(Dispatchers.Default) {
        (rig + listOf(look.face, look.pose)).filter { it != 0 && it !in images }.forEach { images[it] = decode(res, it).asImageBitmap() }
        if (look.depth !in depths) depths[look.depth] = decode(res, look.depth)
        if (look.eyes != 0 && look.eyes !in lids) lids[look.eyes] = Eyes(decode(res, look.eyes).asImageBitmap(), EYES.getValue(look.eyes))
    }

    private fun decode(res: Resources, id: Int) =
        BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888 })
            .also { it.prepareToDraw() }
}

/** False when the phone is set to remove animations. */
@Composable
fun rememberMotionAllowed(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
}

private const val FADE = 0.15f // seconds from one look to the next
private const val PATCH = 1.36f // the glow and the wings reach this far beyond the picture

/** Everything that moves, advanced once per frame and read only while drawing (so nothing recomposes). */
@Stable
private class FoliMotion {
    var frame by mutableFloatStateOf(0f) // reading this ties drawing to the frame clock
    var time = 0f
    var flapPhase = 0f
    var flapSpeed = 1.6f
    var flapDepth = 0.26f
    val lids = Blinker()
    var antennae = 0f
    var antennaeSpeed = 0f
    var squash = 0f // spring: 0 at rest
    var squashSpeed = 0f
    var turnX = 0f
    var turnY = 0f
    var fade = 1f // 0 → previous look, 1 → current look

    fun step(dt: Float, look: FoliLook, energy: Float, turn: Offset, push: Offset) {
        time += dt
        val sleepy = look == FoliLook.Sleep
        val wantSpeed = when { sleepy -> 0.35f; look == FoliLook.Laugh || look == FoliLook.Cheer -> 3.6f; look == FoliLook.Worried -> 1.1f; else -> 1.5f } + energy * 5.5f
        val wantDepth = when { look == FoliLook.Laugh -> 0.46f; look == FoliLook.Worried -> 0.18f; else -> 0.27f } + energy * 0.22f
        flapSpeed += (wantSpeed - flapSpeed) * ease(dt, 7f)
        flapDepth += (wantDepth.coerceAtMost(0.62f) - flapDepth) * ease(dt, 7f)
        flapPhase = (flapPhase + dt * flapSpeed) % 1000f

        lids.step(dt)
        // Antennae are soft: they lag behind any movement and wobble back.
        val pull = (-push.x * 26f + sin(time * 1.7f) * 2.2f - antennae) * 90f - antennaeSpeed * 9f
        antennaeSpeed += pull * dt; antennae = (antennae + antennaeSpeed * dt).coerceIn(-28f, 28f)
        // Squash and stretch after a change of look.
        val s = -squash * 260f - squashSpeed * 15f
        squashSpeed += s * dt; squash = (squash + squashSpeed * dt).coerceIn(-0.3f, 0.3f)

        val idleX = sin(time * 0.55f) * 0.32f + sin(time * 0.23f) * 0.18f
        val idleY = sin(time * 0.41f + 1f) * 0.18f
        turnX += ((turn.x + push.x * 1.4f + idleX).coerceIn(-1.2f, 1.2f) - turnX) * ease(dt, 6f)
        turnY += ((turn.y + push.y * 0.8f + idleY).coerceIn(-1f, 1f) - turnY) * ease(dt, 6f)
        fade = (fade + dt / FADE).coerceAtMost(1f)
        frame = time
    }

    /** A quick crouch. It is at its lowest about when the eyes are shut, which is when a new pose takes over. */
    fun crouch() { squashSpeed -= 3.4f }

    private fun ease(dt: Float, rate: Float) = 1f - exp(-rate * dt)
}

/**
 * Foli, drawn and animated.
 *
 * @param energy 0 calm … 1 frantic: how hard the wings beat.
 * @param turn   where Foli faces, −1…1 on each axis (e.g. from tilting the phone).
 * @param push   recent movement across the screen, −1…1; the antennae and body lag behind it.
 */
@Composable
fun FoliSprite(
    look: FoliLook,
    size: Dp,
    modifier: Modifier = Modifier,
    energy: () -> Float = { 0f },
    turn: () -> Offset = { Offset.Zero },
    push: () -> Offset = { Offset.Zero },
    glow: Boolean = true,
    motion: Boolean = rememberMotionAllowed(),
) {
    val res = LocalContext.current.resources
    val m = remember { FoliMotion() }
    var shown by remember { mutableStateOf(look) }
    var before by remember { mutableStateOf(look) }
    var wanted by remember { mutableStateOf(look) }
    LaunchedEffect(look) {
        FoliArt.load(res, look)
        if (look == wanted) return@LaunchedEffect
        wanted = look
        // Only the face changes: it fades. The whole body changes: like in a drawn film the new pose is simply there,
        // at the bottom of a crouch and with the eyes shut. Fading between two poses would show both, see-through.
        val sameBody = shown.layered && look.layered
        val swap = { before = shown; shown = wanted; m.fade = if (motion && before.layered && wanted.layered) 0f else 1f }
        if (motion) { m.crouch(); m.lids.closeThen(if (sameBody) FADE else 0.05f, swap) } else swap()
    }
    val nowEnergy by rememberUpdatedState(energy)
    val nowTurn by rememberUpdatedState(turn)
    val nowPush by rememberUpdatedState(push)
    if (motion) LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { t ->
            val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.05f)
            last = t
            m.step(dt, shown, nowEnergy(), nowTurn(), nowPush())
        }
    }
    val shader = remember { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) DepthShader() else null }

    Box(modifier.size(size), contentAlignment = Alignment.Center) { Box(Modifier.requiredSize(size * PATCH).patch(), contentAlignment = Alignment.Center) {
        // Drawn once; only its strength changes.
        if (glow) Canvas(Modifier.requiredSize(size * PATCH).graphicsLayer {
            m.frame
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = 0.76f + 0.24f * (0.5f + 0.5f * sin(m.time * 1.3f))
        }) {
            val r = this.size.minDimension * 0.66f / PATCH
            val warm = Color(0xFFFFB9A8); val rose = Color(0xFFF2A7C0)
            drawCircle(
                Brush.radialGradient(
                    0f to warm.copy(alpha = 0.34f), 0.35f to rose.copy(alpha = 0.17f), 0.65f to rose.copy(alpha = 0.051f), 0.85f to rose.copy(alpha = 0.011f), 1f to rose.copy(alpha = 0f),
                    radius = r,
                ),
                radius = r,
            )
        }
        LiveCanvas(
            clock = { m.frame }, Modifier.size(size),
            layer = {
                val bob = if (shown == FoliLook.Sleep) 0f else -sin(m.flapPhase * 2f * PI.toFloat() + 0.6f)
                translationY = bob * this.size.height * 0.014f + sin(m.time * 0.9f) * this.size.height * 0.012f
                rotationZ = -m.turnX * 2.5f
                rotationY = m.turnX * if (shader != null) 9f else 16f
                rotationX = -m.turnY * 7f
                cameraDistance = 14f * density
                val breath = sin(m.time * if (shown == FoliLook.Sleep) 1.5f else 2.1f) * if (shown == FoliLook.Sleep) 0.022f else 0.010f
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.54f, 0.9f)
                scaleY = 1f + breath + m.squash
                scaleX = 1f - breath * 0.6f - m.squash * 0.7f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    renderEffect = FoliArt.depth(shown)?.let { shader?.effect(it, this.size.width, this.size.height, m.turnX, m.turnY)?.asComposeRenderEffect() }
                }
            },
        ) {
            if (m.fade < 1f) drawLook(before, m)
            fadedIn(m.fade) { drawLook(shown, m) }
        }
    } }
}

private fun DrawScope.drawLook(look: FoliLook, m: FoliMotion) {
    if (!look.layered) { layer(FoliArt[look.pose]); FoliArt.eyes(look)?.draw(this, m.lids.lid); return }
    val k = size.width / 512f
    val beat = m.flapPhase * 2f * PI.toFloat()
    // A real wingbeat isn't a sine wave: quick down, slower up.
    val fold = (0.5f + 0.5f * sin(beat + 0.45f * sin(beat))) * m.flapDepth
    val turn = m.turnX * 0.10f
    wing(FoliArt[R.drawable.foli_wing_l], pivotX = 192f * k, open = 1f - fold + turn, droop = fold * 9f)
    wing(FoliArt[R.drawable.foli_wing_r], pivotX = 366f * k, open = 1f - fold - turn, droop = -fold * 9f)
    layer(FoliArt[look.face] ?: FoliArt[R.drawable.foli_body_happy])
    if (FoliArt[look.face] != null) FoliArt.eyes(look)?.draw(this, m.lids.lid)
    val sway = sin(m.time * 2.3f) * 1.6f
    antenna(FoliArt[R.drawable.foli_ant_l], Offset(252f * k, 134f * k), m.antennae * 0.5f + sway - fold * 5f)
    antenna(FoliArt[R.drawable.foli_ant_r], Offset(308f * k, 132f * k), m.antennae * 0.5f - sway + fold * 5f)
}

private fun DrawScope.wing(image: ImageBitmap?, pivotX: Float, open: Float, droop: Float) =
    withTransform({ val p = Offset(pivotX, size.height * 0.6f); rotate(droop, p); scale(open.coerceIn(0.2f, 1.08f), 1f, p) }) { layer(image) }

private fun DrawScope.antenna(image: ImageBitmap?, root: Offset, degrees: Float) =
    withTransform({ rotate(degrees, root) }) { layer(image) }

private fun DrawScope.layer(image: ImageBitmap?) {
    if (image == null) return
    drawImage(image, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium)
}

/** A still-friendly size for lists, empty states and dialogs. */
val FoliSmall = 96.dp

/** Where the eyes are (android/art/foli/eyes, written by build.py). */
private val EYES = mapOf(
    R.drawable.foli_eyes_happy to intArrayOf(72, 76, 196, 199, 250, 301, 194, 245),
    R.drawable.foli_eyes_surprised to intArrayOf(74, 78, 192, 198, 248, 298, 193, 246),
    R.drawable.foli_eyes_curious to intArrayOf(76, 86, 191, 188, 248, 296, 179, 231),
    R.drawable.foli_eyes_worried to intArrayOf(76, 76, 187, 198, 248, 289, 198, 246),
    R.drawable.foli_eyes_wave to intArrayOf(74, 80, 213, 199, 250, 313, 194, 246),
    R.drawable.foli_eyes_point to intArrayOf(76, 78, 134, 169, 215, 219, 197, 249),
    R.drawable.foli_eyes_read to intArrayOf(72, 76, 218, 249, 298, 317, 244, 294),
)
