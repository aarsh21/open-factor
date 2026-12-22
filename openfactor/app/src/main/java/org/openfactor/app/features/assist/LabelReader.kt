package org.openfactor.app

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A pack being copied. [picture] is its nutrition table, there to check the numbers against. */
internal data class LabelScan(
    val id: String, val picture: ImageBitmap?, val by: String = "", val phase: MealPhase = MealPhase.READING, val problem: AiProblem? = null,
    val reading: LabelReading = LabelReading(), val cut: Boolean = false,
) {
    /** It was read to the end and there was no table in it. */
    val noTable: Boolean get() = phase == MealPhase.DONE && reading.rows.isEmpty()
}

/**
 * Copies a nutrition label with the person's own provider. The photos live here, in memory, and are gone when the form
 * is left. What was read only ever fills the form; saving it is the person's to do.
 */
internal class LabelReader(private val assistant: MealAssistant, private val scope: CoroutineScope) {
    private val current = MutableStateFlow<LabelScan?>(null)
    val scan: StateFlow<LabelScan?> = current.asStateFlow()
    private var question: LabelQuestion? = null
    private var asking: Job? = null

    fun read(front: ByteArray?, table: ByteArray) {
        question = LabelQuestion(front?.sent(), table.sent())
        ask(BitmapFactory.decodeByteArray(table, 0, table.size)?.asImageBitmap())
    }

    /** Only ever because someone pressed it: it is a new request. */
    fun again() = ask(current.value?.picture)

    fun stop() {
        asking?.cancel()
        current.update { if (it?.phase == MealPhase.READING) it.ended(AiProblem.STOPPED, false) else it }
    }

    fun close() {
        asking?.cancel()
        question = null
        current.value = null
    }

    private fun ask(picture: ImageBitmap?) {
        val asked = question ?: return
        asking?.cancel()
        val id = newId()
        current.value = LabelScan(id, picture)
        fun mine(edit: (LabelScan) -> LabelScan) = current.update { if (it?.id == id && it.phase == MealPhase.READING) edit(it) else it }
        asking = scope.launch(Dispatchers.IO) {
            val answer = LabelAnswer()
            val problem = try {
                assistant.request(asked.asked(), id, { who -> mine { it.copy(by = who) } }) { said -> if (answer.add(said)) mine { it.copy(reading = answer.reading) } }
                AiProblem.UNREADABLE.takeIf { !answer.complete }
            } catch (failure: AiException) { failure.problem }
            mine { it.ended(problem, answer.complete) }
        }
    }

    /** Lines that did arrive are kept, marked as possibly not all of them. */
    private fun LabelScan.ended(why: AiProblem?, complete: Boolean) =
        if (why != null && reading.rows.isEmpty()) copy(phase = MealPhase.FAILED, problem = why) else copy(phase = MealPhase.DONE, cut = !complete)

    private fun ByteArray.sent() = Base64.encodeToString(this, Base64.NO_WRAP)
}
