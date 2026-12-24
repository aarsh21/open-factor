package org.openfactor.app

import android.content.Context
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the screens may know about the connection. The key is never part of it. */
internal sealed interface AiState {
    data object Off : AiState
    /** Connected once, but the phone no longer has the key. */
    data class Lost(val connection: AiConnection) : AiState
    data class On(val connection: AiConnection) : AiState
}

/**
 * Reading a meal with the person's own provider. Off until they connect one, one request for each time they ask, and
 * never a word to the food log: the page that shows the answer does that, once they accept it.
 */
internal class MealAssistant(
    context: Context, private val scope: CoroutineScope, private val client: AiClient = AiClient(),
    private val vault: AiVault = AiVault(context), private val keep: MealKeep = MealKeep(context),
    private val now: () -> Long = System::currentTimeMillis, private val matcher: suspend () -> MealMatcher,
) {
    private val credentials = java.util.concurrent.atomic.AtomicLong()

    private fun publishConnection(attempt: Long, next: AiState): Boolean = synchronized(credentials) {
        if (credentials.get() != attempt) return@synchronized false
        connected.value = next
        true
    }

    private val connected = MutableStateFlow<AiState>(AiState.Off)
    val state: StateFlow<AiState> = connected.asStateFlow()
    private val current = MutableStateFlow<MealDraft?>(null)
    val draft: StateFlow<MealDraft?> = current.asStateFlow()
    private val shown = MutableStateFlow<ImageBitmap?>(null)
    /** The photo of [draft], for the page. */
    val picture: StateFlow<ImageBitmap?> = shown.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class) private val disk = Dispatchers.IO.limitedParallelism(1)
    @Volatile private var photo: ByteArray? = null
    private var asking: Job? = null
    private var expiry: Job? = null
    private enum class DraftOwner { OPENING, LIVE }
    @Volatile private var draftOwner = DraftOwner.OPENING

    val opened: Job = scope.launch {
        val restored = when (val kept = withContext(disk) { vault.load() }) {
            is AiKept.Whole -> AiState.On(kept.connection)
            is AiKept.Lost -> AiState.Lost(kept.connection)
            AiKept.Nothing -> AiState.Off
        }
        publishConnection(0L, restored)
        val kept = withContext(disk) { keep.load(now()) }
        if (draftOwner == DraftOwner.OPENING && kept != null && current.compareAndSet(null, kept.draft)) {
            hold(kept.photo)
            checkExpiry()
        }
        draftOwner = DraftOwner.LIVE
    }

    /** Recheck wall time on resume too: delay alone does not account for time asleep. */
    fun checkExpiry() {
        expiry?.cancel()
        val draft = current.value ?: return
        when (val retention = draft.retention(now())) {
            MealRetention.Expired, MealRetention.InvalidTime -> finish()
            is MealRetention.Available -> expiry = scope.launch {
                delay(retention.remainingMs)
                if (current.value?.startedAt == draft.startedAt) checkExpiry()
            }
        }
    }

    /** Tries the key, picks a model and keeps both. Null when it worked; otherwise nothing was changed. */
    suspend fun connect(provider: AiProvider, server: String, typed: String, model: String = ""): AiProblem? {
        val key = aiKey(typed) ?: return AiProblem.KEY
        val attempt = credentials.incrementAndGet()
        val asked = AiConnection(provider, AiModel(model), server)
        return try {
            val models = try { client.models(asked, key) } catch (failure: AiException) {
                // A server of one's own may have no list. A model named by hand is then taken at its word.
                if (model.isBlank() || failure.problem !in setOf(AiProblem.MODEL, AiProblem.UNREADABLE)) throw failure
                listOf(AiModel(model))
            }
            val chosen = if (model.isBlank()) aiDefaultModel(provider, models) else models.find { it.id == model } ?: AiModel(model)
            keep(asked.copy(model = chosen ?: return AiProblem.MODEL), key, attempt)
        } catch (failure: AiException) { failure.problem }
    }

    suspend fun models(): Result<List<AiModel>> = withContext(disk) { vault.load() }.let { kept ->
        if (kept !is AiKept.Whole) { lost(); return Result.failure(AiException(AiProblem.LOST_KEY)) }
        try { Result.success(client.models(kept.connection, kept.key)) } catch (failure: AiException) { Result.failure(failure) }
    }

    suspend fun choose(model: AiModel): AiProblem? {
        val attempt = credentials.incrementAndGet()
        val kept = withContext(disk) { vault.load() } as? AiKept.Whole ?: return AiProblem.LOST_KEY.also { lost() }
        return keep(kept.connection.copy(model = model), kept.key, attempt)
    }

    private suspend fun keep(connection: AiConnection, key: String, attempt: Long): AiProblem? = withContext(disk) {
        if (credentials.get() != attempt) return@withContext AiProblem.STOPPED
        try {
            vault.save(connection, key)
            if (publishConnection(attempt, AiState.On(connection))) null else AiProblem.STOPPED
        }
        catch (_: IOException) { AiProblem.LOST_KEY } catch (_: GeneralSecurityException) { AiProblem.LOST_KEY } catch (_: ProviderException) { AiProblem.LOST_KEY }
    }

    /** Whatever is being read stops too: it was using this key. */
    fun disconnect() {
        stop()
        synchronized(credentials) {
            credentials.incrementAndGet()
            connected.value = AiState.Off
        }
        scope.launch(disk) { vault.clear() }
    }

    private fun lost() = connected.update { if (it is AiState.On) AiState.Lost(it.connection) else it }

    /** One request with the key that is kept. [onWho] says whose answer it will be, before anything is sent. True when it broke off. */
    suspend fun request(question: AiQuestion, id: String, onWho: (String) -> Unit,
        expected: AiConnection? = (state.value as? AiState.On)?.connection, onWords: (String) -> Unit): Boolean {
        val kept = withContext(disk) { vault.load() } as? AiKept.Whole ?: throw AiException(AiProblem.LOST_KEY).also { lost() }
        if (expected != kept.connection || (state.value as? AiState.On)?.connection != expected) throw AiException(AiProblem.STOPPED)
        onWho(kept.connection.label)
        return client.ask(kept.connection, kept.key, question, id, onWords)
    }

    fun read(day: Long, meal: Meal, words: String, photo: ByteArray?, always: List<String> = emptyList()) {
        draftOwner = DraftOwner.LIVE
        asking?.cancel()
        hold(photo)
        current.value = MealDraft(newId(), day, meal, words.trim().take(MAX_MEAL_WORDS), photo != null, startedAt = now())
        checkExpiry()
        scope.launch(disk) { keep.clear(); photo?.let(keep::savePhoto) }
        ask(always)
    }

    /** Only ever because someone pressed it. It is a new request, and it costs what the first one did. */
    fun again(words: String? = null, always: List<String> = emptyList()) {
        checkExpiry()
        val last = current.value ?: return
        asking?.cancel()
        current.value = last.copy(id = newId(), words = words?.trim()?.take(MAX_MEAL_WORDS) ?: last.words,
            phase = MealPhase.READING, problem = null, before = last.before.ifEmpty { last.items },
            beforeBy = last.beforeBy ?: last.by.takeIf { last.items.isNotEmpty() }, items = emptyList(), cut = false)
        ask(always)
    }

    fun stop() {
        asking?.cancel()
        change { if (it.phase != MealPhase.READING) it else if (it.items.isEmpty() || it.before.isNotEmpty()) it.failed(AiProblem.STOPPED) else it.answered(cut = true) }
    }

    fun change(edit: (MealDraft) -> MealDraft) {
        current.update { it?.let(edit) }
        save()
    }

    /** Logged or thrown away. The photo goes with it; what is handed back can still undo that. */
    fun finish(): MealKeep.Kept? {
        draftOwner = DraftOwner.LIVE
        asking?.cancel()
        expiry?.cancel()
        val last = current.value?.takeIf { it.expiresIn(now()) > 0 }?.let { MealKeep.Kept(it.reopened(), photo) }
        current.value = null
        hold(null)
        scope.launch(disk) { if (current.value == null) keep.clear() }
        return last
    }

    fun canRestore(kept: MealKeep.Kept) = current.value == null && kept.draft.expiresIn(now()) > 0

    fun restore(kept: MealKeep.Kept): Boolean {
        if (!canRestore(kept) || !current.compareAndSet(null, kept.draft)) return false
        draftOwner = DraftOwner.LIVE
        hold(kept.photo)
        checkExpiry()
        scope.launch(disk) { kept.photo?.let(keep::savePhoto) }
        save()
        return current.value?.id == kept.draft.id
    }

    private fun hold(bytes: ByteArray?) {
        photo = bytes
        shown.value = bytes?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
    }

    /** Whatever is newest when the disk is free, so quick changes never queue up. */
    private fun save() = scope.launch(disk) { current.value?.let(keep::save) }

    private fun ask(always: List<String>) {
        val expected = (state.value as? AiState.On)?.connection
        val asked = current.value ?: return
        val id = asked.id
        val picture = photo
        save()
        // An answer that comes after its meal was replaced or closed belongs to nobody.
        fun mine(edit: (MealDraft) -> MealDraft) = current.update { if (it?.id == id && it.phase == MealPhase.READING) edit(it) else it }
        asking = scope.launch(Dispatchers.IO) {
            val answer = MealAnswer()
            val problem = try {
                val match = matcher()
                if (asked.expiresIn(now()) == 0L || current.value?.id != id) return@launch
                val remarks = match.remarks(asked.words, always)
                var who = ""
                request(MealQuestion(asked.words, picture?.let { Base64.encodeToString(it, Base64.NO_WRAP) }, always).asked(), id, { label -> who = label; mine { it.copy(by = label) } }, expected) { said ->
                    answer.add(said).forEach { guess ->
                        val item = match.item(newId(), guess, picture != null, who, remarks)
                        mine { it.with(item) }
                    }
                }
                AiProblem.UNREADABLE.takeIf { !answer.complete && answer.count == 0 }
            } catch (failure: AiException) { failure.problem }
            mine {
                val whole = problem == null && answer.complete
                // What did arrive was paid for and stays, marked as possibly incomplete. An earlier whole answer is worth more than a broken new one.
                if (it.before.isNotEmpty() && (!whole || it.items.isEmpty())) it.failed(problem ?: AiProblem.UNREADABLE)
                else if (problem != null && it.items.isEmpty()) it.failed(problem) else it.answered(cut = !whole)
            }
            save()
        }
    }
}
