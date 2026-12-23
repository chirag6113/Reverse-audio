package com.kindred.app.ui.buddy

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kindred.app.data.Buddy
import com.kindred.app.data.Warmth
import com.kindred.app.ui.foli.rememberPhoneTilt

/** What the egg is doing, in words, by how warm it is. */
internal fun nestLine(w: Warmth): String = when {
    w.ready -> "It's ready. It just needs a little help."
    w.value >= 85 -> "Light is coming through. Not long now."
    w.value >= 70 -> "Did you hear that? A tiny crack."
    w.value >= 50 -> "Something is wriggling in there."
    w.value >= 30 -> "It leaned towards your hand just now."
    w.value >= 10 -> "A little glow. It knows someone is here."
    else -> "It's fast asleep. Put your hand on it."
}

/** How far the shell has cracked while it's still in the nest. The rest happens when it hatches. */
internal fun nestCracks(value: Int) = ((value - 68) / 32f).coerceIn(0f, 1f) * 0.5f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Nest(buddy: Buddy, stale: Boolean, vm: BuddyViewModel, onHatch: () -> Unit, onReadStories: () -> Unit) {
    val warmth = buddy.warmth ?: return
    val colors = remember(buddy.egg.id) { buddy.egg.colors.palette() }
    val warm by animateFloatAsState(warmth.value / 100f, tween(900), label = "warm")
    val motion = remember { EggMotion() }
    val sparks = remember { Sparks() }
    val tilt = rememberPhoneTilt(true)
    val haptics = LocalHapticFeedback.current
    val sound by vm.sound.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var returning by rememberSaveable { mutableStateOf(false) }
    var wishing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(warmth.value >= 70) { if (warmth.value >= 70) vm.sounds.play(Sound.Crack, 0.5f) }

    fun feel(x: Float, y: Float) {
        motion.touched(x); vm.touched()
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        vm.sounds.play(Sound.Tap, 0.5f, 0.95f + warm * 0.25f)
        sparks.burst(Offset(0.5f + x * 0.22f, y), 6, 0.8f)
    }

    Box(Modifier.fillMaxSize()) {
        BuddyBackdrop(colors, light = { warm }, horizon = 0.58f)
        BuddyParticles(colors, sparks, Modifier.fillMaxSize(), drifting = 5 + (warm * 9).toInt())
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding()) {
            val eggHeight = (maxHeight * 0.46f).coerceIn(200.dp, 440.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Your ${buddy.egg.name}", style = MaterialTheme.typography.headlineSmall)
                        Text(if (stale) "Offline. This is how it was last time." else buddy.egg.tagline, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(if (sound) "Turn sounds off" else "Turn sounds on") }, onClick = { menu = false; vm.setSound(!sound) })
                            DropdownMenuItem(text = { Text("Put it back and choose again") }, onClick = { menu = false; vm.problem = null; returning = true })
                        }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().height(eggHeight + 28.dp).pointerInput(Unit) {
                        // A tap is one touch; stroking it is several.
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            var from = down.position
                            fun at(p: Offset) = feel(((p.x / size.width - 0.5f) * 3f).coerceIn(-1f, 1f), 0.38f)
                            at(from)
                            while (true) {
                                val e = awaitPointerEvent().changes.firstOrNull() ?: break
                                if (!e.pressed) break
                                if (kotlin.math.abs(e.position.x - from.x) > 70f) { from = e.position; e.consume(); at(from) }
                            }
                        }
                    }.semantics { contentDescription = "${buddy.egg.name}, ${warmth.value} percent warm. ${nestLine(warmth)}"; onClick("Touch it") { feel(0.2f, 0.38f); true } },
                    contentAlignment = Alignment.BottomCenter,
                ) { EggSprite(buddy.egg.id, colors, eggHeight, motion = motion, warmth = { warm }, cracks = { nestCracks((warm * 100).toInt()) }, tilt = tilt) }
                Spacer(Modifier.height(14.dp))
                AnimatedContent(nestLine(warmth), transitionSpec = { fadeIn(tween(400)) togetherWith fadeOut(tween(200)) }, label = "line") {
                    Text(it, Modifier.fillMaxWidth().padding(horizontal = 28.dp), style = MaterialTheme.typography.titleLarge.balanced(), textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(14.dp))
                if (warmth.ready) {
                    BuddyButton("Help it out", colors, onHatch, Modifier.fillMaxWidth().padding(horizontal = 24.dp), enabled = !stale)
                } else Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BuddyBar(warm, colors.main, "Warmth, ${warmth.value} percent", height = 10.dp)
                    Text(
                        "Warmth ${warmth.value} of 100 · hatches ${if (timeUntil(warmth.readyAt).startsWith("any")) "any moment now" else "in ${timeUntil(warmth.readyAt)}"}, even while you're away",
                        style = MaterialTheme.typography.bodyMedium.balanced(), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                    Way(Icons.Rounded.PanTool, "Hold it close", if (warmth.touchLeft > 0) "Tap or stroke the egg" else "It has had all the touches it needs", warmth.touchLeft == 0, colors, null)
                    Way(Icons.Rounded.Spa, "Whisper a wish", if (warmth.wished) "It heard you, and it will remember" else "It can hear you from inside", warmth.wished, colors) { vm.problem = null; wishing = true }
                    Way(Icons.Rounded.AutoStories, "Read a story together", if (warmth.storyLeft > 0) "Every reply you write keeps it warm" else "It loved listening", warmth.storyLeft == 0, colors, onReadStories)
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (returning) AlertDialog(
        onDismissRequest = { returning = false },
        title = { Text("Put it back?") },
        text = { Text(vm.problem ?: "Its warmth is lost, and you can choose any egg again. Nobody is sad: it goes back to sleep.") },
        confirmButton = { TextButton(onClick = { vm.putBack { returning = false } }, enabled = !vm.busy) { Text("Put it back") } },
        dismissButton = { TextButton(onClick = { returning = false }) { Text("Keep it") } },
    )
    if (wishing) {
        var text by rememberSaveable { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { wishing = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Whisper a wish", style = MaterialTheme.typography.headlineSmall)
                Text("Just one, for the two of you. It will still know it when it's grown.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(text, { text = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Your wish") }, minLines = 2, isError = vm.problem != null, supportingText = { Text(vm.problem ?: "${text.length} of 200") })
                BuddyButton("Whisper it", colors, { vm.wish(text.trim()) { wishing = false; motion.shake(0.9f); vm.sounds.play(Sound.Twinkle); sparks.burst(Offset(0.5f, 0.38f), 22) } }, Modifier.fillMaxWidth(), enabled = text.isNotBlank(), busy = vm.busy)
            }
        }
    }
}

@Composable
private fun Way(icon: ImageVector, title: String, body: String, done: Boolean, colors: BuddyColors, onClick: (() -> Unit)?) {
    Surface(
        onClick = onClick ?: {}, enabled = onClick != null && !done, shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.82f), contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (done) Icons.Rounded.CheckCircle else icon, if (done) "Done" else null, Modifier.size(26.dp), tint = if (done) Color(0xFF8FD6A0) else colors.ink())
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
