package id.musemulti.app.session

import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Clock
import id.musemulti.app.core.SafeLog
import id.musemulti.app.core.fail
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * App-scoped bridge to whatever session WebView is currently on screen.
 * Only screens attach here; when no session screen is open, `isSessionOpen` is false and
 * [PermissionResponder]/[ChatController] refuse to act (no hidden/background WebView).
 */
class WebViewSessionBridge : SessionJsBridge {
    private class Attachment(val controller: SessionWebController)

    private val attachments = ConcurrentHashMap<String, Attachment>()

    fun attach(accountId: String, controller: SessionWebController) {
        attachments[accountId] = Attachment(controller)
    }

    fun detach(accountId: String, controller: SessionWebController) {
        val current = attachments[accountId]
        if (current != null && current.controller === controller) {
            attachments.remove(accountId, current)
        }
    }

    override fun isSessionOpen(accountId: String): Boolean = attachments.containsKey(accountId)

    override suspend fun evaluate(accountId: String, script: String, timeoutMs: Long): AppResult<String> {
        val c = attachments[accountId]?.controller ?: return fail(AppError.SessionUnavailable)
        return c.evaluate(script, timeoutMs)
    }

    override fun currentUrl(accountId: String): String? = attachments[accountId]?.controller?.currentUrl
}

/**
 * Drives activity extraction for one account while its session screen is open (§4.6):
 * - throttle: minimum 5 s between automatic extractions;
 * - one retry 1.5 s after a failure; 3 consecutive failed extractions → stale (data kept, banner shown);
 * - `force = true` bypasses the throttle (used right after PermissionResponder resolves);
 * - the snapshot is persisted through [refresh] (RefreshActivityUseCase), which rejects stale timestamps.
 */
class ActivityPoller(
    private val accountId: String,
    private val bridge: SessionJsBridge,
    private val refresh: suspend (accountId: String, snapshot: ActivitySnapshot, fetchedAt: Long) -> Boolean,
    private val clock: Clock,
    private val log: SafeLog = SafeLog(),
    private val throttleMs: Long = 5_000L,
    private val retryDelayMs: Long = 1_500L,
) {
    private val _stale = MutableStateFlow(false)
    val stale: StateFlow<Boolean> = _stale.asStateFlow()

    private var lastAttemptAt = 0L
    private var failStreak = 0
    var lastSuccessAt = 0L
        private set
    var lastSnapshot: ActivitySnapshot? = null
        private set

    /** True when an automatic extraction is allowed right now. */
    fun canAutoExtract(now: Long = clock.now()): Boolean =
        lastAttemptAt == 0L || now - lastAttemptAt >= throttleMs

    suspend fun refresh(force: Boolean = false): AppResult<ActivitySnapshot> {
        if (!bridge.isSessionOpen(accountId)) return fail(AppError.SessionUnavailable)
        val now = clock.now()
        if (!force && lastAttemptAt != 0L && now - lastAttemptAt < throttleMs) {
            return lastSnapshot?.let { AppResult.Success(it) } ?: fail(AppError.SessionUnavailable)
        }
        lastAttemptAt = now
        var result = attemptOnce()
        if (result is AppResult.Failure) {
            delay(retryDelayMs)
            result = attemptOnce()
        }
        return when (result) {
            is AppResult.Success -> {
                failStreak = 0
                _stale.value = false
                lastSnapshot = result.value
                lastSuccessAt = clock.now()
                val applied = refresh(accountId, result.value, lastSuccessAt)
                if (!applied) {
                    log.w(TAG, "Refresh rejected (stale or missing account)")
                }
                result
            }
            is AppResult.Failure -> {
                failStreak++
                if (failStreak >= 3) _stale.value = true
                result
            }
        }
    }

    private suspend fun attemptOnce(): AppResult<ActivitySnapshot> {
        val raw = when (val r = bridge.evaluate(accountId, MuseScripts.extractScript, 2_000L)) {
            is AppResult.Failure -> return r
            is AppResult.Success -> r.value
        }
        return ActivityPayloadParser.parse(raw, clock.now(), accountId)
    }

    companion object {
        private const val TAG = "ActivityPoller"
        const val STALE_AFTER_FAILURES = 3
    }
}
