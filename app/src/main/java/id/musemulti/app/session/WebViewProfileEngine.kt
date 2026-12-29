package id.musemulti.app.session

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.SafeLog
import id.musemulti.app.core.ValidationCode
import id.musemulti.app.core.fail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Real [ProfileEngine] backed by AndroidX WebKit multi-profile (WebView ≥ 108 / WebKit ≥ 1.9).
 *
 * API constraints honoured here:
 * - `WebViewCompat.setProfile` is always the first call on a WebView (done in [SessionWebController]).
 * - `ProfileStore.deleteProfile` throws IllegalStateException for profiles instantiated in this process
 *   or with a live WebView; we guard with [ProfileSessionTracker] and report a failure so the queue
 *   row is kept for the next cold start.
 */
class WebViewProfileEngine(
    context: Context,
    private val tracker: ProfileSessionTracker,
    private val log: SafeLog = SafeLog(),
) : ProfileEngine {
    private val appContext: Context = context.applicationContext

    override fun support(): EngineSupport = try {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            EngineSupport.Supported
        } else {
            EngineSupport.Unsupported("MULTI_PROFILE")
        }
    } catch (e: Exception) {
        EngineSupport.Unsupported("WEBVIEW_UNAVAILABLE")
    }

    override suspend fun ensureProfile(profileName: String): AppResult<Unit> {
        if (!ProfileNames.isValid(profileName)) return fail(AppError.Validation(ValidationCode.INVALID))
        if (support() is EngineSupport.Unsupported) return fail(AppError.EngineUnsupported)
        // The profile itself is created by WebViewCompat.setProfile() as the first call on the login WebView.
        return AppResult.Success(Unit)
    }

    override suspend fun wipeSessionData(profileName: String): AppResult<Unit> = withContext(Dispatchers.Main) {
        if (!ProfileNames.isValid(profileName)) return@withContext fail(AppError.Validation(ValidationCode.INVALID))
        if (support() is EngineSupport.Unsupported) return@withContext fail(AppError.EngineUnsupported)
        try {
            val profile = ProfileStore.getInstance().getProfile(profileName)
                ?: return@withContext AppResult.Success(Unit)
            tracker.markInstantiated(profileName)
            val cm = profile.cookieManager
            val cookiesCleared = suspendCancellableCoroutine<Boolean> { cont ->
                try {
                    cm.removeAllCookies { ok -> if (cont.isActive) cont.resume(ok) }
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(false)
                }
            }
            cm.flush()
            if (!cookiesCleared) {
                return@withContext fail(AppError.Unexpected("WIPE_COOKIES_FAILED"))
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                try {
                    val storageCleared = suspendCancellableCoroutine<Boolean> { cont ->
                        val handler = Handler(Looper.getMainLooper())
                        WebStorageCompat.deleteBrowsingData(
                            profile.webStorage,
                            { command -> handler.post(command) },
                            { if (cont.isActive) cont.resume(true) },
                        )
                    }
                    if (!storageCleared) log.w(TAG, "Web storage wipe returned false")
                } catch (e: Exception) {
                    log.w(TAG, "Web storage wipe failed: ${e.javaClass.simpleName}")
                }
            }
            AppResult.Success(Unit)
        } catch (e: Exception) {
            log.w(TAG, "wipeSessionData failed: ${e.javaClass.simpleName}")
            fail(AppError.Unexpected(e.javaClass.simpleName))
        }
    }

    override suspend fun purgeProfileNow(profileName: String): PurgeOutcome = withContext(Dispatchers.Main) {
        if (!ProfileNames.isValid(profileName)) return@withContext PurgeOutcome.Failed("INVALID_NAME")
        if (tracker.isInstantiated(profileName)) return@withContext PurgeOutcome.Failed("INSTANTIATED_IN_PROCESS")
        try {
            if (support() is EngineSupport.Unsupported) return@withContext PurgeOutcome.Failed("ENGINE_UNSUPPORTED")
            val deleted = ProfileStore.getInstance().deleteProfile(profileName)
            if (deleted) PurgeOutcome.Success else PurgeOutcome.NotFound
        } catch (e: IllegalStateException) {
            PurgeOutcome.Failed("PROFILE_IN_USE")
        } catch (e: UnsupportedOperationException) {
            PurgeOutcome.Failed("ENGINE_UNSUPPORTED")
        } catch (e: Exception) {
            log.w(TAG, "purgeProfileNow failed: ${e.javaClass.simpleName}")
            PurgeOutcome.Failed(e.javaClass.simpleName)
        }
    }

    override suspend fun clearHttpCache(): Boolean = withContext(Dispatchers.Main) {
        try {
            // WebView.clearCache(true) clears the HTTP cache only; it never removes cookies or
            // localStorage, so sessions stay intact. Never use WebStorage.deleteAllData here.
            val probe = WebView(appContext)
            probe.clearCache(true)
            CookieManager.getInstance().flush()
            true
        } catch (e: Exception) {
            log.w(TAG, "clearHttpCache failed: ${e.javaClass.simpleName}")
            false
        }
    }

    companion object {
        private const val TAG = "WebViewProfileEngine"
    }
}
