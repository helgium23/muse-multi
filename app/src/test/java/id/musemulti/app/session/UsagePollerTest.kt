package id.musemulti.app.session

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.SafeLog
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.testutil.FakeClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * L0 - [UsagePoller] throttle/cache/error handling and runtime action-id rediscovery.
 * Also covers [UsageActionIdStore].
 */
class UsagePollerTest {
    private class FakeUsageBridge : SessionJsBridge {
        var open = true
        var fetchStart: AppResult<String> = AppResult.Success("""{"ack":"started"}""")
        var discoveryStart: AppResult<String> = AppResult.Success("""{"ack":"started"}""")
        val stateReads = ArrayDeque<AppResult<String>>()
        val discoveryReads = ArrayDeque<AppResult<String>>()
        var onStateRead: (suspend () -> Unit)? = null
        val calls = mutableListOf<Triple<String, String, Long>>()
        val fetchScripts = mutableListOf<String>()

        override fun isSessionOpen(accountId: String): Boolean = open

        override suspend fun evaluate(accountId: String, script: String, timeoutMs: Long): AppResult<String> {
            calls += Triple(accountId, script, timeoutMs)
            return when {
                script == UsageScripts.readScript -> {
                    onStateRead?.invoke()
                    stateReads.removeFirstOrNull() ?: AppResult.Failure(AppError.Unexpected("TIMEOUT"))
                }
                script == UsageScripts.readDiscoveryScript ->
                    discoveryReads.removeFirstOrNull() ?: AppResult.Failure(AppError.Unexpected("TIMEOUT"))
                script == UsageScripts.discoveryScript -> discoveryStart
                script.contains("'next-action'") -> {
                    fetchScripts += script
                    fetchStart
                }
                else -> AppResult.Failure(AppError.Unexpected("unexpected_script"))
            }
        }

        override fun currentUrl(accountId: String): String? = "https://muse.ai/"
        fun countOf(script: String): Int = calls.count { it.second == script }
    }

    private fun okState(balance: Long, total: Long = 160_000_000L): AppResult<String> =
        AppResult.Success(
            """{"schema":1,"ok":true,"subscription":{"topupTotal":$total,"topupBalance":$balance}}""",
        )

    private val pending = AppResult.Success("""{"schema":1,"pending":true}""")

    private fun failureState(code: String): AppResult<String> =
        AppResult.Success("""{"schema":1,"ok":false,"error":"$code"}""")

    private fun discoveryFound(id: String): AppResult<String> =
        AppResult.Success("""{"schema":1,"ok":true,"actionId":"$id"}""")

    private val discoveryNotFound = AppResult.Success("""{"schema":1,"ok":false,"error":"not_found"}""")
    private val discoveryPending = AppResult.Success("""{"schema":1,"pending":true}""")

    private class Harness(
        val bridge: FakeUsageBridge,
        val clock: FakeClock,
        val poller: UsagePoller,
        val applied: MutableList<Triple<String, UsageSnapshot, Long>>,
        val logs: MutableList<String>,
    )

    private fun harness(
        bridge: FakeUsageBridge = FakeUsageBridge(),
        clock: FakeClock = FakeClock(10_000L),
        storedId: String? = UsageScripts.DEFAULT_ACTION_ID,
        onStored: (String) -> Unit = {},
        applyResult: Boolean = true,
        maxPolls: Int = 45,
        pollIntervalMs: Long = 150L,
        discoveryCooldownMs: Long = 60_000L,
    ): Harness {
        val applied = mutableListOf<Triple<String, UsageSnapshot, Long>>()
        val logs = mutableListOf<String>()
        val poller = UsagePoller(
            accountId = "acc-1",
            bridge = bridge,
            refresh = { id, snapshot, fetchedAt ->
                applied += Triple(id, snapshot, fetchedAt)
                applyResult
            },
            clock = clock,
            actionId = { storedId ?: UsageScripts.DEFAULT_ACTION_ID },
            onActionId = { onStored(it) },
            log = SafeLog { tag, msg -> logs += "$tag:$msg" },
            pollIntervalMs = pollIntervalMs,
            maxPolls = maxPolls,
            discoveryCooldownMs = discoveryCooldownMs,
        )
        return Harness(bridge, clock, poller, applied, logs)
    }

    @Test
    fun `T-TOK-10 refresh polls the in-page slot until success persists and records the snapshot`() = runTest {
        val h = harness()
        h.bridge.stateReads += pending
        h.bridge.stateReads += okState(balance = 159_718_222L)
        val t0 = testScheduler.currentTime

        val res = h.poller.refresh(force = false)

        assertThat(res).isEqualTo(
            AppResult.Success(UsageSnapshot(tokensLeft = 3_992_955_550L, tokensTotal = 4_000_000_000L)),
        )
        // fetch script start + 1 pending read + 1 successful read; the 150 ms poll delay ran once.
        assertThat(h.bridge.fetchScripts).hasSize(1)
        assertThat(h.bridge.fetchScripts[0]).contains("'next-action': \"${UsageScripts.DEFAULT_ACTION_ID}\"")
        assertThat(h.bridge.countOf(UsageScripts.readScript)).isEqualTo(2)
        assertThat(testScheduler.currentTime - t0).isEqualTo(150L)
        assertThat(h.bridge.calls.all { it.first == "acc-1" && it.third == 1_500L }).isTrue()

        val snap = (res as AppResult.Success).value
        assertThat(h.applied).containsExactly(Triple("acc-1", snap, 10_000L))
        assertThat(h.poller.lastSnapshot).isEqualTo(snap)
        assertThat(h.poller.lastSuccessAt).isEqualTo(10_000L)
        assertThat(h.poller.lastErrorCode).isNull()
        assertThat(h.logs).isEmpty()
    }

    @Test
    fun `T-TOK-11 refresh throttles automatic calls for 5s returns cached snapshot and force bypasses`() = runTest {
        val h = harness()
        h.bridge.stateReads += okState(balance = 100L)
        assertThat(h.poller.canAutoFetch()).isTrue()
        h.poller.refresh().let { assertThat(it).isInstanceOf(AppResult.Success::class.java) }
        assertThat(h.bridge.calls).hasSize(2)
        assertThat(h.applied).hasSize(1)
        assertThat(h.poller.canAutoFetch(14_999L)).isFalse()
        assertThat(h.poller.canAutoFetch(15_000L)).isTrue()

        h.clock.advance(4_999L)
        val cached = h.poller.refresh(force = false)
        assertThat(cached).isEqualTo(AppResult.Success(UsageSnapshot(2_500L, 4_000_000_000L)))
        assertThat(h.bridge.calls).hasSize(2)
        assertThat(h.applied).hasSize(1)

        h.bridge.stateReads += okState(balance = 200L)
        val forced = h.poller.refresh(force = true)
        assertThat(forced).isEqualTo(AppResult.Success(UsageSnapshot(5_000L, 4_000_000_000L)))
        assertThat(h.bridge.calls).hasSize(4)
        assertThat(h.applied).hasSize(2)
        assertThat(h.poller.lastSnapshot).isEqualTo(UsageSnapshot(5_000L, 4_000_000_000L))
    }

    @Test
    fun `T-TOK-12 failure keeps the last known tokens and reports a sanitized UpdateRejected`() = runTest {
        val h = harness()
        h.bridge.stateReads += okState(balance = 100L)
        h.poller.refresh().let { assertThat(it).isInstanceOf(AppResult.Success::class.java) }
        val firstSnapshot = h.poller.lastSnapshot
        assertThat(firstSnapshot).isNotNull()

        // Within throttle and no snapshot yet -> SessionUnavailable; covered in the next test.
        // HTTP 500 on a later attempt: last snapshot stays, no apply call, no leakage in logs.
        h.clock.advance(5_000L)
        h.bridge.stateReads += failureState("http_500")
        val httpFail = h.poller.refresh(force = false)
        assertThat(httpFail).isEqualTo(
            AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.VALIDATION, retryable = false, detail = "http_500")),
        )
        assertThat(h.poller.lastSnapshot).isEqualTo(firstSnapshot)
        assertThat(h.poller.lastSuccessAt).isEqualTo(10_000L)
        assertThat(h.poller.lastErrorCode).isEqualTo("http_500")
        assertThat(h.applied).hasSize(1)
        assertThat(h.logs.last()).contains("http_500")
        assertThat(h.logs.last()).doesNotContain("100")
        assertThat(h.logs.last()).doesNotContain("2500")

        // Network failures are flagged retryable/network for consistency with update errors.
        h.bridge.stateReads += failureState("network")
        val netFail = h.poller.refresh(force = true)
        assertThat(netFail).isEqualTo(
            AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true, detail = "network")),
        )
        assertThat(h.poller.lastSnapshot).isEqualTo(firstSnapshot)
        assertThat(h.poller.lastSuccessAt).isEqualTo(10_000L)
        assertThat(h.applied).hasSize(1)
    }

    @Test
    fun `T-TOK-13 refresh without session or snapshot inside throttle returns SessionUnavailable`() = runTest {
        val closed = harness()
        closed.bridge.open = false
        assertThat(closed.poller.refresh(force = true)).isEqualTo(AppResult.Failure(AppError.SessionUnavailable))
        assertThat(closed.bridge.calls).isEmpty()
        assertThat(closed.poller.canAutoFetch()).isTrue()

        val h = harness()
        h.bridge.stateReads += failureState("bad_response")
        assertThat(h.poller.refresh(force = false)).isInstanceOf(AppResult.Failure::class.java)
        assertThat(h.bridge.calls).hasSize(2)
        // Throttle window is measured from the attempt start even when it failed.
        h.clock.advance(1_000L)
        assertThat(h.poller.canAutoFetch()).isFalse()
        assertThat(h.poller.refresh(force = false)).isEqualTo(AppResult.Failure(AppError.SessionUnavailable))
        assertThat(h.bridge.calls).hasSize(2)
        // Force bypasses the throttle.
        h.bridge.stateReads += okState(balance = 10L)
        assertThat(h.poller.refresh(force = true)).isInstanceOf(AppResult.Success::class.java)
        assertThat(h.bridge.calls).hasSize(4)
    }

    @Test
    fun `T-TOK-14 bridge errors and poll exhaustion map to stable failure codes`() = runTest {
        // Fetch script cannot even start because the bridge timed out.
        val startTimeout = harness()
        startTimeout.bridge.fetchStart = AppResult.Failure(AppError.Unexpected("TIMEOUT"))
        assertThat(startTimeout.poller.refresh(force = true)).isEqualTo(
            AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true, detail = "timeout")),
        )
        assertThat(startTimeout.bridge.countOf(UsageScripts.readScript)).isEqualTo(0)

        // Bridge reports the session is gone mid-poll.
        val sessionGone = harness()
        sessionGone.bridge.fetchStart = AppResult.Failure(AppError.SessionUnavailable)
        assertThat(sessionGone.poller.refresh(force = true)).isEqualTo(
            AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.VALIDATION, retryable = false, detail = "session")),
        )

        // Read returns a bridge error.
        val readTimeout = harness()
        readTimeout.bridge.stateReads += AppResult.Failure(AppError.Unexpected("TIMEOUT"))
        assertThat(readTimeout.poller.refresh(force = true)).isEqualTo(
            AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true, detail = "timeout")),
        )

        // Malformed state read is a validation failure.
        val garbage = harness()
        garbage.bridge.stateReads += AppResult.Success("not-json")
        assertThat(garbage.poller.refresh(force = true)).isEqualTo(
            AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.VALIDATION, retryable = false, detail = "bad_payload")),
        )

        // Promise never resolves within maxPolls -> timeout.
        val exhausted = harness(maxPolls = 2, pollIntervalMs = 10L)
        exhausted.bridge.stateReads += pending
        exhausted.bridge.stateReads += pending
        val t0 = testScheduler.currentTime
        assertThat(exhausted.poller.refresh(force = true)).isEqualTo(
            AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true, detail = "timeout")),
        )
        assertThat(exhausted.bridge.countOf(UsageScripts.readScript)).isEqualTo(2)
        assertThat(testScheduler.currentTime - t0).isEqualTo(20L)
        assertThat(exhausted.applied).isEmpty()
    }

    @Test
    fun `T-TOK-15 rediscovery runs on rotated action id stores the new id and retries once`() = runTest {
        val newId = "abcdef0123456789abcdef0123456789abcdef01"
        var stored = UsageScripts.DEFAULT_ACTION_ID
        val storeWrites = mutableListOf<String>()
        val bridge = FakeUsageBridge()
        val clock = FakeClock(10_000L)
        bridge.stateReads += failureState("action_not_found")
        bridge.stateReads += okState(balance = 159_718_222L)
        bridge.discoveryReads += discoveryPending
        bridge.discoveryReads += discoveryFound(newId)
        val applied = mutableListOf<Triple<String, UsageSnapshot, Long>>()
        val poller = UsagePoller(
            accountId = "acc-1",
            bridge = bridge,
            refresh = { id, snapshot, fetchedAt -> applied += Triple(id, snapshot, fetchedAt); true },
            clock = clock,
            actionId = { stored },
            onActionId = { storeWrites += it; stored = it },
        )

        val t0 = testScheduler.currentTime
        val res = poller.refresh(force = true)

        assertThat(res).isInstanceOf(AppResult.Success::class.java)
        assertThat(storeWrites).containsExactly(newId)
        assertThat(stored).isEqualTo(newId)
        assertThat(bridge.fetchScripts).hasSize(2)
        assertThat(bridge.fetchScripts[0]).contains("'next-action': \"${UsageScripts.DEFAULT_ACTION_ID}\"")
        assertThat(bridge.fetchScripts[1]).contains("'next-action': \"$newId\"")
        assertThat(bridge.countOf(UsageScripts.discoveryScript)).isEqualTo(1)
        assertThat(bridge.countOf(UsageScripts.readDiscoveryScript)).isEqualTo(2)
        // action_not_found is an immediate state read; only the pending discovery read waited 150 ms.
        assertThat(testScheduler.currentTime - t0).isEqualTo(150L)
        assertThat(applied).hasSize(1)
        assertThat(poller.lastErrorCode).isNull()

        // Subsequent refresh goes straight to the newly stored id (no discovery).
        bridge.stateReads += okState(balance = 200L)
        clock.advance(5_000L)
        poller.refresh(force = false).let { assertThat(it).isInstanceOf(AppResult.Success::class.java) }
        assertThat(bridge.fetchScripts).hasSize(3)
        assertThat(bridge.fetchScripts[2]).contains("'next-action': \"$newId\"")
        assertThat(bridge.countOf(UsageScripts.discoveryScript)).isEqualTo(1)
    }

    @Test
    fun `T-TOK-16 rediscovery with the same id does not retry the fetch`() = runTest {
        val h = harness()
        h.bridge.stateReads += failureState("http_404")
        h.bridge.discoveryReads += discoveryFound(UsageScripts.DEFAULT_ACTION_ID)
        val res = h.poller.refresh(force = true)
        assertThat(res).isEqualTo(
            AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.VALIDATION, retryable = false, detail = "http_404")),
        )
        assertThat(h.bridge.fetchScripts).hasSize(1)
        assertThat(h.bridge.countOf(UsageScripts.discoveryScript)).isEqualTo(1)
        assertThat(h.logs.single()).contains("http_404")
    }

    @Test
    fun `T-TOK-17 rediscovery respects the 60s cooldown after a failed discovery`() = runTest {
        val h = harness(discoveryCooldownMs = 60_000L)
        h.bridge.discoveryReads += discoveryNotFound
        h.bridge.stateReads += failureState("action_not_found")
        assertThat(h.poller.refresh(force = true)).isInstanceOf(AppResult.Failure::class.java)
        assertThat(h.bridge.countOf(UsageScripts.discoveryScript)).isEqualTo(1)
        assertThat(h.bridge.countOf(UsageScripts.readDiscoveryScript)).isEqualTo(1)

        // 5 s later (throttle expired, cooldown active): fetch fails again, discovery is skipped.
        h.clock.advance(5_000L)
        h.bridge.stateReads += failureState("action_not_found")
        assertThat(h.poller.refresh(force = false)).isInstanceOf(AppResult.Failure::class.java)
        assertThat(h.bridge.countOf(UsageScripts.discoveryScript)).isEqualTo(1)

        // After the cooldown, discovery runs again.
        h.clock.advance(60_000L)
        h.bridge.discoveryReads += discoveryNotFound
        h.bridge.stateReads += failureState("action_not_found")
        assertThat(h.poller.refresh(force = false)).isInstanceOf(AppResult.Failure::class.java)
        assertThat(h.bridge.countOf(UsageScripts.discoveryScript)).isEqualTo(2)
        assertThat(h.bridge.countOf(UsageScripts.readDiscoveryScript)).isEqualTo(2)
    }

    @Test
    fun `T-TOK-18 discovery bridge failure is swallowed and the original rejection is returned`() = runTest {
        val h = harness()
        h.bridge.stateReads += failureState("action_not_found")
        h.bridge.discoveryStart = AppResult.Failure(AppError.Unexpected("TIMEOUT"))
        val res = h.poller.refresh(force = true)
        assertThat(res).isEqualTo(
            AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.VALIDATION, retryable = false, detail = "action_not_found")),
        )
        assertThat(h.bridge.fetchScripts).hasSize(1)
        assertThat(h.poller.lastErrorCode).isEqualTo("action_not_found")
    }

    @Test
    fun `T-TOK-19 concurrent refreshes are serialized so in-page slots never interleave`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val bridge = FakeUsageBridge()
        val clock = FakeClock(10_000L)
        bridge.onStateRead = { gate.await() }
        bridge.stateReads += okState(balance = 100L)
        bridge.stateReads += okState(balance = 200L)
        val applied = mutableListOf<Triple<String, UsageSnapshot, Long>>()
        val poller = UsagePoller(
            accountId = "acc-1",
            bridge = bridge,
            refresh = { id, snapshot, fetchedAt -> applied += Triple(id, snapshot, fetchedAt); true },
            clock = clock,
            actionId = { UsageScripts.DEFAULT_ACTION_ID },
        )

        val first = async { poller.refresh(force = true) }
        testScheduler.runCurrent()
        // First refresh is suspended inside its read; fetch + read have been issued.
        assertThat(bridge.calls).hasSize(2)

        val second = async { poller.refresh(force = true) }
        testScheduler.runCurrent()
        // Second refresh waits on the mutex: it must not start a second fetch while the first slot is live.
        assertThat(bridge.calls).hasSize(2)
        assertThat(bridge.fetchScripts).hasSize(1)

        gate.complete(Unit)
        val r1 = first.await()
        val r2 = second.await()
        assertThat(r1).isEqualTo(AppResult.Success(UsageSnapshot(2_500L, 4_000_000_000L)))
        assertThat(r2).isEqualTo(AppResult.Success(UsageSnapshot(5_000L, 4_000_000_000L)))
        assertThat(bridge.calls).hasSize(4)
        assertThat(bridge.fetchScripts).hasSize(2)
        assertThat(applied).hasSize(2)
    }

    @Test
    fun `T-TOK-20 refresh callback rejection still reports success to the caller but logs the drop`() = runTest {
        val h = harness(applyResult = false)
        h.bridge.stateReads += okState(balance = 100L)
        val res = h.poller.refresh(force = true)
        assertThat(res).isInstanceOf(AppResult.Success::class.java)
        assertThat(h.poller.lastSnapshot).isNotNull()
        assertThat(h.logs).hasSize(1)
        assertThat(h.logs[0]).contains("missing account")
        assertThat(h.logs[0]).doesNotContain("2500")
    }

    @Test
    fun `T-TOK-21 UsageActionIdStore falls back to default on missing or invalid and ignores invalid updates`() = runTest {
        var stored: String? = null
        val writes = mutableListOf<String>()
        val store = UsageActionIdStore(read = { stored }, write = { writes += it; stored = it })

        assertThat(store.current()).isEqualTo(UsageScripts.DEFAULT_ACTION_ID)
        stored = "not-an-id"
        assertThat(store.current()).isEqualTo(UsageScripts.DEFAULT_ACTION_ID)
        stored = "A".repeat(40)
        assertThat(store.current()).isEqualTo(UsageScripts.DEFAULT_ACTION_ID)

        store.update("bad\";alert(1)//")
        store.update("A".repeat(40))
        assertThat(writes).isEmpty()
        assertThat(stored).isEqualTo("A".repeat(40))

        val newId = "0123456789abcdef0123456789abcdef01234567"
        store.update(newId)
        assertThat(writes).containsExactly(newId)
        assertThat(store.current()).isEqualTo(newId)
    }
}
