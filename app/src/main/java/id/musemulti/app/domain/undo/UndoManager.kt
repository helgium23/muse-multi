package id.musemulti.app.domain.undo

import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.RollbackException
import id.musemulti.app.core.SafeLog
import id.musemulti.app.core.UiText
import id.musemulti.app.core.fail
import id.musemulti.app.data.ActionGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One undoable action. [finish] is invoked when the slot is finalized (timer, dismiss, replacement). */
class UndoCommand(
    val label: String,
    val undoAction: suspend () -> AppResult<Unit>,
    val finish: suspend () -> Unit = {},
)

data class UndoOffer(
    val id: Long,
    val message: UiText,
    val command: UndoCommand,
)

/**
 * Single global Undo slot with a TTL (default 5 s). All operations run inside [ActionGate].
 * Timer uses coroutine delay (virtual time in tests); wall-clock jumps cannot extend the window.
 */
class UndoManager(
    private val gate: ActionGate,
    private val scope: CoroutineScope,
    private val ttlMs: Long = 5_000L,
    private val log: SafeLog = SafeLog(),
) {
    private val _current = MutableStateFlow<UndoOffer?>(null)
    val current: StateFlow<UndoOffer?> = _current.asStateFlow()

    private var seq = 0L
    private var timerJob: Job? = null
    private var finalized = true

    suspend fun offer(command: UndoCommand, message: UiText): UndoOffer = gate.withGate {
        finalizeLocked(cancelTimer = true)
        val offer = UndoOffer(++seq, message, command)
        finalized = false
        _current.value = offer
        startTimer(offer.id)
        offer
    }

    private fun startTimer(offerId: Long) {
        timerJob?.cancel()
        timerJob = scope.launch {
            delay(ttlMs)
            onTimer(offerId)
        }
    }

    private suspend fun onTimer(offerId: Long) {
        gate.withGate {
            if (_current.value?.id != offerId) return@withGate
            // We are inside the timer coroutine: do not cancel ourselves.
            timerJob = null
            finalizeLocked(cancelTimer = false)
        }
    }

    private suspend fun finalizeLocked(cancelTimer: Boolean) {
        val offer = _current.value ?: run {
            if (cancelTimer) {
                timerJob?.cancel()
                timerJob = null
            }
            return
        }
        if (cancelTimer) {
            timerJob?.cancel()
            timerJob = null
        }
        _current.value = null
        if (!finalized) {
            finalized = true
            try {
                offer.command.finish()
            } catch (e: Exception) {
                log.w("UndoManager", "Finalize failed: ${e.javaClass.simpleName}")
            }
        }
    }

    /**
     * Execute the current offer if [offerId] still matches. Stale IDs are ignored.
     * On undo failure (e.g. name conflict) the offer is finalized and the failure returned.
     */
    suspend fun undo(offerId: Long): AppResult<Unit> = gate.withGate {
        val offer = _current.value
        if (offer == null || offer.id != offerId || finalized) {
            return@withGate fail(AppError.NotFound)
        }
        timerJob?.cancel()
        timerJob = null
        finalized = true
        _current.value = null
        val result: AppResult<Unit> = try {
            offer.command.undoAction()
        } catch (e: RollbackException) {
            AppResult.Failure(e.error)
        } catch (e: Exception) {
            log.w("UndoManager", "Undo failed: ${e.javaClass.simpleName}")
            AppResult.Failure(AppError.Unexpected(e.javaClass.simpleName))
        }
        if (result is AppResult.Failure) {
            try {
                offer.command.finish()
            } catch (e: Exception) {
                log.w("UndoManager", "Finalize failed: ${e.javaClass.simpleName}")
            }
        }
        result
    }

    /** Drop the current offer without undoing (finalizes it once). */
    suspend fun dismiss() = gate.withGate { finalizeLocked(cancelTimer = true) }
}
