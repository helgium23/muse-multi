package id.musemulti.app.session

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import id.musemulti.app.BuildConfig
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.SafeLog
import id.musemulti.app.core.fail
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

enum class UaMode { DEFAULT, CHROME_MOBILE_FALLBACK }

/**
 * Owns one session WebView (and its popup child) bound to a single WebKit profile.
 *
 * The WebView is created lazily on the main thread. `WebViewCompat.setProfile` is ALWAYS the very
 * first call made on the WebView (before settings, clients, loadUrl or evaluateJavascript), as
 * required by AndroidX WebKit. Popups are created as child WebViews inside this screen with the
 * same profile and never become background scrapers: everything here lives only while the session
 * screen is on screen, and [destroy] tears the WebViews down.
 */
class SessionWebController(
    private val context: Context,
    val profileName: String,
    private val tracker: ProfileSessionTracker,
    private val testHostsEnabled: Boolean,
    private val log: SafeLog = SafeLog(),
    private val uaMode: UaMode = UaMode.DEFAULT,
) {
    private val selfPackage: String = context.packageName
    private var destroyed = false
    private val handler = Handler(Looper.getMainLooper())

    // Compose-observable state
    var popupView by mutableStateOf<WebView?>(null)
        private set
    var sitePermissionRequest by mutableStateOf<PermissionRequest?>(null)
        private set
    var progress by mutableIntStateOf(0)
        private set
    var currentUrl by mutableStateOf<String?>(null)
        private set
    var pageTitle by mutableStateOf("")
        private set
    var isPopupOpen: Boolean by mutableStateOf(false)
        private set
    var errorDescription: String? by mutableStateOf(null)
        private set

    // Hooks wired by the screen
    var onPageStarted: (String?) -> Unit = {}
    var onPageFinished: (String?, String?) -> Unit = { _, _ -> }
    var onMainFrameError: (Int, String) -> Unit = { _, _ -> }
    var onPopupClosed: () -> Unit = {}
    var onDownloadRequest: ((String) -> Unit)? = null
    var onFileChooser: ((acceptTypes: Array<String>, multiple: Boolean, callback: ValueCallback<Array<Uri>>) -> Boolean)? = null

    val webView: WebView by lazy(LazyThreadSafetyMode.NONE) { createWebView() }

    private fun createWebView(): WebView {
        val wv = WebView(context)
        // AndroidView defaults children to WRAP_CONTENT layout params, which makes Chromium lay the
        // CSS viewport out at height 0 (100vh/100dvh/dvh collapse to 0 while innerHeight is right).
        // An explicit MATCH_PARENT keeps CSS viewport units and media queries correct.
        wv.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        // MUST be the first call on this WebView.
        WebViewCompat.setProfile(wv, profileName)
        tracker.markInstantiated(profileName)
        configure(wv)
        wv.webViewClient = SessionClient()
        wv.webChromeClient = SessionChrome()
        wv.setDownloadListener { url, _, _, mimeType, _ ->
            handleDownload(url, mimeType)
        }
        // Never issue the first loadUrl while the WebView still has a 0x0 size: Chromium then
        // keeps a 0-height layout viewport (CSS 100vh / dvh collapse to 0) on some WebViews.
        // Defer the load until the view has been attached and laid out with a real size.
        wv.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            if (!destroyed && r - l > 0 && b - t > 0) {
                val pending = pendingLoadUrl
                if (pending != null) {
                    pendingLoadUrl = null
                    wv.post { if (!destroyed) wv.loadUrl(pending) }
                }
            }
        }
        return wv
    }

    private var pendingLoadUrl: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(wv: WebView) {
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            cacheMode = WebSettings.LOAD_DEFAULT
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
            builtInZoomControls = false
            displayZoomControls = false
            if (uaMode == UaMode.CHROME_MOBILE_FALLBACK) {
                userAgentString = chromeMobileUserAgent(userAgentString)
            }
        }
        val cm = profileCookieManager(wv)
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
    }

    private fun profileCookieManager(wv: WebView): CookieManager = try {
        WebViewCompat.getProfile(wv).cookieManager
    } catch (e: Exception) {
        CookieManager.getInstance()
    }

    fun flushCookies() {
        try {
            profileCookieManager(webView).flush()
        } catch (e: Exception) {
            log.w(TAG, "Cookie flush failed: ${e.javaClass.simpleName}")
        }
    }

    fun load(url: String) {
        if (destroyed) return
        val wv = webView
        if (wv.width <= 0 || wv.height <= 0) {
            pendingLoadUrl = url
            return
        }
        pendingLoadUrl = null
        wv.loadUrl(url)
    }

    fun reload() {
        if (destroyed) return
        webView.reload()
    }

    fun retryAfterError(startUrl: String) {
        if (destroyed) return
        errorDescription = null
        if (currentUrl.isNullOrBlank()) load(startUrl) else webView.reload()
    }

    fun canGoBack(): Boolean = !destroyed && (popupView?.canGoBack() == true || webView.canGoBack())

    fun goBack(): Boolean {
        if (destroyed) return false
        val popup = popupView
        if (popup != null) {
            if (popup.canGoBack()) {
                popup.goBack()
                return true
            }
            closePopup()
            return true
        }
        if (webView.canGoBack()) {
            webView.goBack()
            return true
        }
        return false
    }

    fun closePopup() {
        val child = popupView ?: return
        popupView = null
        isPopupOpen = false
        try {
            (child.parent as? ViewGroup)?.removeView(child)
            child.stopLoading()
            child.destroy()
        } catch (e: Exception) {
            log.w(TAG, "Popup destroy failed: ${e.javaClass.simpleName}")
        }
        onPopupClosed()
    }

    fun decideSitePermission(grant: Boolean) {
        val request = sitePermissionRequest ?: return
        sitePermissionRequest = null
        try {
            if (grant) request.grant(request.resources) else request.deny()
        } catch (e: Exception) {
            log.w(TAG, "Permission decision failed: ${e.javaClass.simpleName}")
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        try {
            closePopup()
            webView.stopLoading()
            webView.webChromeClient = null
            webView.webViewClient = WebViewClient()
            webView.setDownloadListener(null)
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        } catch (e: Exception) {
            log.w(TAG, "destroy failed: ${e.javaClass.simpleName}")
        }
    }

    /** Runs [script] and waits up to [timeoutMs] for the JSON-stringified result. */
    suspend fun evaluate(script: String, timeoutMs: Long = 5_000L): AppResult<String> =
        suspendCancellableCoroutine { cont ->
            if (destroyed) {
                cont.resume(fail(AppError.SessionUnavailable))
                return@suspendCancellableCoroutine
            }
            var finished = false
            val timeoutRunnable = Runnable {
                if (!finished) {
                    finished = true
                    if (cont.isActive) cont.resume(fail(AppError.Unexpected("TIMEOUT")))
                }
            }
            handler.postDelayed(timeoutRunnable, timeoutMs)
            handler.post {
                if (finished) return@post
                if (destroyed) {
                    finished = true
                    handler.removeCallbacks(timeoutRunnable)
                    if (cont.isActive) cont.resume(fail(AppError.SessionUnavailable))
                    return@post
                }
                try {
                    webView.evaluateJavascript(script) { raw ->
                        if (!finished) {
                            finished = true
                            handler.removeCallbacks(timeoutRunnable)
                            if (cont.isActive) {
                                cont.resume(AppResult.Success(JsResults.unwrap(raw) ?: "null"))
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (!finished) {
                        finished = true
                        handler.removeCallbacks(timeoutRunnable)
                        if (cont.isActive) cont.resume(fail(AppError.SessionUnavailable))
                    }
                }
            }
            cont.invokeOnCancellation {
                finished = true
                handler.removeCallbacks(timeoutRunnable)
            }
        }

    // ------------------------------------------------------------------ navigation
    private fun handleNavigation(view: WebView, url: String?, isMainFrame: Boolean, isPopup: Boolean): Boolean {
        val decision = NavigationPolicy.decide(
            urlString = url,
            isPopup = isPopup,
            isMainFrame = isMainFrame,
            testHostsEnabled = testHostsEnabled,
            selfPackage = selfPackage,
        )
        return when (decision) {
            NavDecision.ALLOW_IN_WEBVIEW -> false
            NavDecision.OPEN_EXTERNAL -> {
                openExternal(url)
                true
            }
            NavDecision.BLOCK -> true
            NavDecision.OPEN_IN_CHILD_WEBVIEW -> {
                openPopupFor(url)
                true
            }
        }
    }

    private fun openPopupFor(url: String?) {
        if (url.isNullOrBlank()) return
        runCatching { webView.loadUrl(url) }
    }

    private fun openExternal(url: String?) {
        if (url.isNullOrBlank()) return
        try {
            val scheme = Uri.parse(url).scheme?.lowercase(Locale.ROOT)
            val allowed = setOf("http", "https", "mailto", "tel", "sms", "market", "intent")
            if (scheme !in allowed) return
            val intent = if (scheme == "intent") {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            if (intent.resolveActivity(context.packageManager) == null) {
                log.w(TAG, "No activity for external link ($scheme)")
                return
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            log.w(TAG, "External link failed: ${e.javaClass.simpleName}")
        }
    }

    private fun handleDownload(url: String?, mimeType: String?) {
        if (url.isNullOrBlank()) return
        val lower = url.lowercase(Locale.ROOT)
        if (lower.startsWith("blob:") || lower.startsWith("data:")) {
            // Cannot be fetched safely without session cookies; ignore blob/data downloads.
            log.w(TAG, "Rejected blob/data download")
            return
        }
        val hook = onDownloadRequest
        if (hook != null) {
            hook(url)
        } else if (lower.startsWith("http://") || lower.startsWith("https://")) {
            // Downloads requiring Muse session cookies are handed to the external browser (B0 decision).
            openExternal(url)
        }
    }

    private inner class SessionClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val isPopup = popupView != null && view === popupView
            return handleNavigation(view, request.url?.toString(), request.isForMainFrame, isPopup)
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (view === webView) {
                currentUrl = url
                progress = 0
                errorDescription = null
                onPageStarted(url)
            }
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (view === webView) {
                currentUrl = url
                progress = 100
                val title = view.title ?: ""
                pageTitle = title
                onPageFinished(url, title)
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (view === webView && request.isForMainFrame) {
                errorDescription = error.description?.toString().orEmpty().ifBlank { "ERROR_${error.errorCode}" }
                onMainFrameError(error.errorCode, error.description?.toString().orEmpty())
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (view === webView) {
                errorDescription = "SSL"
                onMainFrameError(-1, "SSL")
            }
        }
    }

    private inner class SessionChrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (view === webView) progress = newProgress
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (view !== webView) return false
            return try {
                val child = WebView(context)
                child.layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                // setProfile must be the first call on the child WebView too.
                WebViewCompat.setProfile(child, profileName)
                configure(child)
                child.webViewClient = SessionClient()
                child.webChromeClient = SessionChrome() // no nested popups beyond one level
                popupView = child
                isPopupOpen = true
                (resultMsg.obj as WebView.WebViewTransport).webView = child
                resultMsg.sendToTarget()
                true
            } catch (e: Exception) {
                log.w(TAG, "Popup creation failed: ${e.javaClass.simpleName}")
                false
            }
        }

        override fun onCloseWindow(window: WebView) {
            if (window === popupView) closePopup()
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val host = request.origin?.host?.lowercase(Locale.ROOT)
            val museHost = host == "muse.ai" || (host != null && host.endsWith(".muse.ai"))
            val supported = request.resources.any {
                it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
            }
            if (!museHost || !supported) {
                runCatching { request.deny() }
                return
            }
            sitePermissionRequest?.let { runCatching { it.deny() } }
            sitePermissionRequest = request
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean {
            val hook = onFileChooser ?: return false
            val accept = fileChooserParams.acceptTypes
                ?.filter { it.isNotBlank() }
                ?.toTypedArray()
                ?.takeIf { it.isNotEmpty() }
                ?: arrayOf("*/*")
            val multiple = fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE
            return try {
                hook(accept, multiple, filePathCallback)
            } catch (e: Exception) {
                runCatching { filePathCallback.onReceiveValue(null) }
                false
            }
        }
    }

    companion object {
        private const val TAG = "SessionWebController"

        fun chromeMobileUserAgent(current: String?): String {
            val base = current ?: return "Mozilla/5.0 (Linux; Android 14; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
            return base
                .replace("; wv", "")
                .replace(Regex("Version/\\d+(\\.\\d+)*\\s*"), "")
        }
    }
}
