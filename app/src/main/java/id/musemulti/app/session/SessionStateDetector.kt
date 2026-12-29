package id.musemulti.app.session

import id.musemulti.app.domain.SessionState
import java.net.URI
import java.util.Locale

/**
 * Versioned selectors — bump when DOM heuristics change.
 *
 * v2 (2026-12-29): verified against a live, logged-in muse.ai account.
 * - Logged-out landing/auth page: "Log in or create an account" pane with a
 *   "Mobile number or email" field (`[data-testid="native-auth-access-pane"]`), title
 *   "Muse — Your Personal AI Agent from Meta".
 * - Logged-in app shell ("hatch"): `nav[aria-label="Main navigation"]` (Chat/Feed/Ideas/Goals/
 *   Library), `[data-testid="hatch-dock-rail"]`, `[data-testid="hatch-chat-switcher-trigger"]`,
 *   `[data-testid="hatch-dock-more"]`, the composer (`[data-hatch-composer-root="true"]`,
 *   `textarea[aria-label="Message"]`) and title "Chat — Muse".
 * Legacy v1 selectors stay in the lists so older/alternate markup and fixtures keep working.
 */
object MuseSelectors {
    const val VERSION = 2

    val LOGIN_FORM = listOf(
        "[data-testid=\"native-auth-access-pane\"]",
        "input[placeholder*=\"Mobile number or email\" i]",
        "input[autocomplete=\"username webauthn\"]",
        "[data-testid=\"login-form\"]",
        "form[action*=\"login\" i]",
        "input[type=\"password\"]",
    )
    val LOGGED_IN_MARKER = listOf(
        "[data-testid=\"hatch-dock-rail\"]",
        "[data-testid=\"hatch-chat-switcher-trigger\"]",
        "[data-testid=\"hatch-dock-more\"]",
        "[data-hatch-composer-root=\"true\"]",
        "nav[aria-label=\"Main navigation\"]",
        "[data-testid=\"account-menu\"]",
        "[data-testid=\"user-avatar\"]",
        "[data-muse-logged-in=\"true\"]",
        "nav [aria-label*=\"account\" i]",
        "a[href*=\"/account\"]",
    )
}

data class SessionSignals(
    val url: String?,
    val title: String? = null,
    val hasLoginForm: Boolean = false,
    val hasLoggedInMarker: Boolean = false,
    val cookieNames: List<String> = emptyList(),
    val isMainFrameFinished: Boolean = false,
    val isChildFrame: Boolean = false,
    val selectorVersion: Int = MuseSelectors.VERSION,
)

enum class SessionSignal { LOGGED_IN, LOGGED_OUT, INDETERMINATE }

data class SessionEvaluation(
    val state: SessionState,
    val signal: SessionSignal,
    val applied: Boolean,
    val transitionedToActive: Boolean,
    val transitionedToLoggedOut: Boolean,
    val retryScheduled: Boolean,
    val selectorVersion: Int,
)

/**
 * Pure login/session state machine for one account (§4.5).
 * - Direct login URLs apply immediately.
 * - Other signals require two consecutive consistent evaluations (debounce).
 * - INDETERMINATE never changes state and interrupts a streak.
 */
class SessionStateDetector(initial: SessionState = SessionState.PENDING_LOGIN) {
    var state: SessionState = initial
        private set
    var pendingSignal: SessionSignal? = null
        private set
    var pendingCount: Int = 0
        private set
    var indeterminateAttempts: Int = 0
        private set

    private val loginDetectedListeners = mutableListOf<() -> Unit>()

    fun addOnLoginDetected(listener: () -> Unit) {
        loginDetectedListeners += listener
    }

    fun evaluate(signals: SessionSignals, now: Long): SessionEvaluation {
        val version = signals.selectorVersion
        // 1) Direct logout hosts/paths (no debounce).
        val directLogout = isDirectLogoutUrl(signals.url)
        if (directLogout) {
            indeterminateAttempts = 0
            pendingSignal = null
            pendingCount = 0
            return apply(SessionSignal.LOGGED_OUT, version)
        }

        // 2) Ignore frames that are not a finished main-frame muse.ai page.
        if (!signals.isMainFrameFinished || signals.isChildFrame || signals.url.isNullOrBlank() ||
            signals.url.equals("about:blank", ignoreCase = true)
        ) {
            return indeterminate(version)
        }
        val host = hostOf(signals.url)?.lowercase(Locale.ROOT)
        if (host == null || !(host == "muse.ai" || host.endsWith(".muse.ai"))) {
            return indeterminate(version)
        }

        // 3) Signals from page markers/title.
        val titleLogin = titleMatchesLogin(signals.title)
        val loginSignal = signals.hasLoginForm || titleLogin
        val loggedInSignal = signals.hasLoggedInMarker
        val signal = when {
            loginSignal && loggedInSignal -> return indeterminate(version)
            loginSignal -> SessionSignal.LOGGED_OUT
            loggedInSignal -> SessionSignal.LOGGED_IN
            else -> return indeterminate(version)
        }

        // 4) Debounce: requires 2 consecutive identical signals.
        indeterminateAttempts = 0
        if (pendingSignal == signal) {
            pendingCount++
        } else {
            pendingSignal = signal
            pendingCount = 1
        }
        if (pendingCount < 2) {
            return SessionEvaluation(
                state = state,
                signal = signal,
                applied = false,
                transitionedToActive = false,
                transitionedToLoggedOut = false,
                retryScheduled = false,
                selectorVersion = version,
            )
        }
        pendingSignal = null
        pendingCount = 0
        return apply(signal, version)
    }

    private fun indeterminate(version: Int): SessionEvaluation {
        indeterminateAttempts++
        pendingSignal = null
        pendingCount = 0
        return SessionEvaluation(
            state = state,
            signal = SessionSignal.INDETERMINATE,
            applied = false,
            transitionedToActive = false,
            transitionedToLoggedOut = false,
            retryScheduled = indeterminateAttempts <= 3,
            selectorVersion = version,
        )
    }

    private fun apply(signal: SessionSignal, version: Int): SessionEvaluation {
        val prev = state
        var transitionedToActive = false
        var transitionedToLoggedOut = false
        when (signal) {
            SessionSignal.LOGGED_IN -> {
                if (prev != SessionState.ACTIVE) {
                    state = SessionState.ACTIVE
                    transitionedToActive = true
                }
            }
            SessionSignal.LOGGED_OUT -> {
                if (prev == SessionState.ACTIVE) {
                    state = SessionState.NEEDS_LOGIN
                    transitionedToLoggedOut = true
                }
                // PENDING/NEEDS_LOGIN stay as they are; ACTIVE→PENDING never happens.
            }
            SessionSignal.INDETERMINATE -> Unit
        }
        if (transitionedToActive) {
            loginDetectedListeners.toList().forEach { it() }
        }
        return SessionEvaluation(
            state = state,
            signal = signal,
            applied = true,
            transitionedToActive = transitionedToActive,
            transitionedToLoggedOut = transitionedToLoggedOut,
            retryScheduled = false,
            selectorVersion = version,
        )
    }

    /** Manual fallback "Saya sudah login". Returns true when it transitioned into ACTIVE. */
    fun forceActive(): Boolean {
        if (state == SessionState.ACTIVE) return false
        state = SessionState.ACTIVE
        pendingSignal = null
        pendingCount = 0
        indeterminateAttempts = 0
        loginDetectedListeners.toList().forEach { it() }
        return true
    }

    companion object {
        private val LOGIN_TITLE = Regex("(^|[^a-zA-Z])(log\\s?in|sign\\s?in|masuk)([^a-zA-Z]|$)")

        fun titleMatchesLogin(title: String?): Boolean {
            if (title.isNullOrBlank()) return false
            return LOGIN_TITLE.containsMatchIn(title.lowercase(Locale.ROOT))
        }

        fun hostOf(url: String): String? = try {
            val uri = URI(url)
            uri.host
        } catch (e: Exception) {
            null
        }

        /** auth.meta.com / accountscenter.meta.com, or muse.ai login paths. */
        fun isDirectLogoutUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val uri = try {
                URI(url)
            } catch (e: Exception) {
                return false
            }
            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            if (host == "auth.meta.com" || host == "accountscenter.meta.com") return true
            if (host == "muse.ai" || host.endsWith(".muse.ai")) {
                val path = (uri.path ?: "").lowercase(Locale.ROOT).trimEnd('/')
                return path == "/login" || path.startsWith("/login/") ||
                    path == "/signin" || path.startsWith("/signin/") ||
                    path == "/auth" || path.startsWith("/auth/")
            }
            return false
        }
    }
}
