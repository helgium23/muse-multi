package id.musemulti.app.session

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** L0 — URL / navigation policy for the session WebView (T-NAV-01..20). */
class NavigationPolicyTest {

    private fun decide(url: String?, popup: Boolean = false, mainFrame: Boolean = true, testHosts: Boolean = false) =
        NavigationPolicy.decide(url, isPopup = popup, isMainFrame = mainFrame, testHostsEnabled = testHosts)

    private fun assertAllowlisted(url: String) {
        assertThat(decide(url)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
    }

    private fun assertExternal(url: String, popup: Boolean = false, mainFrame: Boolean = true, testHosts: Boolean = false) {
        assertThat(decide(url, popup, mainFrame, testHosts)).isEqualTo(NavDecision.OPEN_EXTERNAL)
    }

    @Test
    fun `T-NAV-01 muse hosts and subdomains stay in the webview`() {
        assertAllowlisted("https://muse.ai/")
        assertAllowlisted("https://www.muse.ai/x")
        assertAllowlisted("https://a.b.muse.ai/")
        assertAllowlisted("https://auth.meta.com/oauth")
        assertAllowlisted("https://accountscenter.meta.com/")
        assertAllowlisted("https://www.facebook.com/dialog")
        assertAllowlisted("https://instagram.com/")
        assertAllowlisted("https://scontent.cdninstagram.com/x.jpg")
        assertAllowlisted("https://muse.ai:443/")
    }

    @Test
    fun `T-NAV-02 lookalike hosts open externally`() {
        listOf(
            "https://evil-muse.ai/",
            "https://muse.ai.evil.com/",
            "https://notmuse.ai/",
        ).forEach { assertExternal(it) }
        // Paths never affect the host allowlist decision.
        assertThat(decide("https://muse.ai/../evil")).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
    }

    @Test
    fun `T-NAV-03 host and scheme are case insensitive`() {
        assertAllowlisted("https://MUSE.AI/x")
        assertAllowlisted("HTTPS://muse.ai/")
        assertAllowlisted("HtTpS://WWW.Muse.Ai/Path")
    }

    @Test
    fun `T-NAV-04 trailing dot host and non default port are rejected`() {
        assertExternal("https://muse.ai./")
        assertExternal("https://muse.ai:8443/")
    }

    @Test
    fun `T-NAV-05 http and websocket schemes never load in the webview`() {
        assertExternal("http://muse.ai/")
        assertExternal("http://a.muse.ai/")
        assertExternal("ws://muse.ai/")
        assertExternal("wss://muse.ai/")
        assertThat(decide("ws://evil.com/")).isEqualTo(NavDecision.BLOCK)
    }

    @Test
    fun `T-NAV-06 userinfo is never treated as allowlisted`() {
        assertExternal("https://muse.ai@evil.com/")
        assertExternal("https://user:pass@muse.ai/")
        assertThat(decide("https://muse.ai@evil.com/", popup = true)).isEqualTo(NavDecision.BLOCK)
    }

    @Test
    fun `T-NAV-07 ip literals are rejected in release`() {
        assertExternal("https://127.0.0.1/")
        assertExternal("https://10.0.0.1/")
        assertExternal("https://192.168.1.1/")
        assertExternal("https://[::1]/")
        assertExternal("https://localhost/")
    }

    @Test
    fun `T-NAV-08 test hosts only with explicit debug flag`() {
        assertThat(decide("http://10.0.2.2:8080/", testHosts = true)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
        assertThat(decide("http://localhost:8080/", testHosts = true)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
        assertThat(decide("https://localhost:8443/", testHosts = true)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
        assertExternal("http://10.0.2.2:8080/", testHosts = false)
        assertExternal("http://localhost:8080/", testHosts = false)
        // Test hosts are still not allowed to masquerade as subdomains or with userinfo.
        assertExternal("http://localhost.evil.com/", testHosts = true)
        assertExternal("http://user@localhost:8080/", testHosts = true)
    }

    @Test
    fun `T-NAV-09 encoded hosts homographs and backslashes are rejected`() {
        listOf(
            "https://muse.ai%2eevil.com/",
            "https://mu\u0455e.ai/",
            "https://muse.ai\\@evil.com/",
            "https://muse%2Eai/",
            "https://muse.ai%00.evil.com/",
        ).forEach { url ->
            val d = decide(url)
            assertThat(d).isNotEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
            assertThat(d).isNotEqualTo(NavDecision.OPEN_IN_CHILD_WEBVIEW)
        }
        assertThat(decide("https://muse.ai\\@evil.com/")).isEqualTo(NavDecision.BLOCK)
    }

    @Test
    fun `T-NAV-10 dangerous schemes are blocked`() {
        listOf(
            "javascript:alert(1)",
            "file:///sdcard/x.html",
            "content://x/y",
            "data:text/html,<h1>x</h1>",
            "vbscript:msgbox(1)",
            "about:config",
        ).forEach { url ->
            assertThat(decide(url)).isEqualTo(NavDecision.BLOCK)
            assertThat(decide(url, popup = true)).isEqualTo(NavDecision.BLOCK)
        }
        // about:blank is blocked in the main frame; a popup may only ever load it as a blank shell (T-NAV-15).
        assertThat(decide("about:blank")).isEqualTo(NavDecision.BLOCK)
    }

    @Test
    fun `T-NAV-11 safe intent url opens externally without explicit component`() {
        val url = "intent://muse.ai/download#Intent;scheme=https;package=com.android.chrome;end"
        assertThat(decide(url)).isEqualTo(NavDecision.OPEN_EXTERNAL)
        val withAction = "intent://muse.ai/download#Intent;scheme=https;action=android.intent.action.VIEW;category=android.intent.category.BROWSABLE;package=com.android.chrome;end"
        assertThat(decide(withAction)).isEqualTo(NavDecision.OPEN_EXTERNAL)
        val shortAction = "intent://muse.ai/#Intent;scheme=https;action=VIEW;launchFlags=0x10000000;end"
        assertThat(decide(shortAction)).isEqualTo(NavDecision.OPEN_EXTERNAL)
        // Explicit component / own package are blocked.
        assertThat(decide("intent://muse.ai/#Intent;scheme=https;package=id.musemulti.app;end")).isEqualTo(NavDecision.BLOCK)
        assertThat(decide("intent://muse.ai/#Intent;scheme=https;package=com.app;end")).isEqualTo(NavDecision.OPEN_EXTERNAL)
    }

    @Test
    fun `T-NAV-12 dangerous intent extras and non view actions are blocked`() {
        listOf(
            "intent://muse.ai/#Intent;scheme=https;action=android.intent.action.SEND;end",
            "intent://muse.ai/#Intent;scheme=https;action=android.intent.action.DELETE;end",
            "intent://muse.ai/#Intent;scheme=https;component=com.evil/.Activity;end",
            "intent://muse.ai/#Intent;scheme=https;selector=com.evil/.Activity;end",
            "intent://muse.ai/#Intent;scheme=https;clipData=text/plain;end",
            "intent://muse.ai/#Intent;scheme=https;S.browser_fallback_url=https://evil.com;end",
            "intent://muse.ai/#Intent;scheme=javascript;end",
            "intent://muse.ai/#Intent;scheme=file;package=com.app;end",
            "intent://muse.ai/",
            "intent:#Intent;scheme=https;end",
            "intent://muse.ai/#Intent;scheme=https;package=com.app",
            "intent://evil.com/#Intent;scheme=https;package=com.app;extra=1;end",
            "intent://user@muse.ai/#Intent;scheme=https;package=com.app;end",
            "intent:javascript://x#Intent;scheme=https;package=com.app;end",
        ).forEach { url ->
            assertThat(decide(url)).isEqualTo(NavDecision.BLOCK)
        }
    }

    @Test
    fun `T-NAV-13 standard external schemes open externally`() {
        assertThat(decide("mailto:a@b.c")).isEqualTo(NavDecision.OPEN_EXTERNAL)
        assertThat(decide("tel:+62811")).isEqualTo(NavDecision.OPEN_EXTERNAL)
        assertThat(decide("sms:123")).isEqualTo(NavDecision.OPEN_EXTERNAL)
        assertThat(decide("market://details?id=id.musemulti.app")).isEqualTo(NavDecision.OPEN_EXTERNAL)
        assertThat(decide("MAILTO:a@b.c")).isEqualTo(NavDecision.OPEN_EXTERNAL)
    }

    @Test
    fun `T-NAV-14 unknown schemes are blocked`() {
        listOf("whatsapp://x", "tg://x", "custom-app://x", "ftp://muse.ai/", "chrome://settings", "telx:123").forEach {
            assertThat(decide(it)).isEqualTo(NavDecision.BLOCK)
        }
    }

    @Test
    fun `T-NAV-15 blank and blob only allowed for popups on trusted origins`() {
        assertThat(decide("about:blank")).isEqualTo(NavDecision.BLOCK)
        assertThat(decide("about:blank", popup = true)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
        val id = "1b4e28ba-2fa1-11d2-883f-0016d3cca427"
        assertThat(decide("blob:https://muse.ai/$id")).isEqualTo(NavDecision.BLOCK)
        assertThat(decide("blob:https://muse.ai/$id", popup = true)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
        assertThat(decide("blob:https://auth.meta.com/$id", popup = true)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
        assertThat(decide("blob:https://evil.com/$id", popup = true)).isEqualTo(NavDecision.BLOCK)
        assertThat(decide("blob:http://muse.ai/$id", popup = true)).isEqualTo(NavDecision.BLOCK)
        assertThat(decide("blob:null/$id", popup = true)).isEqualTo(NavDecision.BLOCK)
        assertThat(decide("blob:https://muse.ai/$id", popup = true, testHosts = false)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
    }

    @Test
    fun `T-NAV-16 redirect hops are evaluated independently`() {
        val hops = listOf(
            "https://auth.meta.com/oauth/authorize",
            "https://muse.ai/",
            "https://accountscenter.meta.com/login",
            "https://muse.ai.evil.com/steal",
        )
        val decisions = hops.map { decide(it) }
        assertThat(decisions).containsExactly(
            NavDecision.ALLOW_IN_WEBVIEW,
            NavDecision.ALLOW_IN_WEBVIEW,
            NavDecision.ALLOW_IN_WEBVIEW,
            NavDecision.OPEN_EXTERNAL,
        ).inOrder()
    }

    @Test
    fun `T-NAV-17 popups to external hosts never create a child webview`() {
        assertThat(decide("https://evil.com/", popup = true)).isEqualTo(NavDecision.OPEN_EXTERNAL)
        assertThat(decide("http://muse.ai/", popup = true)).isEqualTo(NavDecision.OPEN_EXTERNAL)
        assertThat(decide("javascript:alert(1)", popup = true)).isEqualTo(NavDecision.BLOCK)
        assertThat(decide("file:///sdcard/x", popup = true)).isEqualTo(NavDecision.BLOCK)
    }

    @Test
    fun `T-NAV-18 subframes can only load allowlisted https pages`() {
        assertThat(decide("https://muse.ai/embed", mainFrame = false)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
        assertThat(decide("https://auth.meta.com/x", mainFrame = false)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
        listOf(
            "https://evil.com/",
            "http://muse.ai/",
            "http://localhost:8080/",
            "mailto:a@b.c",
            "intent://muse.ai/#Intent;scheme=https;package=com.app;end",
            "javascript:alert(1)",
            "tel:+62811",
            "about:blank",
        ).forEach { url ->
            assertThat(decide(url, mainFrame = false)).isEqualTo(NavDecision.BLOCK)
        }
        // Subframe to a test host is allowed only with the debug flag.
        assertThat(decide("http://10.0.2.2:8080/x", mainFrame = false, testHosts = true)).isEqualTo(NavDecision.ALLOW_IN_WEBVIEW)
    }

    @Test
    fun `T-NAV-19 allowlisted popups open in a child webview`() {
        assertThat(decide("https://auth.meta.com/oauth", popup = true)).isEqualTo(NavDecision.OPEN_IN_CHILD_WEBVIEW)
        assertThat(decide("https://muse.ai/chat", popup = true)).isEqualTo(NavDecision.OPEN_IN_CHILD_WEBVIEW)
        assertThat(decide("https://www.facebook.com/dialog", popup = true)).isEqualTo(NavDecision.OPEN_IN_CHILD_WEBVIEW)
        assertThat(decide("http://localhost:8080/popup", popup = true, testHosts = true)).isEqualTo(NavDecision.OPEN_IN_CHILD_WEBVIEW)
    }

    @Test
    fun `T-NAV-20 release build rejects test hosts`() {
        listOf("http://localhost:8080/", "http://10.0.2.2:8080/", "https://10.0.2.2/", "http://127.0.0.1/").forEach { url ->
            assertThat(decide(url, testHosts = false)).isEqualTo(NavDecision.OPEN_EXTERNAL)
        }
    }

    @Test
    fun `edge cases blank null whitespace invalid urls are blocked`() {
        listOf(null, "", "   ", "https://muse.ai/with space", "//muse.ai/", "https://exa mple.com/").forEach {
            assertThat(decide(it)).isEqualTo(NavDecision.BLOCK)
        }
        // Malformed authorities are never treated as allowlisted (blocked or opened externally, never loaded in WebView).
        listOf("https://", "http://", "https://muse.ai:abc/", "https://exa\nmple.com/").forEach {
            assertThat(decide(it)).isAnyOf(NavDecision.BLOCK, NavDecision.OPEN_EXTERNAL)
        }
        assertThat(NavigationPolicy.isWebviewHost(null)).isFalse()
        assertThat(NavigationPolicy.isWebviewHost("")).isFalse()
        assertThat(NavigationPolicy.isWebviewHost("muse.ai.")).isFalse()
        assertThat(NavigationPolicy.isWebviewHost("muse.ai:443")).isFalse()
        assertThat(NavigationPolicy.isWebviewHost("MUSE.AI")).isTrue()
    }
}
