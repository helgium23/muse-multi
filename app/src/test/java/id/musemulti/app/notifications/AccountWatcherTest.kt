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
    snippet: String? = null,
    updatedAtMs: Long = 0L,
): JsonObject = buildJsonObject {
    put("session_id", id)
    put("is_primary", isPrimary)
    put("is_thread", isThread)
    put("archived", archived)
    if (snippet != null) put("snippet", snippet)
    if (updatedAtMs > 0) put("updated_at_ms", updatedAtMs)
}

private fun assistantRow(
    seq: Long,
    messageId: String,
    timestampMs: Long,
    status: String? = "completed",
    commentary: Boolean = false,
    commentaryChannel: Boolean = false,
    text: String? = null,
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
        if (text != null) put("display_text", text)
    })
}

private fun draftRow(seq: Long, messageId: String, timestampMs: Long, text: String? = null): JsonObject =
    assistantRow(seq, messageId, timestampMs, status = null, text = text)

private fun completedRow(seq: Long, messageId: String, timestampMs: Long, text: String? = null): JsonObject =
    assistantRow(seq, messageId, timestampMs, text = text)

private fun userRow(seq: Long, timestampMs: Long, text: String? = null): JsonObject = buildJsonObject {
    put("event_name", "message.user")
    put("seq", seq)
    put("role", "user")
    put("occurred_at_ms", timestampMs)
    put("payload", buildJsonObject {
        if (text != null) put("display_text", text)
    })
}

private fun deltaRow(seq: Long, timestampMs: Long, text: String): JsonObject = buildJsonObject {
    put("event_name", "delta.presentation")
    put("seq", seq)
    put("role", "assistant")
    put("occurred_at_ms", timestampMs)
    put("payload", buildJsonObject {
        put("display_text", text)
        put("display_text_updated_at_ms", timestampMs)
    })
}

private fun subscribeEvent(event: String, seq: Long): JsonObject = buildJsonObject {
    put("type", "event")
    put("event", event)
    put("seq", seq)
    put("ts_ms", 1L)
    put("payload", buildJsonObject {})
}

private fun subscribeAssistant(
    seq: Long,
    messageId: String,
    timestampMs: Long,
    text: String? = null,
): JsonObject = buildJsonObject {
    put("type", "event")
    put("event", "message.assistant")
    put("seq", seq)
    put("ts_ms", timestampMs)
    put("payload", buildJsonObject {
        put("message_id", messageId)
        put("status", "completed")
        put("display_text_updated_at_ms", timestampMs)
        if (text != null) put("display_text", text)
    })
}

private fun subscribeUser(seq: Long, timestampMs: Long, text: String): JsonObject = buildJsonObject {
    put("type", "event")
    put("event", "message.user")
    put("seq", seq)
    put("ts_ms", timestampMs)
    put("payload", buildJsonObject {
        put("message_id", "u$seq")
        put("display_text", text)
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
    val previews = Collections.synchronizedList(mutableListOf<WatcherPreview>())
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
        onPreview = { preview -> previews += preview },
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

    @Test
    fun `baseline previews session snippet then latest history message without unread`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(
            sessionRow("primary", isPrimary = true, snippet = "Snippet sesi", updatedAtMs = 490_000),
        )
        backend.addMain(completedRow(10, "m10", 500_000, text = "Pesan terakhir"))
        val h = Harness(backend)
        val (_, job) = h.start()
        try {
            awaitUntil { h.previews.size >= 2 }
            assertTrue(h.delivered.isEmpty())
            assertEquals("Snippet sesi", h.previews[0].text)
            assertEquals(490_000L, h.previews[0].atMs)
            assertEquals(0, h.previews[0].unreadDelta)
            assertEquals("Pesan terakhir", h.previews[1].text)
            assertEquals(500_000L, h.previews[1].atMs)
            assertEquals(0, h.previews[1].unreadDelta)
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `live completed assistant text previews with unread and sweep does not double count`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        val h = Harness(backend)
        val (_, job) = h.start()
        try {
            val s = h.gateway.awaitSubscribed()
            backend.addMain(completedRow(20, "m20", h.now + 500, text = "Balasan rahasia"))
            s.emit(subscribeAssistant(20, "m20", h.now + 500, text = "Balasan rahasia"))
            awaitUntil { h.delivered.size == 1 }
            awaitUntil { h.previews.any { it.text == "Balasan rahasia" } }
            awaitUntil { h.cursors.saved["acc1"]?.get("m") == 20L }
            delay(100)
            val matching = h.previews.filter { it.text == "Balasan rahasia" }
            assertTrue(matching.isNotEmpty())
            assertEquals(1, matching.sumOf { it.unreadDelta })
            assertTrue(matching.all { it.atMs == h.now + 500 })
            assertTrue(h.logs.none { it.contains("Balasan rahasia") })
            assertTrue(h.previews.none { it.text.contains("hatch_sess") })
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `suppressed assistant and user messages still preview with zero unread`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        val h = Harness(backend)
        h.suppressed = true
        val (_, job) = h.start()
        try {
            val s = h.gateway.awaitSubscribed()
            s.emit(subscribeAssistant(20, "m20", h.now + 500, text = "Balasan saat chat terbuka"))
            awaitUntil { h.previews.any { it.text == "Balasan saat chat terbuka" } }
            assertEquals(0, h.previews.first { it.text == "Balasan saat chat terbuka" }.unreadDelta)

            s.emit(subscribeUser(21, h.now + 600, "Pesan pengguna"))
            awaitUntil { h.previews.any { it.text == "Pesan pengguna" } }
            assertEquals(0, h.previews.first { it.text == "Pesan pengguna" }.unreadDelta)
            assertTrue(h.delivered.isEmpty())
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `history sweep new assistant previews once with unread and safe logs`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        backend.addMain(completedRow(10, "m10", 500_000, text = "Awal"))
        val h = Harness(backend)
        val (_, job) = h.start()
        try {
            val s = h.gateway.awaitSubscribed()
            awaitUntil { h.previews.any { it.text == "Awal" && it.unreadDelta == 0 } }
            backend.addMain(completedRow(14, "m14", h.now + 1_000, text = "Balasan history"))
            s.emit(subscribeEvent("conversation.updated", 15))
            awaitUntil { h.delivered.size == 1 }
            awaitUntil { h.previews.any { it.text == "Balasan history" } }
            awaitUntil { h.cursors.saved["acc1"]?.get("m") == 14L }
            delay(100)
            val matching = h.previews.filter { it.text == "Balasan history" }
            assertEquals(1, matching.sumOf { it.unreadDelta })
            assertEquals(0, h.previews.first { it.text == "Awal" }.unreadDelta)
            assertTrue(h.logs.none { it.contains("Balasan history") })
        } finally {
            job.cancelAndJoin()
        }
    }
}

/** JVM tests for the one-shot background preview syncer (notifications disabled path). */
class PreviewSyncTest {

    @Test
    fun `syncer records primary session snippet silently and closes the session`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true, snippet = "Snippet latar", updatedAtMs = 1234))
        backend.addSession(sessionRow("side", isPrimary = false, isThread = true, snippet = "Snippet thread", updatedAtMs = 9999))
        val gateway = FakeGateway(backend)
        val recorded = mutableListOf<Pair<String, WatcherPreview>>()
        val logs = mutableListOf<String>()
        val syncer = PreviewSyncer(
            accounts = { listOf("acc1" to "p1") },
            cookieReader = { "cookie" },
            gateway = gateway,
            record = { id, preview -> recorded += id to preview },
            log = { logs += it },
        )
        syncer.syncAll()
        assertEquals(1, recorded.size)
        assertEquals("acc1", recorded[0].first)
        assertEquals("Snippet latar", recorded[0].second.text)
        assertEquals(1234L, recorded[0].second.atMs)
        assertEquals(0, recorded[0].second.unreadDelta)
        assertTrue(logs.isEmpty())
        assertTrue(gateway.session!!.closed)
        assertTrue(gateway.session!!.getCalls.none { it.contains("/chat/history") })
        assertTrue(gateway.session!!.getCalls.none { it.contains("subscribe") })
    }

    @Test
    fun `syncer falls back to latest history text and isolates per-account failures without logging content`() = runBlocking {
        val backend = FakeBackend()
        backend.addSession(sessionRow("primary", isPrimary = true))
        backend.addMain(completedRow(1, "old", 100, text = "Lama"))
        backend.addMain(completedRow(2, "new", 200, text = "Balasan terbaru"))
        backend.addMain(deltaRow(3, 300, "Delta bukan pesan"))
        val gateway = FakeGateway(backend)
        val recorded = mutableListOf<Pair<String, WatcherPreview>>()
        val logs = mutableListOf<String>()
        val syncer = PreviewSyncer(
            accounts = { listOf("acc1" to "p1", "acc2" to "p2", "acc3" to "p3") },
            cookieReader = { name ->
                when (name) {
                    "p1" -> "cookie"
                    "p2" -> error("cookie read failed")
                    else -> null
                }
            },
            gateway = gateway,
            record = { id, preview -> recorded += id to preview },
            log = { logs += it },
        )
        syncer.syncAll()
        assertEquals(1, recorded.size)
        assertEquals("acc1", recorded[0].first)
        assertEquals("Balasan terbaru", recorded[0].second.text)
        assertEquals(200L, recorded[0].second.atMs)
        assertEquals(0, recorded[0].second.unreadDelta)
        assertEquals(1, gateway.openCalls.get())
        assertTrue(gateway.session!!.getCalls.any { it.startsWith("/chat/history?limit=5") })
        assertTrue(logs.any { it.contains("acc2") && it.contains("IllegalStateException") })
        assertTrue(logs.none { it.contains("Balasan terbaru") })
        assertTrue(logs.none { it.contains("cookie") })
    }
}
