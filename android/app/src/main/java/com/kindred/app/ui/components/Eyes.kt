package com.kindred.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.asin
import kotlin.math.sin
import kotlin.random.Random

/**
 * When and how far the eyelids are down. It knows nothing about the rest of the body, so a blink can never
 * interrupt breathing, talking or a movement, and [lid] never jumps: every way of closing or opening is eased.
 */
class Blinker(private val random: Random = Random) {
    /** 0 wide open … 1 shut. */
    var lid = 0f
        private set
    private var at = -1f // seconds into the current blink, below 0 when there is none
    private var wait = 1.2f + random.nextFloat() * 2f
    private var drowsy = 0f
    private var onShut: (() -> Unit)? = null
    private var stayShut = 0f

    fun step(dt: Float, asleep: Boolean = false) {
        drowsy = (drowsy + if (asleep) dt / 0.5f else -dt / 0.25f).coerceIn(0f, 1f)
        val swap = onShut
        if (swap != null && (at + dt >= CLOSE || drowsy >= 1f)) {
            at = CLOSE; onShut = null; swap()
        } else if (at >= CLOSE && stayShut > 0f) {
            stayShut -= dt
        } else if (at >= 0f) {
            at += dt
            if (at >= CLOSE + HOLD + OPEN) at = -1f
        } else if (!asleep) {
            wait -= dt
            // Mostly every few seconds; now and then two in a row, as people do.
            if (wait <= 0f) { at = 0f; wait = if (random.nextFloat() < 0.18f) 0.12f else 2.2f + random.nextFloat() * 3.6f }
        }
        lid = maxOf(blink(at), smooth(drowsy))
    }

    /** The eyes were already shut (a laugh): open them from there, after [wait] seconds. */
    fun openFromShut(wait: Float = 0f) { at = CLOSE; lid = 1f; stayShut = wait; onShut = null }

    /**
     * Changes the face behind closed eyes: closes them from wherever they are, runs [swap] and opens them [wait]
     * seconds later. Fading between two faces with open eyes would show four half-transparent ones.
     */
    fun closeThen(wait: Float = 0f, swap: () -> Unit) {
        if (onShut == null) at = if (at in 0f..CLOSE) at else CLOSE * unsmooth(lid)
        onShut = swap; stayShut = wait
    }

    private fun blink(t: Float) = when {
        t < 0f -> 0f
        t < CLOSE -> smooth(t / CLOSE)
        t < CLOSE + HOLD -> 1f
        else -> 1f - smooth((t - CLOSE - HOLD) / OPEN)
    }

    private fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    private fun unsmooth(y: Float) = 0.5f - sin(asin(1f - 2f * y.coerceIn(0f, 1f)) / 3f)

    companion object {
        const val CLOSE = 0.09f
        const val HOLD = 0.04f
        const val OPEN = 0.15f // lids open slower than they fall
    }
}

/** The blinking parts of one face (android/art/eyes.py). [n]: cell width and height, then x, y and closing line per eye, on a 512 canvas. */
class Eyes(private val atlas: ImageBitmap, private val n: IntArray) {
    /** Draws the lids over a face that has just been drawn at the same size. Mirrors `blink` in eyes.py. */
    fun draw(scope: DrawScope, lid: Float, alpha: Float = 1f, filter: ColorFilter? = null) = with(scope) {
        if (lid <= 0.001f || alpha <= 0f) return@with
        val k = size.width.toInt() / 512f
        val squeeze = 1f - 0.86f * (lid / 0.8f).coerceAtMost(1f)
        withTransform({ scale(k, k, Offset.Zero) }) {
            for (eye in 0 until (n.size - 2) / 3) {
                val x = n[2 + eye * 3]; val y = n[3 + eye * 3]; val line = n[4 + eye * 3]
                part(eye, SKIN, x, y, alpha, filter)
                // One of the two is always solid, so the eye never thins out halfway.
                val open = ((0.92f - lid) / 0.17f).coerceIn(0f, 1f)
                if (open > 0f) withTransform({ scale(1f, squeeze, Offset(0f, line.toFloat())) }) { part(eye, OPEN, x, y, alpha * open, filter) }
                val shut = ((lid - 0.6f) / 0.15f).coerceIn(0f, 1f)
                if (shut > 0f) part(eye, SHUT, x, y, alpha * shut, filter)
            }
        }
    }

    private fun DrawScope.part(row: Int, column: Int, x: Int, y: Int, alpha: Float, filter: ColorFilter?) {
        val w = n[0]; val h = n[1]
        drawImage(
            atlas, IntOffset(column * (w + 2 * PAD) + PAD, row * (h + 2 * PAD) + PAD), IntSize(w, h), IntOffset(x, y), IntSize(w, h),
            alpha = alpha, colorFilter = filter, filterQuality = FilterQuality.Low,
        )
    }

    private companion object { const val PAD = 2; const val SKIN = 0; const val OPEN = 1; const val SHUT = 2 }
}
