package com.kindred.app.ui.buddy

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kindred.app.data.Buddy
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.foli.rememberMotionAllowed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The show, in order. */
private enum class Scene { Waiting, Cracking, Opening, Peeking, Out, FirstWord, Naming }

/** "L…", "Li…", "Lily!": how a newborn tries out a name. */
internal fun firstWords(name: String): List<String> {
    val n = name.trim().ifEmpty { return listOf("H…", "Hi…", "Hi!") }
    return when {
        n.length <= 2 -> listOf("${n.take(1)}…", "$n!")
        else -> listOf("${n.take(1)}…", "${n.take(2)}…", "$n!")
    }
}

private val NAMES = mapOf(
    "love" to listOf("Rosie", "Petal", "Amber"), "dream" to listOf("Luna", "Nimbo", "Misty"), "nature" to listOf("Fern", "Moss", "Clover"),
    "mystic" to listOf("Orin", "Vesper", "Sable"), "sunshine" to listOf("Pip", "Sunny", "Marigold"), "crystal" to listOf("Glim", "Quartz", "Isla"),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HatchScreen(vm: BuddyViewModel, onDone: () -> Unit) {
    val state by vm.state.collectAsState()
    val motionOn = rememberMotionAllowed()
    val res = LocalContext.current.resources
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var buddy by remember { mutableStateOf<Buddy?>(null) }
    var scene by remember { mutableStateOf(Scene.Waiting) }

    fun begin() = vm.hatch { buddy = it; scene = Scene.Cracking }
    LaunchedEffect(Unit) { vm.loadName(); if (vm.state.value.buddy?.hatched != true) begin() }
    // Came back after leaving halfway: it has hatched, so go straight to getting to know each other.
    LaunchedEffect(state.loaded) { val b = state.buddy; if (buddy == null && b?.hatched == true && scene == Scene.Waiting) { if (b.named) onDone() else { buddy = b; scene = Scene.FirstWord } } }
    BackHandler(enabled = scene != Scene.Waiting && scene != Scene.Naming) { } // the show is short; back would only cut it in half

    val b = buddy ?: state.buddy
    if (b == null || (buddy == null && vm.problem != null)) {
        if (vm.problem != null) ErrorState(vm.problem!!, offline = state.stale, onRetry = ::begin) else LoadingState(label = "Listening to the egg")
        return
    }
    val colors = remember(b.egg.id) { b.egg.colors.palette() }
    LaunchedEffect(b.egg.id) { BuddyArt.load(res, b.egg.id, 2); BuddyArt.load(res, b.egg.id) }

    val egg = remember { EggMotion() }
    val puppet = rememberBuddyPuppet()
    val sparks = remember { Sparks() }
    val cracks = remember { Animatable(0.5f) }
    val open = remember { Animatable(0f) } // the top of the shell: 0 on … 1 gone
    val rise = remember { Animatable(0f) } // 0 hidden in the shell … 1 looking over the edge
    val out = remember { Animatable(if (scene.ordinal >= Scene.FirstWord.ordinal) 1f else 0f) } // 1 standing in front of you
    val flash = remember { Animatable(0f) }
    var taps by remember { mutableIntStateOf(0) }
    var word by remember { mutableStateOf("") }

    fun help() {
        if (scene != Scene.Cracking || taps >= TAPS) return
        taps++
        egg.shake(0.8f + taps * 0.25f)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        vm.sounds.play(Sound.Crack, 0.55f + 0.1f * taps, 0.9f + 0.06f * taps)
        sparks.burst(Offset(0.5f, 0.48f), 6 + taps * 3)
        scope.launch { cracks.animateTo(0.5f + 0.5f * taps / TAPS, tween(420)) }
    }

    LaunchedEffect(scene) {
        val quick = if (motionOn) 1 else 3
        when (scene) {
            Scene.Waiting -> Unit
            Scene.Cracking -> {
                // It gets there by itself too; your taps just help.
                while (taps < TAPS) { val before = taps; delay(3_200); if (taps == before) help() }
                delay(650); scene = Scene.Opening
            }
            Scene.Opening -> {
                vm.sounds.play(Sound.Burst, 0.8f)
                if (motionOn) { flash.animateTo(1f, tween(260, easing = LinearEasing)) }
                sparks.burst(Offset(0.5f, 0.45f), 46, 1.7f)
                launch { flash.animateTo(0f, tween(900)) }
                open.animateTo(1f, tween(1_300 / quick, easing = FastOutSlowInEasing))
                scene = Scene.Peeking
            }
            Scene.Peeking -> {
                delay(350)
                rise.animateTo(0.62f, spring(0.55f, Spring.StiffnessLow))
                vm.sounds.call(b.egg.id, Call.Chirp)
                delay(1_100L / quick)
                rise.animateTo(0.25f, tween(220)) // oh! someone's there
                delay(700L / quick)
                rise.animateTo(1f, spring(0.5f, Spring.StiffnessLow))
                puppet.smile(1.4f); vm.sounds.call(b.egg.id, Call.Giggle)
                delay(1_400L / quick)
                scene = Scene.Out
            }
            Scene.Out -> {
                vm.sounds.call(b.egg.id, Call.Hatch, volume = 0.8f)
                out.animateTo(1f, spring(0.62f, Spring.StiffnessVeryLow))
                puppet.hop(1.2f); puppet.smile(2f); sparks.burst(Offset(0.5f, 0.5f), 30, 1.3f)
                delay(1_300L / quick); scene = Scene.FirstWord
            }
            Scene.FirstWord -> {
                out.snapTo(1f); open.snapTo(1f)
                delay(500)
                firstWords(vm.playerName).forEachIndexed { i, w ->
                    word = w; puppet.speak(w); vm.sounds.call(b.egg.id, Call.Chirp)
                    delay(1_250)
                    if (w.endsWith("!")) { puppet.hop(1.3f); puppet.smile(3f); vm.sounds.call(b.egg.id, Call.Giggle); sparks.burst(Offset(0.5f, 0.45f), 24, 1.2f); delay(1_600) } else if (i == 0) puppet.wiggle()
                }
                scene = Scene.Naming
            }
            Scene.Naming -> Unit
        }
    }

    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, enabled = scene == Scene.Cracking, onClickLabel = "Help it out") { help() }) {
        BuddyBackdrop(colors, light = { (0.6f + 0.4f * cracks.value).coerceAtMost(1f) }, horizon = if (scene == Scene.Naming) 0.43f else 0.72f)
        BuddyParticles(colors, sparks, Modifier.fillMaxSize(), drifting = 12)
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            val naming = scene == Scene.Naming
            val eggHeight = (maxHeight * 0.48f).coerceIn(180.dp, 460.dp)
            val eggWidth = eggHeight * EGG_RATIO
            val f by rememberEggFrames(b.egg.id)
            val lines = remember(b.egg.id) { EggCracks(b.egg.id.hashCode()) }

            Column(Modifier.align(Alignment.TopCenter).padding(top = 24.dp, start = 24.dp, end = 24.dp).semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (scene == Scene.Cracking) {
                    Text(listOf("It's time.", "Tok. Tok tok.", "There's light in there!", "One more…", "")[taps.coerceAtMost(4)], style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    if (taps < TAPS) Text("Tap to help it out", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Box(Modifier.align(if (naming) Alignment.TopCenter else Alignment.Center).padding(top = if (naming) 76.dp else 60.dp).size(eggWidth, eggHeight * if (naming) 0.72f else 1f), contentAlignment = Alignment.BottomCenter) {
                if (scene.ordinal in Scene.Opening.ordinal..Scene.Out.ordinal) Canvas(Modifier.size(eggWidth, eggHeight)) { rays(colors, open.value * (1f - out.value), egg.time) }
                if (scene.ordinal <= Scene.Cracking.ordinal) {
                    EggSprite(b.egg.id, colors, eggHeight, motion = egg, warmth = { 1f }, cracks = { cracks.value })
                } else {
                    if (out.value < 1f) Canvas(Modifier.size(eggWidth, eggHeight).graphicsLayer { alpha = 1f - out.value }) {
                        eggShadow()
                        // The dark inside of the shell, behind the baby.
                        drawOval(Brush.verticalGradient(listOf(Color(0xFF2A1018), colors.deep)), Offset(size.width * 0.09f, size.height * 0.425f), Size(size.width * 0.82f, size.height * 0.11f))
                    }
                    if (scene.ordinal >= Scene.Peeking.ordinal) BuddySprite(
                        b.egg.id, 2, eggWidth, puppet = puppet, glow = colors.glow, fullSize = true, shadow = out.value > 0.9f,
                        modifier = Modifier.align(Alignment.BottomCenter).drawWithContent {
                            // While it's in the shell, nothing of it may stick out underneath.
                            if (out.value < 0.35f) clipRect(-size.width, -size.height * 2f, size.width * 2f, size.height * 0.86f) { this@drawWithContent.drawContent() } else drawContent()
                        }.graphicsLayer {
                            val s = 0.64f + 0.28f * out.value
                            scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0.5f, 0.97f)
                            val inShell = (0.30f - 0.66f * rise.value) * eggHeight.toPx()
                            translationY = inShell * (1f - out.value)
                        },
                    )
                    if (out.value < 1f) f?.let { frames ->
                        Canvas(Modifier.size(eggWidth, eggHeight).graphicsLayer { translationY = out.value * size.height * 0.10f; alpha = (1f - out.value * 1.6f).coerceIn(0f, 1f) }) {
                            lines.half(this, top = false) { drawEgg(frames) }
                            rim(lines, colors)
                        }
                        if (open.value < 1f) Canvas(
                            Modifier.size(eggWidth, eggHeight).graphicsLayer {
                                val t = open.value
                                translationY = -size.height * (1.25f * t - 0.45f * t * t); translationX = size.width * 0.55f * t * t; rotationZ = 48f * t
                                alpha = ((1f - t) * 2.2f).coerceAtMost(1f); transformOrigin = TransformOrigin(0.5f, 0.3f)
                            },
                        ) { lines.half(this, top = true) { drawEgg(frames) }; rim(lines, colors) }
                    }
                }
            }

            // Right above its head, wherever it stands.
            if (scene == Scene.FirstWord || naming) Box(Modifier.align(if (naming) Alignment.TopCenter else Alignment.Center).padding(top = if (naming) 76.dp else 60.dp).size(eggWidth, eggHeight * if (naming) 0.72f else 1f), contentAlignment = Alignment.BottomCenter) {
                SpeechBubble(word, Modifier.offset(y = -(eggWidth * 0.87f)))
            }

            AnimatedVisibility(naming, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it / 2 } + fadeIn(), exit = fadeOut()) {
                var name by rememberSaveable { mutableStateOf("") }
                fun save() { if (name.isNotBlank()) vm.rename(name.trim()) { onDone() } }
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("It already knows your name. What's its name?", style = MaterialTheme.typography.titleLarge.balanced(), textAlign = TextAlign.Center)
                    OutlinedTextField(
                        name, { name = it.take(20) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, isError = vm.problem != null, supportingText = vm.problem?.let { p -> { Text(p) } },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { NAMES[b.egg.id].orEmpty().forEach { n -> SuggestionChip(onClick = { name = n; puppet.hop(); puppet.smile() }, label = { Text(n) }, modifier = Modifier.heightIn(min = 48.dp)) } }
                    BuddyButton(if (name.isBlank()) "That's its name" else "Hello, ${name.trim()}!", colors, ::save, Modifier.fillMaxWidth(), enabled = name.isNotBlank(), busy = vm.busy)
                    TextButton(onClick = onDone) { Text("Decide later") }
                }
            }
        }
        if (flash.value > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = flash.value }.background(Color(0xFFFFF6E6)))
    }
}

private const val TAPS = 4

/** The broken edge, catching the light. */
private fun DrawScope.rim(lines: EggCracks, colors: BuddyColors) {
    val p = Path().apply { lines.belt.forEachIndexed { i, o -> val q = Offset(o.x * size.width, o.y * size.height); if (i == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y) } }
    val inset = size.width * 0.07f
    clipRect(inset, 0f, size.width - inset, size.height) {
        drawPath(p, colors.glow.copy(alpha = 0.5f), style = Stroke(size.width * 0.03f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(p, Color(0xFFFFF6E6), style = Stroke(size.width * 0.011f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun DrawScope.rays(colors: BuddyColors, strength: Float, time: Float) {
    if (strength <= 0.01f) return
    val c = Offset(size.width / 2f, size.height * 0.47f)
    val far = size.height * 0.95f
    repeat(11) { i ->
        rotate(-80f + i * 16f + kotlin.math.sin(time * 0.7f + i) * 4f, c) {
            val w = size.width * (0.05f + 0.03f * (i % 3))
            val ray = Path().apply { moveTo(c.x - w * 0.15f, c.y); lineTo(c.x - w, c.y - far); lineTo(c.x + w, c.y - far); lineTo(c.x + w * 0.15f, c.y); close() }
            drawPath(ray, Brush.verticalGradient(listOf(Color.Transparent, colors.glow.copy(alpha = 0.34f * strength)), c.y - far, c.y))
        }
    }
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF6E6).copy(alpha = 0.75f * strength), colors.main.copy(alpha = 0.25f * strength), Color.Transparent), c, size.width * 0.75f), size.width * 0.75f, c)
}
