package id.musemulti.app.session

import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.fail
import id.musemulti.app.data.db.AppDatabase
import id.musemulti.app.data.db.SessionStates
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Bridge to the currently visible session WebView of an account. Only open when the session screen
 * of that account is on screen; the real implementation lives in the UI layer and delegates to a
 * WebView kept across configuration changes.
 */
interface SessionJsBridge {
    fun isSessionOpen(accountId: String): Boolean
    suspend fun evaluate(accountId: String, script: String, timeoutMs: Long): AppResult<String>
    fun currentUrl(accountId: String): String?
}

sealed interface RespondResult {
    data class Resolved(val decision: PermissionDecision) : RespondResult
    data object AlreadyResolved : RespondResult
    data class AckedRefreshFailed(val decision: PermissionDecision) : RespondResult
    data class Failed(val reason: RespondError) : RespondResult
}

enum class RespondError { VALIDATION, TIMEOUT, SESSION_UNAVAILABLE, PAGE_CHANGED, NETWORK, IN_FLIGHT, UNKNOWN }

class PermissionResponder(
    private val db: AppDatabase,
    private val bridge: SessionJsBridge,
    private val refresh: suspend (String) -> Boolean,
    private val timeoutMs: Long = 5_000L,
) {
    private val mutex = Mutex()
    private val inFlight = mutableSetOf<String>()

    suspend fun respond(accountId: String, permissionId: String, decision: PermissionDecision): RespondResult {
        if (!PermissionScripts.isValidId(permissionId)) return RespondResult.Failed(RespondError.VALIDATION)
        val key = "$accountId|$permissionId"
        val acquired = mutex.withLock {
            if (key in inFlight) false else {
                inFlight += key
                true
            }
        }
        if (!acquired) return RespondResult.Failed(RespondError.IN_FLIGHT)
        try {
            val exists = db.permissionDao().getById(accountId, permissionId) != null
            if (!exists) {
                refresh(accountId)
                return RespondResult.AlreadyResolved
            }
            if (!bridge.isSessionOpen(accountId)) return RespondResult.Failed(RespondError.SESSION_UNAVAILABLE)
            val script = PermissionScripts.build(permissionId, decision) ?: return RespondResult.Failed(RespondError.VALIDATION)
            val urlBefore = bridge.currentUrl(accountId)
            val rawResult = when (val res = bridge.evaluate(accountId, script, timeoutMs)) {
                is AppResult.Failure -> return RespondResult.Failed(mapError(res.error))
                is AppResult.Success -> res.value
            }
            // If the page changed while the script was in flight, reloading state would be meaningless.
            val urlAfter = bridge.currentUrl(accountId)
            if (urlBefore != null && urlAfter != null && urlBefore != urlAfter) {
                refresh(accountId)
                return RespondResult.Failed(RespondError.PAGE_CHANGED)
            }
            return when (PermissionScripts.parseAck(rawResult)) {
                Ack.OK -> {
                    if (refresh(accountId)) RespondResult.Resolved(decision) else RespondResult.AckedRefreshFailed(decision)
                }
                Ack.NOT_FOUND -> {
                    refresh(accountId)
                    RespondResult.AlreadyResolved
                }
                Ack.INVALID, Ack.ERROR -> RespondResult.Failed(RespondError.UNKNOWN)
            }
        } finally {
            mutex.withLock { inFlight.remove(key) }
        }
    }

    private fun mapError(error: AppError): RespondError = when (error) {
        is AppError.SessionUnavailable -> RespondError.SESSION_UNAVAILABLE
        is AppError.Unexpected -> if (error.detail == "TIMEOUT") RespondError.TIMEOUT else RespondError.UNKNOWN
        is AppError.UpdateRejected -> if (error.code == UpdateErrorCode.NETWORK) RespondError.NETWORK else RespondError.UNKNOWN
        is AppError.Conflict -> if (error.reason == id.musemulti.app.core.ConflictReason.IN_FLIGHT) RespondError.IN_FLIGHT else RespondError.UNKNOWN
        else -> RespondError.UNKNOWN
    }
}

enum class ChatMode { INJECT, OPEN_SESSION }

sealed interface ChatSendResult {
    data object Sent : ChatSendResult
    data class Failed(val reason: ChatError) : ChatSendResult
}

enum class ChatError { EMPTY, TOO_LONG, SESSION_UNAVAILABLE, UNSUPPORTED, TIMEOUT, RETRYABLE, NETWORK }

class ChatController(
    private val db: AppDatabase,
    private val bridge: SessionJsBridge,
    private val refresh: suspend (String) -> Boolean,
    private val mode: () -> ChatMode,
    private val timeoutMs: Long = 5_000L,
) {
    private val mutex = Mutex()
    private val inFlight = mutableSetOf<String>()

    suspend fun sendMessage(accountId: String, text: String): ChatSendResult {
        if (text.isBlank()) return ChatSendResult.Failed(ChatError.EMPTY)
        if (text.codePointCount(0, text.length) > ChatScripts.MAX_LENGTH) return ChatSendResult.Failed(ChatError.TOO_LONG)
        if (mode() != ChatMode.INJECT) return ChatSendResult.Failed(ChatError.UNSUPPORTED)
        val acquired = mutex.withLock {
            if (accountId in inFlight) false else {
                inFlight += accountId
                true
            }
        }
        if (!acquired) return ChatSendResult.Failed(ChatError.RETRYABLE)
        try {
            val acc = db.accountDao().getById(accountId)
            if (acc == null || acc.sessionState != SessionStates.ACTIVE || !bridge.isSessionOpen(accountId)) {
                return ChatSendResult.Failed(ChatError.SESSION_UNAVAILABLE)
            }
            val rawResult = when (val res = bridge.evaluate(accountId, ChatScripts.build(text), timeoutMs)) {
                is AppResult.Failure -> {
                    val err = res.error
                    return when {
                        err is AppError.SessionUnavailable -> ChatSendResult.Failed(ChatError.SESSION_UNAVAILABLE)
                        err is AppError.Unexpected && err.detail == "TIMEOUT" -> ChatSendResult.Failed(ChatError.TIMEOUT)
                        err is AppError.UpdateRejected -> ChatSendResult.Failed(ChatError.NETWORK)
                        else -> ChatSendResult.Failed(ChatError.RETRYABLE)
                    }
                }
                is AppResult.Success -> res.value
            }
            return when (ChatScripts.parseAck(rawResult)) {
                Ack.OK -> {
                    refresh(accountId)
                    ChatSendResult.Sent
                }
                Ack.NOT_FOUND, Ack.ERROR, Ack.INVALID -> ChatSendResult.Failed(ChatError.RETRYABLE)
            }
        } finally {
            mutex.withLock { inFlight.remove(accountId) }
        }
    }
}
