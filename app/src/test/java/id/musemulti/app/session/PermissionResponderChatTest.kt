package id.musemulti.app.session

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.data.db.AppDatabase
import id.musemulti.app.data.db.PendingPermissionEntity
import id.musemulti.app.data.db.SessionStates
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * L1 (Robolectric + in-memory Room) - PermissionResponder (T-PERM-01..11) and ChatController (T-CHAT-01..05)
 * against a fake [SessionJsBridge].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PermissionResponderChatTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private class Env {
        val db: AppDatabase = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()

        suspend fun seedAccount(id: String, state: String = SessionStates.ACTIVE, unread: Int = 0, preview: String? = null) {
            db.accountDao().insert(
                AccountEntity(
                    id = id,
                    name = "Akun $id",
                    label = null,
                    avatarKey = "indigo",
                    profileName = "muse_$id",
                    sessionState = state,
                    tokens = null,
                    unreadCount = unread,
                    isNew = false,
                    previewText = preview,
                    previewAt = null,
                    activityFetchedAt = null,
                    lastOpenedAt = null,
                    createdAt = 1L,
                    updatedAt = 1L,
                    orderIndex = 0,
                    pinIndex = null,
                ),
            )
        }

        suspend fun seedPermission(id: String, accountId: String, action: String = "Kirim email", requestedAt: Long = 100L) {
            db.permissionDao().insert(
                PendingPermissionEntity(
                    id = id,
                    accountId = accountId,
                    action = action,
                    summary = "Laporan mingguan",
                    recipient = "tim@studio.id",
                    subject = "Laporan",
                    bodyPreview = "Isi singkat",
                    requestedAt = requestedAt,
                ),
            )
        }

        fun close() {
            db.close()
        }
    }

    private fun newEnv(): Env = Env()

    private fun ack(value: String): String = JsonPrimitive("{\"ack\":\"$value\"}").toString()

    private class FakeBridge : SessionJsBridge {
        var open = true
        var url: String? = "https://muse.ai/"
        val calls = mutableListOf<Triple<String, String, Long>>()
        var handler: (suspend (String) -> AppResult<String>)? = null
        var result: AppResult<String> = AppResult.Success(JsonPrimitive("{\"ack\":\"ok\"}").toString())

        override fun isSessionOpen(accountId: String): Boolean = open

        override suspend fun evaluate(accountId: String, script: String, timeoutMs: Long): AppResult<String> {
            calls += Triple(accountId, script, timeoutMs)
            return handler?.invoke(script) ?: result
        }

        override fun currentUrl(accountId: String): String? = url
    }

    // =================================================================== PermissionResponder
    @Test
    fun `T-PERM-01 allow happy path evaluates escaped versioned script forces refresh and resolves granted`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a")
            env.seedPermission("p1", "a")
            val bridge = FakeBridge().apply { result = AppResult.Success(ack("ok")) }
            var refreshCalls = 0
            var refreshArg: String? = null
            val responder = PermissionResponder(env.db, bridge, refresh = { acc ->
                refreshCalls++
                refreshArg = acc
                // Refresh sees the post-response page: the permission is gone from the DOM/DB.
                env.db.permissionDao().deleteByAccount(acc)
                true
            })

            val res = responder.respond("a", "p1", PermissionDecision.ALLOW)

            assertThat(res).isEqualTo(RespondResult.Resolved(PermissionDecision.ALLOW))
            assertThat(bridge.calls).hasSize(1)
            val (accountId, script, timeout) = bridge.calls.single()
            assertThat(accountId).isEqualTo("a")
            assertThat(timeout).isEqualTo(5_000L)
            assertThat(script).contains("var id = \"p1\";")
            assertThat(script).contains("var decision = \"allow\";")
            assertThat(script).contains("CSS.escape")
            assertThat(script).contains("[data-permission-id=")
            assertThat(script).contains("[data-muse-action=")
            assertThat(script).contains("btn.click()")
            assertThat(refreshCalls).isEqualTo(1)
            assertThat(refreshArg).isEqualTo("a")
            assertThat(env.db.permissionDao().getByAccount("a")).isEmpty()
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-PERM-02 deny happy path resolves denied and keeps the refreshed preview from Muse`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a", preview = "Lama")
            env.seedPermission("p1", "a")
            val bridge = FakeBridge().apply { result = AppResult.Success(ack("ok")) }
            var refreshCalls = 0
            val responder = PermissionResponder(env.db, bridge, refresh = { acc ->
                refreshCalls++
                env.db.permissionDao().deleteByAccount(acc)
                val accRow = env.db.accountDao().getById(acc)!!
                env.db.accountDao().upsert(accRow.copy(previewText = "Preview terbaru dari Muse", unreadCount = 1))
                true
            })

            val res = responder.respond("a", "p1", PermissionDecision.DENY)

            assertThat(res).isEqualTo(RespondResult.Resolved(PermissionDecision.DENY))
            val script = bridge.calls.single().second
            assertThat(script).contains("var decision = \"deny\";")
            assertThat(script).contains("var id = \"p1\";")
            assertThat(refreshCalls).isEqualTo(1)
            assertThat(env.db.permissionDao().getByAccount("a")).isEmpty()
            val updated = env.db.accountDao().getById("a")!!
            assertThat(updated.previewText).isEqualTo("Preview terbaru dari Muse")
            assertThat(updated.unreadCount).isEqualTo(1)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-PERM-03 unknown permission id refreshes and reports AlreadyResolved without touching the page`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a")
            val bridge = FakeBridge()
            val refreshCalls = mutableListOf<String>()
            val responder = PermissionResponder(env.db, bridge, refresh = { acc -> refreshCalls += acc; true })

            val res = responder.respond("a", "missing", PermissionDecision.ALLOW)

            assertThat(res).isEqualTo(RespondResult.AlreadyResolved)
            assertThat(refreshCalls).containsExactly("a")
            assertThat(bridge.calls).isEmpty() // no script built/evaluated for an unknown permission
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-PERM-04 card already gone in DOM ack notFound reports AlreadyResolved and refreshes`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a")
            env.seedPermission("p1", "a")
            val bridge = FakeBridge().apply { result = AppResult.Success(ack("notFound")) }
            var refreshCalls = 0
            var refreshResult: Boolean? = null
            val responder = PermissionResponder(env.db, bridge, refresh = { acc ->
                refreshCalls++
                refreshResult = true
                env.db.permissionDao().deleteByAccount(acc)
                true
            })

            val res = responder.respond("a", "p1", PermissionDecision.ALLOW)

            assertThat(res).isEqualTo(RespondResult.AlreadyResolved)
            assertThat(bridge.calls).hasSize(1)
            assertThat(refreshCalls).isEqualTo(1)
            assertThat(refreshResult).isTrue()
            assertThat(env.db.permissionDao().getByAccount("a")).isEmpty()
            // In-flight marker was released: a follow-up call does not report IN_FLIGHT.
            val again = responder.respond("a", "p1", PermissionDecision.ALLOW)
            assertThat(again).isEqualTo(RespondResult.AlreadyResolved)
            assertThat(bridge.calls).hasSize(1) // second call short-circuits at the DB check
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-PERM-05 ack timeout reports Failed Timeout keeps the permission and allows retry`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a")
            env.seedPermission("p1", "a")
            val bridge = FakeBridge().apply { result = AppResult.Failure(AppError.Unexpected("TIMEOUT")) }
            var refreshCalls = 0
            val responder = PermissionResponder(env.db, bridge, refresh = { refreshCalls++; true })

            val res = responder.respond("a", "p1", PermissionDecision.ALLOW)

            assertThat(res).isEqualTo(RespondResult.Failed(RespondError.TIMEOUT))
            assertThat(bridge.calls.single().third).isEqualTo(5_000L)
            assertThat(refreshCalls).isEqualTo(0)
            assertThat(env.db.permissionDao().getById("a", "p1")).isNotNull() // still pending
            // The slot is free again: the next tap succeeds.
            bridge.result = AppResult.Success(ack("ok"))
            val retry = responder.respond("a", "p1", PermissionDecision.ALLOW)
            assertThat(retry).isEqualTo(RespondResult.Resolved(PermissionDecision.ALLOW))
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-PERM-06 page change closed session and JS errors fail safely without losing the permission`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a")
            env.seedPermission("p1", "a")
            val bridge = FakeBridge()

            // (a) Page changed while the script was in flight.
            bridge.url = "https://muse.ai/inbox"
            bridge.handler = {
                bridge.url = "https://muse.ai/other"
                AppResult.Success(ack("ok"))
            }
            var refreshCalls = 0
            val responder = PermissionResponder(env.db, bridge, refresh = { refreshCalls++; true })
            val pageChanged = responder.respond("a", "p1", PermissionDecision.ALLOW)
            assertThat(pageChanged).isEqualTo(RespondResult.Failed(RespondError.PAGE_CHANGED))
            assertThat(refreshCalls).isEqualTo(1)
            assertThat(env.db.permissionDao().getById("a", "p1")).isNotNull()

            // (b) Session WebView is closed: no script evaluated.
            bridge.handler = null
            bridge.url = "https://muse.ai/inbox"
            bridge.open = false
            val before = bridge.calls.size
            val closed = responder.respond("a", "p1", PermissionDecision.ALLOW)
            assertThat(closed).isEqualTo(RespondResult.Failed(RespondError.SESSION_UNAVAILABLE))
            assertThat(bridge.calls).hasSize(before)
            assertThat(env.db.permissionDao().getById("a", "p1")).isNotNull()
            bridge.open = true

            // (c) JS error returned by the bridge, ack error and an invalid ack.
            bridge.result = AppResult.Failure(AppError.Unexpected("JS_ERROR"))
            assertThat(responder.respond("a", "p1", PermissionDecision.ALLOW)).isEqualTo(RespondResult.Failed(RespondError.UNKNOWN))
            bridge.result = AppResult.Success(ack("error"))
            assertThat(responder.respond("a", "p1", PermissionDecision.ALLOW)).isEqualTo(RespondResult.Failed(RespondError.UNKNOWN))
            bridge.result = AppResult.Success("garbage")
            assertThat(responder.respond("a", "p1", PermissionDecision.ALLOW)).isEqualTo(RespondResult.Failed(RespondError.UNKNOWN))
            // Bridge reporting the session vanished mid-evaluation.
            bridge.result = AppResult.Failure(AppError.SessionUnavailable)
            assertThat(responder.respond("a", "p1", PermissionDecision.ALLOW)).isEqualTo(RespondResult.Failed(RespondError.SESSION_UNAVAILABLE))
            assertThat(env.db.permissionDao().getById("a", "p1")).isNotNull()
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-PERM-07 double tap while in flight is rejected with IN_FLIGHT and executes once`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a")
            env.seedPermission("p1", "a")
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val bridge = FakeBridge().apply {
                handler = {
                    entered.complete(Unit)
                    gate.await()
                    AppResult.Success(ack("ok"))
                }
            }
            var refreshCalls = 0
            val responder = PermissionResponder(env.db, bridge, refresh = { acc ->
                refreshCalls++
                env.db.permissionDao().deleteByAccount(acc)
                true
            })

            val first = async { responder.respond("a", "p1", PermissionDecision.ALLOW) }
            withTimeout(5_000) { entered.await() }
            // Second tap arrives while the first is still waiting for the page ack.
            val second = responder.respond("a", "p1", PermissionDecision.DENY)
            assertThat(second).isEqualTo(RespondResult.Failed(RespondError.IN_FLIGHT))

            gate.complete(Unit)
            val firstResult = withTimeout(5_000) { first.await() }
            assertThat(firstResult).isEqualTo(RespondResult.Resolved(PermissionDecision.ALLOW))
            assertThat(bridge.calls).hasSize(1) // single execution
            assertThat(refreshCalls).isEqualTo(1)
            assertThat(env.db.permissionDao().getByAccount("a")).isEmpty()
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-PERM-08 ack ok with failed refresh reports AckedRefreshFailed and a later refresh resolves it`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a")
            env.seedPermission("p1", "a")
            val bridge = FakeBridge().apply { result = AppResult.Success(ack("ok")) }
            var allowRefresh = false
            var refreshCalls = 0
            val responder = PermissionResponder(env.db, bridge, refresh = { acc ->
                refreshCalls++
                if (!allowRefresh) {
                    false
                } else {
                    env.db.permissionDao().deleteByAccount(acc)
                    true
                }
            })

            val first = responder.respond("a", "p1", PermissionDecision.ALLOW)
            assertThat(first).isEqualTo(RespondResult.AckedRefreshFailed(PermissionDecision.ALLOW))
            // Ack was OK so the click happened, but the DB still shows the permission until a refresh succeeds.
            assertThat(env.db.permissionDao().getById("a", "p1")).isNotNull()
            assertThat(refreshCalls).isEqualTo(1)

            // A later refresh (e.g. poller completing) removes the stale card from the DB.
            allowRefresh = true
            val second = responder.respond("a", "p1", PermissionDecision.ALLOW)
            assertThat(second).isEqualTo(RespondResult.Resolved(PermissionDecision.ALLOW))
            assertThat(env.db.permissionDao().getById("a", "p1")).isNull()
            assertThat(refreshCalls).isEqualTo(2)
            assertThat(bridge.calls).hasSize(2)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-PERM-09 weird permission ids are rejected by validation before any script or refresh`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a")
            env.seedPermission("p1", "a")
            val bridge = FakeBridge()
            var refreshCalls = 0
            val responder = PermissionResponder(env.db, bridge, refresh = { refreshCalls++; true })
            val weird = listOf(
                ";alert(1)//",
                "p1\n",
                "p1\r\n",
                "a".repeat(65),
                "",
                "p 1",
                "p\"1",
                "p'1",
                "p1</script>",
                "p1\\x",
                "caf\u00e9",
                "p1=1",
            )
            for (id in weird) {
                val res = responder.respond("a", id, PermissionDecision.ALLOW)
                assertThat(res).isEqualTo(RespondResult.Failed(RespondError.VALIDATION))
            }
            assertThat(bridge.calls).isEmpty() // never evaluated
            assertThat(refreshCalls).isEqualTo(0)
            assertThat(env.db.permissionDao().getByAccount("a").map { it.id }).containsExactly("p1") // untouched
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-PERM-10 network errors map to Failed Network and keep the permission pending`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a")
            env.seedPermission("p1", "a")
            val bridge = FakeBridge().apply {
                result = AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true))
            }
            var refreshCalls = 0
            val responder = PermissionResponder(env.db, bridge, refresh = { refreshCalls++; true })

            val res = responder.respond("a", "p1", PermissionDecision.ALLOW)

            assertThat(res).isEqualTo(RespondResult.Failed(RespondError.NETWORK))
            assertThat(refreshCalls).isEqualTo(0)
            assertThat(env.db.permissionDao().getById("a", "p1")).isNotNull()
            // Still pending and retryable once the connection is back.
            bridge.result = AppResult.Success(ack("ok"))
            assertThat(responder.respond("a", "p1", PermissionDecision.DENY)).isEqualTo(RespondResult.Resolved(PermissionDecision.DENY))
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-PERM-11 late ack after timeout is ignored and leaves state and DB unchanged`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a", preview = "Awal")
            env.seedPermission("p1", "a")
            var refreshCalls = 0
            val bridge = FakeBridge()
            // First evaluate times out; the page "later" produces an ack that nobody is waiting for anymore.
            var lateAckDelivered = false
            bridge.handler = {
                if (!lateAckDelivered) {
                    lateAckDelivered = true
                    AppResult.Failure(AppError.Unexpected("TIMEOUT"))
                } else {
                    AppResult.Success(ack("ok"))
                }
            }
            val responder = PermissionResponder(env.db, bridge, refresh = { refreshCalls++; true })

            val timedOut = responder.respond("a", "p1", PermissionDecision.ALLOW)
            assertThat(timedOut).isEqualTo(RespondResult.Failed(RespondError.TIMEOUT))
            assertThat(refreshCalls).isEqualTo(0)
            assertThat(env.db.permissionDao().getById("a", "p1")).isNotNull()
            assertThat(env.db.accountDao().getById("a")!!.previewText).isEqualTo("Awal")
            assertThat(env.db.accountDao().getById("a")!!.updatedAt).isEqualTo(1L)

            // Even after the late ack has "arrived" the pending permission and preview are unchanged (no callback exists).
            assertThat(env.db.permissionDao().getById("a", "p1")).isNotNull()
            assertThat(refreshCalls).isEqualTo(0)

            // A brand-new user tap is processed normally with the now-available ack.
            var refreshed = false
            val responder2 = PermissionResponder(env.db, bridge, refresh = { acc ->
                refreshCalls++
                env.db.permissionDao().deleteByAccount(acc)
                refreshed = true
                true
            })
            assertThat(responder2.respond("a", "p1", PermissionDecision.ALLOW)).isEqualTo(RespondResult.Resolved(PermissionDecision.ALLOW))
            assertThat(refreshed).isTrue()
            assertThat(env.db.permissionDao().getById("a", "p1")).isNull()
            assertThat(bridge.calls).hasSize(2)
        } finally {
            env.close()
        }
    }

    @Test
    fun `permission responder maps generic JS failures and conflicts to UNKNOWN or IN_FLIGHT`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a")
            env.seedPermission("p1", "a")
            val bridge = FakeBridge()
            val responder = PermissionResponder(env.db, bridge, refresh = { true })

            bridge.result = AppResult.Failure(AppError.Conflict(id.musemulti.app.core.ConflictReason.IN_FLIGHT))
            assertThat(responder.respond("a", "p1", PermissionDecision.ALLOW)).isEqualTo(RespondResult.Failed(RespondError.IN_FLIGHT))
            bridge.result = AppResult.Failure(AppError.Conflict(id.musemulti.app.core.ConflictReason.NAME_TAKEN))
            assertThat(responder.respond("a", "p1", PermissionDecision.ALLOW)).isEqualTo(RespondResult.Failed(RespondError.UNKNOWN))
            bridge.result = AppResult.Failure(AppError.NotFound)
            assertThat(responder.respond("a", "p1", PermissionDecision.ALLOW)).isEqualTo(RespondResult.Failed(RespondError.UNKNOWN))
            bridge.result = AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.VALIDATION, retryable = false))
            assertThat(responder.respond("a", "p1", PermissionDecision.ALLOW)).isEqualTo(RespondResult.Failed(RespondError.UNKNOWN))
        } finally {
            env.close()
        }
    }

    // =================================================================== ChatController
    private fun chat(env: Env, bridge: FakeBridge, refresh: suspend (String) -> Boolean, mode: () -> ChatMode) =
        ChatController(env.db, bridge, refresh, mode)

    @Test
    fun `T-CHAT-01 sendMessage escapes special text fills composer submits and reports Sent`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a", state = SessionStates.ACTIVE)
            val bridge = FakeBridge().apply { result = AppResult.Success(ack("ok")) }
            var refreshCalls = 0
            var refreshArg: String? = null
            val controller = chat(env, bridge, refresh = { acc -> refreshCalls++; refreshArg = acc; true }, mode = { ChatMode.INJECT })
            val text = "Halo \"Muse\"\nbaris dua\r\n</script><script>alert('x')</script> \\ path"
            assertThat(ChatScripts.MAX_LENGTH).isEqualTo(2000)

            val res = controller.sendMessage("a", text)

            assertThat(res).isEqualTo(ChatSendResult.Sent)
            assertThat(bridge.calls).hasSize(1)
            val (accountId, script, timeout) = bridge.calls.single()
            assertThat(accountId).isEqualTo("a")
            assertThat(timeout).isEqualTo(5_000L)
            assertThat(script).contains("var text = ${JsonPrimitive(text)};")
            // The line carrying the text stays a single JS line (no raw newlines in the literal).
            val textLine = script.lines().first { it.contains("var text = ") }
            assertThat(textLine).doesNotContain("\r")
            assertThat(textLine).contains("\\n")
            assertThat(script).contains("[data-testid=\"chat-composer\"]")
            assertThat(script).contains("[data-testid=\"chat-send\"]")
            assertThat(script).contains("input.dispatchEvent(new Event('input', { bubbles: true }))")
            assertThat(script).contains("JSON.stringify({ ack: 'ok' })")
            assertThat(refreshCalls).isEqualTo(1)
            assertThat(refreshArg).isEqualTo("a")
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-CHAT-02 blank and overlong messages are rejected before touching the session and never truncated`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val bridge = FakeBridge().apply { result = AppResult.Success(ack("ok")) }
            var refreshCalls = 0
            val controller = chat(env, bridge, refresh = { refreshCalls++; true }, mode = { ChatMode.INJECT })

            // Blank inputs fail validation even without any account row in the DB.
            for (blank in listOf("", " ", "   ", "\n\t ", "\u2003\u2003")) {
                assertThat(controller.sendMessage("a", blank)).isEqualTo(ChatSendResult.Failed(ChatError.EMPTY))
            }
            assertThat(bridge.calls).isEmpty()

            // > 2000 code points: ASCII and astral code points (emoji count as one code point each).
            assertThat(controller.sendMessage("a", "a".repeat(2001))).isEqualTo(ChatSendResult.Failed(ChatError.TOO_LONG))
            assertThat(controller.sendMessage("a", "\uD83D\uDE00".repeat(2001))).isEqualTo(ChatSendResult.Failed(ChatError.TOO_LONG))
            assertThat(bridge.calls).isEmpty()
            assertThat(refreshCalls).isEqualTo(0)

            // Exactly 2000 code points is accepted and sent in full (no silent truncation).
            env.seedAccount("a")
            val exactAscii = "b".repeat(2000)
            assertThat(controller.sendMessage("a", exactAscii)).isEqualTo(ChatSendResult.Sent)
            assertThat(bridge.calls[0].second).contains("var text = ${JsonPrimitive(exactAscii)};")
            val exactEmoji = "\uD83D\uDE00".repeat(2000)
            assertThat(controller.sendMessage("a", exactEmoji)).isEqualTo(ChatSendResult.Sent)
            assertThat(bridge.calls[1].second).contains("var text = ${JsonPrimitive(exactEmoji)};")
            assertThat(bridge.calls).hasSize(2)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-CHAT-03 missing non active account or closed session reports SessionUnavailable`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val bridge = FakeBridge()
            val controller = chat(env, bridge, refresh = { true }, mode = { ChatMode.INJECT })

            // Missing account row.
            assertThat(controller.sendMessage("ghost", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.SESSION_UNAVAILABLE))

            // Expired and pending accounts cannot send through the bridge.
            env.seedAccount("expired", state = SessionStates.NEEDS_LOGIN)
            env.seedAccount("pending", state = SessionStates.PENDING_LOGIN)
            assertThat(controller.sendMessage("expired", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.SESSION_UNAVAILABLE))
            assertThat(controller.sendMessage("pending", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.SESSION_UNAVAILABLE))

            // ACTIVE account but the session screen/WebView is not open.
            env.seedAccount("active", state = SessionStates.ACTIVE)
            bridge.open = false
            assertThat(controller.sendMessage("active", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.SESSION_UNAVAILABLE))
            assertThat(bridge.calls).isEmpty()

            // Once open, the same input succeeds.
            bridge.open = true
            assertThat(controller.sendMessage("active", "Halo")).isEqualTo(ChatSendResult.Sent)
            assertThat(bridge.calls).hasSize(1)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-CHAT-04 timeout and ack failures report retryable errors refresh is skipped and input can be resent`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a", state = SessionStates.ACTIVE)
            val bridge = FakeBridge()
            var refreshCalls = 0
            val controller = chat(env, bridge, refresh = { refreshCalls++; true }, mode = { ChatMode.INJECT })

            bridge.result = AppResult.Failure(AppError.Unexpected("TIMEOUT"))
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.TIMEOUT))

            bridge.result = AppResult.Failure(AppError.UpdateRejected(UpdateErrorCode.NETWORK, retryable = true))
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.NETWORK))

            bridge.result = AppResult.Failure(AppError.SessionUnavailable)
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.SESSION_UNAVAILABLE))

            bridge.result = AppResult.Failure(AppError.Unexpected("JS_ERROR"))
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.RETRYABLE))

            bridge.result = AppResult.Success(ack("notFound"))
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.RETRYABLE))

            bridge.result = AppResult.Success(ack("error"))
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.RETRYABLE))

            bridge.result = AppResult.Success("not-json")
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.RETRYABLE))

            assertThat(refreshCalls).isEqualTo(0) // failed sends never trigger a refresh
            // Resending the retained text after the errors works.
            bridge.result = AppResult.Success(ack("ok"))
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Sent)
            assertThat(refreshCalls).isEqualTo(1)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-CHAT-05 OPEN_SESSION feature flag reports Unsupported without touching session or database`(): Unit = runBlocking {
        val env = newEnv()
        try {
            var mode = ChatMode.OPEN_SESSION
            val bridge = FakeBridge()
            var refreshCalls = 0
            val controller = chat(env, bridge, refresh = { refreshCalls++; true }, mode = { mode })

            // No account row needed: the mode check short-circuits before any DB/session access.
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.UNSUPPORTED))
            env.seedAccount("a", state = SessionStates.ACTIVE)
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Failed(ChatError.UNSUPPORTED))
            assertThat(bridge.calls).isEmpty()
            assertThat(refreshCalls).isEqualTo(0)

            // Switching the flag back to INJECT enables injection.
            mode = ChatMode.INJECT
            assertThat(controller.sendMessage("a", "Halo")).isEqualTo(ChatSendResult.Sent)
            assertThat(bridge.calls).hasSize(1)
        } finally {
            env.close()
        }
    }

    @Test
    fun `chat send double tap while in flight returns retryable and executes once`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a", state = SessionStates.ACTIVE)
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val bridge = FakeBridge().apply {
                handler = {
                    entered.complete(Unit)
                    gate.await()
                    AppResult.Success(ack("ok"))
                }
            }
            var refreshCalls = 0
            val controller = chat(env, bridge, refresh = { refreshCalls++; true }, mode = { ChatMode.INJECT })

            val first = async { controller.sendMessage("a", "Halo") }
            withTimeout(5_000) { entered.await() }
            assertThat(controller.sendMessage("a", "Halo lagi")).isEqualTo(ChatSendResult.Failed(ChatError.RETRYABLE))
            gate.complete(Unit)
            assertThat(withTimeout(5_000) { first.await() }).isEqualTo(ChatSendResult.Sent)
            assertThat(bridge.calls).hasSize(1)
            assertThat(refreshCalls).isEqualTo(1)
        } finally {
            env.close()
        }
    }
}
