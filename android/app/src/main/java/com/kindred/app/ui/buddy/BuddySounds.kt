package com.kindred.app.ui.buddy

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import androidx.annotation.RawRes
import androidx.compose.runtime.staticCompositionLocalOf
import com.kindred.app.R
import com.kindred.app.data.BuddyRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

enum class Sound(@RawRes val res: Int) { Tap(R.raw.egg_tap), Crack(R.raw.egg_crack), Burst(R.raw.egg_burst), Evolve(R.raw.evolve), Twinkle(R.raw.twinkle) }
enum class Call { Chirp, Giggle, Hatch }

/** Short sounds. Loaded when first needed, silent when the phone is on silent or the player turned them off. */
@Singleton
class BuddySounds @Inject constructor(@ApplicationContext private val context: Context, repository: BuddyRepository) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val pool by lazy {
        SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
        ).build().apply { setOnLoadCompleteListener { p, id, status -> if (status == 0) { ready += id; waiting.remove(id)?.let { (v, r) -> p.play(id, v, v, 1, 0, r) } } } }
    }
    private val loaded = ConcurrentHashMap<Int, Int>()
    private val ready: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val waiting = ConcurrentHashMap<Int, Pair<Float, Float>>()
    @Volatile private var on = true

    init { CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { repository.sound.collect { on = it } } }

    fun play(sound: Sound, volume: Float = 0.7f, rate: Float = 1f) = start(sound.res, volume, rate)

    /** Each creature has its own voice; it gets a little deeper as it grows up. */
    fun call(egg: String, call: Call, stage: Int = 2, volume: Float = 0.6f) =
        start(voice(egg, call), volume, (1.12f - 0.08f * (stage - 2)) * (0.97f + Random.nextFloat() * 0.06f))

    private fun start(@RawRes res: Int, volume: Float, rate: Float) {
        if (!on || audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val known = loaded[res]
        if (known != null && known in ready) { pool.play(known, volume, volume, 1, 0, rate); return }
        if (known == null) pool.load(context, res, 1).also { loaded[res] = it; waiting[it] = volume to rate }
    }

    private fun voice(egg: String, call: Call): Int = when (call) {
        Call.Chirp -> when (egg) { "dream" -> R.raw.dream_chirp; "nature" -> R.raw.nature_chirp; "mystic" -> R.raw.mystic_chirp; "sunshine" -> R.raw.sunshine_chirp; "crystal" -> R.raw.crystal_chirp; else -> R.raw.love_chirp }
        Call.Giggle -> when (egg) { "dream" -> R.raw.dream_giggle; "nature" -> R.raw.nature_giggle; "mystic" -> R.raw.mystic_giggle; "sunshine" -> R.raw.sunshine_giggle; "crystal" -> R.raw.crystal_giggle; else -> R.raw.love_giggle }
        Call.Hatch -> when (egg) { "dream" -> R.raw.dream_hatch; "nature" -> R.raw.nature_hatch; "mystic" -> R.raw.mystic_hatch; "sunshine" -> R.raw.sunshine_hatch; "crystal" -> R.raw.crystal_hatch; else -> R.raw.love_hatch }
    }
}

val LocalBuddySounds = staticCompositionLocalOf<BuddySounds?> { null }
