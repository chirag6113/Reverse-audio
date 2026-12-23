package com.kindred.app.ui.buddy

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kindred.app.data.Egg
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.MessageState
import com.kindred.app.ui.foli.rememberPhoneTilt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

@Composable
fun EggChoice(vm: BuddyViewModel) {
    LaunchedEffect(Unit) { vm.loadEggs() }
    when (val s = vm.eggs) {
        Load.Loading -> LoadingState(label = "Fetching the eggs")
        is Load.Failed -> ErrorState(s.message, s.offline, vm::loadEggs)
        is Load.Ready -> if (s.data.isEmpty()) MessageState("The nest is empty", "There are no eggs right now. Please look again later.") else Eggs(s.data, vm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Eggs(eggs: List<Egg>, vm: BuddyViewModel) {
    val pager = rememberPagerState { eggs.size }
    val scope = rememberCoroutineScope()
    val egg = eggs[pager.currentPage.coerceIn(eggs.indices)]
    val colors = remember(egg) { egg.colors.palette() }
    val sparks = remember { Sparks() }
    val tilt = rememberPhoneTilt(true)
    val haptics = LocalHapticFeedback.current
    var confirming by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collectLatest { delay(600); vm.previewed(eggs[it]) } }

    Box(Modifier.fillMaxSize()) {
        BuddyBackdrop(colors, horizon = 0.56f)
        BuddyParticles(colors, sparks, Modifier.fillMaxSize(), drifting = 10)
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding()) {
            val eggHeight = (maxHeight * 0.40f).coerceIn(180.dp, 380.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(16.dp))
                Text("Six eggs turned up", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text("One of them has been waiting for you.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                HorizontalPager(pager, Modifier.fillMaxWidth().height(eggHeight + 24.dp), key = { eggs[it].id }, beyondViewportPageCount = 1, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 56.dp)) { page ->
                    val it = eggs[page]
                    val motion = remember { EggMotion() }
                    val own = remember(it) { it.colors.palette() }
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            val away = (pager.currentPage - page + pager.currentPageOffsetFraction)
                            val s = 1f - 0.34f * away.absoluteValue.coerceAtMost(1f)
                            scaleX = s; scaleY = s; alpha = 1f - 0.5f * away.absoluteValue.coerceAtMost(1f)
                            translationY = size.height * 0.06f * away.absoluteValue.coerceAtMost(1f)
                        }.pointerInput(page) {
                            detectTapGestures { at ->
                                if (page != pager.currentPage) { scope.launch { pager.animateScrollToPage(page) }; return@detectTapGestures }
                                motion.touched((at.x / size.width - 0.5f) * 2f)
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.sounds.play(Sound.Tap); sparks.burst(Offset(0.5f, 0.36f), 9)
                            }
                        }.semantics { contentDescription = "${it.name}. ${it.tagline}" },
                        contentAlignment = Alignment.BottomCenter,
                    ) { EggSprite(it.id, own, eggHeight, motion = motion, warmth = { if (pager.currentPage == page) 0.35f else 0f }, tilt = tilt) }
                }
                Spacer(Modifier.height(10.dp))
                Crossfade(egg, label = "egg") { e ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(e.name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                        Text(e.tagline, style = MaterialTheme.typography.titleSmall, color = e.colors.palette().ink(), textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        Text(e.description, style = MaterialTheme.typography.bodyMedium.balanced(), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, minLines = 3, modifier = Modifier.widthIn(max = 420.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    eggs.forEachIndexed { i, e ->
                        val on = i == pager.currentPage
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Tab, onClickLabel = "Look at ${e.name}") { scope.launch { pager.animateScrollToPage(i) } }.semantics { contentDescription = e.name },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(44.dp).then(if (on) Modifier.background(e.colors.palette().main.copy(alpha = 0.22f), CircleShape).border(1.5.dp, e.colors.palette().main, CircleShape) else Modifier))
                            Image(painterResource(BuddyArt.still(e.id, 1)), null, Modifier.size(30.dp).graphicsLayer { alpha = if (on) 1f else 0.65f })
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                BuddyButton("Choose this egg", colors, { confirming = true; vm.problem = null }, Modifier.fillMaxWidth().padding(horizontal = 24.dp).widthIn(max = 420.dp))
            }
        }
    }

    if (confirming) ModalBottomSheet(onDismissRequest = { confirming = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 28.dp).padding(bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EggSprite(egg.id, colors, 150.dp, warmth = { 0.6f })
            Text("Take the ${egg.name} home?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                "Everyone gets one buddy, so listen to your heart. You can put the egg back until it hatches. After that, this little one is yours, and it will remember you.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            vm.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
            BuddyButton("Yes, this one", colors, { vm.choose(egg) { confirming = false; vm.sounds.play(Sound.Twinkle) } }, Modifier.fillMaxWidth(), busy = vm.busy)
            TextButton(onClick = { confirming = false }, enabled = !vm.busy) { Text("Keep looking") }
        }
    }
}
