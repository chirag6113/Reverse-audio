package com.kindred.app.ui.components

import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.kindred.app.data.Credits
import com.kindred.app.data.Playthrough
import com.kindred.app.data.Story
import kotlin.math.PI
import kotlin.math.sin

/** Portrait/cover art from the backend, cached by Coil; a calm placeholder while loading or offline. */
@Composable
fun Art(url: String?, contentDescription: String?, modifier: Modifier = Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        if (url != null) {
            AsyncImage(model = url, contentDescription = contentDescription, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Outlined.AutoStories, null, Modifier.align(Alignment.Center).size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Tall cover card for horizontal shelves. */
@Composable
fun StoryCover(story: Story, imageUrl: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .width(148.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClickLabel = "Open ${story.title}", role = Role.Button, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(20.dp))) {
            Art(imageUrl, null, Modifier.fillMaxSize())
            if (story.mature || story.premium) {
                Row(Modifier.align(Alignment.TopStart).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (story.mature) Tag("18+")
                    if (story.premium) Tag("Premium")
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(story.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(story.category.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Wide row used in lists (explore, favorites). */
@Composable
fun StoryRow(story: Story, imageUrl: String?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClickLabel = "Open ${story.title}", onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Art(imageUrl, null, Modifier.size(width = 76.dp, height = 100.dp).clip(RoundedCornerShape(16.dp)))
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(story.category.name.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(story.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(story.tagline, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (story.mature) Tag("18+")
                if (story.premium) Tag("Premium")
                if (story.chapters > 0) Text("${story.chapters} chapters", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A story in progress, with chapter progress. */
@Composable
fun ProgressRow(p: Playthrough, imageUrl: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClickLabel = "Continue ${p.storyTitle}", onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Art(imageUrl, null, Modifier.size(56.dp).clip(CircleShape))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(p.storyTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (p.completed) "Finished · as ${p.playerName}" else "Chapter ${p.stage} of ${p.chapters} · ${p.chapterTitle}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { if (p.completed) 1f else (p.stage - 1f + 0.5f) / p.chapters.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.tertiary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                drawStopIndicator = {},
            )
        }
    }
}

@Composable
fun Tag(text: String) {
    Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), contentColor = Color.White) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier.padding(horizontal = 20.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Shows the credit balance; tapping opens the credits screen. */
@Composable
fun CreditPill(credits: Credits?, onClick: () -> Unit) {
    val label = credits?.let { "${it.total} credits" } ?: "Credits"
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "$label. Open credits" },
    ) {
        Row(Modifier.padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Bolt, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(6.dp))
            Text(credits?.total?.toString() ?: "–", style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** The one "special" surface: a wine-to-plum gradient card for balances and highlights. */
@Composable
fun GlowCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    val brush = Brush.linearGradient(listOf(c.primaryContainer, c.surfaceContainerHigh))
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        shape = shape,
        color = Color.Transparent,
        contentColor = c.onSurface,
        border = BorderStroke(1.dp, c.outlineVariant),
        modifier = modifier,
    ) {
        Box(Modifier.background(brush)) { content() }
    }
}

/** Initial in a coral-to-rose circle. */
@Composable
fun InitialAvatar(name: String, size: androidx.compose.ui.unit.Dp = 64.dp) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(c.primary, c.secondary))),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), style = MaterialTheme.typography.headlineSmall, color = c.onPrimary)
    }
}

/** Lets a sideways-scrolling row run to the edges of the screen from inside a page with [margin] on both sides. */
fun Modifier.edgeToEdge(margin: Dp): Modifier = layout { measurable, c ->
    val m = margin.roundToPx()
    val p = measurable.measure(c.copy(minWidth = c.maxWidth + 2 * m, maxWidth = c.maxWidth + 2 * m))
    layout(c.maxWidth, p.height) { p.place(-m, 0) }
}

/**
 * Room for the shadow of something that fades in or out. While it is see-through it is drawn as one picture, and that
 * picture ends at its edges: a shadow sticking out was cut off to a grey box for a moment. Use it on the
 * AnimatedVisibility, with the same padding inside.
 */
fun Modifier.spill(room: Dp): Modifier = layout { measurable, c ->
    val r = room.roundToPx()
    val p = measurable.measure(c.offset(2 * r, 2 * r))
    layout((p.width - 2 * r).coerceAtLeast(0), (p.height - 2 * r).coerceAtLeast(0)) { p.place(-r, -r) }
}

/** What scrolls out at the top fades away over [height] instead of being cut off by a line. Free while [on] is false. */
fun Modifier.softTop(height: Dp, on: () -> Boolean = { true }): Modifier = graphicsLayer {
    clip = true
    compositingStrategy = if (on()) CompositingStrategy.Offscreen else CompositingStrategy.Auto
}.drawWithContent {
    drawContent()
    if (on()) drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color.Black.copy(alpha = 0.1f), 1f to Color.Black, endY = height.toPx()), size = Size(size.width, height.toPx()), blendMode = BlendMode.DstIn)
}

/** The same at the bottom: more is waiting below. */
fun Modifier.softBottom(height: Dp, on: () -> Boolean = { true }): Modifier = graphicsLayer {
    clip = true
    compositingStrategy = if (on()) CompositingStrategy.Offscreen else CompositingStrategy.Auto
}.drawWithContent {
    drawContent()
    val h = height.toPx()
    if (on()) drawRect(Brush.verticalGradient(0f to Color.Black, 0.5f to Color.Black.copy(alpha = 0.6f), 1f to Color.Transparent, startY = size.height - h, endY = size.height), Offset(0f, size.height - h), Size(size.width, h), blendMode = BlendMode.DstIn)
}

/** White clock and battery while a dark picture lies under them ([on]); otherwise what the theme needs. */
@Composable
fun WhiteStatusIcons(on: Boolean) {
    val view = LocalView.current
    val night = isSystemInDarkTheme()
    DisposableEffect(on, night) {
        val window = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = !on && !night
        onDispose { bars?.isAppearanceLightStatusBars = !night }
    }
}

/** The height of the status bar, with a little extra: how far a page fades out under the clock. */
@Composable
fun underClock(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp

/** The spinner only comes up when there is something to wait for, so a quick page doesn't blink a spinner at you first. */
@Composable
fun LoadingState(modifier: Modifier = Modifier, label: String = "Loading…") {
    val here = remember { MutableTransitionState(false).apply { targetState = true } }
    Box(modifier.fillMaxSize().semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        AnimatedVisibility(here, enter = fadeIn(tween(220, delayMillis = 280))) { CircularProgressIndicator() }
    }
}

/** Shows a page's data and fades between waiting, the page and an error. New data for the same page changes in place. */
@Composable
fun <T> Loaded(state: Load<T>, modifier: Modifier = Modifier, content: @Composable (Load<T>) -> Unit) = AnimatedContent(
    state, modifier, contentKey = { it::class }, label = "page",
    transitionSpec = { (fadeIn(tween(200)) togetherWith fadeOut(tween(90))).using(null) },
) { content(it) }

/** Error/offline/empty states share one calm layout: icon, message, optional action. */
@Composable
fun MessageState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.ErrorOutline,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    secondary: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 360.dp))
        if (action != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction) { Text(action) }
        }
        if (secondary != null && onSecondary != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSecondary) { Text(secondary) }
        }
    }
}

@Composable
fun ErrorState(message: String, offline: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    MessageState(
        title = if (offline) "You're offline" else "Something went wrong",
        body = message,
        icon = if (offline) Icons.Outlined.CloudOff else Icons.Outlined.ErrorOutline,
        action = "Try again",
        onAction = onRetry,
        modifier = modifier,
    )
}

/** Soft gradient used under text on artwork. */
fun scrim(): Brush = Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color.Black.copy(alpha = 0.25f), 1f to Color.Black.copy(alpha = 0.85f))

/** Three dots that hop one after another while someone is writing. Still when animations are off. */
@Composable
fun TypingDots(label: String, modifier: Modifier = Modifier) {
    val beat = rememberInfiniteTransition(label = "typing")
    val t by beat.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "typing")
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.patch().height(24.dp).semantics { contentDescription = label; liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { i ->
            Box(
                Modifier.size(7.dp).graphicsLayer {
                    val phase = ((t - i * 0.14f + 1f) % 1f) / 0.45f
                    val hop = if (phase < 1f) sin(phase * PI.toFloat()) else 0f
                    translationY = -hop * 5.dp.toPx()
                    alpha = 0.45f + 0.55f * hop
                }.background(color, CircleShape),
            )
        }
    }
}

/**
 * Two buttons next to each other, the first one taking the spare room. When their words don't fit in one row (small screen,
 * large text, a long name) they stand below each other instead of breaking inside a button.
 */
@Composable
fun SideBySide(gap: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier.fillMaxWidth()) { items, limits ->
    val (first, second) = items
    val width = limits.maxWidth
    val space = gap.roundToPx()
    val narrow = second.maxIntrinsicWidth(Constraints.Infinity)
    if (first.maxIntrinsicWidth(Constraints.Infinity) + space + narrow <= width) {
        val b = second.measure(Constraints(maxWidth = narrow))
        val a = first.measure(Constraints.fixedWidth(width - space - b.width))
        val height = maxOf(a.height, b.height)
        layout(width, height) { a.placeRelative(0, (height - a.height) / 2); b.placeRelative(a.width + space, (height - b.height) / 2) }
    } else {
        val a = first.measure(Constraints.fixedWidth(width)); val b = second.measure(Constraints.fixedWidth(width))
        layout(width, a.height + space + b.height) { a.placeRelative(0, 0); b.placeRelative(0, a.height + space) }
    }
}

/** For labels that share one row, like tabs: text follows the phone's text size, but only as far as the row has room. */
@Composable
fun TextUpTo(scale: Float, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(scale)), content = content)
}
