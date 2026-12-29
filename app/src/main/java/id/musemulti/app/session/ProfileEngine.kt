package id.musemulti.app.session

import id.musemulti.app.core.AppResult

sealed interface EngineSupport {
    data object Supported : EngineSupport
    data class Unsupported(val reason: String) : EngineSupport
}

sealed interface PurgeOutcome {
    data object Success : PurgeOutcome
    data object NotFound : PurgeOutcome
    data class Failed(val reason: String) : PurgeOutcome
}

/**
 * Abstraction over the session engine (real WebView profiles or a test fake).
 * All engine calls funnel through here so the domain stays independent from WebView.
 */
interface ProfileEngine {
    fun support(): EngineSupport

    /** Validates support + profile name. The real profile is created by WebViewCompat.setProfile. */
    suspend fun ensureProfile(profileName: String): AppResult<Unit>

    suspend fun wipeSessionData(profileName: String): AppResult<Unit>

    /** Delete the profile directory. Must never be called for an instantiated profile from engine API. */
    suspend fun purgeProfileNow(profileName: String): PurgeOutcome

    /** Best-effort HTTP cache clear that never removes cookies or web storage. */
    suspend fun clearHttpCache(): Boolean
}

/** Tracks profiles already loaded into this process — those cannot be deleted until next boot. */
interface ProfileSessionTracker {
    fun markInstantiated(profileName: String)
    fun isInstantiated(profileName: String): Boolean
}

class InMemoryProfileSessionTracker : ProfileSessionTracker {
    private val instantiated = mutableSetOf<String>()

    override fun markInstantiated(profileName: String) {
        instantiated += profileName
    }

    override fun isInstantiated(profileName: String): Boolean = synchronized(instantiated) {
        profileName in instantiated
    }
}

object ProfileNames {
    const val DEFAULT = "Default"
    private val PATTERN = Regex("^muse_[A-Za-z0-9_-]{1,64}$")

    fun isValid(name: String): Boolean = name != DEFAULT && PATTERN.matches(name)
}
