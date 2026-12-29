package id.musemulti.app.notifications

import id.musemulti.app.gateway.GatewayHttpResponse
import id.musemulti.app.gateway.MuseGatewayException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

private fun sessionRow(
    id: String,
    isPrimary: Boolean = false,
    isThread: Boolean = false,
    archived: Boolean = false,
): JsonObject = buildJsonObject {
    put("session_id", id)
    put("is_primary", isPrimary)
    put("is_thread", isThread)
    put("archived", archived)
}

private fun assistantRow(
    seq: Long,
    messageId: String,
    timestampMs: Long,
    status: String? = "completed",
    commentary: Boolean = false,
    commentaryChannel: Boolean = false,
): JsonObject = buildJsonObject {
    put("event_name", "message.assistant")
    put("seq", seq)
    put("message_id", messageId)
    put("role", "assistant")
    put("occurred_at_ms", timestampMs)
    put("payload", buildJsonObject {
        if (status != null) put("status", status)
        put("display_text_updated_at_ms", timestampMs)
        if (commentary) put("is_commentary", true)
        if (commentaryChannel) put("channel", "commentary")
    })
}

private fun draftRow(seq: Long, messageId: String, timestampMs: Long): JsonObject =
    assistantRow(seq, messageId, timestampMs, status = null)

private fun completedRow(seq: Long, messageId: String, timestampMs: Long): JsonObject =
    assistantRow(seq, messageId, timestampMs)

private fun subscribeEvent(event: String, seq: Long): JsonObject = buildJsonObject {
    put("type", "event")
    put("event", event)
    put("seq", seq)
    put("ts_ms", 1L)
    put("payload", buildJsonObject {})
}

private fun subscribeAssistant(seq: Long, messageId: String, timestampMs: Long): JsonObject = buildJsonObject {
    put("type", "event")
    put("event", "message.assistant")
    put("seq", seq)
    put("ts_ms", timestampMs)
    put("payload", buildJsonObject {
        put("message_id", messageId)
        put("status", "completed")
        put("display_text_updated_at_ms", timestampMs)
    })
}

private fun JsonObject.seqLong(): Long = (this["seq"] as JsonPrimitive).long

private class FakeBackend {
    val sessions = mutableListOf<JsonObject>()
    val mainEvents = mutableListOf<JsonObject>()
    val sideEvents = mutableMapOf<String, MutableList<JsonObject>>()
    val historyRequests = Collections.synchronizedList(mutableListOf<String>())

    @Synchronized
    fun addSession(row: JsonObject) {
        sessions += row
    }

    @Synchronized
    fun addMain(row: JsonObject) {
        mainEvents += row
    }

    @Synchronized
    fun replaceMain(seq: Long, row: JsonObject) {
        mainEvents.removeAll { it.seqLong() == seq }
        mainEvents += row
    }

    @Synchronized
    fun setSide(id: String, rows: List<JsonObject>) {
        sideEvents[id] = rows.toMutableList()
    }

    @Synchronized
    fun handle(path: String): GatewayHttpResponse = when {
        path == "/api/session/list" -> {
            val result = buildJsonObject {
                put("sessions", JsonArray(sessions.toList()))
            }
            ok(result)
        }
        path.startsWith("/chat/history") -> {
            historyRequests += path
            val query = path.substringAfter("?", "")
            val params = query.split("&").filter { it.contains("=") }.associate {
                it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
            }
            val limit = params["limit"]?.toIntOrNull() ?: 15
            val sessionId = params["session_id"]
            val before = params["before_seq"]?.toLongOrNull()
            val source = if (sessionId == null) mainEvents else sideEvents[sessionId].orEmpty()
            val filtered = source.filter { before == null || it.seqLong() < before }.sortedByDescending { it.seqLong() }
            val page = filtered.take(limit)
            val result = buildJsonObject {
                put("chat_events", JsonArray(page))
                put("has_more", filtered.size > limit)
            }
            ok(result)
        }
        else -> GatewayHttpResponse(404, "{}".toByteArray())
    }

    private fun ok(result: JsonObject): GatewayHttpResponse {
        val body = buildJsonObject {
            put("ok", true)
            put("result", result)
        }
        return GatewayHttpResponse(200, body.toString().toByteArray())
    }
}

private class FakeCursorStore : CursorStore {
    val saved = mutableMapOf<String, Map<String, Long>>()
    var saves = 0

    override suspend fun load(accountId: String): Map<String, Long> = saved[accountId].orEmpty()

    override suspend fun save(accountId: String, cursors: Map<String, Long>) {
        saves++
        saved[accountId] = cursors.toMap()
    }
}

private class FakeSession(
    private val backend: FakeBackend,
    private val onRecord: (JsonObject) -> Unit,
    private val onClosed: (String) -> Unit,
) : GatewaySession {
    @Volatile
    var closed = false

    @Volatile
    var subscribed = false

    val getCalls = Collections.synchronizedList(mutableListOf<String>())
    val postCalls = Collections.synchronizedList(mutableListOf<String>())

    override val isOpen: Boolean get() = !closed
    override val lastInboundAtMs: Long get() = System.currentTimeMillis()

    override suspend fun get(path: String, timeoutMs: Long): GatewayHttpResponse {
        getCalls += path
        return backend.handle(path)
    }

    override suspend fun post(path: String, body: String, timeoutMs: Long): GatewayHttpResponse {
        postCalls += path
        return GatewayHttpResponse(200, """{"ok":true}""".toByteArray())
    }

    override fun subscribe(path: String, body: String) {
        subscribed = true
    }

    override fun close() {
        closed = true
    }

    fun emit(record: JsonObject) = onRecord(record)

    /** Simulates the server or socket ending the connection. */
    fun simulateClose(reason: String) {
        closed = true
        onClosed(reason)
    }
}

private class FakeGateway(private val backend: FakeBackend) : AccountGateway {
    @Volatile
    var session: FakeSession? = null

    val openCalls = AtomicInteger(0)

    @Volatile
    var failAuthOnce = false

    override suspend fun open(
        cookie: String,
        onRecord: (JsonObject) -> Unit,
        onClosed: (String) -> Unit,
    ): GatewaySession {
        openCalls.incrementAndGet()
        if (failAuthOnce) {
            failAuthOnce = false
            throw MuseGatewayException("signed_out", authFailure = true)
        }
        val s = FakeSession(backend, onRecord, onClosed)
        session = s
        return s
    }

    suspend fun awaitSubscribed(timeoutMs: Long = 5_000): FakeSession {
        awaitUntil(timeoutMs) { session?.subscribed == true }
        return session!!
    }
}

private suspend fun awaitUntil(timeoutMs: Long = 5_000, condition: () -> Boolean) {
    withTimeout(timeoutMs) {
        while (!condition()) delay(5)
    }
}

private class Harness(
    val backend: FakeBackend = FakeBackend(),
    var now: Long = 1_000_000L,
) {
    val cursors = FakeCursorStore()
    val gateway = FakeGateway(backend)
    var account: WatcherAccount? = WatcherAccount("acc1", "Muse")
    var suppressed = false
    val delivered = Collections.synchronizedList(mutableListOf<Pair<String, Long>>())
    val logs = Collections.synchronizedList(mutableListOf<String>())

    val policy = WatcherPolicy(
        sweepIntervalMs = 60_000L,
        debounceMs = 20L,
        heartbeatIntervalMs = 60_000L,
        heartbeatTimeoutMs = 120_000L,
        backoffMinMs = 50L,
        backoffMaxMs = 200L,
        authBackoffMs = 60_000L,
    )

    fun watcher(accountId: String = "acc1"): AccountWatcher = AccountWatcher(
        accountId = accountId,
        profileName = "profile-1",
        cookieReader = { "hatch_sess=test" },
        gateway = gateway,
        cursors = cursors,
        accountInfo = { account },
        isSuppressed = { suppressed },
        deliver = { info, ts -> delivered += info.id to ts },
        clock = { now },
        policy = policy,
        log = { msg -> logs += msg },
    )

    /** Starts the watcher in a background coroutine and waits for the initial sync + subscribe. */
    suspend fun start(accountId: String = "acc1"): Pair<AccountWatcher, Job> {
        val w = watcher(accountId)
        val job = CoroutineScope(Dispatchers.Default).launch { w.run() }
        gateway.awaitSubscribed()
        return w to job
    }
}

/** JVM tests for the read-only account watcher using an in-memory fake gateway. */
class AccountWatcherTest {

    @Test
    fun `baseline is silent persists cursor and later completed reply notifies once`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        backend.addMain(completedRow(10, "m10", 500_000))
        val h = Harness(backend)
        val (_, job) = h.start()
        try {
            val s = h.gateway.awaitSubscribed()
            assertEquals(mapOf("m" to 10L), h.cursors.saved["acc1"])
            assertTrue(h.delivered.isEmpty())
            assertTrue(s.getCalls.any { it.startsWith("/chat/history?limit=1") })

            // A new completed reply lands in history; any non-ignored event triggers the debounce sweep.
            backend.addMain(completedRow(14, "m14", h.now + 1_000))
            s.emit(subscribeEvent("conversation.updated", 15))
            awaitUntil { h.delivered.size == 1 }
            awaitUntil { h.cursors.saved["acc1"]?.get("m") == 14L }
            assertEquals("acc1" to (h.now + 1_000), h.delivered[0])

            // A second sweep does not notify again.
            s.emit(subscribeEvent("conversation.updated", 16))
            delay(150)
            assertEquals(1, h.delivered.size)
            assertEquals(14L, h.cursors.saved["acc1"]?.get("m"))
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `live completed assistant event notifies immediately and dedupes with history sweep`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        val h = Harness(backend)
        val (_, job) = h.start()
        try {
            val s = h.gateway.awaitSubscribed()
            assertEquals(mapOf("m" to 0L), h.cursors.saved["acc1"])

            backend.addMain(completedRow(20, "m20", h.now + 500))
            s.emit(subscribeAssistant(20, "m20", h.now + 500))
            awaitUntil { h.delivered.size == 1 }
            assertEquals("acc1" to (h.now + 500), h.delivered[0])
            awaitUntil { h.cursors.saved["acc1"]?.get("m") == 20L }

            // Ignored events (delta, user message) never raise notifications.
            s.emit(subscribeEvent("delta.text", 21))
            s.emit(subscribeEvent("message.user", 22))
            delay(150)
            assertEquals(1, h.delivered.size)
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `streaming draft is not notified and holds the cursor until it completes`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        backend.addMain(completedRow(10, "m10", 900_000))
        val h = Harness(backend)
        val (_, job) = h.start()
        try {
            val s = h.gateway.awaitSubscribed()
            backend.addMain(draftRow(11, "m11", h.now))
            backend.addMain(completedRow(12, "m12", h.now + 10))
            s.emit(subscribeEvent("conversation.updated", 12))
            delay(200)
            assertTrue(h.delivered.isEmpty())
            assertEquals(10L, h.cursors.saved["acc1"]?.get("m"))

            // The draft finishes: both replies become notifiable and the cursor advances.
            backend.replaceMain(11, completedRow(11, "m11", h.now + 50))
            s.emit(subscribeEvent("conversation.updated", 13))
            awaitUntil { h.delivered.size == 2 }
            awaitUntil { h.cursors.saved["acc1"]?.get("m") == 12L }
            assertEquals(listOf(h.now + 50, h.now + 10), h.delivered.map { it.second })
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `commentary, failed and cancelled responses are ignored`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        val h = Harness(backend)
        val (_, job) = h.start()
        try {
            val s = h.gateway.awaitSubscribed()
            backend.addMain(assistantRow(11, "c11", h.now, commentary = true))
            backend.addMain(assistantRow(12, "c12", h.now + 1, commentaryChannel = true))
            backend.addMain(assistantRow(13, "f13", h.now + 2, status = "failed"))
            backend.addMain(assistantRow(14, "x14", h.now + 3, status = "cancelled"))
            s.emit(subscribeEvent("conversation.updated", 14))
            awaitUntil { h.cursors.saved["acc1"]?.get("m") == 14L }
            delay(100)
            assertTrue(h.delivered.isEmpty())
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `newly discovered side session notifies only recent replies`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        val h = Harness(backend)
        val (_, job) = h.start()
        try {
            val s = h.gateway.awaitSubscribed()
            assertEquals(mapOf("m" to 0L), h.cursors.saved["acc1"])

            backend.addSession(sessionRow("side-1", isPrimary = false, isThread = true))
            backend.setSide(
                "side-1",
                listOf(
                    completedRow(1, "old", 900_000),
                    completedRow(2, "fresh", 995_000),
                    draftRow(3, "draft", 1_000_000),
                ),
            )
            s.emit(subscribeEvent("conversation.updated", 4))
            awaitUntil { h.delivered.size == 1 }
            val key = SessionKeys.side("side-1")
            awaitUntil { h.cursors.saved["acc1"]?.get(key) == 3L }
            assertEquals("acc1" to 995_000L, h.delivered[0])
            assertEquals(0L, h.cursors.saved["acc1"]?.get("m"))
            assertTrue(s.getCalls.any { it.contains("session_id=side-1") })
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `suppressed account still advances cursor without delivering`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        val h = Harness(backend)
        h.suppressed = true
        val (_, job) = h.start()
        try {
            val s = h.gateway.awaitSubscribed()
            backend.addMain(completedRow(21, "m21", h.now + 5))
            s.emit(subscribeEvent("conversation.updated", 22))
            awaitUntil { h.cursors.saved["acc1"]?.get("m") == 21L }
            delay(100)
            assertTrue(h.delivered.isEmpty())

            // Unsuppressing does not replay an already-consumed message.
            h.suppressed = false
            s.emit(subscribeEvent("conversation.updated", 23))
            delay(150)
            assertTrue(h.delivered.isEmpty())
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `auth failure logs a safe code and waits for the long backoff`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        val h = Harness(backend)
        h.gateway.failAuthOnce = true
        val w = h.watcher()
        val job = CoroutineScope(Dispatchers.Default).launch { w.run() }
        try {
            awaitUntil { h.gateway.openCalls.get() == 1 }
            delay(250)
            assertEquals(1, h.gateway.openCalls.get())
            assertTrue(h.delivered.isEmpty())
            assertTrue(h.cursors.saved.isEmpty())
            assertTrue(h.logs.any { it.contains("signed_out") })
            assertTrue(h.logs.none { it.contains("hatch_sess") })
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `removed account stops watching after the connection ends`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        val h = Harness(backend)
        val (_, job) = h.start()
        try {
            val s = h.gateway.session!!
            h.account = null
            s.simulateClose("account_removed")
            awaitUntil { job.isCompleted }
            assertEquals(1, h.gateway.openCalls.get())
            assertTrue(h.delivered.isEmpty())
        } finally {
            job.cancelAndJoin()
        }
    }
}
