package com.kindred.app.ui.buddy

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kindred.app.data.BuddyMilestone
import com.kindred.app.data.isoMillis
import com.kindred.app.ui.components.spill
import com.kindred.app.ui.components.stillPicture
import kotlinx.coroutines.delay

/** The creature's own evening light: its colour behind it, melting into the app's plum, and a soft floor to stand on. */
@Composable
fun BuddyBackdrop(colors: BuddyColors, modifier: Modifier = Modifier, light: () -> Float = { 0.5f }, horizon: Float = 0.52f) {
    val base = MaterialTheme.colorScheme.background
    val dark = base.red + base.green + base.blue < 1.5f
    val deep by animateColorAsState(if (dark) lerp(colors.deep, base, 0.35f) else lerp(colors.main, base, 0.62f), tween(600), label = "deep")
    val main by animateColorAsState(colors.main, tween(600), label = "main")
    val horizon by animateFloatAsState(horizon, tween(500), label = "floor")
    Canvas(modifier.fillMaxSize().stillPicture()) {
        val l = light()
        val c = Offset(size.width / 2f, size.height * horizon * 0.72f)
        // It melts into the page in an S-curve: a straight blend shows a line where it stops.
        val from = horizon * 0.75f; val to = (horizon + 0.26f).coerceAtMost(1f)
        val melt = Array(7) { i -> val t = i / 6f; from + (to - from) * t to lerp(deep, base, t * t * (3f - 2f * t)) }
        drawRect(Brush.verticalGradient(0f to lerp(deep, base, 0.45f), *melt))
        drawRect(Brush.radialGradient(listOf(main.copy(alpha = 0.20f + 0.20f * l), main.copy(alpha = 0.07f + 0.05f * l), Color.Transparent), c, size.width * (0.72f + 0.12f * l)))
        softOval(main.copy(alpha = 0.26f), Offset(size.width / 2f, size.height * horizon), size.width * 1.1f, size.width * 0.32f)
    }
}

/** A pool of light or shadow lying on the floor: it fades out the same way on all sides, so it never shows an edge. */
fun DrawScope.softOval(color: Color, center: Offset, width: Float, height: Float) = scale(1f, height / width, center) {
    drawCircle(Brush.radialGradient(0f to color, 0.45f to color.copy(alpha = color.alpha * 0.62f), 0.78f to color.copy(alpha = color.alpha * 0.16f), 1f to Color.Transparent, center = center, radius = width / 2f), width / 2f, center)
}

/** Tells the backdrop where the floor is: under the feet of whatever stands in this box, on any size of screen. */
fun Modifier.standsHere(floor: (Float) -> Unit) = onGloballyPositioned { c ->
    val screen = c.findRootCoordinates().size.height
    if (screen > 0) floor((c.positionInRoot().y + c.size.height * 0.97f) / screen)
}

/** The creature's colour for words and icons, readable on the page in light and dark. */
@Composable
fun BuddyColors.ink(): Color = MaterialTheme.colorScheme.background.let { if (it.red + it.green + it.blue < 1.5f) lerp(main, Color.White, 0.22f) else lerp(main, Color.Black, 0.5f) }

/** Lines of about the same length, so one word never ends up alone. */
fun TextStyle.balanced() = copy(lineBreak = LineBreak.Heading)

/** The smaller a buddy is, the lower its head in its box of [size], and a bubble above it belongs right over the head. */
fun Modifier.overHead(size: Dp, stage: Int): Modifier = offset(y = size * (1f - 0.98f * ageOf(stage).size))

/** Something it says, in a bubble with a tail pointing down at it. */
@Composable
fun SpeechBubble(text: String, modifier: Modifier = Modifier, tail: Boolean = true) {
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    AnimatedVisibility(text.isNotBlank(), modifier.spill(6.dp), enter = scaleIn(spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), initialScale = 0.7f) + fadeIn(), exit = scaleOut(targetScale = 0.9f) + fadeOut()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(6.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Surface(shape = RoundedCornerShape(22.dp), color = color, contentColor = MaterialTheme.colorScheme.onSurface, shadowElevation = 2.dp) {
                Text(text, Modifier.padding(horizontal = 18.dp, vertical = 11.dp).widthIn(max = 300.dp), style = MaterialTheme.typography.bodyLarge.balanced(), textAlign = TextAlign.Center)
            }
            if (tail) Canvas(Modifier.size(18.dp, 9.dp)) { drawPath(Path().apply { lineTo(size.width, 0f); lineTo(size.width / 2f, size.height); close() }, color) }
        }
    }
}

@Composable
fun BuddyBar(value: Float, color: Color, label: String, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val shown by animateFloatAsState(value.coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessLow), label = "bar")
    Box(
        modifier.fillMaxWidth().height(height).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, 1f), 0f..1f) },
    ) { Box(Modifier.fillMaxHeight().fillMaxWidth(shown.coerceAtLeast(0.001f)).clip(CircleShape).background(Brush.horizontalGradient(listOf(lerp(color, Color.Black, 0.12f), lerp(color, Color.White, 0.25f))))) }
}

@Composable
fun BackBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text(title, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1)
        actions()
    }
}

/** The main button of a buddy screen, in the creature's own colour. */
@Composable
fun BuddyButton(text: String, colors: BuddyColors, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false) {
    Button(
        onClick = onClick, enabled = enabled && !busy, modifier = modifier.heightIn(min = 54.dp),
        colors = ButtonDefaults.buttonColors(containerColor = colors.main, contentColor = Color(0xFF241019), disabledContainerColor = colors.main.copy(alpha = 0.35f), disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurface) else Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** Text that appears letter by letter. With animations off it's simply there. */
@Composable
fun typed(text: String, motion: Boolean, perLetter: Long = 42): AnnotatedString {
    var shown by remember(text) { mutableIntStateOf(if (motion) 0 else text.length) }
    LaunchedEffect(text) { while (shown < text.length) { delay(if (text[shown] in ".…,!?") perLetter * 5 else perLetter); shown++ } }
    // The rest is there but invisible: every word stands in its final place from the first letter on.
    return remember(text, shown) { buildAnnotatedString { append(text); addStyle(SpanStyle(color = Color.Transparent), shown.coerceAtMost(text.length), text.length) } }
}

/** "about 2 h 10 min", "about 5 minutes", "any moment now". */
fun timeUntil(iso: String?, now: Long = System.currentTimeMillis()): String {
    val minutes = ((isoMillis(iso) ?: return "a while") - now + 59_999) / 60_000
    return when {
        minutes <= 1 -> "any moment now"
        minutes < 60 -> "about $minutes minutes"
        minutes % 60 == 0L -> "about ${minutes / 60} h"
        else -> "about ${minutes / 60} h ${minutes % 60} min"
    }
}

/**
 * A milestone, celebrated once. It has its own window, so it also covers the tab bar and Back closes it.
 * When several were reached together, the next one follows as soon as this one is tapped away.
 */
@Composable
fun MilestoneCard(m: BuddyMilestone?, colors: BuddyColors, onDone: (BuddyMilestone) -> Unit) {
    if (m == null) return
    val sounds = LocalBuddySounds.current
    Dialog({ onDone(m) }, DialogProperties(usePlatformDefaultWidth = false)) {
        val sparks = remember { Sparks() }
        LaunchedEffect(m.id) { sounds?.play(Sound.Twinkle); delay(150); sparks.burst(Offset(0.5f, 0.42f), 26, 1.3f) }
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close") { onDone(m) }, contentAlignment = Alignment.Center) {
            AnimatedContent(m, label = "milestone", contentAlignment = Alignment.Center, transitionSpec = { fadeIn(tween(220, delayMillis = 120)) togetherWith fadeOut(tween(120)) }) { shown ->
                Surface(
                    Modifier.padding(28.dp).widthIn(max = 380.dp), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, colors.main.copy(alpha = 0.6f)),
                ) {
                    Column(Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Canvas(Modifier.size(44.dp)) { SparkShape(colors.spark).draw(this, 0.5f, 0.5f, 0.32f, 0f, colors.main, 1f) }
                        Text(shown.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                        Text(shown.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(4.dp))
                        BuddyButton("Lovely", colors, { onDone(shown) })
                    }
                }
            }
            BuddyParticles(colors, sparks, Modifier.fillMaxSize(), drifting = 0)
        }
    }
}
