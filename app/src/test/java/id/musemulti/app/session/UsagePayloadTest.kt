package id.musemulti.app.session

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import org.junit.Test

/**
 * L0 - Muse subscription server-action payload: in-page script contract, state/discovery parsing
 * and token math (`tokens = 25 * topup units`, verified live 2026-12-29).
 */
class UsagePayloadTest {
    // Trimmed real response captured from the live signed-in WebView (2026-12-29).
    private val liveSubscription = """
        {"subscriptionType":"FREE","tier":{"tierId":"hatch_free","name":"Muse Free","tierCode":"HATCH_FREE","isPaid":false,"rank":0},"usage":{"state":"METERED","percentUsed":29,"resetsAt":1798707038,"quotaStatus":"SUFFICIENT"},"statusSubtitle":"Weekly limit resets on Dec 31","usageRowLabel":"Free plan","usageRowValueLabel":"29% used","usageRowFooter":null,"billingSubtitle":null,"topupBalance":159718222,"topupTotal":160000000,"topupRowLabel":"Additional tokens","topupRowValueLabel":"0% used (3.9B tokens left)","topupEligible":true,"isEligibleToPurchase":null,"entryPointCtaLabel":"Upgrade","managementActions":{"primaryCta":null,"managementRows":[]},"complimentaryRedeemPage":null,"complimentaryOffer":null,"agreement":null}
    """.trimIndent()

    private fun state(subscription: String = liveSubscription, ok: Boolean = true): String =
        """{"schema":1,"ok":$ok,"subscription":$subscription}"""

    // ------------------------------------------------------------------ parseState
    @Test
    fun `T-TOK-01 captured live subscription maps topup units to 25x tokens beyond Int range`() {
        val read = UsagePayloadParser.parseState(state(), 1_000L)
        val snap = (read as UsageRead.Success).snapshot
        assertThat(snap.tokensLeft).isEqualTo(3_992_955_550L)
        assertThat(snap.tokensTotal).isEqualTo(4_000_000_000L)
        // The live balance cannot fit in an Int; this is why tokens is Long end-to-end.
        assertThat(snap.tokensLeft).isGreaterThan(Int.MAX_VALUE.toLong())
        assertThat(snap.tokensLeft!! * 100 / snap.tokensTotal!!).isEqualTo(99L)
    }

    @Test
    fun `T-TOK-02 parseState handles pending and state-level failures`() {
        assertThat(UsagePayloadParser.parseState("""{"schema":1,"pending":true}""", 1L))
            .isEqualTo(UsageRead.Pending)
        // Pending wins even if stale fields are present.
        assertThat(UsagePayloadParser.parseState("""{"schema":1,"pending":true,"ok":true}""", 1L))
            .isEqualTo(UsageRead.Pending)
        // Explicit pending false is not pending.
        assertThat(UsagePayloadParser.parseState("""{"schema":1,"pending":false,"ok":false,"error":"timeout"}""", 1L))
            .isEqualTo(UsageRead.Failure("timeout"))
    }

    @Test
    fun `T-TOK-03 parseState classifies rotated action ids and sanitizes error codes`() {
        for (raw in listOf("action_not_found", "http_404")) {
            val f = UsagePayloadParser.parseState("""{"schema":1,"ok":false,"error":"$raw"}""", 1L)
            assertThat(f).isEqualTo(UsageRead.Failure(raw, actionRejected = true))
        }
        // Other HTTP statuses / network / timeout failures are not action-id rejections.
        for (raw in listOf("http_500", "http_401", "network", "timeout", "bad_response", "origin", "exception")) {
            val f = UsagePayloadParser.parseState("""{"schema":1,"ok":false,"error":"$raw"}""", 1L)
            assertThat(f).isEqualTo(UsageRead.Failure(raw, actionRejected = false))
        }
        // Codes with odd content collapse to "unknown" instead of leaking page content.
        assertThat(UsagePayloadParser.parseState("""{"schema":1,"ok":false,"error":"<script>alert(1)</script>"}""", 1L))
            .isEqualTo(UsageRead.Failure("unknown"))
        assertThat(UsagePayloadParser.parseState("""{"schema":1,"ok":false,"error":"UPPER CASE"}""", 1L))
            .isEqualTo(UsageRead.Failure("unknown"))
        assertThat(UsagePayloadParser.parseState("""{"schema":1,"ok":false,"error":404}""", 1L))
            .isEqualTo(UsageRead.Failure("unknown"))
        assertThat(UsagePayloadParser.parseState("""{"schema":1,"ok":false}""", 1L))
            .isEqualTo(UsageRead.Failure("unknown"))
    }

    @Test
    fun `T-TOK-04 parseState rejects malformed schema payloads and bad subscriptions`() {
        val bad = listOf(
            null,
            "",
            "   ",
            "undefined",
            "null",
            "[]",
            "\"text\"",
            "{broken",
            "{\"schema\":1",
            """{"schema":2,"ok":true,"subscription":$liveSubscription}""",
            """{"schema":"1","ok":true,"subscription":$liveSubscription}""",
            """{"schema":1.0,"ok":true,"subscription":$liveSubscription}""",
            """{"ok":true,"subscription":$liveSubscription}""",
            """{"schema":1}""",
            """{"schema":1,"ok":"true","subscription":$liveSubscription}""",
            """{"schema":1,"ok":1,"subscription":$liveSubscription}""",
            """{"schema":1,"pending":"true"}""",
            """{"schema":1,"ok":true}""",
            """{"schema":1,"ok":true,"subscription":null}""",
            """{"schema":1,"ok":true,"subscription":[]}""",
            """{"schema":1,"ok":true,"subscription":"x"}""",
            // Extra huge payload is rejected before JSON parsing (64 KiB cap).
            "{\"schema\":1,\"pad\":\"" + "x".repeat(70_000) + "\"}",
        )
        for (raw in bad) {
            val read = UsagePayloadParser.parseState(raw, 1L)
            assertThat(read).isInstanceOf(UsageRead.Failure::class.java)
        }
    }

    // ------------------------------------------------------------------ parseSubscription
    private fun sub(total: String, balance: String): String =
        """{"topupTotal":$total,"topupBalance":$balance,"tier":{"tierId":"hatch_free"},"usage":{"percentUsed":29}}"""

    private fun parseOk(total: String, balance: String): UsageSnapshot {
        val res = UsagePayloadParser.parseSubscription(
            kotlinx.serialization.json.Json.parseToJsonElement(sub(total, balance)) as kotlinx.serialization.json.JsonObject,
        )
        return (res as AppResult.Success).value
    }

    private fun parseErr(total: String, balance: String): AppError {
        val res = UsagePayloadParser.parseSubscription(
            kotlinx.serialization.json.Json.parseToJsonElement(sub(total, balance)) as kotlinx.serialization.json.JsonObject,
        )
        return (res as AppResult.Failure).error
    }

    @Test
    fun `T-TOK-05 subscription math handles zero pool empty balance clamping and large values`() {
        // No top-up pool: token chip must hide instead of showing a fake 0.
        assertThat(parseOk("0", "0")).isEqualTo(UsageSnapshot(tokensLeft = null, tokensTotal = null))
        assertThat(parseOk("0", "159718222")).isEqualTo(UsageSnapshot(tokensLeft = null, tokensTotal = null))

        // Balance above the total is clamped to the pool size.
        assertThat(parseOk("160000000", "200000000")).isEqualTo(
            UsageSnapshot(tokensLeft = 4_000_000_000L, tokensTotal = 4_000_000_000L),
        )
        // Spent-down pool keeps exact 25x units.
        assertThat(parseOk("160000000", "0")).isEqualTo(
            UsageSnapshot(tokensLeft = 0L, tokensTotal = 4_000_000_000L),
        )
        assertThat(parseOk("160000000", "1")).isEqualTo(
            UsageSnapshot(tokensLeft = 25L, tokensTotal = 4_000_000_000L),
        )
        // Upper accepted bound still cannot overflow Long (1e12 units * 25 = 2.5e13).
        assertThat(parseOk("1000000000000", "1000000000000")).isEqualTo(
            UsageSnapshot(tokensLeft = 25_000_000_000_000L, tokensTotal = 25_000_000_000_000L),
        )
    }

    @Test
    fun `T-TOK-06 subscription math rejects negative string fractional missing and out-of-range fields`() {
        val invalid = listOf(
            sub("-1", "0"),
            sub("100", "-1"),
            sub("\"100\"", "50"),
            sub("100", "\"50\""),
            sub("100.0", "50"),
            sub("1e8", "50000000"),
            sub("null", "50"),
            sub("100", "null"),
            "{\"topupBalance\":50}",
            "{\"topupTotal\":100}",
            sub("1000000000001", "0"),
            sub("100", "1000000000001"),
        )
        for (json in invalid) {
            val res = UsagePayloadParser.parseSubscription(
                kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject,
            )
            assertThat(res).isInstanceOf(AppResult.Failure::class.java)
        }
        assertThat(parseErr("100", "-1")).isInstanceOf(AppError.UpdateRejected::class.java)
    }

    // ------------------------------------------------------------------ discovery parse
    @Test
    fun `T-TOK-07 discovery parser validates schema pending and hex action ids`() {
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"pending":true}"""))
            .isEqualTo(DiscoveryRead.Pending)
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"ok":true,"actionId":"${"a".repeat(40)}"}"""))
            .isEqualTo(DiscoveryRead.Found("a".repeat(40)))
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"ok":true,"actionId":"${"0".repeat(64)}"}"""))
            .isEqualTo(DiscoveryRead.Found("0".repeat(64)))
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"ok":true,"actionId":"${"A".repeat(40)}"}"""))
            .isEqualTo(DiscoveryRead.NotFound("bad_action_id"))
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"ok":true,"actionId":"${"a".repeat(39)}"}"""))
            .isEqualTo(DiscoveryRead.NotFound("bad_action_id"))
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"ok":true,"actionId":"${"a".repeat(65)}"}"""))
            .isEqualTo(DiscoveryRead.NotFound("bad_action_id"))
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"ok":true,"actionId":"abc\";alert(1)//"}"""))
            .isEqualTo(DiscoveryRead.NotFound("bad_action_id"))
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"ok":true,"actionId":123}"""))
            .isEqualTo(DiscoveryRead.NotFound("bad_action_id"))
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"ok":true}"""))
            .isEqualTo(DiscoveryRead.NotFound("bad_action_id"))
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"ok":false,"error":"not_found"}"""))
            .isEqualTo(DiscoveryRead.NotFound("not_found"))
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":1,"ok":false,"error":"<bad>"}"""))
            .isEqualTo(DiscoveryRead.NotFound("unknown"))
        assertThat(UsagePayloadParser.parseDiscovery("""{"schema":2,"ok":true,"actionId":"${"a".repeat(40)}"}"""))
            .isEqualTo(DiscoveryRead.NotFound("bad_schema"))
        assertThat(UsagePayloadParser.parseDiscovery("garbage")).isEqualTo(DiscoveryRead.NotFound("bad_payload"))
        assertThat(UsagePayloadParser.parseDiscovery(null)).isEqualTo(DiscoveryRead.NotFound("bad_payload"))
    }

    // ------------------------------------------------------------------ scripts
    @Test
    fun `T-TOK-08 action id validation accepts only lowercase hex of 40 to 64 chars`() {
        val good = listOf("a".repeat(40), "0123456789abcdef".repeat(4), "f".repeat(64), UsageScripts.DEFAULT_ACTION_ID)
        for (id in good) assertThat(UsageScripts.isValidActionId(id)).isTrue()
        val bad = listOf(
            "",
            "a".repeat(39),
            "a".repeat(65),
            "A".repeat(40),
            "g".repeat(40),
            " ${"a".repeat(40)}",
            "a".repeat(40) + "\n",
            "a".repeat(20) + "\";alert(1)//" + "a".repeat(10),
            "a".repeat(20) + "'" + "a".repeat(19),
            "a".repeat(20) + "/" + "a".repeat(19),
            "a".repeat(20) + "\\" + "a".repeat(19),
            "a".repeat(20) + " " + "a".repeat(19),
            "a".repeat(20) + "\u0000" + "a".repeat(19),
        )
        for (id in bad) {
            assertThat(UsageScripts.isValidActionId(id)).isFalse()
            assertThat(UsageScripts.buildFetchScript(id)).isNull()
        }
        assertThat(UsageScripts.isValidActionId(UsageScripts.DEFAULT_ACTION_ID)).isTrue()
        // The captured live action id is 42 lowercase hex chars (rules allow 40..64).
        assertThat(UsageScripts.DEFAULT_ACTION_ID).hasLength(42)
    }

    @Test
    fun `T-TOK-09 fetch script embeds the verified server action contract and never raw-interpolates ids`() {
        val script = UsageScripts.buildFetchScript(UsageScripts.DEFAULT_ACTION_ID)!!
        assertThat(script).contains("'next-action': \"${UsageScripts.DEFAULT_ACTION_ID}\"")
        assertThat(script).contains("'accept': 'text/x-component'")
        assertThat(script).contains("'content-type': 'text/plain;charset=UTF-8'")
        assertThat(script).contains("body: '[{\"includeAgreement\":true}]'")
        assertThat(script).contains("method: 'POST'")
        assertThat(script).contains("credentials: 'same-origin'")
        assertThat(script).contains("cache: 'no-store'")
        assertThat(script).contains("redirect: 'error'")
        assertThat(script).contains("AbortController")
        assertThat(script).contains("6500")
        assertThat(script).contains("x-nextjs-action-not-found")
        assertThat(script).contains("action_not_found")
        assertThat(script).contains("bad_response")
        assertThat(script).contains("window.__museMultiUsage")
        assertThat(script).contains("location.origin !== 'https://muse.ai'")
        assertThat(script).contains("obj.subscription")
        assertThat(script).contains("JSON.stringify({ ack: 'started' })")
        // Script returns a small ack synchronously; the async result stays in the window slot.
        assertThat(script.trimEnd().endsWith("})()")).isTrue()

        val read = UsageScripts.readScript
        assertThat(read).contains("window.__museMultiUsage")
        assertThat(read).contains("schema: 1, pending: true")
        assertThat(read).contains("window.__museMultiUsage = null")
        assertThat(UsageScripts.readScript).doesNotContain("fetch(")

        val discovery = UsageScripts.discoveryScript
        assertThat(discovery).contains("fetchSubscriptionAction")
        assertThat(discovery).contains("createServerReference")
        assertThat(discovery).contains("window.__museMultiUsageDiscovery")
        assertThat(discovery).contains("window.__museMultiScanned")
        assertThat(discovery).contains("performance.getEntriesByType('resource')")
        assertThat(discovery).contains("script[src]")
        assertThat(discovery).contains("/_next/static/")
        assertThat(discovery).contains("cache: 'force-cache'")
        assertThat(discovery).contains("credentials: 'omit'")
        assertThat(discovery).contains("urls.length < 400")
        assertThat(discovery).contains("JSON.stringify({ ack: 'started' })")

        val readDiscovery = UsageScripts.readDiscoveryScript
        assertThat(readDiscovery).contains("window.__museMultiUsageDiscovery")
        assertThat(readDiscovery).contains("schema: 1, pending: true")
        assertThat(readDiscovery).doesNotContain("fetch(")
    }
}
