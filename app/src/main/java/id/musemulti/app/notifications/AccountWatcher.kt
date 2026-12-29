package id.musemulti.app.notifications

import id.musemulti.app.data.prefs.PreferencesRepository
import id.musemulti.app.gateway.GatewayConnection
import id.musemulti.app.gateway.GatewayConstants
import id.musemulti.app.gateway.GatewayCredentials
import id.musemulti.app.gateway.GatewayHttpResponse
import id.musemulti.app.gateway.GatewayProbeException
import id.musemulti.app.gateway.MuseControlPlane
import id.musemulti.app.gateway.MuseGatewayException
import id.musemulti.app.gateway.gatewayWebSocketClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder
import java.security.MessageDigest

internal object SessionKeys {
    const val MAIN = "m"
    fun side(sessionId: String): String = "s:" + sha256Hex(sessionId).take(16)

    internal fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(digest.size * 2)
        for (b in digest) out.append(String.format("%02x", b.toInt() and 0xff))
        return out.toString()
    }
}

/** Fixed-capacity insertion-ordered set of recently handled assistant message keys. */
internal class SeenIdCache(private val maxEntries: Int = 512) {
    private val map = LinkedHashMap<String, Boolean>()

    @Synchronized
    fun contains(key: String): Boolean = map.containsKey(key)

    /** Atomically records [key]; returns true only for the first caller. */
    @Synchronized
    fun markIfNew(key: String): Boolean {
        if (map.containsKey(key)) return false
        rememberLocked(key)
        return true
    }

    @Synchronized
    fun remember(key: String) {
        if (!map.containsKey(key)) rememberLocked(key)
    }

    private fun rememberLocked(key: String) {
        map[key] = true
        while (map.size > maxEntries) {
            val it = map.entries.iterator()
            if (!it.hasNext()) break
            it.next()
            it.remove()
        }
    }

    @Synchronized
    fun size(): Int = map.size
}

internal interface CursorStore {
    suspend fun load(accountId: String): Map<String, Long>
    suspend fun save(accountId: String, cursors: Map<String, Long>)
}

internal class PrefsCursorStore(private val prefs: PreferencesRepository) : CursorStore {
    override suspend fun load(accountId: String): Map<String, Long> =
        prefs.notificationCursors()[accountId].orEmpty()

    override suspend fun save(accountId: String, cursors: Map<String, Long>) {
        prefs.saveNotificationCursors(accountId, cursors)
    }
}

internal interface GatewaySession {
    val isOpen: Boolean
    val lastInboundAtMs: Long

    suspend fun get(path: String, timeoutMs: Long = 20_000L): GatewayHttpResponse
    suspend fun post(path: String, body: String, timeoutMs: Long = 20_000L): GatewayHttpResponse
    fun subscribe(path: String, body: String)
    fun close()
}

internal interface AccountGateway {
    suspend fun open(
        cookie: String,
        onRecord: (JsonObject) -> Unit,
        onClosed: (String) -> Unit,
    ): GatewaySession
}

internal class LiveAccountGateway(
    private val userAgent: String = GatewayConstants.USER_AGENT,
    private val controlPlane: MuseControlPlane = MuseControlPlane(MuseControlPlane.defaultClient(), userAgent),
) : AccountGateway {
    private val wsClient = gatewayWebSocketClient()

    override suspend fun open(
        cookie: String,
        onRecord: (JsonObject) -> Unit,
        onClosed: (String) -> Unit,
    ): GatewaySession = withContext(Dispatchers.IO) {
        val creds: GatewayCredentials = try {
            controlPlane.fetchCredentials(cookie)
        } catch (e: GatewayProbeException) {
            throw MuseGatewayException(e.safeCode, authFailure = e.safeCode.contains("signed_out"))
        }
        val connection = GatewayConnection(wsClient, creds, userAgent, onRecord, onClosed)
        connection.connect()
        RealGatewaySession(connection)
    }
}

private class RealGatewaySession(private val connection: GatewayConnection) : GatewaySession {
    override val isOpen: Boolean get() = connection.isOpen
    override val lastInboundAtMs: Long get() = connection.lastInboundAtMs

    override suspend fun get(path: String, timeoutMs: Long): GatewayHttpResponse =
        connection.unary("GET", path, null, timeoutMs)

    override suspend fun post(path: String, body: String, timeoutMs: Long): GatewayHttpResponse =
        connection.unary("POST", path, body, timeoutMs)

    override fun subscribe(path: String, body: String) {
        connection.subscribe(path, body)
    }

    override fun close() {
        connection.close()
    }
}

internal data class WatcherAccount(val id: String, val name: String)

internal data class WatcherPolicy(
    val sweepIntervalMs: Long = 30_000L,
    val debounceMs: Long = 1_500L,
    val heartbeatIntervalMs: Long = 20_000L,
    val heartbeatTimeoutMs: Long = 60_000L,
    val backoffMinMs: Long = 5_000L,
    val backoffMaxMs: Long = 120_000L,
    val authBackoffMs: Long = 300_000L,
    val maxPagesPerPoll: Int = 5,
    val pollLimit: Int = 15,
    val discoveryLimit: Int = 20,
)

internal data class WatcherPreview(
    val text: String,
    val atMs: Long,
    val unreadDelta: Int = 0,
)

internal class WatcherDisconnected(reason: String) : Exception(reason)

/**
 * Keeps one eligible Muse account observed through the read-only hatch gateway:
 * baselines cursors silently, subscribes to realtime chat events, polls main + side chat
 * histories for completeness, and reports completed assistant replies through [deliver].
 *
 * It never stores or logs cookies, tokens, URLs, session ids, message ids or chat content.
 */
internal class AccountWatcher(
    private val accountId: String,
    private val profileName: String,
    private val cookieReader: suspend (String) -> String?,
    private val gateway: AccountGateway,
    private val cursors: CursorStore,
    private val accountInfo: suspend () -> WatcherAccount?,
    private val isSuppressed: (String) -> Boolean,
    private val deliver: suspend (WatcherAccount, Long) -> Unit,
    private val onPreview: suspend (WatcherPreview) -> Unit = {},
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val policy: WatcherPolicy = WatcherPolicy(),
    private val log: (String) -> Unit = {},
) {
    private val seen = SeenIdCache(512)
    private val sweepMutex = Mutex()
    private var sessionsBaselined = false
    private var baselineDoneAtMs = 0L

    /** Reconnects forever until cancelled. */
    suspend fun run() {
        var backoff = policy.backoffMinMs
        while (true) {
            val startedAt = clock()
            val failure: Exception? = try {
                val info = accountInfo() ?: return
                watchOnce(info)
                null
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                e
            }
            val authFailure = (failure is MuseGatewayException && failure.authFailure) ||
                (failure is WatcherDisconnected && failure.message?.startsWith("auth:") == true)
            val waitMs = when {
                authFailure -> policy.authBackoffMs
                failure == null -> policy.backoffMinMs
                else -> backoff
            }
            if (failure == null || clock() - startedAt > policy.heartbeatTimeoutMs) {
                backoff = policy.backoffMinMs
            } else if (!authFailure) {
                backoff = (backoff * 2).coerceAtMost(policy.backoffMaxMs)
            }
            log("connection ended (${failure?.let { if (it is MuseGatewayException) it.safeCode else it.javaClass.simpleName } ?: "closed"}); retry in ${waitMs}ms")
            delay(waitMs)
        }
    }

    private suspend fun watchOnce(info: WatcherAccount) {
        val cookie = cookieReader(profileName)?.takeIf { it.isNotBlank() }
            ?: throw MuseGatewayException("no_cookie")
        val records = Channel<JsonObject>(Channel.UNLIMITED)
        val closedSignal = CompletableDeferred<String>()
        val sweepTrigger = Channel<Unit>(Channel.CONFLATED)
        val session = gateway.open(
            cookie = cookie,
            onRecord = { records.trySend(it) },
            onClosed = { reason -> closedSignal.complete(reason) },
        )
        try {
            val cursorMap = cursors.load(accountId).toMutableMap()

            // Initial sync runs before subscribing so baseline never races with live records.
            sweepMutex.withLock { syncAndPersist(session, cursorMap, info) }
            if (!sessionsBaselined) {
                sessionsBaselined = true
                baselineDoneAtMs = clock()
            }
            session.subscribe("/chat/subscribe", GatewayConstants.SUBSCRIBE_BODY)
            log("subscribed")

            coroutineScope {
                val closedJob = launch {
                    val reason = closedSignal.await()
                    if (isActive) throw WatcherDisconnected(reason)
                }
                val recordJob = launch {
                    for (record in records) {
                        handleRecord(record, info, sweepTrigger)
                    }
                }
                val sweepJob = launch {
                    while (isActive) {
                        delay(policy.sweepIntervalMs)
                        sweepMutex.withLock { syncAndPersist(session, cursorMap, info) }
                    }
                }
                val debounceJob = launch {
                    for (ignored in sweepTrigger) {
                        delay(policy.debounceMs)
                        sweepMutex.withLock { syncAndPersist(session, cursorMap, info) }
                    }
                }
                val heartbeatJob = launch {
                    while (isActive) {
                        delay(policy.heartbeatIntervalMs)
                        val last = session.lastInboundAtMs
                        if (last > 0 && clock() - last >= policy.heartbeatTimeoutMs) {
                            throw MuseGatewayException("heartbeat_timeout")
                        }
                        val resp = session.post("/api/ping", GatewayConstants.PING_BODY, 15_000L)
                        if (resp.status == 401 || resp.status == 403) {
                            throw MuseGatewayException("ping_auth", authFailure = true, httpStatus = resp.status)
                        }
                    }
                }
                try {
                    closedJob.join()
                } finally {
                    recordJob.cancel()
                    sweepJob.cancel()
                    debounceJob.cancel()
                    heartbeatJob.cancel()
                }
            }
        } finally {
            records.close()
            sweepTrigger.close()
            runCatching { session.close() }
        }
    }

    private suspend fun handleRecord(record: JsonObject, info: WatcherAccount, sweepTrigger: Channel<Unit>) {
        val row = MuseChatParser.parseSubscribeRecord(record) ?: return
        when {
            row.eventName == ChatEventRow.EVENT_ASSISTANT -> {
                if (row.isNotifiableAssistant()) {
                    if (seen.markIfNew(row.eventKey())) {
                        // Completed reply: notify now and schedule a sweep so history cursors catch up.
                        sweepTrigger.trySend(Unit)
                        val delivered = deliverSafe(info, row.timestampMs)
                        row.text?.takeIf { it.isNotBlank() }?.let { text ->
                            emitPreview(
                                WatcherPreview(
                                    text = text,
                                    atMs = row.timestampMs.takeIf { it > 0 } ?: clock(),
                                    unreadDelta = if (delivered) 1 else 0,
                                ),
                            )
                        }
                    }
                }
                // Drafts/deltas are ignored; completion arrives as a completed message.assistant event
                // or via the periodic history sweep.
            }
            row.eventName == ChatEventRow.EVENT_USER -> {
                if (!row.commentary) {
                    row.text?.takeIf { it.isNotBlank() }?.let { text ->
                        emitPreview(WatcherPreview(text, row.timestampMs.takeIf { it > 0 } ?: clock(), 0))
                    }
                }
            }
            row.eventName.startsWith("delta.") -> Unit
            row.eventName in IGNORED_EVENTS -> Unit
            else -> sweepTrigger.trySend(Unit)
        }
    }

    private suspend fun deliverSafe(info: WatcherAccount, timestampMs: Long): Boolean {
        if (isSuppressed(accountId)) return false
        val fresh = accountInfo() ?: return false
        val ts = if (timestampMs > 0) timestampMs else clock()
        deliver(fresh, ts)
        return true
    }

    private suspend fun emitPreview(preview: WatcherPreview) {
        try {
            onPreview(preview)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            // Never log preview text; only the failure class.
            log("preview update failed (${e.javaClass.simpleName})")
        }
    }

    private suspend fun syncAndPersist(session: GatewaySession, cursorMap: MutableMap<String, Long>, info: WatcherAccount) {
        val before = cursorMap.toMap()
        try {
            syncSessions(session, cursorMap, info)
        } finally {
            if (cursorMap != before) {
                runCatching { cursors.save(accountId, cursorMap.toMap()) }
            }
        }
    }

    private suspend fun syncSessions(session: GatewaySession, cursorMap: MutableMap<String, Long>, info: WatcherAccount) {
        val resp = session.get("/api/session/list")
        if (resp.status == 401 || resp.status == 403) {
            throw MuseGatewayException("sessions_auth", authFailure = true, httpStatus = resp.status)
        }
        if (!resp.ok) throw MuseGatewayException("sessions_http_${resp.status}")
        val rows = MuseChatParser.parseSessions(resp.json())
            ?: throw MuseGatewayException("sessions_bad_json")
        // The primary session row carries Muse's own latest-message snippet. It updates the local
        // Home preview silently (no unread increment; new live messages add unread separately).
        rows.filter { it.isPrimary && !it.archived && !it.snippet.isNullOrBlank() }
            .maxByOrNull { it.updatedAtMs }
            ?.let { primary ->
                emitPreview(WatcherPreview(primary.snippet!!, primary.updatedAtMs, 0))
            }
        val sides = rows.filter { !it.isPrimary && !it.archived && it.sessionId.isNotBlank() }.distinctBy { it.sessionId }

        syncSession(session, cursorMap, SessionKeys.MAIN, sessionId = null, info)
        for (row in sides) {
            val key = SessionKeys.side(row.sessionId)
            syncSession(session, cursorMap, key, sessionId = row.sessionId, info)
        }
    }

    private suspend fun syncSession(
        session: GatewaySession,
        cursorMap: MutableMap<String, Long>,
        key: String,
        sessionId: String?,
        info: WatcherAccount,
    ) {
        val existing = cursorMap[key]
        if (existing == null) {
            if (!sessionsBaselined) {
                val page = fetchHistoryPage(session, sessionId, limit = 1, beforeSeq = null)
                val plan = PollPlanner.plan(
                    cursor = 0,
                    events = page.events,
                    baseline = true,
                    nowMs = clock(),
                    isSeen = { false },
                )
                for (k in plan.markSeen) seen.remember(k)
                cursorMap[key] = plan.newCursor
                if (key == SessionKeys.MAIN) {
                    PreviewPicker.latest(page.events)?.let { candidate ->
                        emitPreview(
                            WatcherPreview(
                                text = candidate.text,
                                atMs = candidate.timestampMs.takeIf { it > 0 } ?: clock(),
                                unreadDelta = 0,
                            ),
                        )
                    }
                }
                return
            }
            // Newly discovered side session while the watcher is already running.
            val page = fetchHistoryPage(session, sessionId, limit = policy.discoveryLimit, beforeSeq = null)
            val floor = maxOf(baselineDoneAtMs - PollPlanner.DISCOVERY_SKEW_MS, 0L)
            val plan = PollPlanner.plan(
                cursor = 0,
                events = page.events,
                discoveryMinTimestampMs = floor,
                nowMs = clock(),
                isSeen = { k -> seen.contains(k) },
            )
            applyPlan(plan, page.events, info, cursorBefore = 0L)
            cursorMap[key] = plan.newCursor
            return
        }

        val events = pollHistory(session, sessionId, existing)
        if (events.isEmpty()) return
        val plan = PollPlanner.plan(
            cursor = existing,
            events = events,
            nowMs = clock(),
            isSeen = { k -> seen.contains(k) },
        )
        applyPlan(plan, events, info, cursorBefore = existing)
        if (plan.newCursor != existing) {
            cursorMap[key] = plan.newCursor
        }
    }

    private suspend fun applyPlan(
        plan: PollPlan,
        events: List<ChatEventRow>,
        info: WatcherAccount,
        cursorBefore: Long,
    ) {
        var deliveredCount = 0
        if (plan.notify.isNotEmpty()) {
            val tsBySeq = HashMap<Long, Long>()
            for (row in events) {
                val ts = row.timestampMs
                if (ts > 0) {
                    val prev = tsBySeq[row.seq]
                    if (prev == null || prev <= 0) tsBySeq[row.seq] = ts
                }
            }
            for (det in plan.notify) {
                if (seen.markIfNew(det.key)) {
                    if (deliverSafe(info, tsBySeq[det.seq] ?: 0L)) deliveredCount++
                }
            }
        }
        for (k in plan.markSeen) seen.remember(k)
        val fresh = events.filter { it.seq > cursorBefore }
        PreviewPicker.latest(fresh)?.let { candidate ->
            emitPreview(
                WatcherPreview(
                    text = candidate.text,
                    atMs = candidate.timestampMs.takeIf { it > 0 } ?: clock(),
                    unreadDelta = deliveredCount,
                ),
            )
        }
    }

    private suspend fun pollHistory(session: GatewaySession, sessionId: String?, cursor: Long): List<ChatEventRow> {
        val collected = ArrayList<ChatEventRow>()
        var before: Long? = null
        var pages = 0
        while (pages < policy.maxPagesPerPoll) {
            val page = fetchHistoryPage(session, sessionId, policy.pollLimit, before)
            pages++
            collected += page.events
            val oldest = page.events.minOfOrNull { it.seq } ?: break
            if (!page.hasMore || oldest <= cursor) break
            if (before != null && oldest >= before) break
            before = oldest
        }
        return collected
    }

    private suspend fun fetchHistoryPage(
        session: GatewaySession,
        sessionId: String?,
        limit: Int,
        beforeSeq: Long?,
    ): HistoryPage {
        val url = buildString {
            append("/chat/history?limit=").append(limit)
            if (!sessionId.isNullOrBlank()) {
                append("&session_id=").append(URLEncoder.encode(sessionId, "UTF-8"))
            }
            if (beforeSeq != null) append("&before_seq=").append(beforeSeq)
        }
        val resp = session.get(url)
        if (resp.status == 401 || resp.status == 403) {
            throw MuseGatewayException("history_auth", authFailure = true, httpStatus = resp.status)
        }
        if (!resp.ok) throw MuseGatewayException("history_http_${resp.status}")
        return MuseChatParser.parseHistory(resp.json()) ?: throw MuseGatewayException("history_bad_json")
    }

    private companion object {
        val IGNORED_EVENTS = setOf(
            "model_lock.updated",
            "agent.status",
            "task.status",
            "approvals.snapshot",
            "connection.pong",
            "ping",
            "pong",
        )
    }
}
