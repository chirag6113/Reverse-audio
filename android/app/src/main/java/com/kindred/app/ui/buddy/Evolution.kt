package com.kindred.app.ui.buddy

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kindred.app.data.Buddy
import com.kindred.app.data.NextStage
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.foli.rememberMotionAllowed
import com.kindred.app.ui.theme.SceneStyle
import kotlinx.coroutines.delay

/** Growing up: a short story, a glowing silhouette that changes shape, and the same friend, bigger. */
@Composable
fun EvolutionScreen(vm: BuddyViewModel, onDone: () -> Unit) {
    val state by vm.state.collectAsState()
    val res = LocalContext.current.resources
    val haptics = LocalHapticFeedback.current
    val motion = rememberMotionAllowed()
    var before by remember { mutableStateOf<Buddy?>(null) }
    var after by remember { mutableStateOf<Buddy?>(null) }
    var next by remember { mutableStateOf<NextStage?>(null) }

    fun begin() {
        val b = vm.state.value.buddy ?: return
        val n = b.growth.next?.takeIf { b.growth.ready } ?: return onDone()
        before = b; next = n
        vm.evolve(n.number) { after = it }
    }
    LaunchedEffect(state.loaded) { if (state.loaded && before == null) begin() else if (!state.loaded) vm.refresh() }

    // Its page is there at once, with the buddy as you know it; the story starts when the server has said yes.
    val old = before; val step = next; val new = after
    if (old == null || step == null || (new == null && vm.problem != null)) {
        if (vm.problem != null) ErrorState(vm.problem!!, offline = state.stale, onRetry = ::begin) else LoadingState(label = "Something is happening")
        return
    }

    val colors = remember(old.egg.id) { old.egg.colors.palette() }
    val lines = remember(step) { step.story.map { it.replace("{buddy}", old.name) }.ifEmpty { listOf("Something is changing.") } }
    val puppet = rememberBuddyPuppet()
    val sparks = remember { Sparks() }
    val white = remember { Animatable(0f) }
    val flash = remember { Animatable(0f) }
    val pulse = remember { Animatable(1f) }
    var stage by remember { mutableIntStateOf(old.stage.number) }
    var line by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf(false) }
    var skip by remember { mutableStateOf(false) }
    BackHandler(enabled = !done) { skip = true }

    LaunchedEffect(new != null) {
        BuddyArt.load(res, old.egg.id, step.number)
        if (new == null) return@LaunchedEffect
        vm.sounds.call(old.egg.id, Call.Chirp, old.stage.number)
        suspend fun hold(ms: Long) { var left = ms; while (left > 0 && !skip) { delay(50); left -= 50 } }
        lines.forEachIndexed { i, _ -> line = i; if (i == 1) puppet.wiggle(); hold(3_600) }
        vm.sounds.play(Sound.Evolve, 0.8f)
        if (motion && !skip) {
            white.animateTo(1f, tween(1_500, easing = FastOutSlowInEasing))
            // Back and forth between then and now, faster and faster.
            var beat = 420
            repeat(9) { i ->
                stage = if (i % 2 == 0) step.number else old.stage.number
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                pulse.animateTo(1.06f, tween(beat / 2)); pulse.animateTo(0.97f, tween(beat / 2)); beat = (beat * 0.76f).toInt()
            }
            flash.animateTo(1f, tween(220, easing = LinearEasing))
        }
        stage = step.number; white.snapTo(0f); pulse.snapTo(1f)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        sparks.burst(Offset(0.5f, 0.45f), 60, 1.8f)
        flash.animateTo(0f, tween(900))
        puppet.hop(1.4f); puppet.smile(4f); vm.sounds.call(old.egg.id, Call.Giggle, step.number)
        done = true
        repeat(2) { delay(900); sparks.burst(Offset(0.3f + 0.4f * it, 0.35f), 18, 1.2f) }
    }

    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, enabled = new != null && !done, onClickLabel = "Skip ahead") { skip = true }) {
        BuddyBackdrop(colors, light = { 0.4f + 0.6f * white.value }, horizon = 0.62f)
        BuddyParticles(colors, sparks, Modifier.fillMaxSize(), drifting = 14)
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            val size = minOf(maxWidth * 0.9f, maxHeight * 0.5f).coerceIn(200.dp, 480.dp)
            BuddySprite(
                old.egg.id, stage, size, puppet = puppet, white = { white.value }, glow = colors.glow,
                modifier = Modifier.align(Alignment.Center).graphicsLayer { scaleX = pulse.value; scaleY = pulse.value },
            )
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 28.dp).padding(top = 36.dp).heightIn(min = 120.dp).semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
                if (new == null) Unit else if (done) {
                    Text(new.name, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                    Text(new.stage.name, style = MaterialTheme.typography.titleLarge, color = colors.ink(), textAlign = TextAlign.Center)
                } else Text(typed(lines[line], motion), style = SceneStyle.balanced(), textAlign = TextAlign.Center)
            }
            if (new != null) AnimatedVisibility(done, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it / 2 } + fadeIn()) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (new.stage.description.isNotBlank()) Text(new.stage.description, style = SceneStyle.balanced(), textAlign = TextAlign.Center)
                    BuddyButton("Hello, ${new.name}", colors, onDone, Modifier.fillMaxWidth())
                }
            }
        }
        if (flash.value > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = flash.value }.background(Color(0xFFFFF6E6)))
    }
}
