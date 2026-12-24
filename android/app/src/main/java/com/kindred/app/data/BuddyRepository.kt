package com.kindred.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/** @param loaded false until we know anything at all. @param stale the server couldn't be reached: [buddy] is the last copy. */
data class BuddyState(val loaded: Boolean = false, val buddy: Buddy? = null, val stale: Boolean = false, val problem: ApiException? = null)

/** The one place that knows about the player's buddy. Every screen looks at [state]. */
@Singleton
class BuddyRepository @Inject constructor(
    private val api: BuddyApi,
    private val live: LiveSocket,
    private val store: BuddyStore,
    private val reminders: BuddyReminders,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(BuddyState())
    val state: StateFlow<BuddyState> = _state.asStateFlow()

    /** Milestones that were reached and haven't been celebrated on screen yet. */
    private val _celebrate = MutableStateFlow<List<BuddyMilestone>>(emptyList())
    val celebrate: StateFlow<List<BuddyMilestone>> = _celebrate.asStateFlow()
    fun celebrated(m: BuddyMilestone) = _celebrate.update { it - m }

    private val refreshing = Mutex()
    private val changing = Mutex()

    /** Asks the server how it is. Safe to call often: two calls at once become one. */
    suspend fun refresh() {
        if (!refreshing.tryLock()) return
        try {
            if (!_state.value.loaded) store.copy()?.let { copy -> _state.value = BuddyState(loaded = true, buddy = copy, stale = true) }
            val r = api.buddy()
            show(r.buddy); party(r.milestones)
        } catch (e: ApiException) {
            _state.update { it.copy(stale = true, problem = e) }
        } finally { refreshing.unlock() }
    }

    private suspend fun show(buddy: Buddy?) {
        if (buddy?.id != _state.value.buddy?.id) _today.value = null
        _state.value = BuddyState(loaded = true, buddy = buddy)
        store.keep(buddy)
        reminders.plan(buddy)
    }

    private fun party(m: List<BuddyMilestone>, closer: LevelUp? = null) {
        val all = m + listOfNotNull(closer?.takeIf { it.text.isNotBlank() }?.let { BuddyMilestone("bond-${it.level}", it.name, it.text) })
        if (all.isNotEmpty()) _celebrate.update { (it + all).distinctBy(BuddyMilestone::id) }
    }

    /** Runs one change at a time, then shows the buddy as the server now sees it. */
    private suspend fun change(block: suspend () -> BuddyResult): BuddyResult = changing.withLock {
        val r = try {
            block()
        } catch (e: ApiException) {
            // Someone else (another phone) may have got there first: look again so the screen tells the truth.
            if (e.code == 404 || e.code == 409) refresh()
            throw e
        }
        show(r.buddy); party(r.milestones, r.gained.levelUp)
        r
    }

    suspend fun eggs() = api.eggs()
    suspend fun choose(id: String) = change { api.choose(id) }
    suspend fun putBack() = change { api.putBack() }
    suspend fun touch(count: Int) = change { api.touch(count) }
    suspend fun wish(text: String) = change { api.wish(text) }
    suspend fun hatch() = change { api.hatch() }
    suspend fun name(name: String) = change { api.name(name) }
    suspend fun evolve(to: Int) = change { api.evolve(to) }
    suspend fun care() = change { api.care() }
    suspend fun goodbye(name: String) = change { api.goodbye(name) }
    suspend fun revisit(id: String) = change { api.revisit(id) }

    suspend fun messages() = api.messages()

    /** Today's little moments. Null until they've been asked for. */
    private val _today = MutableStateFlow<Today?>(null)
    val today: StateFlow<Today?> = _today.asStateFlow()
    suspend fun refreshToday() { _today.value = api.today() }
    private fun changed(item: TodayItem) = _today.update { t -> t?.copy(items = t.items.map { if (it.id == item.id) item else it }) }

    suspend fun open(id: String): TodayItem = api.open(id).also(::changed)
    suspend fun finish(id: String, answer: String?): TodayResult {
        val r = api.finish(id, answer)
        changed(r.item)
        r.buddy?.let { show(it) }; party(r.milestones, r.gained.levelUp)
        return r
    }

    suspend fun memories() = api.memories()
    suspend fun favorite(id: String, on: Boolean) = api.favorite(id, on)
    suspend fun forget(id: String) {
        api.forget(id)
        // It was the one to look back at today: the server has picked another.
        if (_today.value?.items?.any { it.memory?.id == id && !it.done } == true) try { refreshToday() } catch (_: ApiException) { _today.value = null }
    }

    // ----- talking -----

    val connection get() = live.status
    fun openChat() = live.open()
    fun closeChat() = live.close()

    /**
     * Live over the WebSocket, or plain HTTP when it isn't up. If the connection drops after sending, the
     * answer is looked up instead of asking twice: every message counts towards how much it can talk today.
     */
    suspend fun talk(message: String, onPartial: (String?) -> Unit): BuddyReply {
        val before = runCatchingApi { api.messages() }?.lastOrNull()?.id ?: 0L
        val r = try {
            live.ask("buddy", BuddyReply.serializer(), { put("message", message) }) { onPartial(it?.reply) }
        } catch (e: NotConnected) {
            api.chat(message)
        } catch (e: ConnectionLost) {
            findAnswer(message, before) ?: throw ApiException(0, "offline", "I lost you for a moment. Can you say that again?")
        }
        r.buddy?.let { show(it) }; party(r.milestones, r.gained.levelUp)
        return r
    }

    private suspend fun findAnswer(message: String, before: Long): BuddyReply? {
        repeat(15) {
            delay(2_000)
            val now = runCatchingApi { api.messages() } ?: return@repeat
            val mine = now.indexOfLast { it.mine && it.id > before && it.text == message }
            now.getOrNull(mine + 1)?.takeIf { mine >= 0 && !it.mine }?.let { return BuddyReply(it.text, it.mood) }
        }
        return null
    }

    private suspend fun <T> runCatchingApi(block: suspend () -> T): T? = try { block() } catch (e: CancellationException) { throw e } catch (e: ApiException) { null }

    // ----- the rest -----

    /** A story reply came with news about the buddy: look again quietly. */
    fun noticed(aside: BuddyAside) { party(aside.milestones, aside.gained.levelUp); scope.launch { refresh() } }

    fun event(name: String, egg: String? = null) { scope.launch { api.event(name, egg) } }

    val sound get() = store.sound
    suspend fun setSound(on: Boolean) = store.setSound(on)
    val remindersOn get() = store.reminders
    suspend fun setReminders(on: Boolean) { store.setReminders(on); reminders.plan(state.value.buddy) }

    /** The account was deleted or signed out: forget everything on this phone. */
    suspend fun clear() {
        reminders.cancel()
        store.clear()
        _state.value = BuddyState()
        _celebrate.value = emptyList()
        _today.value = null
    }
}
