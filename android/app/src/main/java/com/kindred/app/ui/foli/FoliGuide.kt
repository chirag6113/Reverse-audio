package com.kindred.app.ui.foli

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Things the player does that Foli notices. */
sealed interface FoliEvent {
    data object JustJoined : FoliEvent
    data class Hearted(val title: String) : FoliEvent
    data object Unhearted : FoliEvent
    data class StoryStarted(val character: String) : FoliEvent
    /** The story is being written. Foli reads along. */
    data object Writing : FoliEvent
    data object ReplyArrived : FoliEvent
    /** [quiet]: the buddy is whispering about it in the story, so Foli only throws confetti and leaves the words to it. */
    data class NewChapter(val number: Int, val title: String, val quiet: Boolean = false) : FoliEvent
    data class StoryFinished(val title: String) : FoliEvent
    /** Something went wrong; Foli explains it in the player's words and can offer to try again. */
    data class Problem(val message: String, val retry: (() -> Unit)? = null) : FoliEvent
    data object OutOfCredits : FoliEvent
    /** Something serious is on screen: Foli goes quiet. */
    data object Hush : FoliEvent
    data object Reported : FoliEvent
    data object NothingFound : FoliEvent
    data object TasteSaved : FoliEvent
    data object Refreshed : FoliEvent
}

/** The line between the screens and Foli: screens say what happened, Foli decides how to react. */
@Singleton
class FoliGuide @Inject constructor() {
    private val _events = MutableSharedFlow<FoliEvent>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events = _events.asSharedFlow()

    fun tell(event: FoliEvent) { _events.tryEmit(event) }

    /**
     * The top edge (in pixels from the top of the screen) of something Foli can sit on, such as the reply tray.
     * Null means there's nothing to sit on and Foli floats freely.
     */
    var perch by mutableStateOf<Float?>(null)
        private set
    private var owner: Any? = null

    /** True while Foli is floating on screen, so it can say things a pop-up message would otherwise say. */
    var here by mutableStateOf(false)

    /** Where Foli last was, so it's still there after its chat or another page closes instead of flying in again. */
    var spot: Offset? = null

    /** Something on the page Foli's words shouldn't cover, such as the player's buddy. Null when there's nothing like that. */
    var keepClear by mutableStateOf<Rect?>(null)

    // ---------- Foli and the player's buddy ----------

    /** Where the buddy is on the page, as long as it can be seen. Null when it can't, or when nothing on this phone may move. */
    var friend by mutableStateOf<Rect?>(null)

    /** Which way the buddy is from Foli (−1…1 on each axis) while they have eyes for each other, else null. Read in every frame, so no state. */
    var toFriend: Offset? = null

    /** Foli has dozed off. A buddy on the page does the same. */
    var asleep by mutableStateOf(false)

    private val _moves = MutableSharedFlow<Move>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** What the buddy does next in something they do together. Foli keeps the time for both. */
    val moves = _moves.asSharedFlow()
    fun ask(move: Move) { _moves.tryEmit(move) }

    fun sitOn(who: Any, top: Float) { owner = who; perch = top }

    /** Only the screen Foli is sitting on can take the seat away (the next screen may already have offered one). */
    fun leave(who: Any) { if (owner === who) { owner = null; perch = null } }
}

/** What Foli does about an event. Kept apart from the UI so it can be tested. */
data class FoliReaction(val look: FoliLook, val ms: Long, val line: String? = null, val sparkle: Sparkle? = null)

fun reactionTo(event: FoliEvent, pick: (List<String>) -> String = { it.random() }): FoliReaction? = when (event) {
    FoliEvent.JustJoined -> null // the welcome bubble handles it
    is FoliEvent.Hearted -> FoliReaction(FoliLook.Love, 2600, pick(listOf("Good taste! I saved it for you.", "Into your favourites it goes!", "I love that one too.")), Sparkle.Hearts)
    FoliEvent.Unhearted -> FoliReaction(FoliLook.Curious, 1400)
    is FoliEvent.StoryStarted -> FoliReaction(FoliLook.Cheer, 2400, "Here we go! ${event.character} is about to notice you.", Sparkle.Stars)
    FoliEvent.Writing -> FoliReaction(FoliLook.Read, 60_000)
    FoliEvent.ReplyArrived -> FoliReaction(FoliLook.Laugh, 1500)
    is FoliEvent.NewChapter -> FoliReaction(FoliLook.Cheer, 3200, if (event.quiet) null else "Chapter ${event.number}! “${event.title}”", Sparkle.Confetti)
    is FoliEvent.StoryFinished -> FoliReaction(FoliLook.Love, 5000, "The end! That was beautiful. Shall we find another?", Sparkle.Confetti)
    is FoliEvent.Problem -> FoliReaction(FoliLook.Worried, 7_000, event.message)
    FoliEvent.OutOfCredits -> FoliReaction(FoliLook.Worried, 3500)
    FoliEvent.Hush -> FoliReaction(FoliLook.Worried, 6000)
    FoliEvent.Reported -> FoliReaction(FoliLook.Worried, 2600, "Thank you for telling us. We'll look at it.")
    FoliEvent.NothingFound -> FoliReaction(FoliLook.Curious, 3200, "Nothing by that name. Want to tell me what you're in the mood for?")
    FoliEvent.TasteSaved -> FoliReaction(FoliLook.Laugh, 2200, "Got it! I'll look for more like that.", Sparkle.Stars)
    FoliEvent.Refreshed -> FoliReaction(FoliLook.Laugh, 1200, null, Sparkle.Stars)
}

val LocalFoli = staticCompositionLocalOf<FoliGuide?> { null }

/** Lets Foli sit on the top edge of this element while it's on screen. */
@Composable
fun Modifier.foliSeat(): Modifier {
    val guide = LocalFoli.current ?: return this
    val me = remember { Any() }
    DisposableEffect(guide) { onDispose { guide.leave(me) } }
    return onGloballyPositioned { guide.sitOn(me, it.positionInRoot().y) }
}

/** Asks Foli not to put its speech bubble over this element. */
@Composable
fun Modifier.foliKeepsClear(): Modifier {
    val guide = LocalFoli.current ?: return this
    DisposableEffect(guide) { onDispose { guide.keepClear = null } }
    return onGloballyPositioned { guide.keepClear = it.boundsInRoot() }
}

/** This is the player's buddy: Foli greets it and plays with it while it's in view. */
@Composable
fun Modifier.foliFriend(): Modifier {
    val guide = LocalFoli.current?.takeIf { rememberMotionAllowed() } ?: return this
    DisposableEffect(guide) { onDispose { guide.friend = null } }
    return onGloballyPositioned { me -> guide.friend = me.boundsInRoot().takeIf { it.height > me.size.height * 0.7f } }
}
