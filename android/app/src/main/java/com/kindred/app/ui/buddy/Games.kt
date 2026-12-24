package com.kindred.app.ui.buddy

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kindred.app.data.Buddy
import com.kindred.app.data.TodayItem
import com.kindred.app.ui.components.LiveCanvas
import com.kindred.app.ui.components.edgeToEdge
import com.kindred.app.ui.components.patch
import com.kindred.app.ui.foli.rememberMotionAllowed
import kotlin.random.Random
import kotlinx.coroutines.delay

/** Little games. There is no losing: they always end well, and the server pays once a day. */
@Composable
internal fun Game(item: TodayItem, buddy: Buddy, colors: BuddyColors, vm: TodayViewModel, onBack: () -> Unit, floor: (Float) -> Unit) {
    var started by rememberSaveable { mutableStateOf(false) }
    var over by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!started) {
            if (item.game == "hide") rememberPlaces() // fetched while the buddy is still explaining
            val puppet = rememberBuddyPuppet()
            LaunchedEffect(Unit) { puppet.speak(item.text); puppet.hop(); puppet.smile(3f) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { SpeechBubble(item.text, Modifier.overHead(240.dp, buddy.stage.number)); BuddySprite(buddy.egg.id, buddy.stage.number, 240.dp, Modifier.standsHere(floor), puppet = puppet, glow = colors.glow) }
            }
            BuddyButton("Let's play", colors, { started = true }, Modifier.fillMaxWidth().padding(vertical = 24.dp))
        } else if (over == null) when (item.game) {
            "breathe" -> Breathe(buddy, colors, vm, floor) { over = "Mmm. That was nice." }
            "hide" -> Hide(buddy, colors, vm, floor) { over = "You found me every time!" }
            else -> Catch(buddy, colors, vm, floor) { n -> over = if (n > 0) "You caught $n lights!" else "They were quick! It was pretty, though." }
        } else {
            val puppet = rememberBuddyPuppet()
            LaunchedEffect(Unit) { puppet.hop(1.4f); puppet.speak(over!!); puppet.smile(6f); vm.sounds.call(buddy.egg.id, Call.Giggle, buddy.stage.number); vm.finish(null) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { SpeechBubble(over!!, Modifier.overHead(240.dp, buddy.stage.number)); BuddySprite(buddy.egg.id, buddy.stage.number, 240.dp, Modifier.standsHere(floor), puppet = puppet, glow = colors.glow) }
            }
            LaunchedEffect(vm.gained) { if (vm.gained != null) vm.sounds.play(Sound.Twinkle, 0.5f) }
            Box(Modifier.heightIn(min = 44.dp).padding(top = 12.dp), contentAlignment = Alignment.Center) {
                Crossfade(vm.gained, label = "reward") { if (it != null) Reward(it, buddy) }
                vm.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
            }
            val end = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 24.dp)
            if (vm.problem != null) BuddyButton("Try again", colors, { vm.finish(null) }, end, busy = vm.sending) else BuddyButton("Back to ${buddy.name}", colors, onBack, end)
        }
    }
}

private class Light(val x: Float, var y: Float, val speed: Float, val size: Float, val spin: Float) { var gone = false }

@Composable
private fun Catch(buddy: Buddy, colors: BuddyColors, vm: TodayViewModel, floor: (Float) -> Unit, onOver: (Int) -> Unit) {
    val motion = rememberMotionAllowed()
    val lights = remember { ArrayList<Light>() }
    val sparks = remember { Sparks() }
    val puppet = rememberBuddyPuppet()
    val haptics = LocalHapticFeedback.current
    val shape = remember(colors.spark) { SparkShape(colors.spark) }
    // Something to catch has to stand out: bright on the dark page, deep on the light one.
    val onLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val falling = remember(colors, onLight) { if (onLight) lerp(colors.main, colors.deep, 0.45f) else colors.glow }
    var tick by remember { mutableLongStateOf(0L) }
    var caught by remember { mutableIntStateOf(0) }
    var left by remember { mutableIntStateOf(20) }
    LaunchedEffect(Unit) {
        var last = 0L; var time = 0f; var next = 0f
        while (time < 20f) withFrameNanos { t ->
            val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.05f)
            last = t; time += dt; next -= dt; left = (20f - time).toInt() + 1
            // Without animations the lights simply appear and wait to be tapped.
            if (next <= 0f && lights.count { !it.gone } < 7) { lights += Light(0.1f + Random.nextFloat() * 0.8f, if (motion) -0.05f else 0.1f + Random.nextFloat() * 0.55f, 0.16f + Random.nextFloat() * 0.13f + time * 0.004f, 0.05f + Random.nextFloat() * 0.025f, Random.nextFloat() * 80f - 40f); next = 0.62f }
            if (motion) lights.forEach { it.y += it.speed * dt }
            lights.removeAll { it.gone || it.y > 1.02f }
            lights.minByOrNull { 1f - it.y }?.let { puppet.finger = Offset((it.x - 0.5f) * 1.6f, -0.6f) } // it watches the lowest one
            tick = t
        }
        puppet.finger = null
        onOver(caught)
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Caught $caught", style = MaterialTheme.typography.titleLarge)
            Text("$left s", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(
            Modifier.weight(1f).edgeToEdge(20.dp).fillMaxWidth().semantics { contentDescription = "Lights are falling. Tap them." }.pointerInput(Unit) {
                detectTapGestures(onPress = { at ->
                    val hit = lights.filter { !it.gone }.minByOrNull { (Offset(it.x * size.width, it.y * size.height) - at).getDistance() }
                    if (hit != null && (Offset(hit.x * size.width, hit.y * size.height) - at).getDistance() < 56.dp.toPx()) {
                        hit.gone = true; caught++
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.sounds.play(Sound.Tap, 0.5f, 1f + (caught % 8) * 0.06f)
                        sparks.burst(Offset(hit.x, hit.y), 9, 0.8f); puppet.hop(0.8f); puppet.smile(1f)
                    }
                })
            },
        ) {
            BuddySprite(buddy.egg.id, buddy.stage.number, 170.dp, Modifier.align(Alignment.BottomCenter).standsHere(floor), puppet = puppet, glow = colors.glow)
            LiveCanvas(clock = { tick }, Modifier.fillMaxSize().patch()) { lights.forEach { if (!it.gone) shape.draw(this, it.x, it.y, it.size, it.spin * (tick / 1e9f % 60f), falling, if (motion) minOf((it.y + 0.05f) / 0.17f, (1.02f - it.y) / 0.1f, 1f).coerceAtLeast(0f) else 1f, if (onLight) Color.White else falling) } }
            BuddyParticles(colors, sparks, Modifier.fillMaxSize(), drifting = 0)
        }
    }
}

@Composable
private fun Breathe(buddy: Buddy, colors: BuddyColors, vm: TodayViewModel, floor: (Float) -> Unit, onOver: () -> Unit) {
    val motion = rememberMotionAllowed()
    val puppet = rememberBuddyPuppet()
    val size = remember { Animatable(0.72f) }
    var say by remember { mutableStateOf("Get comfy…") }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        delay(1_600)
        repeat(3) { i ->
            round = i + 1
            say = "Breathe in…"; if (motion) size.animateTo(1f, tween(4_000, easing = FastOutSlowInEasing)) else delay(4_000)
            say = "And out…"; if (motion) size.animateTo(0.72f, tween(4_600, easing = FastOutSlowInEasing)) else delay(4_600)
        }
        vm.sounds.call(buddy.egg.id, Call.Chirp, buddy.stage.number, 0.4f)
        onOver()
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val s = minOf(maxWidth, maxHeight * 0.6f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(say, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Text(if (round == 0) " " else "$round of 3", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.size(s).standsHere(floor), contentAlignment = Alignment.BottomCenter) {
                Canvas(Modifier.fillMaxSize()) { drawCircle(colors.main.copy(alpha = 0.10f), this.size.minDimension / 2f * size.value); drawCircle(colors.glow.copy(alpha = 0.10f), this.size.minDimension / 2.6f * size.value) }
                BuddySprite(buddy.egg.id, buddy.stage.number, s * 0.86f, Modifier.graphicsLayer { scaleX = size.value; scaleY = size.value; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.97f) }, puppet = puppet, glow = colors.glow)
            }
        }
    }
}

private val PLACES = listOf("love", "dream", "nature", "mystic", "sunshine", "crystal")

/** True once every egg to hide behind can be drawn. Without them the buddy would stand there for all to see. */
@Composable
private fun rememberPlaces(): Boolean {
    val res = LocalContext.current.resources
    return produceState(PLACES.all { BuddyArt.ready(it) != null }) { PLACES.forEach { BuddyArt.load(res, it) }; value = true }.value
}

/** It hides behind one of the eggs and can't quite keep still. */
@Composable
private fun Hide(buddy: Buddy, colors: BuddyColors, vm: TodayViewModel, floor: (Float) -> Unit, onOver: () -> Unit) {
    val puppet = rememberBuddyPuppet()
    val sparks = remember { Sparks() }
    val motions = remember { PLACES.map { EggMotion() } }
    val places = rememberPlaces()
    var round by remember { mutableIntStateOf(1) }
    var place by remember { mutableIntStateOf(Random.nextInt(6)) }
    var found by remember { mutableStateOf(false) }
    var hint by remember { mutableFloatStateOf(0f) }
    val peek = remember { Animatable(0f) }
    LaunchedEffect(round) {
        // Now and then something pokes out for a moment, a bit further each time.
        peek.snapTo(0f); hint = 0.34f
        while (!found) {
            delay(1_300)
            if (found) break
            vm.sounds.call(buddy.egg.id, Call.Chirp, buddy.stage.number, 0.25f)
            peek.animateTo(hint, tween(380)); delay(420); if (!found) peek.animateTo(0f, tween(300))
            hint = (hint + 0.08f).coerceAtMost(0.62f)
        }
    }
    LaunchedEffect(found) {
        if (!found) return@LaunchedEffect
        vm.sounds.call(buddy.egg.id, Call.Giggle, buddy.stage.number); puppet.smile(2f); sparks.burst(Offset(((place % 3) + 0.5f) / 3f, if (place < 3) 0.3f else 0.75f), 18)
        peek.animateTo(1f, spring(0.5f, Spring.StiffnessMediumLow)); delay(1_100)
        if (round == 3) onOver() else { peek.animateTo(0f, tween(260)); place = (place + 1 + Random.nextInt(5)) % 6; found = false; round++ }
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (found) "There you are!" else "Where's ${buddy.name}?", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp))
        Text("$round of 3", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().standsHere(floor)) {
            val w = maxWidth / 3; val h = maxHeight / 2; val egg = minOf(h * 0.62f, w * 1.15f)
            if (places) PLACES.forEachIndexed { i, id ->
                Box(
                    Modifier.offset(w * (i % 3), h * (i / 3)).size(w, h).clickable(remember { MutableInteractionSource() }, null, enabled = !found, onClickLabel = "Look behind this egg") {
                        if (i == place) found = true else { motions[i].touched(0.4f); vm.sounds.play(Sound.Tap, 0.5f) }
                    }.semantics { contentDescription = "Egg ${i + 1}" },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    val body = egg * 0.8f
                    // Well hidden it makes itself small, or the antlers and ears of a grown buddy would give it away.
                    val ducks = Modifier.graphicsLayer { val k = 0.7f + 0.3f * (peek.value / 0.3f).coerceIn(0f, 1f); scaleX = k; scaleY = k; transformOrigin = TransformOrigin(0.5f, 1f) }
                    if (i == place) Box(Modifier.height(h), contentAlignment = Alignment.BottomCenter) {
                        BuddySprite(buddy.egg.id, buddy.stage.number, body, Modifier.offset { IntOffset(0, -(egg * (0.18f + 0.72f * peek.value)).roundToPx()) }.then(ducks), puppet = puppet, glow = colors.glow, shadow = false, fullSize = true)
                    }
                    EggSprite(id, colors, egg, motion = motions[i], warmth = { 0f })
                }
            }
            BuddyParticles(colors, sparks, Modifier.fillMaxSize(), drifting = 0)
        }
    }
}
