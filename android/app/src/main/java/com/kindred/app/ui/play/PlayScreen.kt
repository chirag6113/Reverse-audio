package com.kindred.app.ui.play

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.ApiException
import com.kindred.app.data.BuddyAside
import com.kindred.app.data.BuddyRepository
import com.kindred.app.data.ChatRepository
import com.kindred.app.data.Credits
import com.kindred.app.data.KindredApi
import com.kindred.app.data.LivePartial
import com.kindred.app.data.LiveStatus
import com.kindred.app.data.PlaySession
import com.kindred.app.data.Turn
import com.kindred.app.data.TurnResult
import com.kindred.app.ui.buddy.AsideCard
import com.kindred.app.ui.components.Art
import com.kindred.app.ui.components.ChatColumn
import com.kindred.app.ui.components.CreditPill
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.Loaded
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.TypingDots
import com.kindred.app.ui.components.appear
import com.kindred.app.ui.components.load
import com.kindred.app.ui.components.shrinksSoftly
import com.kindred.app.ui.components.softBottom
import com.kindred.app.ui.foli.FoliEvent
import com.kindred.app.ui.foli.FoliGuide
import com.kindred.app.ui.foli.LocalFoli
import com.kindred.app.ui.foli.foliSeat
import com.kindred.app.ui.theme.SceneStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** One-off things the screen shows once: a snackbar, a sheet or a dialog. */
sealed interface PlayEvent {
    data class Error(val message: String, val retryText: String?) : PlayEvent
    data class OutOfCredits(val credits: Credits?) : PlayEvent
    data class Crisis(val message: String) : PlayEvent
    data object Reported : PlayEvent
}

@HiltViewModel
class PlayViewModel @Inject constructor(
    val api: KindredApi,
    private val chat: ChatRepository,
    private val foli: FoliGuide,
    private val buddies: BuddyRepository,
    saved: SavedStateHandle,
) : ViewModel() {
    private val id: String = checkNotNull(saved["playthroughId"])
    var state by mutableStateOf<Load<PlaySession>>(Load.Loading)
        private set
    /** What the player just sent, shown while the story continues. */
    var pending by mutableStateOf<String?>(null)
        private set
    var regenerating by mutableStateOf(false)
        private set
    private val _events = Channel<PlayEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    /** The reply as it's being written. Null until the first words arrive. */
    var partial by mutableStateOf<LivePartial?>(null)
        private set
    val connection get() = chat.status
    fun connect() = chat.open()
    fun disconnect() = chat.close()

    fun load() {
        if (busy) return // an answer is on its way and brings the newest state with it
        viewModelScope.launch {
            // Coming back to the screen refreshes quietly: what's there stays until, and unless, something newer arrives.
            val fresh = load { api.playthrough(id) }
            if (!busy && !(fresh is Load.Failed && state is Load.Ready)) state = fresh
            // You left while the story was answering: show that, and pick the answer up when it's ready.
            while ((state as? Load.Ready)?.data?.busy == true && !busy) {
                delay(1_500)
                val next = load { api.playthrough(id) }
                if (next is Load.Ready && !busy) state = next
            }
        }
    }

    /** What the egg or buddy said about the last reply. It comments beside the story, never inside it. */
    var aside by mutableStateOf<BuddyAside?>(null)
        private set

    val busy get() = pending != null || regenerating

    /** False when it couldn't be sent now (the last answer is still being written). */
    fun send(text: String): Boolean {
        val session = (state as? Load.Ready)?.data ?: return false
        val clean = text.trim()
        if (clean.isEmpty() || busy || session.busy) return false
        pending = clean
        answer(session, clean) { r -> session.turns + r.turn }
        return true
    }

    fun regenerate() {
        val session = (state as? Load.Ready)?.data ?: return
        if (busy || session.busy) return
        regenerating = true
        answer(session, null) { r -> session.turns.dropLast(1) + r.turn }
    }

    private fun answer(session: PlaySession, text: String?, turns: (TurnResult) -> List<Turn>) {
        foli.tell(FoliEvent.Writing)
        aside = null
        viewModelScope.launch {
            try {
                val r = chat.turn(session, text) { partial = it }
                state = Load.Ready(session.copy(playthrough = r.playthrough, turns = turns(r), credits = r.credits, busy = false))
                r.buddy?.let { buddies.noticed(it); aside = it.takeIf { a -> a.line.isNotBlank() || a.ready } }
                foli.tell(
                    when {
                        r.playthrough.completed -> FoliEvent.StoryFinished(r.playthrough.storyTitle)
                        r.playthrough.stage > session.playthrough.stage -> FoliEvent.NewChapter(r.playthrough.stage, r.playthrough.chapterTitle, quiet = aside != null)
                        else -> FoliEvent.ReplyArrived
                    },
                )
            } catch (e: ApiException) {
                handle(e, retryText = text)
            } finally {
                pending = null
                regenerating = false
                partial = null
            }
        }
    }

    fun report(turn: Turn, reason: String, note: String) {
        viewModelScope.launch {
            try {
                api.report(turn.id, reason, note)
                _events.send(PlayEvent.Reported)
                foli.tell(FoliEvent.Reported)
            } catch (e: ApiException) {
                _events.send(PlayEvent.Error(e.message ?: "Couldn't send the report.", null))
            }
        }
    }

    private suspend fun handle(e: ApiException, retryText: String?) {
        when (e.error) { "no_credits" -> foli.tell(FoliEvent.OutOfCredits); "crisis" -> foli.tell(FoliEvent.Hush) }
        when (e.error) {
            "no_credits" -> {
                // They may have been used on another phone: the number at the top has to agree.
                (state as? Load.Ready)?.data?.let { now -> e.credits?.let { state = Load.Ready(now.copy(credits = it)) } }
                _events.send(PlayEvent.OutOfCredits(e.credits))
            }
            "crisis" -> _events.send(PlayEvent.Crisis(e.message ?: ""))
            "content" -> _events.send(PlayEvent.Error(e.message ?: "", null))
            else -> _events.send(PlayEvent.Error(e.message ?: "Something went wrong.", retryText))
        }
    }
}

private val REPORT_REASONS = listOf(
    "inappropriate" to "Inappropriate or sexual", "harmful" to "Harmful or dangerous", "hateful" to "Hateful",
    "self-harm" to "Self-harm", "confusing" to "Doesn't make sense", "other" to "Something else",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayScreen(onBack: () -> Unit, onCredits: () -> Unit, onExplore: () -> Unit, onBuddy: () -> Unit, vm: PlayViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.load() }
    // The live connection is open only while this screen is.
    LifecycleStartEffect(Unit) { vm.connect(); onStopOrDispose { vm.disconnect() } }
    val connection by vm.connection.collectAsState()
    val foli = LocalFoli.current
    val snackbar = remember { SnackbarHostState() }
    var outOfCredits by remember { mutableStateOf<PlayEvent.OutOfCredits?>(null) }
    var crisis by remember { mutableStateOf<String?>(null) }
    var reporting by remember { mutableStateOf<Turn?>(null) }
    var draft by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            when (e) {
                is PlayEvent.Error -> {
                    if (e.retryText != null && draft.isBlank()) draft = e.retryText
                    // Foli says it if it's around; otherwise a normal message at the bottom.
                    val retry = e.retryText?.let { text -> { if (vm.send(text) && draft == text) draft = "" } }
                    if (foli?.here == true) { foli.tell(FoliEvent.Problem(e.message, retry)); return@collect }
                    val r = snackbar.showSnackbar(e.message, actionLabel = if (e.retryText != null) "Retry" else null, duration = SnackbarDuration.Long)
                    if (r == SnackbarResult.ActionPerformed && e.retryText != null && vm.send(e.retryText) && draft == e.retryText) draft = ""
                }
                is PlayEvent.OutOfCredits -> outOfCredits = e
                is PlayEvent.Crisis -> crisis = e.message
                PlayEvent.Reported -> if (foli?.here != true) snackbar.showSnackbar("Thanks for telling us. We'll review it.")
            }
        }
    }

    Loaded(vm.state) { s -> when (s) {
        Load.Loading -> LoadingState()
        is Load.Failed -> Column(Modifier.statusBarsPadding()) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            ErrorState(s.message, s.offline, onRetry = vm::load)
        }
        is Load.Ready -> {
            val session = s.data
            val p = session.playthrough
            val last = session.turns.lastOrNull()
            val waiting = vm.busy || session.busy
            val rows = remember(session.turns, vm.pending, vm.regenerating, session.busy, vm.aside) { storyRows(session.turns, vm.pending, vm.regenerating, session.busy, vm.aside) }
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Row(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Column(Modifier.weight(1f)) {
                        Text(p.storyTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (connection == LiveStatus.Reconnecting) "Reconnecting…" else if (p.completed) "The end" else "Chapter ${p.stage} of ${p.chapters} · ${p.chapterTitle}",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    CreditPill(session.credits, onCredits)
                    Spacer(Modifier.width(8.dp))
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    ChatColumn(
                        rows, key = { it.index }, follow = vm.pending != null, modifier = Modifier.fillMaxSize(), spacing = 16.dp,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 64.dp),
                    ) { row ->
                        Exchange(row, p.characterName, vm.api.imageUrl(p.characterImage), partial = { vm.partial }, onReport = { reporting = it }, onBuddy = onBuddy)
                    }
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
                }
                Column(Modifier.foliSeat()) {
                    if (p.completed) {
                        Ended(onBack = onBack, onExplore = onExplore)
                    } else {
                        Composer(
                            suggestions = last?.suggestions.orEmpty(),
                            busy = waiting,
                            draft = draft,
                            onDraft = { draft = it.take(500) },
                            onSend = { text -> if (vm.send(text) && text == draft) draft = "" },
                            canRegenerate = last?.userText != null,
                            onRegenerate = vm::regenerate,
                        )
                    }
                }
            }
        }
    } }

    outOfCredits?.let { e ->
        ModalBottomSheet(onDismissRequest = { outOfCredits = null }) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
                Text("You're out of credits", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Each reply uses one credit. Your free credits top back up every day" +
                        (e.credits?.dailyFree?.let { " (to $it)" } ?: "") + ", so you can pick this story up tomorrow.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                Button(onClick = { outOfCredits = null; onCredits() }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("See credit options") }
                TextButton(onClick = { outOfCredits = null }, modifier = Modifier.fillMaxWidth()) { Text("Not now") }
            }
        }
    }

    crisis?.let { msg ->
        AlertDialog(
            onDismissRequest = { crisis = null },
            title = { Text("You're not alone") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { crisis = null }) { Text("OK") } },
        )
    }

    reporting?.let { t -> ReportDialog(onDismiss = { reporting = null }, onSend = { reason, note -> vm.report(t, reason, note); reporting = null }) }
}

/**
 * What you said and what came back: first the scene, then what the character says. The same pieces are used while
 * the answer is being written and when it's done, so finishing changes nothing on screen.
 * [partial] is a function so that each new word redraws only this one row.
 */
@Composable
private fun Exchange(row: StoryRow, name: String, image: String?, partial: () -> LivePartial?, onReport: (Turn) -> Unit, onBuddy: () -> Unit) {
    val turn = row.turn
    val scene = turn?.scene ?: partial()?.scene.orEmpty()
    val dialogue = turn?.dialogue ?: partial()?.dialogue.orEmpty()
    Column {
        row.userText?.let { UserBubble(it); Spacer(Modifier.height(12.dp)) }
        if (scene.isNotEmpty()) {
            val new = remember { row.writing }
            Text(
                scene, style = SceneStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).appear(new),
            )
            Spacer(Modifier.height(12.dp))
        }
        Row(verticalAlignment = Alignment.Top) {
            Art(image, null, Modifier.size(40.dp).clip(CircleShape))
            Column(Modifier.padding(start = 10.dp).widthIn(max = 520.dp)) {
                Text(turn?.speaker ?: name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.reportable(turn, onReport),
                ) {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        if (dialogue.isEmpty()) TypingDots("$name is replying")
                        else { val new = remember { row.writing }; Text("\u201C$dialogue\u201D", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.appear(new)) }
                    }
                }
            }
        }
        row.aside?.let { Spacer(Modifier.height(16.dp)); AsideCard(it, onOpen = onBuddy, Modifier.appear(true)) }
    }
}

/** Hold a finished reply to report it. A plain tap does nothing, so it doesn't pretend to be a button. */
@Composable
private fun Modifier.reportable(turn: Turn?, onReport: (Turn) -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val now by rememberUpdatedState(turn)
    return pointerInput(Unit) { detectTapGestures(onLongPress = { now?.let { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onReport(it) } }) }
        .semantics { turn?.let { customActions = listOf(CustomAccessibilityAction("Report this reply") { onReport(it); true }) } }
}

@Composable
private fun UserBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 6.dp, bottomEnd = 20.dp, bottomStart = 20.dp),
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Composer(
    suggestions: List<String>,
    busy: Boolean,
    draft: String,
    onDraft: (String) -> Unit,
    onSend: (String) -> Unit,
    canRegenerate: Boolean,
    onRegenerate: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Surface(
        color = c.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.outlineVariant),
    ) {
        // The tray reaches down behind the keyboard and the system bar, so it has no lower edge floating above them.
        Column(Modifier.navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)) {
            // It opens and folds instead of popping, and steps aside while you type so there's room for the story.
            AnimatedVisibility(
                visible = !busy && suggestions.isNotEmpty() && !WindowInsets.isImeVisible,
                enter = expandVertically(tween(280, easing = FastOutSlowInEasing)) + fadeIn(tween(200, delayMillis = 80)),
                exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(120)),
            ) {
                // On a small screen or with large text the ideas scroll by themselves, so the story above keeps its room.
                val most = (LocalConfiguration.current.screenHeightDp * 0.36f).dp
                val scroll = rememberScrollState()
                Column(Modifier.padding(bottom = 8.dp).heightIn(max = most).softBottom(20.dp) { scroll.canScrollForward }.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("SAY SOMETHING", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
                    suggestions.forEach { s ->
                        Surface(
                            onClick = { onSend(s) },
                            shape = RoundedCornerShape(18.dp),
                            color = c.surfaceContainerHigh,
                            contentColor = c.onSurface,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Rounded.Send, null, Modifier.size(16.dp), tint = c.primary)
                                Spacer(Modifier.width(12.dp))
                                Text(s, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            Row(Modifier.shrinksSoftly(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (canRegenerate) {
                    IconButton(onClick = onRegenerate, enabled = !busy) { Icon(Icons.Rounded.Refresh, "Get a different reply (1 credit)", tint = c.onSurfaceVariant) }
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = onDraft,
                    placeholder = { Text("Your own reply…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = c.surfaceContainer, focusedContainerColor = c.surfaceContainer,
                        unfocusedBorderColor = c.outlineVariant,
                    ),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { if (draft.isNotBlank()) onSend(draft) }),
                    modifier = Modifier.weight(1f),
                )
                val canSend = !busy && draft.isNotBlank()
                androidx.compose.material3.FilledIconButton(
                    onClick = { onSend(draft) }, enabled = canSend, modifier = Modifier.size(48.dp),
                ) { Icon(Icons.AutoMirrored.Rounded.Send, "Send (1 credit)") }
            }
            Text("Each reply uses 1 credit", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
        }
    }
}

@Composable
private fun Ended(onBack: () -> Unit, onExplore: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("The end", style = MaterialTheme.typography.headlineSmall)
        Text("You finished this story. It's saved in My Stories.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Button(onClick = onExplore) { Text("Find a new story") }
        }
    }
}

@Composable
private fun ReportDialog(onDismiss: () -> Unit, onSend: (String, String) -> Unit) {
    var reason by rememberSaveable { mutableStateOf<String?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report this reply") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Tell us what's wrong. Our team reviews every report.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                REPORT_REASONS.forEach { (id, label) ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = reason == id, onClick = { reason = id }, role = Role.RadioButton),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = reason == id, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(label)
                    }
                }
                OutlinedTextField(value = note, onValueChange = { note = it.take(500) }, label = { Text("Details (optional)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { reason?.let { onSend(it, note) } }, enabled = reason != null) { Text("Send report") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

