package com.kindred.app.ui.foli

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.ApiException
import com.kindred.app.data.BuddyRepository
import com.kindred.app.data.ChatRepository
import com.kindred.app.data.FoliAction
import com.kindred.app.data.FoliLine
import com.kindred.app.data.FoliStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.math.abs

/** What Foli is saying above its head. */
data class FoliBubble(val text: String, val action: FoliAction? = null, val step: Int? = null, val steps: Int = 0, val run: (() -> Unit)? = null)

/** One message in the chat with Foli. */
data class FoliMessage(val id: Long, val mine: Boolean, val text: String, val action: FoliAction? = null, val writing: Boolean = false, val failed: Boolean = false)

/** What Foli says on the buddy's page: before there's an egg, while it's warming (no name yet), and with a buddy there. */
internal fun buddyStop(name: String?, hatched: Boolean): String = when {
    hatched -> "And here lives ${name ?: "your buddy"}! Drop by every day. Talking and playing brings you closer."
    name != null -> "This is your egg's nest. Keep it warm and see who hatches!"
    else -> "A buddy can live here! Pick an egg, keep it warm, and see who hatches."
}

private data class TourStop(val route: String, val look: FoliLook, val text: String)

private val TOUR = listOf(
    TourStop("home", FoliLook.Point, "This is home. I put a story I think you'll love at the top every time."),
    TourStop("explore", FoliLook.Curious, "Looking for something special? Search here, or pick a genre."),
    TourStop("buddy", FoliLook.Love, buddyStop(null, false)),
    TourStop("library", FoliLook.Read, "Every story you start, finish or heart waits for you here."),
    TourStop("profile", FoliLook.Happy, "Change your taste and see your credits here. You can hide me here too, but I'd miss you!"),
)

/**
 * Where the tour stands once the player is on [route]. [reached] says whether the page of stop [at] was on the screen
 * already; until then the tour is still on its way there. Going to another stop's page by hand carries on from that
 * one; anywhere else (-1) the tour is over, or its words would lie on top of a page they aren't about.
 */
internal fun tourAt(route: String, at: Int, reached: Boolean): Int = if (!reached) at else TOUR.indexOfFirst { it.route == route }

/** Tips that make sense only once, ever. The rest (like "go back to your story") may return in a later visit. */
private val ONCE = listOf("explore-ask", "library-empty", "story-free", "roles-", "play-first", "credits-how", "profile-genres")

@HiltViewModel
class FoliViewModel @Inject constructor(
    private val chat: ChatRepository,
    private val store: FoliStore,
    private val buddy: BuddyRepository,
    val guide: FoliGuide,
) : ViewModel() {
    /** null until we know whether the player has hidden Foli. */
    val shown = store.shown.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val connection get() = chat.status

    var look by mutableStateOf(FoliLook.Happy)
        private set
    var bubble by mutableStateOf<FoliBubble?>(null)
        private set
    var burst by mutableStateOf<Pair<Sparkle, Int>?>(null)
        private set
    /** Hearts and stars around the buddy. Drawn with Foli's, on top of the page. */
    var friendBurst by mutableStateOf<Pair<Sparkle, Int>?>(null)
        private set
    /** Foli is over at the buddy's for a moment. */
    var visiting by mutableStateOf<Spot?>(null)
        private set
    /** Foli and the buddy look at each other. */
    var watching = false
        private set
    var place by mutableStateOf<Pair<Boolean, Float>?>(null)
        private set
    /** Set while the tour wants a certain screen; the navigation follows it. */
    var tourRoute by mutableStateOf<String?>(null)
        private set

    val messages = mutableStateListOf<FoliMessage>()
    /** The answer being written, apart from [messages] so that each new word touches only its own bubble. */
    var partial by mutableStateOf("")
        private set
    var talking by mutableStateOf(false)
        private set
    var crisis by mutableStateOf<String?>(null)

    /** On the tour Foli goes everywhere, also where it normally steps back. */
    val touring get() = tourRoute != null || bubble?.step != null

    private var screen = "home"
    private var tour = -1
    private var tourReached = false
    private var nextId = 0L
    private var bursts = 0
    private var hushed = false
    /** The tour just said goodbye: let that be the last word on the screen it ends on. */
    private var sayingGoodbye = false
    private val toldNow = HashSet<String>()
    private var lookJob: Job? = null
    private var bubbleJob: Job? = null
    private var hintJob: Job? = null
    private var sleepJob: Job? = null
    private var actJob: Job? = null
    private val duo = Duo()
    private var touchedAt = SystemClock.uptimeMillis()

    init {
        viewModelScope.launch { place = store.place() }
        viewModelScope.launch { guide.events.collect(::react) }
        stayAwake()
    }

    // ---------- looking and moving ----------

    private fun show(next: FoliLook, ms: Long? = null) {
        stopPlaying()
        lookJob?.cancel()
        look = next
        guide.asleep = next == FoliLook.Sleep
        if (ms != null) lookJob = viewModelScope.launch { delay(ms); look = FoliLook.Happy }
    }

    private fun sparkle(kind: Sparkle) { burst = kind to ++bursts }
    private fun friendSparkle(kind: Sparkle) { friendBurst = kind to ++bursts }

    /** Falls asleep after a quiet minute; anything the player does wakes it up. */
    fun stayAwake() {
        touchedAt = SystemClock.uptimeMillis()
        if (look == FoliLook.Sleep) show(FoliLook.Surprised, 700)
        sleepJob?.cancel()
        sleepJob = viewModelScope.launch {
            delay(SLEEPY_MS)
            while (bubble != null || talking || look == FoliLook.Read) delay(5_000)
            show(FoliLook.Sleep)
            while (look == FoliLook.Sleep) {
                sparkle(Sparkle.Zzz); delay(1_300)
                if (guide.friend != null && look == FoliLook.Sleep) friendSparkle(Sparkle.Zzz)
                delay(1_300)
            }
        }
    }

    /** The buddy follows Foli with its eyes while the player carries it around. */
    fun pickedUp() { stayAwake(); dismiss(); show(FoliLook.Surprised); watching = true }

    /** [close]: next to the buddy. */
    fun putDown(right: Boolean, height: Float?, wild: Boolean, close: Boolean = false) {
        if (close) { duo.played(SystemClock.uptimeMillis()); play(Act.Cuddle); return }
        show(if (wild) FoliLook.Laugh else FoliLook.Happy, 1_300)
        if (height != null) {
            place = right to height
            viewModelScope.launch { store.setPlace(right, height) }
        } else place = right to (place?.second ?: 1f)
    }

    // ---------- together with the buddy ----------

    /** Both play their half of [act]. Anything Foli has to do in the meantime ends it. */
    private fun play(act: Act): Job {
        stopPlaying()
        lookJob?.cancel()
        look = FoliLook.Happy
        watching = true
        visiting = act.spot
        val job = viewModelScope.launch {
            if (act.spot != null) launch {
                // The page moved under Foli: go home instead of riding along.
                val top = guide.keepClear?.top ?: 0f
                snapshotFlow { guide.keepClear?.top }.first { it == null || abs(it - top) > 12f }
                stopPlaying()
            }
            var t = 0L
            act.beats.forEach { b ->
                delay(b.at - t); t = b.at
                b.foli?.let { look = it }
                b.foliSparkle?.let(::sparkle)
                b.buddy?.let(guide::ask)
                b.buddySparkle?.let(::friendSparkle)
            }
            delay(act.ms - t)
            stopPlaying()
        }
        if (job.isActive) actJob = job
        return job
    }

    private fun stopPlaying() {
        watching = false
        val act = actJob ?: return
        actJob = null
        visiting = null
        look = FoliLook.Happy
        act.cancel()
    }

    /** The two meet on Home. Returns true if Foli had something to say about it: the first time, it tells the buddy who it is. */
    private suspend fun greet(): Boolean {
        val known = buddy.state.value
        if (known.loaded && known.buddy?.hatched != true) return false
        withTimeoutOrNull(1_500) { snapshotFlow { guide.friend }.first { it != null } } ?: return false
        val b = buddy.state.value.buddy ?: return false
        val first = !store.seen("met-${b.id}")
        val act = duo.meet(SystemClock.uptimeMillis())
        if (first) {
            store.markSeen("met-${b.id}")
            play(Act.Hello)
            say("Oh, hello ${b.name.ifBlank { "little one" }}! I'm Foli. I think we'll be good friends.")
        } else if (act != null) play(act).join()
        return first
    }

    /** While the two are on the page and nobody needs Foli, they play now and then. [room]: Foli can sit on the buddy's card. */
    suspend fun keepCompany(room: () -> Boolean) {
        while (true) {
            delay(1_000)
            val busy = guide.friend == null || look != FoliLook.Happy || bubble != null || talking || touring || hushed || actJob != null
            val now = SystemClock.uptimeMillis()
            if (!busy) duo.play(now, quiet = now - touchedAt, room())?.let { play(it).join() }
        }
    }

    // ---------- talking in a bubble ----------

    private fun say(text: String, action: FoliAction? = null, ms: Long = 5_500 + text.length * 35L, step: Int? = null, run: (() -> Unit)? = null) {
        bubbleJob?.cancel()
        bubble = FoliBubble(text, action, step, TOUR.size, run)
        if (step == null) bubbleJob = viewModelScope.launch { delay(if (action != null) ms + 4_000 else ms); bubble = null }
    }

    fun dismiss() {
        bubbleJob?.cancel()
        bubble = null
        if (tour >= 0) endTour(finished = false)
    }

    private fun react(event: FoliEvent) {
        if (event == FoliEvent.JustJoined) { viewModelScope.launch { welcome() }; return }
        hushed = event == FoliEvent.Hush
        if (tour >= 0) return
        stayAwake()
        if (hushed) { hintJob?.cancel(); dismiss() }
        val r = reactionTo(event) ?: return
        show(r.look, r.ms)
        r.sparkle?.let(::sparkle)
        if (event == FoliEvent.Refreshed) guide.ask(Move.Joy)
        val action = when (event) {
            FoliEvent.NothingFound -> FoliAction("chat", "Ask Foli")
            is FoliEvent.StoryFinished -> FoliAction("explore", "Explore")
            is FoliEvent.Problem -> event.retry?.let { FoliAction("run", "Try again") }
            else -> null
        }
        if (r.line != null) say(r.line, action, ms = maxOf(r.ms, 4_000), run = (event as? FoliEvent.Problem)?.retry) else if (event == FoliEvent.Writing) { bubbleJob?.cancel(); bubble = null }
    }

    /** Called whenever the player lands on a screen: gives a tip if Foli has a useful one. */
    fun arrived(route: String?, storyId: String?, playthroughId: String?) {
        screen = route ?: return
        hintJob?.cancel()
        stopPlaying()
        if (tour >= 0) {
            val at = tourAt(route, tour, tourReached)
            if (at >= 0) { if (at != tour) { tour = at; showStop() }; tourReached = tourReached || route == TOUR[at].route; return }
            endTour(finished = false)
        }
        if (route == "buddy") { bubbleJob?.cancel(); bubble = null; return } // someone else does the talking there
        if (sayingGoodbye) { sayingGoodbye = false; return }
        if (look == FoliLook.Read) show(FoliLook.Happy)
        stayAwake()
        bubbleJob?.cancel(); bubble = null
        hintJob = viewModelScope.launch {
            if (shown.value != true) return@launch
            delay(1_100) // let the screen settle first
            if (welcome()) return@launch
            if (route == "home" && greet()) return@launch
            val hint = runCatching { chat.hint(route, storyId, playthroughId) }.getOrNull() ?: return@launch
            val once = ONCE.any { hint.id.startsWith(it) }
            if (hint.id in toldNow || (once && store.seen(hint.id)) || bubble != null || talking) return@launch
            toldNow += hint.id
            if (once) store.markSeen(hint.id)
            show(if (hint.action != null && hint.mood != "worried") FoliLook.Point else FoliLook.of(hint.mood), 3_200)
            say(hint.text, hint.action)
        }
    }

    /** The very first hello. Returns true if it was shown now. */
    private suspend fun welcome(): Boolean {
        if (store.seen("hello")) return false
        store.markSeen("hello")
        show(FoliLook.Wave, 6_000)
        sparkle(Sparkle.Stars)
        say("Hi, I'm Foli! I live between the pages. Want me to show you around?", FoliAction("tour", "Show me around"), ms = 14_000)
        return true
    }

    // ---------- the tour ----------

    fun startTour() { bubbleJob?.cancel(); hintJob?.cancel(); tour = 0; showStop() }

    private fun showStop() {
        val stop = TOUR[tour]
        tourRoute = stop.route
        tourReached = screen == stop.route
        show(stop.look)
        val b = buddy.state.value.buddy
        say(if (stop.route == "buddy") buddyStop(b?.name, b?.hatched == true) else stop.text, step = tour + 1)
    }

    fun nextStop() {
        stayAwake()
        if (tour < TOUR.lastIndex) { tour++; showStop() } else endTour(finished = true)
    }

    private fun endTour(finished: Boolean) {
        tour = -1
        tourRoute = if (finished) "home" else null
        bubble = null
        // What the tour just explained doesn't need explaining again.
        viewModelScope.launch { listOf("explore-ask", "library-empty", "profile-genres").forEach { store.markSeen(it) } }
        sayingGoodbye = finished && screen != "home"
        if (finished) { show(FoliLook.Cheer, 3_000); sparkle(Sparkle.Confetti); say("That's it! Tap me any time you want to talk.") } else show(FoliLook.Happy)
    }

    fun tourArrived() { if (tour < 0) tourRoute = null }

    // ---------- the chat ----------

    fun openChat() {
        stayAwake()
        hintJob?.cancel(); bubbleJob?.cancel(); bubble = null
        if (tour >= 0) { tour = -1; tourRoute = null }
        talking = true
        chat.open()
        show(FoliLook.Wave, 1_800)
        if (messages.isEmpty()) messages += FoliMessage(nextId++, mine = false, "Hi! Tell me what you're in the mood for, or tap a question below.")
    }

    fun closeChat() {
        if (!talking) return
        talking = false
        chat.close()
        show(FoliLook.Happy)
    }

    val waiting get() = messages.lastOrNull()?.writing == true

    fun ask(text: String) {
        val clean = text.trim().take(300)
        if (clean.isEmpty() || waiting) return
        val history = messages.filter { !it.failed && !it.writing }.takeLast(6).map { FoliLine(if (it.mine) "me" else "foli", it.text) }
        messages += FoliMessage(nextId++, mine = true, clean)
        answer { onPartial -> chat.askFoli(clean, screen, history) { onPartial(it?.reply) } }
    }

    fun askQuick(kind: String, label: String) {
        if (waiting) return
        messages += FoliMessage(nextId++, mine = true, label)
        answer { chat.quickFoli(kind) }
    }

    private fun answer(get: suspend ((String?) -> Unit) -> com.kindred.app.data.FoliReply) {
        stayAwake()
        show(FoliLook.Curious)
        val id = nextId++
        partial = ""
        messages += FoliMessage(id, mine = false, "", writing = true)
        fun update(m: FoliMessage) { val i = messages.indexOfFirst { it.id == id }; if (i >= 0) messages[i] = m }
        viewModelScope.launch {
            try {
                val r = get { partial = it.orEmpty() }
                update(FoliMessage(id, false, r.reply, r.action))
                show(FoliLook.of(r.mood), 3_000)
                if (r.mood == "love") sparkle(Sparkle.Hearts) else if (r.mood == "excited") sparkle(Sparkle.Stars)
            } catch (e: ApiException) {
                if (e.error == "crisis") { messages.removeAll { it.id == id }; crisis = e.message } else update(FoliMessage(id, false, e.message ?: "I lost my page. Try again?", failed = true))
                show(FoliLook.Worried, 3_000)
            }
        }
    }

    fun hide() { closeChat(); bubble = null; viewModelScope.launch { store.setShown(false) } }

    override fun onCleared() { if (talking) chat.close() }

    private companion object { const val SLEEPY_MS = 60_000L }
}
