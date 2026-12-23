package com.kindred.app.ui.buddy

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.kindred.app.R
import com.kindred.app.data.EggColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One creature at one age: four faces that line up exactly, and its depth map. */
class BuddyFrames(val calm: ImageBitmap, val joy: ImageBitmap, val blink: ImageBitmap, val talk: ImageBitmap, val depth: Bitmap)
class EggFrames(val egg: ImageBitmap, val depth: Bitmap)

/** The pictures (made by android/art/buddies). Only what's on screen is decoded, and a few recent ones are kept. */
internal object BuddyArt {
    private val buddies = LruCache<String, BuddyFrames>(3)
    private val eggs = LruCache<String, EggFrames>(6)

    fun ready(egg: String, stage: Int): BuddyFrames? = buddies[key(egg, stage)]
    fun ready(egg: String): EggFrames? = eggs[known(egg)]

    suspend fun load(res: Resources, egg: String, stage: Int): BuddyFrames = ready(egg, stage) ?: withContext(Dispatchers.Default) {
        val ids = BUDDIES.getValue(key(egg, stage))
        BuddyFrames(image(res, ids[0]), image(res, ids[1]), image(res, ids[2]), image(res, ids[3]), bitmap(res, ids[4])).also { buddies.put(key(egg, stage), it) }
    }

    suspend fun load(res: Resources, egg: String): EggFrames = ready(egg) ?: withContext(Dispatchers.Default) {
        val ids = EGGS.getValue(known(egg))
        EggFrames(image(res, ids[0]), bitmap(res, ids[1])).also { eggs.put(known(egg), it) }
    }

    /** A small still picture, for cards and lists. */
    fun still(egg: String, stage: Int): Int = if (stage < 2) EGGS.getValue(known(egg))[0] else BUDDIES.getValue(key(egg, stage))[0]

    private fun known(egg: String) = if (egg in EGGS) egg else "love"
    private fun key(egg: String, stage: Int) = known(egg) + stage.coerceIn(2, 5)
    private fun image(res: Resources, id: Int) = bitmap(res, id).asImageBitmap()
    private fun bitmap(res: Resources, id: Int): Bitmap =
        BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888 })
}

@Composable
fun rememberBuddyFrames(egg: String, stage: Int): State<BuddyFrames?> {
    val res = LocalContext.current.resources
    return produceState(BuddyArt.ready(egg, stage), egg, stage) { value = BuddyArt.load(res, egg, stage) }
}

@Composable
fun rememberEggFrames(egg: String): State<EggFrames?> {
    val res = LocalContext.current.resources
    return produceState(BuddyArt.ready(egg), egg) { value = BuddyArt.load(res, egg) }
}

/** The creature's colours, from the server. */
class BuddyColors(val main: Color, val deep: Color, val glow: Color, val spark: String)

fun EggColors.palette() = BuddyColors(hex(main, 0xFFFF8F7E), hex(deep, 0xFF5C1F33), hex(glow, 0xFFFFD9DF), spark)

private fun hex(s: String, fallback: Long): Color {
    val n = s.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16) ?: return Color(fallback)
    return Color(0xFF000000 or n)
}

private val EGGS = mapOf(
    "love" to intArrayOf(R.drawable.egg_love, R.drawable.egg_love_depth),
    "dream" to intArrayOf(R.drawable.egg_dream, R.drawable.egg_dream_depth),
    "nature" to intArrayOf(R.drawable.egg_nature, R.drawable.egg_nature_depth),
    "mystic" to intArrayOf(R.drawable.egg_mystic, R.drawable.egg_mystic_depth),
    "sunshine" to intArrayOf(R.drawable.egg_sunshine, R.drawable.egg_sunshine_depth),
    "crystal" to intArrayOf(R.drawable.egg_crystal, R.drawable.egg_crystal_depth),
)

private val BUDDIES = mapOf(
    "love2" to intArrayOf(R.drawable.buddy_love_2_calm, R.drawable.buddy_love_2_joy, R.drawable.buddy_love_2_blink, R.drawable.buddy_love_2_talk, R.drawable.buddy_love_2_depth),
    "love3" to intArrayOf(R.drawable.buddy_love_3_calm, R.drawable.buddy_love_3_joy, R.drawable.buddy_love_3_blink, R.drawable.buddy_love_3_talk, R.drawable.buddy_love_3_depth),
    "love4" to intArrayOf(R.drawable.buddy_love_4_calm, R.drawable.buddy_love_4_joy, R.drawable.buddy_love_4_blink, R.drawable.buddy_love_4_talk, R.drawable.buddy_love_4_depth),
    "love5" to intArrayOf(R.drawable.buddy_love_5_calm, R.drawable.buddy_love_5_joy, R.drawable.buddy_love_5_blink, R.drawable.buddy_love_5_talk, R.drawable.buddy_love_5_depth),
    "dream2" to intArrayOf(R.drawable.buddy_dream_2_calm, R.drawable.buddy_dream_2_joy, R.drawable.buddy_dream_2_blink, R.drawable.buddy_dream_2_talk, R.drawable.buddy_dream_2_depth),
    "dream3" to intArrayOf(R.drawable.buddy_dream_3_calm, R.drawable.buddy_dream_3_joy, R.drawable.buddy_dream_3_blink, R.drawable.buddy_dream_3_talk, R.drawable.buddy_dream_3_depth),
    "dream4" to intArrayOf(R.drawable.buddy_dream_4_calm, R.drawable.buddy_dream_4_joy, R.drawable.buddy_dream_4_blink, R.drawable.buddy_dream_4_talk, R.drawable.buddy_dream_4_depth),
    "dream5" to intArrayOf(R.drawable.buddy_dream_5_calm, R.drawable.buddy_dream_5_joy, R.drawable.buddy_dream_5_blink, R.drawable.buddy_dream_5_talk, R.drawable.buddy_dream_5_depth),
    "nature2" to intArrayOf(R.drawable.buddy_nature_2_calm, R.drawable.buddy_nature_2_joy, R.drawable.buddy_nature_2_blink, R.drawable.buddy_nature_2_talk, R.drawable.buddy_nature_2_depth),
    "nature3" to intArrayOf(R.drawable.buddy_nature_3_calm, R.drawable.buddy_nature_3_joy, R.drawable.buddy_nature_3_blink, R.drawable.buddy_nature_3_talk, R.drawable.buddy_nature_3_depth),
    "nature4" to intArrayOf(R.drawable.buddy_nature_4_calm, R.drawable.buddy_nature_4_joy, R.drawable.buddy_nature_4_blink, R.drawable.buddy_nature_4_talk, R.drawable.buddy_nature_4_depth),
    "nature5" to intArrayOf(R.drawable.buddy_nature_5_calm, R.drawable.buddy_nature_5_joy, R.drawable.buddy_nature_5_blink, R.drawable.buddy_nature_5_talk, R.drawable.buddy_nature_5_depth),
    "mystic2" to intArrayOf(R.drawable.buddy_mystic_2_calm, R.drawable.buddy_mystic_2_joy, R.drawable.buddy_mystic_2_blink, R.drawable.buddy_mystic_2_talk, R.drawable.buddy_mystic_2_depth),
    "mystic3" to intArrayOf(R.drawable.buddy_mystic_3_calm, R.drawable.buddy_mystic_3_joy, R.drawable.buddy_mystic_3_blink, R.drawable.buddy_mystic_3_talk, R.drawable.buddy_mystic_3_depth),
    "mystic4" to intArrayOf(R.drawable.buddy_mystic_4_calm, R.drawable.buddy_mystic_4_joy, R.drawable.buddy_mystic_4_blink, R.drawable.buddy_mystic_4_talk, R.drawable.buddy_mystic_4_depth),
    "mystic5" to intArrayOf(R.drawable.buddy_mystic_5_calm, R.drawable.buddy_mystic_5_joy, R.drawable.buddy_mystic_5_blink, R.drawable.buddy_mystic_5_talk, R.drawable.buddy_mystic_5_depth),
    "sunshine2" to intArrayOf(R.drawable.buddy_sunshine_2_calm, R.drawable.buddy_sunshine_2_joy, R.drawable.buddy_sunshine_2_blink, R.drawable.buddy_sunshine_2_talk, R.drawable.buddy_sunshine_2_depth),
    "sunshine3" to intArrayOf(R.drawable.buddy_sunshine_3_calm, R.drawable.buddy_sunshine_3_joy, R.drawable.buddy_sunshine_3_blink, R.drawable.buddy_sunshine_3_talk, R.drawable.buddy_sunshine_3_depth),
    "sunshine4" to intArrayOf(R.drawable.buddy_sunshine_4_calm, R.drawable.buddy_sunshine_4_joy, R.drawable.buddy_sunshine_4_blink, R.drawable.buddy_sunshine_4_talk, R.drawable.buddy_sunshine_4_depth),
    "sunshine5" to intArrayOf(R.drawable.buddy_sunshine_5_calm, R.drawable.buddy_sunshine_5_joy, R.drawable.buddy_sunshine_5_blink, R.drawable.buddy_sunshine_5_talk, R.drawable.buddy_sunshine_5_depth),
    "crystal2" to intArrayOf(R.drawable.buddy_crystal_2_calm, R.drawable.buddy_crystal_2_joy, R.drawable.buddy_crystal_2_blink, R.drawable.buddy_crystal_2_talk, R.drawable.buddy_crystal_2_depth),
    "crystal3" to intArrayOf(R.drawable.buddy_crystal_3_calm, R.drawable.buddy_crystal_3_joy, R.drawable.buddy_crystal_3_blink, R.drawable.buddy_crystal_3_talk, R.drawable.buddy_crystal_3_depth),
    "crystal4" to intArrayOf(R.drawable.buddy_crystal_4_calm, R.drawable.buddy_crystal_4_joy, R.drawable.buddy_crystal_4_blink, R.drawable.buddy_crystal_4_talk, R.drawable.buddy_crystal_4_depth),
    "crystal5" to intArrayOf(R.drawable.buddy_crystal_5_calm, R.drawable.buddy_crystal_5_joy, R.drawable.buddy_crystal_5_blink, R.drawable.buddy_crystal_5_talk, R.drawable.buddy_crystal_5_depth),
)
