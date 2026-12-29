package id.musemulti.app.gateway

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Safe, content-free gateway failure (never carries cookies, tokens, URLs or chat data). */
internal class MuseGatewayException(
    val safeCode: String,
    val authFailure: Boolean = false,
    val httpStatus: Int? = null,
) : Exception(safeCode)

internal class GatewayHttpResponse(val status: Int, val body: ByteArray) {
    val ok: Boolean get() = status in 200..299
    fun text(): String = body.toString(Charsets.UTF_8)
    fun json(): JsonObject? = try {
        Json.parseToJsonElement(text()) as? JsonObject
    } catch (_: Exception) {
        null
    }
}

/** One multiplexed, read-only Noise gateway connection with unary RPCs and a subscription stream. */
internal class GatewayConnection(
    private val client: OkHttpClient,
    private val creds: GatewayCredentials,
    private val userAgent: String,
    private val onRecord: (JsonObject) -> Unit,
    private val onClosed: (reason: String) -> Unit,
) {
    private val events = LinkedBlockingQueue<WsEvent>()
    private val sendLock = Any()
    private val stateLock = Any()
    private val pending = HashMap<Long, CompletableDeferred<GatewayHttpResponse>>()
    private val streamBodies = HashMap<Long, ByteArrayOutputStream>()

    private var socket: WebSocket? = null
    private var transport: NoiseTransport? = null
    private var streamId: Long? = null
    private var streamStatus: Int? = null
    private var streamAckSeen = false
    private var streamLineBuffer = StringBuilder()
    private var streamSawEnd = false
    private val closed = AtomicBoolean(false)
    private var reader: Thread? = null

    @Volatile
    var closedReason: String? = null
        private set

    @Volatile
    var lastInboundAtMs: Long = 0L
        private set

    @Volatile
    var lastErrorAuth: Boolean = false
        private set

    val isOpen: Boolean get() = !closed.get()

    /** Opens the websocket, performs the Noise XX handshake and starts the frame reader. */
    fun connect(connectTimeoutMs: Long = 15_000L) {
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
        val ws = client.newWebSocket(request, listener)
        socket = ws
        try {
            when (val ev = poll(events, connectTimeoutMs) ?: error("ws_open_timeout")) {
                WsEvent.Open -> Unit
                is WsEvent.Failed -> throw MuseGatewayException(
                    if (ev.httpStatus > 0) "ws_upgrade_${ev.httpStatus}" else "ws_failed",
                    authFailure = ev.httpStatus == 401 || ev.httpStatus == 403,
                    httpStatus = ev.httpStatus.takeIf { it > 0 },
                )
                else -> throw MuseGatewayException("ws_unexpected_before_open")
            }
            val initiator = NoiseXXInitiator()
            val freshnessNonce = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val payload1 = ProtoWriter().bytes(1, freshnessNonce).finish()
            sendRaw(initiator.writeMessage1(payload1))
            val reply = requireBinary(connectTimeoutMs)
            initiator.readMessage2(reply)
            sendRaw(initiator.writeMessage3())
            val (tx, rx) = initiator.split()
            initiator.clear()
            transport = NoiseTransport(tx, rx)
            lastInboundAtMs = System.currentTimeMillis()
        } catch (e: Throwable) {
            closeInternal("connect_failed")
            runCatching { ws.cancel() }
            if (e is MuseGatewayException) throw e
            throw MuseGatewayException("connect_${e.javaClass.simpleName.lowercase()}")
        }
        val t = Thread({ readerLoop() }, "muse-gw-reader")
        t.isDaemon = true
        reader = t
        t.start()
    }

    /** Performs a unary read-style RPC over the Noise transport. */
    suspend fun unary(verb: String, path: String, jsonBody: String? = null, timeoutMs: Long = 20_000L): GatewayHttpResponse {
        val tr = transport ?: throw MuseGatewayException("not_connected")
        val deferred = CompletableDeferred<GatewayHttpResponse>()
        val id: Long
        synchronized(sendLock) {
            val (streamId, frames) = tr.encodeRequest(verb, path, gatewayHeaders(verb, jsonBody != null), jsonBody?.toByteArray(Charsets.UTF_8))
            id = streamId
            synchronized(stateLock) { pending[id] = deferred }
            for (frame in frames) {
                val ws = socket ?: throw MuseGatewayException("not_connected")
                if (!ws.send(frame.toByteString())) {
                    synchronized(stateLock) { pending.remove(id) }
                    throw MuseGatewayException("send_failed")
                }
            }
        }
        try {
            return withTimeoutOrNull(timeoutMs) { deferred.await() }
                ?: throw MuseGatewayException("timeout")
        } finally {
            synchronized(stateLock) { pending.remove(id) }
        }
    }

    /** Opens a long-lived subscription stream. Must be called at most once per connection. */
    fun subscribe(path: String, jsonBody: String) {
        val tr = transport ?: throw MuseGatewayException("not_connected")
        synchronized(sendLock) {
            val (streamId, frames) = tr.encodeRequest("POST", path, gatewayHeaders("POST", true), jsonBody.toByteArray(Charsets.UTF_8))
            synchronized(stateLock) {
                this.streamId = streamId
                streamStatus = null
                streamAckSeen = false
                streamSawEnd = false
                streamLineBuffer = StringBuilder()
            }
            for (frame in frames) {
                val ws = socket ?: throw MuseGatewayException("not_connected")
                if (!ws.send(frame.toByteString())) throw MuseGatewayException("send_failed")
            }
        }
    }

    fun close() {
        closeInternal("closed_by_client")
        runCatching { socket?.close(1000, null) }
        runCatching { socket?.cancel() }
    }

    private fun readerLoop() {
        val tr = transport ?: return
        while (!closed.get()) {
            val ev = poll(events, 500L) ?: continue
            when (ev) {
                is WsEvent.Binary -> {
                    val frame = try {
                        tr.decrypt(ev.data)
                    } catch (_: NoiseException) {
                        terminate("noise_decrypt_failed")
                        return
                    } ?: continue
                    lastInboundAtMs = System.currentTimeMillis()
                    dispatch(frame)
                }
                is WsEvent.Closed -> {
                    val auth = ev.code == 4001 || ev.code == 4003 || ev.code == 1008
                    if (auth) lastErrorAuth = true
                    terminate("ws_closed_${ev.code}")
                    return
                }
                is WsEvent.Failed -> {
                    terminate(if (ev.httpStatus > 0) "ws_failed_${ev.httpStatus}" else "ws_failed")
                    return
                }
                WsEvent.Open -> Unit
            }
        }
    }

    private fun dispatch(frame: GatewayFrame) {
        val id = frame.streamId
        val subId = synchronized(stateLock) { this.streamId }
        if (subId != null && id == subId) {
            dispatchStream(frame)
            return
        }
        val waiter = synchronized(stateLock) { pending[id] } ?: return
        when (frame) {
            is GatewayFrame.Response -> {
                val out = ByteArrayOutputStream()
                if (frame.body.isNotEmpty()) out.write(frame.body)
                if (frame.endBody) {
                    synchronized(stateLock) { pending.remove(id) }
                    waiter.complete(GatewayHttpResponse(frame.status, out.toByteArray()))
                } else {
                    synchronized(stateLock) { streamBodies[id] = out }
                    if (frame.status == 401 || frame.status == 403) {
                        synchronized(stateLock) { pending.remove(id) }
                        waiter.complete(GatewayHttpResponse(frame.status, frame.body))
                    }
                }
            }
            is GatewayFrame.BodyChunk -> {
                val out = synchronized(stateLock) { streamBodies[id] }
                if (out == null) {
                    if (frame.endBody) {
                        synchronized(stateLock) { pending.remove(id) }
                        waiter.complete(GatewayHttpResponse(-1, ByteArray(0)))
                    }
                } else {
                    if (frame.data.isNotEmpty()) out.write(frame.data)
                    if (frame.endBody) {
                        synchronized(stateLock) {
                            pending.remove(id)
                            streamBodies.remove(id)
                        }
                        waiter.complete(GatewayHttpResponse(200, out.toByteArray()))
                    }
                }
            }
            is GatewayFrame.Reset -> {
                synchronized(stateLock) {
                    pending.remove(id)
                    streamBodies.remove(id)
                }
                waiter.completeExceptionally(MuseGatewayException("reset_${frame.code}"))
            }
        }
    }

    private fun dispatchStream(frame: GatewayFrame) {
        when (frame) {
            is GatewayFrame.Response -> {
                synchronized(stateLock) {
                    streamStatus = frame.status
                    if (frame.status == 401 || frame.status == 403) lastErrorAuth = true
                }
                if (frame.status in 200..299) {
                    if (frame.body.isNotEmpty()) feedStreamBody(frame.body)
                } else {
                    if (frame.endBody) terminate("subscribe_http_${frame.status}")
                }
            }
            is GatewayFrame.BodyChunk -> {
                val status = synchronized(stateLock) { streamStatus } ?: return
                if (status in 200..299) {
                    if (frame.data.isNotEmpty()) feedStreamBody(frame.data)
                }
                if (frame.endBody) {
                    synchronized(stateLock) { streamSawEnd = true }
                    terminate("subscribe_ended")
                }
            }
            is GatewayFrame.Reset -> terminate("subscribe_reset_${frame.code}")
        }
    }

    private fun feedStreamBody(data: ByteArray) {
        val lines = ArrayList<String>()
        synchronized(stateLock) {
            streamLineBuffer.append(String(data, Charsets.UTF_8))
            while (true) {
                val nl = streamLineBuffer.indexOf("\n")
                if (nl < 0) break
                val line = streamLineBuffer.substring(0, nl).trim()
                streamLineBuffer.delete(0, nl + 1)
                if (line.isNotEmpty()) lines += line
            }
        }
        for (line in lines) {
            val obj = try {
                Json.parseToJsonElement(line) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: continue
            val type = (obj["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (type == "event") {
                onRecord(obj)
            } else {
                val first = synchronized(stateLock) {
                    if (!streamAckSeen) {
                        streamAckSeen = true
                        true
                    } else false
                }
                if (first) {
                    val ok = (obj["ok"] as? JsonPrimitive)?.booleanOrNull
                    val success = (obj["success"] as? JsonPrimitive)?.booleanOrNull
                    if (ok == false || success == false) {
                        terminate("subscribe_rejected")
                    }
                } else {
                    onRecord(obj)
                }
            }
        }
    }

    private fun terminate(reason: String) {
        if (!closed.compareAndSet(false, true)) return
        closedReason = reason
        val error = MuseGatewayException(reason, authFailure = lastErrorAuth)
        val waiters = synchronized(stateLock) {
            val list = pending.values.toList()
            pending.clear()
            streamBodies.clear()
            list
        }
        for (w in waiters) {
            if (!w.isCompleted) {
                w.completeExceptionally(
                    if (lastErrorAuth) MuseGatewayException(reason, authFailure = true)
                    else if (reason.startsWith("ws_failed")) MuseGatewayException(reason)
                    else MuseGatewayException(reason, authFailure = false, httpStatus = null),
                )
            }
        }
        runCatching { onClosed(if (lastErrorAuth) "auth:$reason" else reason) }
        runCatching { socket?.cancel() }
    }

    private fun closeInternal(reason: String) {
        if (closed.compareAndSet(false, true)) closedReason = reason
    }

    private fun sendRaw(bytes: ByteArray) {
        val ws = socket ?: throw MuseGatewayException("not_connected")
        if (!ws.send(bytes.toByteString())) throw MuseGatewayException("send_failed")
    }

    private fun requireBinary(timeoutMs: Long): ByteArray {
        val ev = poll(events, timeoutMs) ?: throw MuseGatewayException("ws_timeout")
        return when (ev) {
            is WsEvent.Binary -> ev.data
            is WsEvent.Closed -> {
                if (ev.code == 4001 || ev.code == 4003 || ev.code == 1008) lastErrorAuth = true
                throw MuseGatewayException("ws_closed_${ev.code}", authFailure = lastErrorAuth)
            }
            is WsEvent.Failed -> throw MuseGatewayException(
                if (ev.httpStatus > 0) "ws_failed_${ev.httpStatus}" else "ws_failed",
                authFailure = ev.httpStatus == 401 || ev.httpStatus == 403,
            )
            WsEvent.Open -> throw MuseGatewayException("ws_unexpected_event")
        }
    }

    private sealed interface WsEvent {
        data object Open : WsEvent
        class Binary(val data: ByteArray) : WsEvent
        class Closed(val code: Int) : WsEvent
        class Failed(val httpStatus: Int) : WsEvent
    }

    private fun poll(queue: LinkedBlockingQueue<WsEvent>, timeoutMillis: Long): WsEvent? =
        try {
            queue.poll(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }

    private companion object {
        fun gatewayHeaders(verb: String, hasBody: Boolean): List<Pair<String, String>> {
            val headers = ArrayList<Pair<String, String>>()
            if (verb != "GET" && hasBody) headers += "Content-Type" to "application/json"
            headers += "x-request-id" to UUID.randomUUID().toString()
            headers += "x-app-id" to "hatch-web"
            headers += "Accept-Language" to "en-US"
            return headers
        }
    }
}

/** Opens a websocket-only OkHttp client suitable for a long-lived Noise connection. */
internal fun gatewayWebSocketClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(0, TimeUnit.MILLISECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .pingInterval(0, TimeUnit.MILLISECONDS)
    .build()

internal object GatewayConstants {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    const val SUBSCRIBE_BODY =
        "{\"capabilities\":[\"hotel_results\",\"chat_cancel\",\"custom_reactions\"]}"
    const val PING_BODY = "{\"presence\":\"visible\"}"
    const val HEARTBEAT_INTERVAL_MS = 20_000L
    const val HEARTBEAT_TIMEOUT_MS = 60_000L
}
