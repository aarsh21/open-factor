package org.openfactor.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Serializes snapshot writes. [saveNow] is durable before it returns. [saveLater] coalesces a burst
 * of edits into one background write of the newest value, at most [delayMillis] after the first
 * edit of the burst. Every write stores the newest accepted value, so an older queued value can
 * never overwrite a newer synchronous save.
 */
class CoalescedSaver<T : Any>(
    private val delayMillis: Long,
    private val scope: CoroutineScope,
    private val onDeferredFailure: (Throwable) -> Unit = {},
    private val write: (T) -> Unit,
) {
    private val lock = Any()
    // The draft owns its wake-up. Replacing or flushing it invalidates the old timer.
    private class Draft<T>(var value: T, var timer: Job? = null)
    private var draft: Draft<T>? = null
    private val _state = MutableStateFlow<PersistenceState>(PersistenceState.Saved)
    val state = _state.asStateFlow()

    val hasPendingWrite: Boolean get() = synchronized(lock) { draft != null }

    /** A failed write leaves state unchanged and propagates, exactly like a direct save. */
    fun saveNow(value: T) {
        synchronized(lock) {
            try {
                write(value)
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                _state.value = PersistenceState.Failed(draft != null)
                throw (failure as? PersistenceWriteException ?: PersistenceWriteException(failure))
            }
            draft?.timer?.cancel()
            draft = null
            _state.value = PersistenceState.Saved
        }
    }

    fun saveLater(value: T) {
        synchronized(lock) {
            val queued = draft ?: Draft(value).also { draft = it }
            queued.value = value
            _state.value = if (_state.value is PersistenceState.Failed) PersistenceState.Failed(true) else PersistenceState.Pending
            if (queued.timer?.isActive == true) return
            queued.timer = scope.launch {
                delay(delayMillis)
                runCatching {
                    synchronized(lock) {
                        if (draft === queued) {
                            queued.timer = null
                            flush()
                        }
                    }
                }.onFailure(onDeferredFailure)
            }
        }
    }

    /** Lifecycle flush: a failed write stays pending (reported like a deferred one) instead of throwing. */
    fun flushQuietly(): Boolean = runCatching { flush() }.onFailure(onDeferredFailure).isSuccess

    /** Only an explicit acknowledgment may hide a rejected action; pending accepted edits stay visible. */
    fun dismissFailure(): Boolean = synchronized(lock) {
        if (_state.value != PersistenceState.Failed(false)) return@synchronized false
        _state.value = PersistenceState.Saved
        true
    }

    fun flush() {
        synchronized(lock) {
            val target = draft ?: return
            try {
                write(target.value)
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                _state.value = PersistenceState.Failed(true)
                throw (failure as? PersistenceWriteException ?: PersistenceWriteException(failure))
            }
            target.timer?.cancel()
            draft = null
            _state.value = PersistenceState.Saved
        }
    }
}

/** How long typed set values may trail on a worker before they are written. */
const val TYPED_SAVE_DELAY_MS = 250L
