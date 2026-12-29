package id.musemulti.app.session

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.testutil.FakeClock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

/**
 * L0 - JS script builders, ack parsing, result unwrapping and the ActivityPoller throttle/retry/stale logic
 * (T-PERM-09 script parts, T-CHAT-01 builder parts, T-EXT poller parts).
 */
class ScriptsAndPollerTest {
    // ------------------------------------------------------------------ JsResults
    @Test
    fun `JsResults unwraps WebView JSON literals`() {
        assertThat(JsResults.unwrap(null)).isNull()
        assertThat(JsResults.unwrap("")).isNull()
        assertThat(JsResults.unwrap("   ")).isNull()
        assertThat(JsResults.unwrap("null")).isNull()
        assertThat(JsResults.unwrap("  null  ")).isNull()
        // JSON string literal -> its string content.
        assertThat(JsResults.unwrap("\"hello\"")).isEqualTo("hello")
        assertThat(JsResults.unwrap("\"{\\\"ack\\\":\\\"ok\\\"}\"")).isEqualTo("{\"ack\":\"ok\"}")
        assertThat(JsResults.unwrap("\"\"")).isEqualTo("")
        // Other JSON primitives.
        assertThat(JsResults.unwrap("42")).isEqualTo("42")
        assertThat(JsResults.unwrap("-1.5e3")).isEqualTo("-1.5e3")
        assertThat(JsResults.unwrap("true")).isEqualTo("true")
        assertThat(JsResults.unwrap("false")).isEqualTo("false")
        // Non-primitive JSON values are validated and passed through trimmed.
        assertThat(JsResults.unwrap(" {\"a\":1} ")).isEqualTo("{\"a\":1}")
        assertThat(JsResults.unwrap("[1,2]")).isEqualTo("[1,2]")
        // Invalid JSON and bare identifiers (undefined / garbage) -> null.
        assertThat(JsResults.unwrap("garbage")).isNull()
        assertThat(JsResults.unwrap("undefined")).isNull()
        assertThat(JsResults.unwrap("{")).isNull()
        assertThat(JsResults.unwrap("{broken")).isNull()
        assertThat(JsResults.unwrap("[1,2")).isNull()
    }

    // ------------------------------------------------------------------ PermissionScripts
    @Test
    fun `T-PERM-09 permission id validation rejects weird ids before any script is built`() {
        val bad = listOf(
            "",
            " ",
            ";alert(1)//",
            "id\n", "id\r\n", "id with space", "id\"quote", "id'single", "id\\slash", "id/slash",
            "id=1", "id&x", "id<script>", "id\u0000", "id\u202E",
            "a".repeat(65),
            "caf\u00e9",
            "id|pipe", "id+plus", "id%20", "id#hash", "id\$(x)",
        )
        for (id in bad) {
            assertThat(PermissionScripts.isValidId(id)).isFalse()
            assertThat(PermissionScripts.build(id, PermissionDecision.ALLOW)).isNull()
            assertThat(PermissionScripts.build(id, PermissionDecision.DENY)).isNull()
        }
        val good = listOf(
            "a", "Z", "0", "abc-123", "perm_1", "perm.2", "perm:3", "A".repeat(64),
            "p-1_2.3:4",
        )
        for (id in good) {
            assertThat(PermissionScripts.isValidId(id)).isTrue()
            assertThat(PermissionScripts.build(id, PermissionDecision.ALLOW)).isNotNull()
        }
    }

    @Test
    fun `T-PERM-09 built permission script JSON-encodes id and embeds decision and selectors`() {
        val allow = PermissionScripts.build("perm-1", PermissionDecision.ALLOW)!!
        assertThat(allow).contains("var id = \"perm-1\";")
        assertThat(allow).contains("var decision = \"allow\";")
        assertThat(allow).contains("CSS.escape")
        assertThat(allow).contains("[data-permission-id=\"' + esc + '\"]")
        assertThat(allow).contains("[data-muse-action=\"' + decision + '\"]")
        assertThat(allow).contains("[data-action=\"' + decision + '\"]")
        assertThat(allow).contains("btn.click()")
        assertThat(allow).contains("ack: 'notFound'")
        assertThat(allow).contains("ack: 'ok'")
        assertThat(allow).contains("ack: 'error'")
        // Live muse.ai approval card contract (2026-12).
        assertThat(allow).contains("[data-testid=\"hatch-inline-approval-card\"]")
        assertThat(allow).contains("data-hatch-approval-primary-action")
        assertThat(allow).contains("var preferPrimary = true;")

        val deny = PermissionScripts.build("p:2", PermissionDecision.DENY)!!
        assertThat(deny).contains("var id = \"p:2\";")
        assertThat(deny).contains("var decision = \"deny\";")
        assertThat(deny).doesNotContain("allow")
        assertThat(deny).contains("[data-testid=\"hatch-inline-approval-card\"]")
        assertThat(deny).contains("var preferPrimary = false;")
        assertThat(deny).contains("^deny")

        // The id is never interpolated raw into a quoted context: JSON escaping applies.
        val trickyGood = PermissionScripts.build("a.b-c_d:e", PermissionDecision.ALLOW)!!
        assertThat(trickyGood).contains("var id = \"a.b-c_d:e\";")
    }

    @Test
    fun `permission ack parsing handles ok notFound error invalid and WebView JSON literal wrapping`() {
        fun literal(ack: String) = JsonPrimitive("{\"ack\":\"$ack\"}").toString()
        assertThat(PermissionScripts.parseAck(literal("ok"))).isEqualTo(Ack.OK)
        assertThat(PermissionScripts.parseAck(literal("notFound"))).isEqualTo(Ack.NOT_FOUND)
        assertThat(PermissionScripts.parseAck(literal("error"))).isEqualTo(Ack.ERROR)
        assertThat(PermissionScripts.parseAck(literal("weird"))).isEqualTo(Ack.INVALID)
        // Unwrapped raw JSON is also accepted (JsResults passes non-primitive JSON through).
        assertThat(PermissionScripts.parseAck("{\"ack\":\"ok\"}")).isEqualTo(Ack.OK)
        assertThat(PermissionScripts.parseAck("{\"ack\":\"notFound\"}")).isEqualTo(Ack.NOT_FOUND)
        // Missing / wrong-typed / malformed values.
        assertThat(PermissionScripts.parseAck(null)).isEqualTo(Ack.INVALID)
        assertThat(PermissionScripts.parseAck("")).isEqualTo(Ack.INVALID)
        assertThat(PermissionScripts.parseAck("null")).isEqualTo(Ack.INVALID)
        assertThat(PermissionScripts.parseAck("undefined")).isEqualTo(Ack.INVALID)
        assertThat(PermissionScripts.parseAck("\"{broken\"")).isEqualTo(Ack.INVALID)
        assertThat(PermissionScripts.parseAck(JsonPrimitive("[1,2]").toString())).isEqualTo(Ack.INVALID)
        assertThat(PermissionScripts.parseAck(JsonPrimitive("{}").toString())).isEqualTo(Ack.INVALID)
        assertThat(PermissionScripts.parseAck(JsonPrimitive("{\"ack\":1}").toString())).isEqualTo(Ack.INVALID)
        assertThat(PermissionScripts.parseAck(JsonPrimitive("{\"ack\":\"OK\"}").toString())).isEqualTo(Ack.INVALID)
    }

    // ------------------------------------------------------------------ ChatScripts
    @Test
    fun `T-CHAT-01 chat script JSON-encodes quotes newlines and closing script tags as a JS string`() {
        val text = "Halo \"Muse\"\nbaris dua\\path </script><script>alert('x')</script>\r\n\u2028 emoji \uD83D\uDE00"
        val script = ChatScripts.build(text)
        val expectedLiteral = JsonPrimitive(text).toString()
        assertThat(script).contains("var text = $expectedLiteral;")
        // The raw newline / CR from the user text never appears inside the JS string literal.
        val varLine = script.lines().first { it.contains("var text = ") }
        assertThat(varLine).doesNotContain("\r")
        assertThat(varLine).contains("\\n")
        assertThat(varLine).contains("\\r")
        assertThat(varLine).contains("\\\"Muse\\\"")
        assertThat(varLine).contains("</script>") // tags stay inside the JSON string literal, harmless to evaluateJavascript
        assertThat(script).contains("[data-testid=\"chat-composer\"]")
        assertThat(script).contains("textarea[data-chat-input]")
        assertThat(script).contains("HTMLTextAreaElement.prototype")
        assertThat(script).contains("new Event('input', { bubbles: true })")
        assertThat(script).contains("[data-testid=\"chat-send\"]")
        // Live muse.ai composer contract (2026-12): hatch composer root, aria-label Message, Send button.
        assertThat(script).contains("[data-hatch-composer-root=\"true\"] textarea")
        assertThat(script).contains("textarea[aria-label=\"Message\"]")
        assertThat(script).contains("textarea[placeholder=\"Message\"]")
        assertThat(script).contains("[data-hatch-composer-action=\"send\"] button")
        assertThat(script).contains("button[aria-label=\"Send\"]")
        assertThat(script).contains("chat_send_message")
        assertThat(script).contains("submit.click()")
        assertThat(script).contains("new KeyboardEvent('keydown'")
        assertThat(script).contains("JSON.stringify({ ack: 'ok' })")
        assertThat(script).contains("JSON.stringify({ ack: 'notFound' })")
        assertThat(script).contains("JSON.stringify({ ack: 'error' })")
        // Escape breakout attempt: a text trying to close the string cannot produce executable raw quotes.
        val evil = "\"; alert(1); //"
        val evilScript = ChatScripts.build(evil)
        assertThat(evilScript).contains("var text = ${JsonPrimitive(evil).toString()};")
        assertThat(evilScript).doesNotContain("var text = \"\"; alert(1); //\";")
        assertThat(ChatScripts.MAX_LENGTH).isEqualTo(2000)
    }

    @Test
    fun `chat ack parsing shares the permission ack parser`() {
        assertThat(ChatScripts.parseAck(JsonPrimitive("{\"ack\":\"ok\"}").toString())).isEqualTo(Ack.OK)
        assertThat(ChatScripts.parseAck(JsonPrimitive("{\"ack\":\"notFound\"}").toString())).isEqualTo(Ack.NOT_FOUND)
        assertThat(ChatScripts.parseAck(JsonPrimitive("{\"ack\":\"error\"}").toString())).isEqualTo(Ack.ERROR)
        assertThat(ChatScripts.parseAck("nope")).isEqualTo(Ack.INVALID)
    }

    // ------------------------------------------------------------------ MuseScripts
    @Test
    fun `MuseScripts are versioned and reference the shared selectors`() {
        assertThat(MuseScripts.VERSION).isEqualTo(MuseSelectors.VERSION)
        assertThat(MuseSelectors.VERSION).isEqualTo(2)
        val probe = MuseScripts.probeScript()
        assertThat(probe).contains("selectorVersion: ${MuseSelectors.VERSION}")
        assertThat(probe).contains("hasLoginForm")
        assertThat(probe).contains("hasLoggedInMarker")
        assertThat(probe).contains("document.title")
        // Selectors from MuseSelectors are embedded as JSON strings.
        for (sel in MuseSelectors.LOGIN_FORM + MuseSelectors.LOGGED_IN_MARKER) {
            assertThat(probe).contains(JsonPrimitive(sel).toString())
        }
        // Live muse.ai DOM markers verified on 2026-12-29 (logged-in "hatch" shell + landing auth pane).
        for (sel in listOf(
            "[data-testid=\"hatch-dock-rail\"]",
            "[data-testid=\"hatch-chat-switcher-trigger\"]",
            "[data-testid=\"hatch-dock-more\"]",
            "[data-hatch-composer-root=\"true\"]",
            "nav[aria-label=\"Main navigation\"]",
        )) {
            assertThat(MuseSelectors.LOGGED_IN_MARKER).contains(sel)
        }
        for (sel in listOf(
            "[data-testid=\"native-auth-access-pane\"]",
            "input[placeholder*=\"Mobile number or email\" i]",
            "input[autocomplete=\"username webauthn\"]",
        )) {
            assertThat(MuseSelectors.LOGIN_FORM).contains(sel)
        }

        val extract = MuseScripts.extractScript
        assertThat(extract).contains("JSON.stringify({ schema: 1, loggedIn: loggedIn, tokens: tokens, unread: unread, permission: permission, preview: preview })")
        assertThat(extract).contains("[data-permission-id]")
        assertThat(extract).contains("[data-testid=\"token-balance\"]")
        assertThat(extract).contains("data-requested-at")
        assertThat(extract).contains("schema: 1, loggedIn: false")
        assertThat(extract).contains("document.querySelectorAll")
        // Live muse.ai extraction hooks (2026-12): approval cards. Preview scraping from the chat
        // log was removed because it matched unrelated short labels; gateway preview is authoritative.
        assertThat(extract).contains("[data-testid=\"hatch-inline-approval-card\"]")
        assertThat(extract).contains("[data-preview-text]")
        assertThat(extract).doesNotContain("Chat messages")
        assertThat(extract).doesNotContain(".sr-only")
        // Approval extraction: aria-label request name, button-label cleanup, review-in-details skip.
        assertThat(extract).contains("Approval requests? (?:for|including)")
        assertThat(extract).contains("btnLabels")
        assertThat(extract).contains("lc.querySelectorAll('button')")
        assertThat(extract).contains("review in details")
        // The shared versioned selector lists drive loggedIn detection inside extract too.
        assertThat(extract).contains(JsonPrimitive("[data-testid=\"hatch-dock-rail\"]").toString())
        assertThat(extract).contains(JsonPrimitive("[data-testid=\"native-auth-access-pane\"]").toString())

        val identity = MuseScripts.identityScript
        assertThat(identity).contains("[data-testid=\"account-name\"]")
        assertThat(identity).contains("[data-testid=\"account-email\"]")
        assertThat(identity).contains("JSON.stringify({ name: name, hint: hint })")
    }

    // ------------------------------------------------------------------ ActivityPoller
    private class FakeBridge : SessionJsBridge {
        var open = true
        var url: String? = "https://muse.ai/"
        val calls = mutableListOf<Triple<String, String, Long>>()
        var handler: (suspend (String) -> AppResult<String>)? = null
        var result: AppResult<String> = AppResult.Failure(AppError.Unexpected("TIMEOUT"))

        override fun isSessionOpen(accountId: String): Boolean = open
        override suspend fun evaluate(accountId: String, script: String, timeoutMs: Long): AppResult<String> {
            calls += Triple(accountId, script, timeoutMs)
            return handler?.invoke(script) ?: result
        }

        override fun currentUrl(accountId: String): String? = url
    }

    private val validPayload = """{"schema":1,"loggedIn":true,"tokens":480,"unread":2}"""

    private fun poller(
        bridge: FakeBridge,
        clock: FakeClock,
        applied: MutableList<Triple<String, ActivitySnapshot, Long>> = mutableListOf(),
        applyResult: Boolean = true,
    ): Pair<ActivityPoller, MutableList<Triple<String, ActivitySnapshot, Long>>> {
        val p = ActivityPoller(
            accountId = "acc-1",
            bridge = bridge,
            refresh = { accountId, snapshot, fetchedAt ->
                applied += Triple(accountId, snapshot, fetchedAt)
                applyResult
            },
            clock = clock,
        )
        return p to applied
    }

    @Test
    fun `poller fails with SessionUnavailable when no session is attached`() = runTest {
        val bridge = FakeBridge().apply { open = false }
        val clock = FakeClock(1_000L)
        val (p, applied) = poller(bridge, clock)
        val res = p.refresh(force = true)
        assertThat(res).isEqualTo(AppResult.Failure(AppError.SessionUnavailable))
        assertThat(bridge.calls).isEmpty()
        assertThat(applied).isEmpty()
        assertThat(p.stale.value).isFalse()
        assertThat(p.canAutoExtract()).isTrue()
    }

    @Test
    fun `poller extracts parses persists and records success`() = runTest {
        val bridge = FakeBridge().apply { result = AppResult.Success(validPayload) }
        val clock = FakeClock(10_000L)
        val (p, applied) = poller(bridge, clock)
        assertThat(p.canAutoExtract()).isTrue() // no attempt yet

        val res = p.refresh(force = false)
        val snap = (res as AppResult.Success).value
        assertThat(snap.loggedIn).isTrue()
        assertThat(snap.tokens).isEqualTo(480)
        assertThat(snap.unread).isEqualTo(2)
        assertThat(bridge.calls).hasSize(1)
        assertThat(bridge.calls[0].first).isEqualTo("acc-1")
        assertThat(bridge.calls[0].second).isEqualTo(MuseScripts.extractScript)
        assertThat(bridge.calls[0].third).isEqualTo(2_000L)
        assertThat(applied).containsExactly(Triple("acc-1", snap, 10_000L))
        assertThat(p.lastSnapshot).isEqualTo(snap)
        assertThat(p.lastSuccessAt).isEqualTo(10_000L)
        assertThat(p.stale.value).isFalse()
        assertThat(p.canAutoExtract(10_000L)).isFalse()
        assertThat(p.canAutoExtract(14_999L)).isFalse()
        assertThat(p.canAutoExtract(15_000L)).isTrue()
    }

    @Test
    fun `poller throttles automatic extractions for 5s and returns the last snapshot`() = runTest {
        val bridge = FakeBridge().apply { result = AppResult.Success(validPayload) }
        val clock = FakeClock(10_000L)
        val (p, applied) = poller(bridge, clock)
        p.refresh().let { assertThat(it).isInstanceOf(AppResult.Success::class.java) }
        clock.advance(4_999L)
        // Within throttle: cached snapshot returned without touching the bridge or the refresh callback.
        val cached = p.refresh()
        assertThat(cached).isEqualTo(AppResult.Success(p.lastSnapshot))
        assertThat(bridge.calls).hasSize(1)
        assertThat(applied).hasSize(1)
        // force bypasses the throttle.
        val forced = p.refresh(force = true)
        assertThat(forced).isInstanceOf(AppResult.Success::class.java)
        assertThat(bridge.calls).hasSize(2)
        assertThat(applied).hasSize(2)
        // Throttle window restarts from the forced attempt.
        clock.advance(5_000L)
        assertThat(p.canAutoExtract()).isTrue()
        p.refresh()
        assertThat(bridge.calls).hasSize(3)
    }

    @Test
    fun `poller returns SessionUnavailable within throttle when no snapshot was ever captured`() = runTest {
        val bridge = FakeBridge().apply { result = AppResult.Failure(AppError.Unexpected("TIMEOUT")) }
        val clock = FakeClock(10_000L)
        val (p, _) = poller(bridge, clock)
        // First attempt + its retry both fail (virtual 1.5 s retry delay).
        val first = p.refresh()
        assertThat(first).isInstanceOf(AppResult.Failure::class.java)
        assertThat(bridge.calls).hasSize(2)
        // Still within the throttle window measured from the attempt start.
        clock.advance(1_000L)
        assertThat(p.canAutoExtract()).isFalse()
        val second = p.refresh()
        assertThat(second).isEqualTo(AppResult.Failure(AppError.SessionUnavailable))
        assertThat(bridge.calls).hasSize(2)
        // force still attempts.
        p.refresh(force = true)
        assertThat(bridge.calls).hasSize(4)
    }

    @Test
    fun `poller retries once after 1500ms and succeeds on the retry`() = runTest {
        val bridge = FakeBridge()
        var n = 0
        bridge.handler = {
            n++
            if (n == 1) AppResult.Failure(AppError.Unexpected("TIMEOUT")) else AppResult.Success(validPayload)
        }
        val clock = FakeClock(20_000L)
        val (p, applied) = poller(bridge, clock)
        val t0 = testScheduler.currentTime
        val res = p.refresh(force = true)
        assertThat(res).isInstanceOf(AppResult.Success::class.java)
        assertThat(bridge.calls).hasSize(2)
        assertThat(testScheduler.currentTime - t0).isEqualTo(1_500L)
        assertThat(applied).hasSize(1)
        assertThat(p.stale.value).isFalse()
        assertThat(p.lastSnapshot).isNotNull()
    }

    @Test
    fun `poller becomes stale after three consecutive failed extractions and recovers on success`() = runTest {
        val bridge = FakeBridge().apply { result = AppResult.Failure(AppError.Unexpected("TIMEOUT")) }
        val clock = FakeClock(30_000L)
        val (p, applied) = poller(bridge, clock)

        // Failure #1 (2 bridge attempts: initial + retry). Not stale yet.
        assertThat(p.refresh(force = true)).isInstanceOf(AppResult.Failure::class.java)
        assertThat(bridge.calls).hasSize(2)
        assertThat(p.stale.value).isFalse()

        // Failure #2 (parse error counts as failure too).
        bridge.result = AppResult.Success("not-json")
        assertThat(p.refresh(force = true)).isInstanceOf(AppResult.Failure::class.java)
        assertThat(bridge.calls).hasSize(4)
        assertThat(p.stale.value).isFalse()

        // Failure #3 -> stale.
        bridge.result = AppResult.Failure(AppError.UpdateRejected(id.musemulti.app.core.UpdateErrorCode.NETWORK, retryable = true))
        assertThat(p.refresh(force = true)).isInstanceOf(AppResult.Failure::class.java)
        assertThat(bridge.calls).hasSize(6)
        assertThat(p.stale.value).isTrue()
        assertThat(applied).isEmpty()
        assertThat(ActivityPoller.STALE_AFTER_FAILURES).isEqualTo(3)

        // A success resets the streak and clears stale.
        bridge.result = AppResult.Success(validPayload)
        val ok = p.refresh(force = true)
        assertThat(ok).isInstanceOf(AppResult.Success::class.java)
        assertThat(p.stale.value).isFalse()
        assertThat(applied).hasSize(1)
        assertThat(p.lastSuccessAt).isEqualTo(clock.now)

        // Two more failures do not mark stale again because the streak restarted at zero.
        bridge.result = AppResult.Failure(AppError.Unexpected("TIMEOUT"))
        p.refresh(force = true)
        p.refresh(force = true)
        assertThat(p.stale.value).isFalse()
    }

    @Test
    fun `poller keeps last snapshot and logs when refresh rejects a stale snapshot`() = runTest {
        val logs = mutableListOf<String>()
        val bridge = FakeBridge().apply { result = AppResult.Success(validPayload) }
        val clock = FakeClock(40_000L)
        val p = ActivityPoller(
            accountId = "acc-1",
            bridge = bridge,
            refresh = { _, _, _ -> false },
            clock = clock,
            log = id.musemulti.app.core.SafeLog { tag, msg -> logs += "$tag:$msg" },
        )
        val res = p.refresh(force = true)
        assertThat(res).isInstanceOf(AppResult.Success::class.java)
        assertThat(p.lastSnapshot).isNotNull()
        assertThat(p.stale.value).isFalse()
        assertThat(logs).hasSize(1)
        assertThat(logs[0]).contains("Refresh rejected")
        // No snapshot content or URL leaks into the log.
        assertThat(logs[0]).doesNotContain("muse.ai")
        assertThat(logs[0]).doesNotContain("480")
    }
}
