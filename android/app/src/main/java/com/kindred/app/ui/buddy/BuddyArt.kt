package com.kindred.app.ui.buddy

import android.annotation.SuppressLint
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
import com.kindred.app.ui.components.Eyes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One creature at one age: three faces that line up exactly, its eyelids and its depth map. */
class BuddyFrames(val calm: ImageBitmap, val joy: ImageBitmap, val eyes: Eyes, val talk: ImageBitmap, val depth: Bitmap)
class EggFrames(val egg: ImageBitmap, val depth: Bitmap)

/** The pictures (made by android/art/buddies). Only what's on screen is decoded, and a few recent ones are kept. */
internal object BuddyArt {
    private val buddies = LruCache<String, BuddyFrames>(3)
    private val eggs = LruCache<String, EggFrames>(6)

    fun ready(egg: String, stage: Int): BuddyFrames? = buddies[key(egg, stage)]
    fun ready(egg: String): EggFrames? = eggs[known(egg)]

    suspend fun load(res: Resources, egg: String, stage: Int): BuddyFrames = ready(egg, stage) ?: withContext(Dispatchers.Default) {
        val ids = BUDDIES.getValue(key(egg, stage))
        BuddyFrames(image(res, ids[0]), image(res, ids[1]), Eyes(image(res, ids[2]), EYES.getValue(key(egg, stage))), image(res, ids[3]), bitmap(res, ids[4])).also { buddies.put(key(egg, stage), it) }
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
            .also { it.prepareToDraw() } // to the graphics chip now, not in the middle of its first animation
}

@SuppressLint("ProduceStateDoesNotAssignValue") // it does, one line below: this lint version doesn't see it
@Composable
fun rememberBuddyFrames(egg: String, stage: Int): State<BuddyFrames?> {
    val res = LocalContext.current.resources
    return produceState(BuddyArt.ready(egg, stage), egg, stage) { value = BuddyArt.load(res, egg, stage) }
}

@SuppressLint("ProduceStateDoesNotAssignValue")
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
    "love2" to intArrayOf(R.drawable.buddy_love_2_calm, R.drawable.buddy_love_2_joy, R.drawable.buddy_love_2_eyes, R.drawable.buddy_love_2_talk, R.drawable.buddy_love_2_depth),
    "love3" to intArrayOf(R.drawable.buddy_love_3_calm, R.drawable.buddy_love_3_joy, R.drawable.buddy_love_3_eyes, R.drawable.buddy_love_3_talk, R.drawable.buddy_love_3_depth),
    "love4" to intArrayOf(R.drawable.buddy_love_4_calm, R.drawable.buddy_love_4_joy, R.drawable.buddy_love_4_eyes, R.drawable.buddy_love_4_talk, R.drawable.buddy_love_4_depth),
    "love5" to intArrayOf(R.drawable.buddy_love_5_calm, R.drawable.buddy_love_5_joy, R.drawable.buddy_love_5_eyes, R.drawable.buddy_love_5_talk, R.drawable.buddy_love_5_depth),
    "dream2" to intArrayOf(R.drawable.buddy_dream_2_calm, R.drawable.buddy_dream_2_joy, R.drawable.buddy_dream_2_eyes, R.drawable.buddy_dream_2_talk, R.drawable.buddy_dream_2_depth),
    "dream3" to intArrayOf(R.drawable.buddy_dream_3_calm, R.drawable.buddy_dream_3_joy, R.drawable.buddy_dream_3_eyes, R.drawable.buddy_dream_3_talk, R.drawable.buddy_dream_3_depth),
    "dream4" to intArrayOf(R.drawable.buddy_dream_4_calm, R.drawable.buddy_dream_4_joy, R.drawable.buddy_dream_4_eyes, R.drawable.buddy_dream_4_talk, R.drawable.buddy_dream_4_depth),
    "dream5" to intArrayOf(R.drawable.buddy_dream_5_calm, R.drawable.buddy_dream_5_joy, R.drawable.buddy_dream_5_eyes, R.drawable.buddy_dream_5_talk, R.drawable.buddy_dream_5_depth),
    "nature2" to intArrayOf(R.drawable.buddy_nature_2_calm, R.drawable.buddy_nature_2_joy, R.drawable.buddy_nature_2_eyes, R.drawable.buddy_nature_2_talk, R.drawable.buddy_nature_2_depth),
    "nature3" to intArrayOf(R.drawable.buddy_nature_3_calm, R.drawable.buddy_nature_3_joy, R.drawable.buddy_nature_3_eyes, R.drawable.buddy_nature_3_talk, R.drawable.buddy_nature_3_depth),
    "nature4" to intArrayOf(R.drawable.buddy_nature_4_calm, R.drawable.buddy_nature_4_joy, R.drawable.buddy_nature_4_eyes, R.drawable.buddy_nature_4_talk, R.drawable.buddy_nature_4_depth),
    "nature5" to intArrayOf(R.drawable.buddy_nature_5_calm, R.drawable.buddy_nature_5_joy, R.drawable.buddy_nature_5_eyes, R.drawable.buddy_nature_5_talk, R.drawable.buddy_nature_5_depth),
    "mystic2" to intArrayOf(R.drawable.buddy_mystic_2_calm, R.drawable.buddy_mystic_2_joy, R.drawable.buddy_mystic_2_eyes, R.drawable.buddy_mystic_2_talk, R.drawable.buddy_mystic_2_depth),
    "mystic3" to intArrayOf(R.drawable.buddy_mystic_3_calm, R.drawable.buddy_mystic_3_joy, R.drawable.buddy_mystic_3_eyes, R.drawable.buddy_mystic_3_talk, R.drawable.buddy_mystic_3_depth),
    "mystic4" to intArrayOf(R.drawable.buddy_mystic_4_calm, R.drawable.buddy_mystic_4_joy, R.drawable.buddy_mystic_4_eyes, R.drawable.buddy_mystic_4_talk, R.drawable.buddy_mystic_4_depth),
    "mystic5" to intArrayOf(R.drawable.buddy_mystic_5_calm, R.drawable.buddy_mystic_5_joy, R.drawable.buddy_mystic_5_eyes, R.drawable.buddy_mystic_5_talk, R.drawable.buddy_mystic_5_depth),
    "sunshine2" to intArrayOf(R.drawable.buddy_sunshine_2_calm, R.drawable.buddy_sunshine_2_joy, R.drawable.buddy_sunshine_2_eyes, R.drawable.buddy_sunshine_2_talk, R.drawable.buddy_sunshine_2_depth),
    "sunshine3" to intArrayOf(R.drawable.buddy_sunshine_3_calm, R.drawable.buddy_sunshine_3_joy, R.drawable.buddy_sunshine_3_eyes, R.drawable.buddy_sunshine_3_talk, R.drawable.buddy_sunshine_3_depth),
    "sunshine4" to intArrayOf(R.drawable.buddy_sunshine_4_calm, R.drawable.buddy_sunshine_4_joy, R.drawable.buddy_sunshine_4_eyes, R.drawable.buddy_sunshine_4_talk, R.drawable.buddy_sunshine_4_depth),
    "sunshine5" to intArrayOf(R.drawable.buddy_sunshine_5_calm, R.drawable.buddy_sunshine_5_joy, R.drawable.buddy_sunshine_5_eyes, R.drawable.buddy_sunshine_5_talk, R.drawable.buddy_sunshine_5_depth),
    "crystal2" to intArrayOf(R.drawable.buddy_crystal_2_calm, R.drawable.buddy_crystal_2_joy, R.drawable.buddy_crystal_2_eyes, R.drawable.buddy_crystal_2_talk, R.drawable.buddy_crystal_2_depth),
    "crystal3" to intArrayOf(R.drawable.buddy_crystal_3_calm, R.drawable.buddy_crystal_3_joy, R.drawable.buddy_crystal_3_eyes, R.drawable.buddy_crystal_3_talk, R.drawable.buddy_crystal_3_depth),
    "crystal4" to intArrayOf(R.drawable.buddy_crystal_4_calm, R.drawable.buddy_crystal_4_joy, R.drawable.buddy_crystal_4_eyes, R.drawable.buddy_crystal_4_talk, R.drawable.buddy_crystal_4_depth),
    "crystal5" to intArrayOf(R.drawable.buddy_crystal_5_calm, R.drawable.buddy_crystal_5_joy, R.drawable.buddy_crystal_5_eyes, R.drawable.buddy_crystal_5_talk, R.drawable.buddy_crystal_5_depth),
)

/** Where the eyes are (android/art/buddies/eyes, written by build.py). */
private val EYES = mapOf(
    "love2" to intArrayOf(102, 102, 146, 215, 259, 295, 214, 259),
    "love3" to intArrayOf(84, 90, 138, 193, 230, 258, 190, 227),
    "love4" to intArrayOf(68, 72, 174, 165, 199, 273, 160, 196),
    "love5" to intArrayOf(68, 64, 169, 155, 190, 262, 154, 192),
    "dream2" to intArrayOf(104, 110, 117, 182, 228, 286, 180, 228),
    "dream3" to intArrayOf(86, 92, 138, 160, 199, 280, 158, 199),
    "dream4" to intArrayOf(82, 88, 142, 139, 176, 267, 137, 178),
    "dream5" to intArrayOf(76, 82, 117, 164, 197, 234, 174, 212),
    "nature2" to intArrayOf(92, 102, 95, 206, 251, 238, 200, 249),
    "nature3" to intArrayOf(80, 78, 115, 182, 222, 234, 170, 215),
    "nature4" to intArrayOf(76, 74, 121, 176, 219, 232, 168, 215),
    "nature5" to intArrayOf(66, 62, 135, 185, 215, 227, 177, 214),
    "mystic2" to intArrayOf(112, 120, 128, 210, 253, 261, 211, 255),
    "mystic3" to intArrayOf(96, 100, 110, 211, 248, 235, 208, 253),
    "mystic4" to intArrayOf(94, 90, 151, 213, 250, 264, 211, 247),
    "mystic5" to intArrayOf(88, 82, 125, 174, 200, 228, 172, 204),
    "sunshine2" to intArrayOf(132, 132, 69, 233, 271, 248, 220, 270),
    "sunshine3" to intArrayOf(100, 108, 67, 177, 227, 207, 171, 226),
    "sunshine4" to intArrayOf(88, 84, 92, 182, 223, 210, 184, 224),
    "sunshine5" to intArrayOf(74, 78, 114, 175, 211, 216, 177, 214),
    "crystal2" to intArrayOf(106, 110, 88, 171, 230, 253, 176, 238),
    "crystal3" to intArrayOf(84, 86, 55, 153, 201, 175, 154, 204),
    "crystal4" to intArrayOf(76, 78, 78, 175, 215, 180, 172, 215),
    "crystal5" to intArrayOf(70, 70, 45, 178, 217, 141, 176, 216),
)
