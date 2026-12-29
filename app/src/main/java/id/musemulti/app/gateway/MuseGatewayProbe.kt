package id.musemulti.app.gateway

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Safe, content-free summary of one live read-only gateway probe. No cookies, tokens, URLs,
 * message ids, titles, session ids, or message text ever appear here or in logs.
 */
data class ProbeSummary(
    val authOk: Boolean = false,
    val wsOpen: Boolean = false,
    val handshakeOk: Boolean = false,
    val unreadStatus: Int? = null,
    val unreadCount: Int? = null,
    val sessionsStatus: Int? = null,
    val sessionsCount: Int? = null,
    val historyStatus: Int? = null,
    val historyEvents: Int? = null,
    val sideHistoryStatus: Int? = null,
    val sideHistoryEvents: Int? = null,
    val subscribeStatus: Int? = null,
    val subscribeRecords: Int? = null,
    val subscribeEventNames: List<String> = emptyList(),
    /** Structural JSON shapes (key names + value types only, never values). */
    val responseShapes: List<String> = emptyList(),
    val subscribeRecordShapes: List<String> = emptyList(),
    val error: String? = null,
)

/**
 * Experimental read-only probe for the Muse hatch gateway (Noise XX + protobuf transport).
 * Uses only GET/read-style calls and never calls mark_seen, chat.stream, or any mutating method.
 */
object MuseGatewayProbe {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun probe(cookieHeader: String, subscribeMillis: Long = 4000L): ProbeSummary {
        var summary = ProbeSummary()
        var socket: GatewaySocket? = null
        try {
            val control = MuseControlPlane(MuseControlPlane.defaultClient(), USER_AGENT)
            val creds = control.fetchCredentials(cookieHeader)
            summary = summary.copy(authOk = true)

            val wsClient = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .pingInterval(0, TimeUnit.MILLISECONDS)
                .build()
            socket = GatewaySocket(wsClient, creds, USER_AGENT)
            socket.connect(15_000L)
            summary = summary.copy(wsOpen = true)

            val initiator = NoiseXXInitiator()
            // hatch_vm message 1 payload: protobuf field 1 = 32-byte freshness nonce.
            val freshnessNonce = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            val payload1 = ProtoWriter().bytes(1, freshnessNonce).finish()
            socket.send(initiator.writeMessage1(payload1))
            val reply = socket.requireBinary(10_000L)
            initiator.readMessage2(reply)
            socket.send(initiator.writeMessage3())
            val (tx, rx) = initiator.split()
            initiator.clear()
            val transport = NoiseTransport(tx, rx)
            summary = summary.copy(handshakeOk = true)

            val shapes = ArrayList<String>()

            // 1) chat.unread_count (GET /chat/unread-count)
            val unread = socket.unary(transport, "GET", "/chat/unread-count")
            val unreadCount = parseUnreadCount(unread.body, unread.status)
            summary = summary.copy(unreadStatus = unread.status, unreadCount = unreadCount)
            shapes += "unread=" + jsonShape(parseJson(unread.body))

            // 2) sessions.list (GET /api/session/list)
            val sessions = socket.unary(transport, "GET", "/api/session/list")
            val sessionRows = parseSessions(sessions.body, sessions.status)
            summary = summary.copy(
                sessionsStatus = sessions.status,
                sessionsCount = sessionRows?.size,
            )
            shapes += "sessions=" + jsonShape(parseJson(sessions.body))

            // 3) chat.history main chat (GET /chat/history?limit=3)
            val history = socket.unary(transport, "GET", "/chat/history?limit=3")
            val historyEvents = parseHistoryCount(history.body, history.status)
            summary = summary.copy(historyStatus = history.status, historyEvents = historyEvents)
            shapes += "history=" + jsonShape(parseJson(history.body))

            // 4) chat.history for one side chat when present (read-only, never mark_seen)
            val sideSessionId = sessionRows
                ?.firstOrNull { it.isSideThread && !it.sessionId.isNullOrBlank() }
                ?.sessionId
                ?: sessionRows?.firstOrNull { !it.sessionId.isNullOrBlank() && !it.isPrimary }?.sessionId
            if (!sideSessionId.isNullOrBlank()) {
                val encoded = URLEncoder.encode(sideSessionId, "UTF-8")
                val side = socket.unary(transport, "GET", "/chat/history?limit=1&session_id=$encoded")
                summary = summary.copy(
                    sideHistoryStatus = side.status,
                    sideHistoryEvents = parseHistoryCount(side.body, side.status),
                )
                shapes += "sideHistory=" + jsonShape(parseJson(side.body))
            }

            // 5) chat.subscribe (POST /chat/subscribe) — short observation window, event names only.
            val subscribeBody = buildJsonObject {
                put(
                    "capabilities",
                    JsonArray(
                        listOf(
                            JsonPrimitive("hotel_results"),
                            JsonPrimitive("chat_cancel"),
                            JsonPrimitive("delta_stream"),
                            JsonPrimitive("custom_reactions"),
                        )
                    )
                )
            }.toString()
            val sub = socket.observeSubscription(
                transport = transport,
                path = "/chat/subscribe",
                jsonBody = subscribeBody,
                observeMillis = subscribeMillis,
            )
            summary = summary.copy(
                subscribeStatus = sub.status,
                subscribeRecords = sub.records,
                subscribeEventNames = sub.eventNames,
                responseShapes = shapes,
                subscribeRecordShapes = sub.recordShapes,
            )
        } catch (e: GatewayProbeException) {
            summary = summary.copy(error = e.safeCode)
        } catch (e: Exception) {
            summary = summary.copy(error = "unexpected:${e.javaClass.simpleName}")
        } finally {
            runCatching { socket?.close() }
        }
        return summary
    }

    private fun parseJson(body: ByteArray): JsonElement? =
        if (body.isEmpty()) null else runCatching {
            Json.parseToJsonElement(body.toString(Charsets.UTF_8))
        }.getOrNull()

    /** Unwraps `{ok:true,result:...}` API envelopes; returns null when `ok:false` or absent result. */
    private fun unwrap(element: JsonElement?): JsonElement? {
        val obj = element as? JsonObject ?: return element
        val ok = (obj["ok"] as? JsonPrimitive)?.booleanOrNull
        if (ok == false) return null
        return obj["result"]?.takeIf { it !is JsonNull } ?: element
    }

    private fun parseUnreadCount(body: ByteArray, status: Int): Int? {
        if (status != 200) return null
        return when (val element = unwrap(parseJson(body))) {
            is JsonPrimitive -> element.intOrNull
            is JsonObject -> {
                for (key in listOf("unread_count", "count", "unread")) {
                    val v = (element[key] as? JsonPrimitive)?.intOrNull
                    if (v != null) return v
                }
                null
            }
            else -> null
        }
    }

    private data class SessionRow(
        val sessionId: String?,
        val isSideThread: Boolean,
        val isPrimary: Boolean,
    )

    private fun parseSessions(body: ByteArray, status: Int): List<SessionRow>? {
        if (status != 200) return null
        val root = unwrap(parseJson(body)) as? JsonObject ?: return null
        val rows = (root["sessions"] ?: root["items"] ?: root["results"]) as? JsonArray ?: return null
        return rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val sid = row.str("session_id") ?: row.str("id")
            val isThread = row.bool("is_thread")
            val isPrimaryFlag = row.bool("is_primary")
            val isPrimary = isPrimaryFlag ?: !(isThread ?: false)
            SessionRow(
                sessionId = sid,
                isSideThread = isPrimaryFlag == false || isThread == true,
                isPrimary = isPrimary,
            )
        }
    }

    private fun parseHistoryCount(body: ByteArray, status: Int): Int? {
        if (status != 200) return null
        val root = unwrap(parseJson(body)) as? JsonObject ?: return null
        val events = (root["chat_events"] ?: root["events"] ?: root["items"]) as? JsonArray ?: return null
        return events.size
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull
}

/**
 * Describes JSON structure only: identifier-like keys and value types, never string/number
 * values (so chat text, ids, titles and tokens can never leak through this diagnostic).
 */
private val SAFE_KEY_PATTERN = Regex("[A-Za-z_][A-Za-z0-9_]{0,23}")

private fun safeKey(key: String): String =
    if (SAFE_KEY_PATTERN.matches(key)) key else "<key>"

private fun jsonShape(element: JsonElement?, depth: Int = 0): String = when (element) {
    null -> "missing"
    is JsonNull -> "null"
    is JsonPrimitive -> when {
        element.isString -> "string"
        element.booleanOrNull != null -> "bool"
        element.intOrNull != null || element.contentOrNull?.toLongOrNull() != null -> "number"
        else -> "primitive"
    }
    is JsonArray -> if (element.isEmpty()) {
        "array[0]"
    } else {
        "array[${element.size}]<${jsonShape(element.first(), depth + 1)}>"
    }
    is JsonObject -> {
        if (depth >= 4) {
            "{...${element.size}}"
        } else {
            element.entries.joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) ->
                "${safeKey(k)}:${jsonShape(v, depth + 1)}"
            }
        }
    }
}

private class HttpBytes(val status: Int, val body: ByteArray)

private sealed interface WsEvent {
    data object Open : WsEvent
    class Binary(val data: ByteArray) : WsEvent
    class Closed(val code: Int) : WsEvent
    class Failed(val httpStatus: Int) : WsEvent
}

private class GatewaySocket(
    private val client: OkHttpClient,
    private val creds: GatewayCredentials,
    private val userAgent: String,
) {
    private val events = LinkedBlockingQueue<WsEvent>()
    private var socket: WebSocket? = null

    fun connect(timeoutMillis: Long) {
        val url = "https://hatch.metaaivm.com/v1/noise".toHttpUrl().newBuilder()
            .addQueryParameter("vm_id", creds.vmId)
            .addQueryParameter("auth_token", creds.authToken)
            .apply { creds.notaryToken?.let { addQueryParameter("notary_token", it) } }
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Origin", "https://muse.ai")
            .build()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                events.offer(WsEvent.Open)
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                events.offer(WsEvent.Binary(bytes.toByteArray()))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                events.offer(WsEvent.Closed(code))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                events.offer(WsEvent.Closed(code))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                events.offer(WsEvent.Failed(response?.code ?: -1))
            }
        }
        socket = client.newWebSocket(request, listener)
        when (val ev = poll(events, timeoutMillis) ?: throw GatewayProbeException("ws_open_timeout")) {
            WsEvent.Open -> return
            is WsEvent.Failed -> throw GatewayProbeException(
                if (ev.httpStatus > 0) "ws_upgrade_${ev.httpStatus}" else "ws_failed"
            )
            else -> throw GatewayProbeException("ws_unexpected_before_open")
        }
    }

    fun send(bytes: ByteArray) {
        val ws = socket ?: throw GatewayProbeException("ws_not_connected")
        if (!ws.send(bytes.toByteString())) throw GatewayProbeException("ws_send_failed")
    }

    fun requireBinary(timeoutMillis: Long): ByteArray {
        val ev = poll(events, timeoutMillis) ?: throw GatewayProbeException("ws_timeout")
        return when (ev) {
            is WsEvent.Binary -> ev.data
            is WsEvent.Closed -> throw GatewayProbeException("ws_closed_${ev.code}")
            is WsEvent.Failed -> throw GatewayProbeException("ws_failed_${ev.httpStatus}")
            else -> throw GatewayProbeException("ws_unexpected_event")
        }
    }

    fun binaryOrNull(timeoutMillis: Long): ByteArray? {
        if (timeoutMillis <= 0) return null
        val ev = poll(events, timeoutMillis) ?: return null
        return when (ev) {
            is WsEvent.Binary -> ev.data
            is WsEvent.Closed -> null
            is WsEvent.Failed -> null
            else -> null
        }
    }

    fun unary(
        transport: NoiseTransport,
        verb: String,
        path: String,
        jsonBody: String? = null,
    ): HttpBytes {
        val headers = gatewayHeaders(verb, jsonBody != null)
        val bodyBytes = jsonBody?.toByteArray(Charsets.UTF_8)
        val (streamId, frames) = transport.encodeRequest(verb, path, headers, bodyBytes)
        for (frame in frames) send(frame)

        val out = ByteArrayOutputStream()
        var status = -1
        val deadline = System.currentTimeMillis() + 20_000L
        while (true) {
            val frame = nextFrame(transport, deadline)
            if (frame.streamId != streamId) continue
            when (frame) {
                is GatewayFrame.Response -> {
                    status = frame.status
                    if (frame.body.isNotEmpty()) out.write(frame.body)
                    if (frame.endBody) break
                }
                is GatewayFrame.BodyChunk -> {
                    out.write(frame.data)
                    if (frame.endBody) break
                }
                is GatewayFrame.Reset -> throw GatewayProbeException("gateway_reset_${frame.code}")
            }
        }
        return HttpBytes(status, out.toByteArray())
    }

    private fun nextFrame(transport: NoiseTransport, deadline: Long): GatewayFrame {
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) throw GatewayProbeException("gateway_read_timeout")
            val bytes = requireBinary(remaining)
            val frame = try {
                transport.decrypt(bytes)
            } catch (e: NoiseException) {
                throw GatewayProbeException("gateway_decrypt_failed")
            } ?: continue
            return frame
        }
    }

    data class SubscriptionObservation(
        val status: Int?,
        val records: Int,
        val eventNames: List<String>,
        val recordShapes: List<String>,
    )

    fun observeSubscription(
        transport: NoiseTransport,
        path: String,
        jsonBody: String,
        observeMillis: Long,
    ): SubscriptionObservation {
        val headers = gatewayHeaders("POST", hasBody = true)
        val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
        val (streamId, frames) = transport.encodeRequest("POST", path, headers, bodyBytes)
        for (frame in frames) send(frame)

        var status: Int? = null
        var records = 0
        val eventNames = LinkedHashSet<String>()
        val shapes = LinkedHashSet<String>()
        val lineBuffer = StringBuilder()
        var observeDeadline = Long.MAX_VALUE
        val overallDeadline = System.currentTimeMillis() + 20_000L + observeMillis

        fun consume(data: ByteArray) {
            lineBuffer.append(String(data, Charsets.UTF_8))
            while (true) {
                val nl = lineBuffer.indexOf("\n")
                if (nl < 0) break
                val line = lineBuffer.substring(0, nl).trim()
                lineBuffer.delete(0, nl + 1)
                if (line.isEmpty()) continue
                records++
                summarizeRecord(line)?.let { eventNames += it }
                if (shapes.size < 8) recordShape(line)?.let { shapes += it }
            }
        }

        while (true) {
            val now = System.currentTimeMillis()
            if (status != null && now >= observeDeadline) break
            if (now >= overallDeadline) break
            val wait = when {
                status != null -> minOf(observeDeadline - now, 1_000L)
                else -> minOf(overallDeadline - now, 5_000L)
            }
            val bytes = binaryOrNull(wait) ?: continue
            val frame = try {
                transport.decrypt(bytes)
            } catch (_: NoiseException) {
                throw GatewayProbeException("subscribe_decrypt_failed")
            } ?: continue
            if (frame.streamId != streamId) continue
            when (frame) {
                is GatewayFrame.Response -> {
                    status = frame.status
                    if (frame.body.isNotEmpty()) consume(frame.body)
                    if (status == 200) {
                        observeDeadline = now + observeMillis
                    }
                    if (frame.endBody) break
                }
                is GatewayFrame.BodyChunk -> {
                    if (frame.data.isNotEmpty()) consume(frame.data)
                    if (frame.endBody) break
                }
                is GatewayFrame.Reset -> throw GatewayProbeException("subscribe_reset_${frame.code}")
            }
        }
        return SubscriptionObservation(status, records, eventNames.toList(), shapes.toList())
    }

    /** Extracts object structure (safe keys + types) of an NDJSON line; values are never emitted. */
    private fun recordShape(line: String): String? {
        val obj = runCatching {
            Json.parseToJsonElement(line) as? JsonObject
        }.getOrNull() ?: return null
        return jsonShape(obj, depth = 1)
    }

    /** Extracts only structural type/event names from an NDJSON line; payload content is never read. */
    private fun summarizeRecord(line: String): String? {
        val obj = runCatching {
            Json.parseToJsonElement(line) as? JsonObject
        }.getOrNull() ?: return null
        val type = (obj["type"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val event = ((obj["event"] ?: obj["name"]) as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() }
        return when {
            type != null && event != null -> "$type:$event"
            event != null -> event
            type != null -> type
            else -> "record"
        }
    }

    fun close() {
        runCatching { socket?.close(1000, "probe done") }
        runCatching { socket?.cancel() }
    }

    private companion object {
        /** Mirrors the headers the Muse gateway client attaches to every Noise RPC request. */
        fun gatewayHeaders(verb: String, hasBody: Boolean): List<Pair<String, String>> {
            val headers = ArrayList<Pair<String, String>>()
            if (verb != "GET" && hasBody) headers += "Content-Type" to "application/json"
            headers += "x-request-id" to UUID.randomUUID().toString()
            headers += "x-app-id" to "hatch-web"
            headers += "Accept-Language" to "en-US"
            return headers
        }
    }

    private fun poll(queue: LinkedBlockingQueue<WsEvent>, timeoutMillis: Long): WsEvent? {
        if (timeoutMillis <= 0) return null
        return try {
            queue.poll(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }
}
