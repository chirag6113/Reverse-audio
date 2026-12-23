package com.kindred.app.ui.foli

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kindred.app.data.FoliAction
import com.kindred.app.data.LiveStatus
import com.kindred.app.ui.components.TypingDots
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val QUESTIONS = listOf("pick" to "Pick a story for me", "next" to "What should I do next?", "how" to "How does this work?", "credits" to "How do credits work?")

/** The chat with Foli, over the live connection. Free, with a daily limit set in the admin panel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoliChat(vm: FoliViewModel, onAction: (FoliAction) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val c = MaterialTheme.colorScheme
    val connection by vm.connection.collectAsState()
    val motion = rememberMotionAllowed()
    val tilt = rememberPhoneTilt(active = motion)
    var draft by rememberSaveable { mutableStateOf("") }
    fun leave(then: () -> Unit = {}) { scope.launch { sheet.hide() }.invokeOnCompletion { vm.closeChat(); then() } }
    fun send() { if (draft.isNotBlank() && !vm.waiting) { vm.ask(draft); draft = "" } }

    val last = vm.messages.lastOrNull()
    LaunchedEffect(vm.messages.size, last?.text?.length, last?.action) {
        if (vm.messages.isEmpty()) return@LaunchedEffect
        list.animateScrollToItem(vm.messages.lastIndex, 10_000)
        if (last?.action != null) { delay(350); list.animateScrollToItem(vm.messages.lastIndex, 10_000) } // its button grows in after the text
    }

    ModalBottomSheet(onDismissRequest = vm::closeChat, sheetState = sheet, containerColor = c.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).imePadding().navigationBarsPadding()) {
            // While typing, Foli steps aside so the conversation has room.
            val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val size by animateDpAsState(if (typing) 72.dp else 148.dp, spring(0.7f, 300f), label = "foli header")
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, c.primaryContainer.copy(alpha = 0.35f), Color.Transparent))).padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(contentAlignment = Alignment.Center) {
                        FoliSprite(vm.look, size, turn = tilt, motion = motion)
                        FoliSparkles(vm.burst, Modifier.size(size * 1.7f, size))
                    }
                    if (!typing) Presence(connection)
                }
                if (typing) Presence(connection, Modifier.padding(start = 10.dp))
            }
            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(vm.messages, key = { it.id }) { m -> Message(m, Modifier.animateItem()) { a -> leave { onAction(a) } } }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(QUESTIONS) { (kind, label) -> Question(label, enabled = !vm.waiting) { vm.askQuick(kind, label) } }
                item { Question("Show me around", enabled = !vm.waiting) { leave { onAction(FoliAction("tour", "")) } } }
            }
            Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(300) },
                    placeholder = { Text("Talk to Foli…") },
                    maxLines = 3,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = c.surfaceContainer, focusedContainerColor = c.surfaceContainer, unfocusedBorderColor = c.outlineVariant),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    modifier = Modifier.weight(1f),
                )
                FilledIconButton(onClick = ::send, enabled = draft.isNotBlank() && !vm.waiting, modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Rounded.Send, "Send to Foli") }
            }
            if (!typing) Text(
                "Foli is an AI and can get things wrong. Chatting is free.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
    }

    vm.crisis?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.crisis = null },
            title = { Text("You're not alone") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { vm.crisis = null }) { Text("OK") } },
        )
    }
}

@Composable
private fun Presence(connection: LiveStatus, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Foli", style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).background(if (connection == LiveStatus.Live) Color(0xFF9AD8A6) else c.tertiary, CircleShape))
            Text(
                when (connection) { LiveStatus.Live -> "Here with you"; LiveStatus.Reconnecting -> "Reconnecting…"; else -> "Waking up…" },
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun Question(label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    SuggestionChip(
        onClick = onClick, enabled = enabled, label = { Text(label) }, shape = CircleShape,
        colors = SuggestionChipDefaults.suggestionChipColors(containerColor = c.secondaryContainer, labelColor = c.onSecondaryContainer),
        border = null,
    )
}

@Composable
private fun Message(m: FoliMessage, modifier: Modifier, onAction: (FoliAction) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = if (m.mine) 6.dp else 20.dp, bottomStart = if (m.mine) 20.dp else 6.dp),
            color = if (m.mine) c.primary else c.surfaceContainerHigh,
            contentColor = if (m.mine) c.onPrimary else c.onSurface,
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Column(Modifier.animateContentSize().padding(horizontal = 16.dp, vertical = 11.dp)) {
                if (m.writing && m.text.isEmpty()) TypingDots("Foli is thinking")
                else Text(m.text, style = MaterialTheme.typography.bodyLarge, color = if (m.failed) c.error else Color.Unspecified)
                m.action?.let { a -> Spacer(Modifier.height(8.dp)); SmallButton(a.label) { onAction(a) } }
            }
        }
    }
}
