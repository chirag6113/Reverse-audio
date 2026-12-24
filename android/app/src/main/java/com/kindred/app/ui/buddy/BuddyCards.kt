package com.kindred.app.ui.buddy

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kindred.app.data.Buddy
import com.kindred.app.data.BuddyAside
import com.kindred.app.data.BuddyState
import com.kindred.app.ui.foli.LocalFoli
import com.kindred.app.ui.foli.Move
import com.kindred.app.ui.foli.foliFriend
import kotlinx.coroutines.delay

/** The buddy's place on Home: three eggs to be curious about, the egg you're warming, or your friend. */
@Composable
fun BuddyCard(state: BuddyState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val b = state.buddy
    val colors = remember(b?.egg?.id) { b?.egg?.colors?.palette() }
    val c = MaterialTheme.colorScheme
    Surface(onClick = onOpen, shape = RoundedCornerShape(26.dp), color = c.surfaceContainer, contentColor = c.onSurface, modifier = modifier.fillMaxWidth()) {
        val wash = colors?.main ?: c.primary
        Row(Modifier.background(Brush.horizontalGradient(listOf(wash.copy(alpha = 0.34f), wash.copy(alpha = 0.06f)))).heightIn(min = 112.dp).padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                b == null -> Box(Modifier.width(116.dp).heightIn(min = 92.dp), contentAlignment = Alignment.BottomCenter) {
                    Still("dream", 1, Modifier.size(62.dp, 78.dp).offset(x = (-29).dp).graphicsLayer { rotationZ = -9f })
                    Still("nature", 1, Modifier.size(62.dp, 78.dp).offset(x = 29.dp).graphicsLayer { rotationZ = 9f })
                    Still("love", 1, Modifier.size(72.dp, 90.dp))
                }
                b.hatched -> CardBuddy(b, colors!!)
                else -> EggSprite(b.egg.id, colors!!, 96.dp, warmth = { (b.warmth?.value ?: 0) / 100f }, cracks = { nestCracks(b.warmth?.value ?: 0) })
            }
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 2.dp)) {
                Text(if (b == null) "Six eggs turned up" else if (b.hatched) b.name else "Your ${b.egg.name}", style = MaterialTheme.typography.titleLarge, maxLines = if (b?.hatched == true) 1 else 2, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        b == null -> "Choose one and find out who's inside."
                        !b.hatched -> b.warmth?.let(::nestLine).orEmpty()
                        b.growth.ready -> "Something is happening to ${b.name}. Come and see."
                        else -> b.statusLine.ifBlank { b.stage.name }
                    },
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
        }
    }
}

/** The buddy in its card. When Foli is around they greet each other, play, and fall asleep together. */
@Composable
private fun CardBuddy(b: Buddy, colors: BuddyColors) {
    val puppet = rememberBuddyPuppet()
    val foli = LocalFoli.current
    LaunchedEffect(foli) {
        foli?.moves?.collect { move ->
            when (move) {
                Move.Hop -> puppet.hop()
                Move.Joy -> { puppet.hop(1.15f); puppet.smile(1.8f) }
                Move.Wiggle -> { puppet.wiggle(0.8f); puppet.smile(1.4f) }
            }
        }
    }
    val sleepy = foli != null && foli.here && foli.asleep
    LaunchedEffect(sleepy) {
        if (sleepy) { delay(1_100); puppet.asleep = true } // Foli first
        else if (puppet.asleep) { puppet.asleep = false; puppet.startle(); delay(500); puppet.smile(1.2f) }
    }
    BuddySprite(
        b.egg.id, b.stage.number, 104.dp, Modifier.foliFriend(), puppet,
        tilt = { foli?.toFriend?.let { puppet.attend(0.2f); -it } ?: Offset.Zero }, glow = colors.glow, fullSize = true,
    )
}

@Composable
private fun Still(egg: String, stage: Int, modifier: Modifier) = Image(painterResource(BuddyArt.still(egg, stage)), null, modifier)

/** A whisper next to the story from whoever is reading along. */
@Composable
fun AsideCard(a: BuddyAside, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val puppet = rememberBuddyPuppet()
    LaunchedEffect(a) { puppet.speak(a.line); puppet.smile(3f); puppet.hop(0.8f) }
    Surface(onClick = onOpen, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, contentColor = MaterialTheme.colorScheme.onSurface, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (a.kind == "buddy") BuddySprite(a.egg, a.stage, 64.dp, puppet = puppet, fullSize = true) else Still(a.egg, 1, Modifier.size(52.dp, 60.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    when {
                        a.kind != "buddy" -> "Your egg is listening"
                        else -> "${a.name} whispers"
                    },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(a.line.ifBlank { "Something is happening to me…" }, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
            }
        }
    }
}
