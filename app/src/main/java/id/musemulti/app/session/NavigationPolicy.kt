package id.musemulti.app.session

import java.net.URI
import java.util.Locale

enum class NavDecision {
    ALLOW_IN_WEBVIEW,
    OPEN_IN_CHILD_WEBVIEW,
    OPEN_EXTERNAL,
    BLOCK,
}

/**
 * Pure URL policy for the session WebView (§4.3). Never normalizes a hostile URL into an allowed one.
 */
object NavigationPolicy {
    /** Registrable domains allowed inside the session WebView (only https, default port, no userinfo). */
    val WEBVIEW_HOSTS: List<String> = listOf(
        "muse.ai",
        "auth.meta.com",
        "accountscenter.meta.com",
        "meta.com",
        "facebook.com",
        "instagram.com",
        "fbcdn.net",
        "cdninstagram.com",
    )

    private val TEST_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val INTENT_SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*$")
    private val ALLOWED_INTENT_KEYS = setOf("action", "category", "scheme", "package", "launchFlags")

    fun isWebviewHost(host: String?): Boolean {
        if (host.isNullOrEmpty()) return false
        if (host.endsWith(".")) return false
        if (!host.all { it.code < 128 }) return false
        if (host.contains('%') || host.contains('\\') || host.contains('@')) return false
        val h = host.lowercase(Locale.ROOT)
        return WEBVIEW_HOSTS.any { d -> h == d || h.endsWith(".$d") }
    }

    fun decide(
        urlString: String?,
        isPopup: Boolean = false,
        isMainFrame: Boolean = true,
        testHostsEnabled: Boolean = false,
        selfPackage: String = "id.musemulti.app",
    ): NavDecision {
        if (urlString.isNullOrEmpty()) return NavDecision.BLOCK
        if (urlString.any { it.isWhitespace() }) return NavDecision.BLOCK
        val lower = urlString.lowercase(Locale.ROOT)

        if (lower == "about:blank") {
            return if (isPopup) NavDecision.ALLOW_IN_WEBVIEW else NavDecision.BLOCK
        }
        if (lower.startsWith("blob:")) {
            if (!isPopup) return NavDecision.BLOCK
            val inner = urlString.substring(5)
            if (!inner.lowercase(Locale.ROOT).startsWith("https://")) return NavDecision.BLOCK
            val innerHost = hostFromHttps(inner)
            return if (innerHost != null && (isWebviewHost(innerHost) || (testHostsEnabled && innerHost.lowercase(Locale.ROOT) in TEST_HOSTS))) {
                NavDecision.ALLOW_IN_WEBVIEW
            } else {
                NavDecision.BLOCK
            }
        }
        val colon = urlString.indexOf(':')
        if (colon <= 0) return NavDecision.BLOCK
        val scheme = lower.substring(0, colon)
        if (!INTENT_SCHEME.matches(scheme)) return NavDecision.BLOCK

        // Sub-frames may only navigate to allowlisted https pages inside the WebView; everything else is blocked.
        if (!isMainFrame) {
            if (scheme != "https" && scheme != "http") return NavDecision.BLOCK
            return if (isAllowedPage(urlString, scheme, testHostsEnabled)) NavDecision.ALLOW_IN_WEBVIEW else NavDecision.BLOCK
        }

        // Dangerous schemes: always blocked.
        if (scheme == "javascript" || scheme == "file" || scheme == "content" || scheme == "data") {
            return NavDecision.BLOCK
        }

        if (scheme == "intent") {
            return decideIntent(urlString, selfPackage)
        }

        if (scheme == "mailto" || scheme == "tel" || scheme == "sms" || scheme == "market") {
            return NavDecision.OPEN_EXTERNAL
        }

        if (scheme == "ws" || scheme == "wss") {
            val host = hostOf(urlString)
            return if (isWebviewHost(host)) NavDecision.OPEN_EXTERNAL else NavDecision.BLOCK
        }

        if (scheme != "http" && scheme != "https") {
            return NavDecision.BLOCK
        }

        // http(s): validate structure first.
        val uri = try {
            URI(urlString)
        } catch (e: Exception) {
            return NavDecision.BLOCK
        }
        val rawAuthority = uri.rawAuthority ?: return NavDecision.BLOCK
        if (rawAuthority.contains('@')) {
            // Userinfo is never treated as allowlisted; open externally only if https and otherwise well-formed.
            return if (isPopup) NavDecision.BLOCK else NavDecision.OPEN_EXTERNAL
        }
        if (urlString.contains('\\')) return NavDecision.BLOCK
        val host = uri.host ?: return if (scheme == "https") NavDecision.OPEN_EXTERNAL else NavDecision.BLOCK
        if (host.isBlank()) return NavDecision.BLOCK
        if (host.endsWith(".")) return if (isPopup) NavDecision.OPEN_EXTERNAL else NavDecision.OPEN_EXTERNAL
        if (!host.all { it.code < 128 } || host.contains('%')) return if (isPopup) NavDecision.BLOCK else NavDecision.OPEN_EXTERNAL

        val lowerHost = host.lowercase(Locale.ROOT)
        val isIp = IPV4.matches(lowerHost) || lowerHost.contains(':')

        // Test hosts only in debug/androidTest with the explicit flag.
        if (testHostsEnabled && lowerHost in TEST_HOSTS) {
            return if (isPopup) NavDecision.OPEN_IN_CHILD_WEBVIEW else NavDecision.ALLOW_IN_WEBVIEW
        }

        val portOk = uri.port == -1 || uri.port == 443
        val allowed = scheme == "https" && portOk && !isIp && isWebviewHost(lowerHost)
        if (allowed) {
            return if (isPopup) NavDecision.OPEN_IN_CHILD_WEBVIEW else NavDecision.ALLOW_IN_WEBVIEW
        }
        // Outside allowlist: http/https opens in the external browser (popup windows become external links too).
        return NavDecision.OPEN_EXTERNAL
    }

    private fun isAllowedPage(url: String, scheme: String, testHostsEnabled: Boolean): Boolean {
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            return false
        }
        val authority = uri.rawAuthority ?: return false
        if (authority.contains('@') || url.contains('\\')) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (testHostsEnabled && host in TEST_HOSTS && (scheme == "http" || scheme == "https")) return true
        return scheme == "https" && (uri.port == -1 || uri.port == 443) && isWebviewHost(host)
    }

    private fun hostOf(url: String): String? = try {
        URI(url).host
    } catch (e: Exception) {
        null
    }

    private fun hostFromHttps(url: String): String? = hostOf(url)

    private fun decideIntent(url: String, selfPackage: String): NavDecision {
        val body = url.substringAfter("intent:", "")
        if (body.isEmpty()) return NavDecision.BLOCK
        val hash = body.indexOf("#Intent;")
        if (hash < 0 || !body.endsWith(";end")) return NavDecision.BLOCK
        val targetPart = body.substring(0, hash)
        val fragment = body.substring(hash + "#Intent;".length, body.length - ";end".length)
        // Target must be an http(s) URI with a host.
        val targetUrl = when {
            targetPart.startsWith("//") -> "https:$targetPart"
            targetPart.lowercase(Locale.ROOT).startsWith("http") -> targetPart
            else -> null
        } ?: return NavDecision.BLOCK
        val target = try {
            URI(targetUrl)
        } catch (e: Exception) {
            return NavDecision.BLOCK
        }
        if (target.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https")) return NavDecision.BLOCK
        if (target.host.isNullOrBlank()) return NavDecision.BLOCK
        if (target.rawAuthority?.contains('@') == true) return NavDecision.BLOCK

        var targetScheme: String? = null
        var action: String? = null
        var packageName: String? = null
        val parts = fragment.split(';').filter { it.isNotEmpty() }
        for (part in parts) {
            val eq = part.indexOf('=')
            if (eq <= 0) return NavDecision.BLOCK
            val key = part.substring(0, eq)
            val value = part.substring(eq + 1)
            if (key !in ALLOWED_INTENT_KEYS) return NavDecision.BLOCK
            when (key) {
                "action" -> {
                    if (value != "android.intent.action.VIEW" && value != "VIEW") return NavDecision.BLOCK
                    action = value
                }
                "scheme" -> targetScheme = value.lowercase(Locale.ROOT)
                "package" -> packageName = value
                "category", "launchFlags" -> Unit
            }
        }
        val finalScheme = targetScheme ?: target.scheme?.lowercase(Locale.ROOT) ?: return NavDecision.BLOCK
        if (finalScheme != "http" && finalScheme != "https") return NavDecision.BLOCK
        if (packageName != null && packageName.isNotBlank() && packageName == selfPackage) return NavDecision.BLOCK
        if (action != null && action != "android.intent.action.VIEW" && action != "VIEW") return NavDecision.BLOCK
        return NavDecision.OPEN_EXTERNAL
    }
}
