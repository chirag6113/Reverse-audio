package com.kindred.app.ui.foli

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * How Foli looks. Looks with a [face] use the layered rig (body + flapping wings + swaying antennae);
 * looks with a [pose] are one full-body picture.
 */
enum class FoliLook(@DrawableRes val face: Int = 0, @DrawableRes val pose: Int = 0, @DrawableRes val depth: Int = R.drawable.foli_rig_depth) {
    Happy(face = R.drawable.foli_body_happy),
    Laugh(face = R.drawable.foli_body_laugh),
    Surprised(face = R.drawable.foli_body_surprised),
    Curious(face = R.drawable.foli_body_curious),
    Worried(face = R.drawable.foli_body_worried),
    Wave(pose = R.drawable.foli_pose_wave, depth = R.drawable.foli_pose_wave_depth),
    Point(pose = R.drawable.foli_pose_point, depth = R.drawable.foli_pose_point_depth),
    Cheer(pose = R.drawable.foli_pose_cheer, depth = R.drawable.foli_pose_cheer_depth),
    Read(pose = R.drawable.foli_pose_read, depth = R.drawable.foli_pose_read_depth),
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
    private val rig = listOf(R.drawable.foli_wing_l, R.drawable.foli_wing_r, R.drawable.foli_ant_l, R.drawable.foli_ant_r, R.drawable.foli_body_happy, R.drawable.foli_body_blink)

    operator fun get(@DrawableRes id: Int): ImageBitmap? = images[id]
    fun depth(look: FoliLook): Bitmap? = depths[look.depth]

    suspend fun load(res: Resources, look: FoliLook) = withContext(Dispatchers.Default) {
        (rig + listOf(look.face, look.pose)).filter { it != 0 && it !in images }.forEach { images[it] = decode(res, it).asImageBitmap() }
        if (look.depth !in depths) depths[look.depth] = decode(res, look.depth)
    }

    private fun decode(res: Resources, id: Int) =
        BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888 })
}

/** False when the phone is set to remove animations. */
@Composable
fun rememberMotionAllowed(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
}

/** Everything that moves, advanced once per frame and read only while drawing (so nothing recomposes). */
@Stable
private class FoliMotion {
    var frame by mutableFloatStateOf(0f) // reading this ties drawing to the frame clock
    var time = 0f
    var flapPhase = 0f
    var flapSpeed = 1.6f
    var flapDepth = 0.26f
    var blink = 0f // seconds left of the current blink
    var nextBlink = 2f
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

        if (blink > 0f) blink -= dt else {
            nextBlink -= dt
            if (nextBlink <= 0f) { blink = 0.13f; nextBlink = if (Random.nextFloat() < 0.22f) 0.22f else 2.2f + Random.nextFloat() * 3.4f }
        }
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
        fade = (fade + dt / 0.15f).coerceAtMost(1f)
        frame = time
    }

    fun changed() { fade = 0f; squashSpeed -= 3.4f }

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
    LaunchedEffect(look) {
        FoliArt.load(res, look)
        if (look != shown) { before = shown; shown = look; if (motion) m.changed() else m.fade = 1f }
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
    val shader = remember { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) FoliShader() else null }

    Box(modifier.size(size)) {
        if (glow) Canvas(Modifier.size(size)) {
            m.frame
            val pulse = 0.5f + 0.5f * sin(m.time * 1.3f)
            val r = this.size.minDimension * 0.66f
            val warm = Color(0xFFFFB9A8); val rose = Color(0xFFF2A7C0)
            drawCircle(
                Brush.radialGradient(
                    0f to warm.copy(alpha = 0.26f + 0.08f * pulse), 0.35f to rose.copy(alpha = 0.15f), 0.65f to rose.copy(alpha = 0.045f), 0.85f to rose.copy(alpha = 0.010f), 1f to rose.copy(alpha = 0f),
                    radius = r,
                ),
                radius = r,
            )
        }
        Canvas(
            Modifier.size(size).graphicsLayer {
                m.frame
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
            m.frame
            // Overlapped, not cross-faded, so Foli never looks see-through halfway.
            if (m.fade < 1f && before != shown) drawLook(before, m, (2f - 2f * m.fade).coerceAtMost(1f))
            drawLook(shown, m, if (before == shown) 1f else (2f * m.fade).coerceAtMost(1f))
        }
    }
}

private fun DrawScope.drawLook(look: FoliLook, m: FoliMotion, alpha: Float) {
    if (!look.layered) { layer(FoliArt[look.pose], alpha); return }
    val k = size.width / 512f
    val beat = m.flapPhase * 2f * PI.toFloat()
    // A real wingbeat isn't a sine wave: quick down, slower up.
    val fold = (0.5f + 0.5f * sin(beat + 0.45f * sin(beat))) * m.flapDepth
    val turn = m.turnX * 0.10f
    wing(FoliArt[R.drawable.foli_wing_l], pivotX = 192f * k, open = 1f - fold + turn, droop = fold * 9f, alpha)
    wing(FoliArt[R.drawable.foli_wing_r], pivotX = 366f * k, open = 1f - fold - turn, droop = -fold * 9f, alpha)
    val blinking = m.blink > 0f && (look == FoliLook.Happy)
    layer(FoliArt[if (blinking) R.drawable.foli_body_blink else look.face] ?: FoliArt[R.drawable.foli_body_happy], alpha)
    val sway = sin(m.time * 2.3f) * 1.6f
    antenna(FoliArt[R.drawable.foli_ant_l], Offset(252f * k, 134f * k), m.antennae * 0.5f + sway - fold * 5f, alpha)
    antenna(FoliArt[R.drawable.foli_ant_r], Offset(308f * k, 132f * k), m.antennae * 0.5f - sway + fold * 5f, alpha)
}

private fun DrawScope.wing(image: ImageBitmap?, pivotX: Float, open: Float, droop: Float, alpha: Float) =
    withTransform({ val p = Offset(pivotX, size.height * 0.6f); rotate(droop, p); scale(open.coerceIn(0.2f, 1.08f), 1f, p) }) { layer(image, alpha) }

private fun DrawScope.antenna(image: ImageBitmap?, root: Offset, degrees: Float, alpha: Float) =
    withTransform({ rotate(degrees, root) }) { layer(image, alpha) }

private fun DrawScope.layer(image: ImageBitmap?, alpha: Float) {
    if (image == null || alpha <= 0f) return
    drawImage(image, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = alpha, filterQuality = FilterQuality.Medium)
}

/**
 * Turns the flat drawing into something with volume. The depth map says how close each point is to you:
 * close parts (nose, paws, tummy) slide further than the wings when Foli turns, and a light moves over the shape.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class FoliShader {
    private val shader = RuntimeShader(SOURCE)
    private var bound: Bitmap? = null

    fun effect(depth: Bitmap, width: Float, height: Float, x: Float, y: Float): RenderEffect {
        if (bound !== depth) {
            shader.setInputShader("depth", BitmapShader(depth, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
            shader.setFloatUniform("depthSize", depth.width.toFloat())
            bound = depth
        }
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("turn", x, y)
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }

    private companion object {
        const val SOURCE = """
            uniform shader content;
            uniform shader depth;
            uniform float depthSize;
            uniform float2 size;
            uniform float2 turn;

            float at(float2 uv) { return depth.eval(uv * depthSize).r; }

            half4 main(float2 p) {
                float2 uv = p / size;
                float d = at(uv);
                float2 shift = turn * (d - 0.22) * size.x * 0.052;
                float2 q = uv - shift / size;
                half4 c = content.eval(q * size);
                if (c.a < 0.004) return c;

                float e = 0.014;
                float2 slope = float2(at(q + float2(e, 0)) - at(q - float2(e, 0)), at(q + float2(0, e)) - at(q - float2(0, e)));
                float3 n = normalize(float3(-slope * 2.6, 1.0));
                float3 light = normalize(float3(-0.42 + turn.x * 0.85, -0.62 + turn.y * 0.6, 0.80));
                float lit = dot(n, light);
                float shade = 1.0 + (lit - 0.72) * 0.34;
                float shine = pow(max(dot(reflect(-light, n), float3(0.0, 0.0, 1.0)), 0.0), 26.0) * 0.16 * smoothstep(0.35, 0.7, d);
                float rim = smoothstep(0.10, 0.55, n.x) * 0.16;

                float3 rgb = float3(c.rgb) * shade;
                rgb += (shine * float3(1.0, 0.93, 0.86) + rim * float3(1.0, 0.55, 0.62)) * c.a;
                return half4(half3(clamp(rgb, 0.0, float(c.a))), c.a);
            }
        """
    }
}

/** A still-friendly size for lists, empty states and dialogs. */
val FoliSmall = 96.dp
