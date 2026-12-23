package com.kindred.app.ui.buddy

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kindred.app.data.Buddy
import com.kindred.app.data.Today
import com.kindred.app.data.TodayItem
import com.kindred.app.ui.components.softTop
import com.kindred.app.ui.components.underClock
import com.kindred.app.ui.foli.rememberMotionAllowed
import com.kindred.app.ui.foli.rememberPhoneTilt
import kotlinx.coroutines.delay

/** "Playful and curious": the two sides it shows most. */
internal fun personality(b: Buddy): String = b.traits.sortedByDescending { it.value }.take(2).joinToString(" and ") { it.name.lowercase() }

internal fun iconOf(kind: String): ImageVector = when (kind) {
    "story" -> Icons.Rounded.NightsStay
    "memory" -> Icons.Rounded.History
    "game" -> Icons.Rounded.SportsEsports
    else -> Icons.Rounded.ChatBubble
}

@Composable
fun BuddyHome(
    buddy: Buddy, stale: Boolean, today: Today?, vm: BuddyViewModel,
    onChat: () -> Unit, onJournal: () -> Unit, onToday: (String) -> Unit, onEvolve: () -> Unit, onSettings: () -> Unit, onStories: () -> Unit,
) {
    val colors = remember(buddy.egg.id) { buddy.egg.colors.palette() }
    val puppet = rememberBuddyPuppet()
    val sparks = remember { Sparks() }
    val motion = rememberMotionAllowed()
    val tilt = rememberPhoneTilt(motion)
    val haptics = LocalHapticFeedback.current
    var line by remember { mutableStateOf("") }

    // It notices you coming in, then says how it's doing.
    LaunchedEffect(buddy.id) {
        delay(350)
        puppet.hop(); puppet.smile(1.8f); vm.sounds.call(buddy.egg.id, Call.Chirp, buddy.stage.number, 0.45f)
    }
    LaunchedEffect(buddy.statusLine) { if (line.isEmpty()) delay(500); line = buddy.statusLine; puppet.speak(line) }

    fun petted(at: Offset) {
        puppet.smile(1.4f); vm.petted()
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        sparks.burst(at, 5, 0.7f)
    }

    Box(Modifier.fillMaxSize()) {
        BuddyBackdrop(colors, light = { 0.55f + 0.45f * buddy.bond.level / 8f }, horizon = 0.54f)
        BuddyParticles(colors, sparks, Modifier.fillMaxSize(), drifting = 8)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val stage = minOf(maxWidth * 0.86f, (maxHeight - underClock()) * 0.44f).coerceIn(180.dp, 420.dp)
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxSize().softTop(underClock()) { scroll.value > 0 }.verticalScroll(scroll).statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(buddy.name, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (stale) "Offline. This is how ${buddy.name} was last time." else "${buddy.stage.name} · ${if (buddy.days <= 1) "your first day together" else "day ${buddy.days} together"}",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings for ${buddy.name}") }
                }
                Box(Modifier.fillMaxWidth().zIndex(1f).heightIn(min = 76.dp).padding(horizontal = 24.dp), contentAlignment = Alignment.BottomCenter) {
                    // The smaller it is, the lower its head, and the bubble belongs right above it.
                    SpeechBubble(line, Modifier.offset(y = stage * (1f - 0.98f * ageOf(buddy.stage.number).size)))
                }
                Box(
                    Modifier.size(stage).pointerInput(buddy.id) {
                        // Tap: it hops. Hold and stroke: it leans into your hand.
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            fun place(p: Offset) = Offset(((p.x / size.width - 0.5f) * 2f).coerceIn(-1f, 1f), ((p.y / size.height - 0.5f) * 2f).coerceIn(-1f, 1f))
                            var far = 0f; var last = down.position; var next = 90f
                            puppet.finger = place(last)
                            while (true) {
                                val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!e.pressed) break
                                far += (e.position - last).getDistance(); last = e.position
                                puppet.finger = place(last)
                                if (kotlin.math.abs(e.position.x - down.position.x) > 24f) e.consume() // stroking sideways isn't scrolling
                                if (far > next) { next += 150f; petted(Offset(0.5f + place(last).x * 0.3f, 0.36f)) }
                            }
                            puppet.finger = null
                            if (far < 24f) {
                                puppet.hop(1.1f); petted(Offset(0.5f, 0.34f)); vm.sounds.call(buddy.egg.id, Call.Giggle, buddy.stage.number)
                            } else vm.sounds.call(buddy.egg.id, Call.Chirp, buddy.stage.number, 0.4f)
                        }
                    }.semantics { contentDescription = "${buddy.name}, a ${buddy.egg.species}. ${buddy.stage.name}."; onClick("Pet ${buddy.name}") { puppet.hop(); petted(Offset(0.5f, 0.34f)); true } },
                ) { BuddySprite(buddy.egg.id, buddy.stage.number, stage, puppet = puppet, tilt = tilt, glow = colors.glow) }

                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (buddy.growth.ready && !stale) ReadyToGrow(buddy, colors, motion, onEvolve)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BuddyButton("Talk to ${buddy.name}", colors, onChat, Modifier.weight(1f))
                        FilledTonalButton(onClick = onJournal, modifier = Modifier.heightIn(min = 54.dp)) { Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(20.dp)); Text("Journal", Modifier.padding(start = 8.dp)) }
                    }
                    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.86f)) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Meter(
                                "Growing up", if (buddy.growth.next == null) "Fully grown" else if (buddy.growth.ready) "Ready" else "Next: ${buddy.growth.next.name}",
                                if (buddy.growth.next == null) 1f else buddy.growth.progress, colors.main,
                            )
                            Meter("Your bond", "${buddy.bond.name} · level ${buddy.bond.level}", if (buddy.bond.next == null) 1f else buddy.bond.progress, MaterialTheme.colorScheme.tertiary)
                            if (buddy.traits.isNotEmpty()) Text("Mostly ${personality(buddy)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (today != null && today.items.isNotEmpty()) {
                        Text("Today, together", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 6.dp))
                        today.items.forEach { Moment(it, colors) { onToday(it.id) } }
                    }
                    Entry(Icons.Rounded.AutoStories, "Read a story together", "${buddy.name} listens along and remembers the best parts", colors, onStories)
                }
            }
        }
    }
}

@Composable
private fun ReadyToGrow(buddy: Buddy, colors: BuddyColors, motion: Boolean, onEvolve: () -> Unit) {
    val beat = rememberInfiniteTransition(label = "ready")
    val glow by beat.animateFloat(0f, if (motion) 1f else 0f, infiniteRepeatable(tween(1_300, easing = LinearEasing), RepeatMode.Reverse), label = "ready")
    Surface(
        onClick = onEvolve, shape = RoundedCornerShape(24.dp), color = colors.main, contentColor = Color(0xFF241019),
        modifier = Modifier.fillMaxWidth().graphicsLayer { val s = 1f + 0.018f * glow; scaleX = s; scaleY = s },
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Something is happening to ${buddy.name}", style = MaterialTheme.typography.titleMedium)
                Text("Be there when it does", style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun Meter(title: String, value: String, progress: Float, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(12.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
        }
        BuddyBar(progress, color, "$title: $value")
    }
}

@Composable
private fun Moment(item: TodayItem, colors: BuddyColors, onClick: () -> Unit) = Entry(
    if (item.done) Icons.Rounded.CheckCircle else iconOf(item.kind), item.title,
    if (item.done) "Done. Look back at it" else when (item.kind) { "story" -> "A tiny story, and you decide how it ends"; "memory" -> "Something you two lived"; "game" -> "A little game"; else -> "A question it's been thinking about" },
    colors, onClick, if (item.done) Color(0xFF8FD6A0) else null,
)

@Composable
internal fun Entry(icon: ImageVector, title: String, body: String, colors: BuddyColors, onClick: () -> Unit, tint: Color? = null) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.86f), contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(26.dp), tint = tint ?: colors.ink())
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
