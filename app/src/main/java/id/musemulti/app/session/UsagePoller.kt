package id.musemulti.app.session

import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Clock
import id.musemulti.app.core.SafeLog
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.fail
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Persists an action id discovered at runtime; falls back to [default] when absent or invalid. */
class UsageActionIdStore(
    private val read: suspend () -> String?,
    private val write: suspend (String) -> Unit,
    private val default: String = UsageScripts.DEFAULT_ACTION_ID,
) {
    suspend fun current(): String = read()?.takeIf { UsageScripts.isValidActionId(it) } ?: default

    suspend fun update(id: String) {
        if (UsageScripts.isValidActionId(id)) write(id)
    }
}

/**
 * Polls the account's token balance through the visible session WebView ([SessionJsBridge]).
 *
 * Mirrors [ActivityPoller]'s contract (throttle, forced refresh, apply via use case) but keeps its
 * own state so a failed usage read never marks activity stale and never clears the last token
 * count. On `action_not_found` / `http_404` (Muse redeployed and rotated the server-action id) it
 * asks the page to rediscover the id from loaded JS chunks, stores it via [onActionId] and retries
 * once.
 */
class UsagePoller(
    private val accountId: String,
    private val bridge: SessionJsBridge,
    private val refresh: suspend (accountId: String, snapshot: UsageSnapshot, fetchedAt: Long) -> Boolean,
    private val clock: Clock,
    private val actionId: suspend () -> String,
    private val onActionId: suspend (String) -> Unit = {},
    private val log: SafeLog = SafeLog(),
    private val throttleMs: Long = 5_000L,
    private val pollIntervalMs: Long = 150L,
    private val maxPolls: Int = 45,
    private val discoveryMaxPolls: Int = 120,
    private val discoveryCooldownMs: Long = 60_000L,
) {
    // Serializes calls from the 1.5 s poll tick and chat/permission reactions so two scripts
    // never overwrite the in-page slot mid-flight.
    private val mutex = Mutex()
    private var lastAttemptAt = 0L
    private var lastDiscoveryAt = 0L
    var lastSuccessAt = 0L
        private set
    var lastSnapshot: UsageSnapshot? = null
        private set
    var lastErrorCode: String? = null
        private set

    /** True when an automatic usage fetch is allowed right now. */
    fun canAutoFetch(now: Long = clock.now()): Boolean =
        lastAttemptAt == 0L || now - lastAttemptAt >= throttleMs

    suspend fun refresh(force: Boolean = false): AppResult<UsageSnapshot> = mutex.withLock {
        if (!bridge.isSessionOpen(accountId)) return@withLock fail(AppError.SessionUnavailable)
        val now = clock.now()
        if (!force && lastAttemptAt != 0L && now - lastAttemptAt < throttleMs) {
            return@withLock lastSnapshot?.let { AppResult.Success(it) } ?: fail(AppError.SessionUnavailable)
        }
        lastAttemptAt = now

        var id = actionId().takeIf { UsageScripts.isValidActionId(it) } ?: UsageScripts.DEFAULT_ACTION_ID
        var outcome = fetchOnce(id)
        if (outcome is UsageOutcome.Failure && outcome.actionRejected) {
            val rediscovered = discover(now, id)
            if (rediscovered != null) {
                id = rediscovered
                outcome = fetchOnce(id)
            }
        }

        when (outcome) {
            is UsageOutcome.Success -> {
                lastErrorCode = null
                lastSnapshot = outcome.snapshot
                lastSuccessAt = clock.now()
                val applied = refresh(accountId, outcome.snapshot, lastSuccessAt)
                if (!applied) log.w(TAG, "Usage refresh rejected (missing account)")
                AppResult.Success(outcome.snapshot)
            }
            is UsageOutcome.Failure -> {
                lastErrorCode = outcome.code
                log.w(TAG, "Usage refresh failed: ${outcome.code}")
                val network = outcome.code == "network" || outcome.code == "timeout"
                val code = if (network) UpdateErrorCode.NETWORK else UpdateErrorCode.VALIDATION
                fail(AppError.UpdateRejected(code, network, outcome.code))
            }
        }
    }

    private sealed interface UsageOutcome {
        data class Success(val snapshot: UsageSnapshot) : UsageOutcome
        data class Failure(val code: String, val actionRejected: Boolean = false) : UsageOutcome
    }

    private suspend fun fetchOnce(id: String): UsageOutcome {
        val script = UsageScripts.buildFetchScript(id)
            ?: return UsageOutcome.Failure("bad_action", actionRejected = true)
        when (val started = bridge.evaluate(accountId, script, 1_500L)) {
            is AppResult.Failure -> return UsageOutcome.Failure(mapBridgeError(started.error))
            is AppResult.Success -> Unit
        }
        repeat(maxPolls) {
            when (val raw = bridge.evaluate(accountId, UsageScripts.readScript, 1_500L)) {
                is AppResult.Failure -> return UsageOutcome.Failure(mapBridgeError(raw.error))
                is AppResult.Success -> when (val state = UsagePayloadParser.parseState(raw.value, clock.now())) {
                    UsageRead.Pending -> delay(pollIntervalMs)
                    is UsageRead.Success -> return UsageOutcome.Success(state.snapshot)
                    is UsageRead.Failure -> return UsageOutcome.Failure(state.code, state.actionRejected)
                }
            }
        }
        return UsageOutcome.Failure("timeout")
    }

    private suspend fun discover(now: Long, currentId: String): String? {
        if (lastDiscoveryAt != 0L && now - lastDiscoveryAt < discoveryCooldownMs) return null
        lastDiscoveryAt = now
        when (val started = bridge.evaluate(accountId, UsageScripts.discoveryScript, 1_500L)) {
            is AppResult.Failure -> return null
            is AppResult.Success -> Unit
        }
        repeat(discoveryMaxPolls) {
            when (val raw = bridge.evaluate(accountId, UsageScripts.readDiscoveryScript, 1_500L)) {
                is AppResult.Failure -> return null
                is AppResult.Success -> when (val d = UsagePayloadParser.parseDiscovery(raw.value)) {
                    DiscoveryRead.Pending -> delay(pollIntervalMs)
                    is DiscoveryRead.Found -> {
                        if (d.actionId == currentId) return null
                        onActionId(d.actionId)
                        return d.actionId
                    }
                    is DiscoveryRead.NotFound -> return null
                }
            }
        }
        return null
    }

    private fun mapBridgeError(error: AppError): String = when (error) {
        is AppError.SessionUnavailable -> "session"
        is AppError.Unexpected -> if (error.detail == "TIMEOUT") "timeout" else "bridge"
        else -> "bridge"
    }

    companion object {
        private const val TAG = "UsagePoller"
    }
}
