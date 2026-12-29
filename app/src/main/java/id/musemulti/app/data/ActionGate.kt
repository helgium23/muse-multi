package id.musemulti.app.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serializes undo, offer finalization and destructive actions to avoid races. */
class ActionGate {
    val mutex = Mutex()

    suspend fun <T> withGate(block: suspend () -> T): T = mutex.withLock { block() }
}
