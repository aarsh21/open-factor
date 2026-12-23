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

    val opened: Job = scope.launch(disk) {
        connected.value = when (val kept = vault.load()) {
            is AiKept.Whole -> AiState.On(kept.connection)
            is AiKept.Lost -> AiState.Lost(kept.connection)
            AiKept.Nothing -> AiState.Off
        }
        keep.load(now())?.let { kept -> if (current.compareAndSet(null, kept.draft)) hold(kept.photo) }
    }

    /** Tries the key, picks a model and keeps both. Null when it worked; otherwise nothing was changed. */
    suspend fun connect(provider: AiProvider, server: String, typed: String, model: String = ""): AiProblem? {
        val key = aiKey(typed) ?: return AiProblem.KEY
        val asked = AiConnection(provider, AiModel(model), server)
        return try {
            val models = try { client.models(asked, key) } catch (failure: AiException) {
                // A server of one's own may have no list. A model named by hand is then taken at its word.
                if (model.isBlank() || failure.problem !in setOf(AiProblem.MODEL, AiProblem.UNREADABLE)) throw failure
                listOf(AiModel(model))
            }
            val chosen = if (model.isBlank()) aiDefaultModel(provider, models) else models.find { it.id == model } ?: AiModel(model)
            keep(asked.copy(model = chosen ?: return AiProblem.MODEL), key)
        } catch (failure: AiException) { failure.problem }
    }

    suspend fun models(): Result<List<AiModel>> = withContext(disk) { vault.load() }.let { kept ->
        if (kept !is AiKept.Whole) { lost(); return Result.failure(AiException(AiProblem.LOST_KEY)) }
        try { Result.success(client.models(kept.connection, kept.key)) } catch (failure: AiException) { Result.failure(failure) }
    }

    suspend fun choose(model: AiModel): AiProblem? {
        val kept = withContext(disk) { vault.load() } as? AiKept.Whole ?: return AiProblem.LOST_KEY.also { lost() }
        return keep(kept.connection.copy(model = model), kept.key)
    }

    private suspend fun keep(connection: AiConnection, key: String): AiProblem? = withContext(disk) {
        try { vault.save(connection, key); connected.value = AiState.On(connection); null }
        catch (_: IOException) { AiProblem.LOST_KEY } catch (_: GeneralSecurityException) { AiProblem.LOST_KEY } catch (_: ProviderException) { AiProblem.LOST_KEY }
    }

    /** Whatever is being read stops too: it was using this key. */
    fun disconnect() {
        stop()
        connected.value = AiState.Off
        scope.launch(disk) { vault.clear() }
    }

    private fun lost() = connected.update { if (it is AiState.On) AiState.Lost(it.connection) else it }

    /** One request with the key that is kept. [onWho] says whose answer it will be, before anything is sent. True when it broke off. */
    suspend fun request(question: AiQuestion, id: String, onWho: (String) -> Unit, onWords: (String) -> Unit): Boolean {
        val kept = withContext(disk) { vault.load() } as? AiKept.Whole ?: throw AiException(AiProblem.LOST_KEY).also { lost() }
        onWho(kept.connection.label)
        return client.ask(kept.connection, kept.key, question, id, onWords)
    }

    fun read(day: Long, meal: Meal, words: String, photo: ByteArray?, always: List<String> = emptyList()) {
        asking?.cancel()
        hold(photo)
        current.value = MealDraft(newId(), day, meal, words.trim().take(MAX_MEAL_WORDS), photo != null, startedAt = now(), always = always)
        scope.launch(disk) { keep.clear(); photo?.let(keep::savePhoto) }
        ask()
    }

    /** Only ever because someone pressed it. It is a new request, and it costs what the first one did. */
    fun again(words: String? = null, always: List<String>? = null) {
        asking?.cancel()
        current.update { it?.copy(id = newId(), words = words?.trim()?.take(MAX_MEAL_WORDS) ?: it.words, always = always ?: it.always, phase = MealPhase.READING, problem = null,
            before = it.before.ifEmpty { it.items }, items = emptyList(), cut = false) }
        ask()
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
        asking?.cancel()
        val last = current.value?.let { MealKeep.Kept(it.reopened(), photo) }
        current.value = null
        hold(null)
        scope.launch(disk) { if (current.value == null) keep.clear() }
        return last
    }

    fun restore(kept: MealKeep.Kept) {
        if (!current.compareAndSet(null, kept.draft)) return
        hold(kept.photo)
        scope.launch(disk) { kept.photo?.let(keep::savePhoto) }
        save()
    }

    private fun hold(bytes: ByteArray?) {
        photo = bytes
        shown.value = bytes?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
    }

    /** Whatever is newest when the disk is free, so quick changes never queue up. */
    private fun save() = scope.launch(disk) { current.value?.let(keep::save) }

    private fun ask() {
        val id = current.value?.id ?: return
        val picture = photo
        save()
        // An answer that comes after its meal was replaced or closed belongs to nobody.
        fun mine(edit: (MealDraft) -> MealDraft) = current.update { if (it?.id == id && it.phase == MealPhase.READING) edit(it) else it }
        asking = scope.launch(Dispatchers.IO) {
            val answer = MealAnswer()
            val problem = try {
                val asked = current.value ?: return@launch
                val match = matcher()
                var who = ""
                request(MealQuestion(asked.words, picture?.let { Base64.encodeToString(it, Base64.NO_WRAP) }, asked.always).asked(), id, { label -> who = label; mine { it.copy(by = label) } }) { said ->
                    answer.add(said).forEach { guess ->
                        val item = match.item(newId(), guess, picture != null, who)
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
