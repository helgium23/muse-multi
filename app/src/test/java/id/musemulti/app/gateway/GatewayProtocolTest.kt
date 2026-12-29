package id.musemulti.app.gateway

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.SecureRandom

/**
 * L1 tests for the experimental Muse hatch gateway protocol: Noise XX handshake symmetry,
 * request/response protobuf envelopes, multi-chunk assembly and reset/error paths.
 */
class GatewayProtocolTest {

    // ------------------------------------------------------------------ Noise XX

    /** Minimal spec responder for the test; mirrors the gateway side of Noise XX. */
    private class TestResponder {
        private val ss = NoiseSymmetricState()
        private val e = X25519KeyPair.generate(SecureRandom())
        private val s = X25519KeyPair.generate(SecureRandom())
        private var tx: NoiseCipherState? = null
        private var rx: NoiseCipherState? = null
        var lastPayload1: ByteArray = ByteArray(0)
            private set

        fun readMessage1(msg: ByteArray): ByteArray {
            check(msg.size >= 32)
            val re = msg.copyOfRange(0, 32)
            ss.mixHash(re)
            lastPayload1 = ss.decryptAndHash(msg.copyOfRange(32, msg.size))
            ss.mixHash(e.publicKey)
            ss.mixKey(e.agreement(re))
            val encStatic = ss.encryptAndHash(s.publicKey)
            ss.mixKey(s.agreement(re))
            val encEmptyPayload = ss.encryptAndHash(ByteArray(0))
            return concat(e.publicKey, encStatic, encEmptyPayload)
        }

        fun readMessage3(msg: ByteArray): ByteArray {
            check(msg.size >= 64)
            val remoteStatic = ss.decryptAndHash(msg.copyOfRange(0, 48))
            ss.mixKey(e.agreement(remoteStatic))
            val payload3 = ss.decryptAndHash(msg.copyOfRange(48, msg.size))
            val (k1, k2) = ss.split()
            rx = k1
            tx = k2
            return payload3
        }

        fun encryptToInitiator(plain: ByteArray): ByteArray =
            tx!!.encryptWithAd(ByteArray(0), plain)

        fun decryptFromInitiator(cipher: ByteArray): ByteArray =
            rx!!.decryptWithAd(ByteArray(0), cipher)
    }

    @Test
    fun `XX handshake completes and derives mirrored transport keys`() {
        val initiator = NoiseXXInitiator()
        val responder = TestResponder()
        val payload1 = ProtoWriter().bytes(1, ByteArray(32) { (it + 1).toByte() }).finish()

        val msg1 = initiator.writeMessage1(payload1)
        assertThat(msg1.size).isEqualTo(32 + payload1.size)

        val msg2 = responder.readMessage1(msg1)
        assertThat(responder.lastPayload1).isEqualTo(payload1)
        // e (32) + encrypted static (32 + 16 tag) + encrypted empty payload (16 tag)
        assertThat(msg2.size).isEqualTo(96)
        assertThat(initiator.readMessage2(msg2)).isEmpty()

        val msg3 = initiator.writeMessage3()
        // encrypted static (32 + 16 tag) + encrypted empty payload (16 tag)
        assertThat(msg3.size).isEqualTo(64)
        assertThat(responder.readMessage3(msg3)).isEmpty()

        val (initTx, initRx) = initiator.split()
        initiator.clear()

        val fromInitiator = initTx.encryptWithAd(ByteArray(0), "hello".toByteArray())
        assertThat(responder.decryptFromInitiator(fromInitiator).toString(Charsets.UTF_8))
            .isEqualTo("hello")

        val fromResponder = responder.encryptToInitiator("world".toByteArray())
        assertThat(initRx.decryptWithAd(ByteArray(0), fromResponder).toString(Charsets.UTF_8))
            .isEqualTo("world")
    }

    @Test
    fun `tampered message 2 is rejected by AEAD check`() {
        val initiator = NoiseXXInitiator()
        val responder = TestResponder()
        val msg1 = initiator.writeMessage1()
        val msg2 = responder.readMessage1(msg1).clone()
        msg2[msg2.size - 1] = (msg2[msg2.size - 1].toInt() xor 1).toByte()
        assertThrows(NoiseException::class.java) { initiator.readMessage2(msg2) }
    }

    @Test
    fun `handshake messages can only be written in order`() {
        val initiator = NoiseXXInitiator()
        assertThrows(NoiseException::class.java) { initiator.writeMessage3() }
        assertThrows(NoiseException::class.java) { initiator.readMessage2(ByteArray(96)) }
    }

    // ------------------------------------------------------------------ protobuf codec

    @Test
    fun `proto writer round trips varints and length delimited fields`() {
        val bytes = ProtoWriter()
            .uint(1, 300)
            .uint(2, 0xFFFF_FFFFL)
            .bool(3, true)
            .string(4, "muse")
            .bytes(5, byteArrayOf(1, 2, 3))
            .finish()
        val fields = protoDecode(bytes)
        assertThat(fields.field(1)?.intValue).isEqualTo(300L)
        assertThat(fields.field(2)?.intValue).isEqualTo(0xFFFF_FFFFL)
        assertThat(fields.field(3)?.intValue).isEqualTo(1L)
        assertThat(fields.field(4)?.asUtf8()).isEqualTo("muse")
        assertThat(fields.field(5)?.bytesValue).isEqualTo(byteArrayOf(1, 2, 3))
    }

    // ------------------------------------------------------------------ Noise transport

    private val sendKey = ByteArray(32) { 0x11 }
    private val recvKey = ByteArray(32) { 0x22 }

    private fun transport(): NoiseTransport =
        NoiseTransport(NoiseCipherState(sendKey), NoiseCipherState(recvKey))

    private fun buildServiceResponse(streamId: Long, frameKindField: Int, kindPayload: ByteArray): ByteArray {
        val serviceFrame = ProtoWriter()
            .uint(1, streamId)
            .bytes(frameKindField, kindPayload)
            .finish()
        return ProtoWriter().bytes(1, serviceFrame).finish()
    }

    private fun noiseTransportFrame(
        servicePayload: ByteArray,
        chunkId: Long = 0,
        chunkIndex: Int = 0,
        totalChunks: Int = 1,
    ): ByteArray = ProtoWriter()
        .uint(1, chunkId)
        .uint(2, chunkIndex.toLong())
        .uint(3, totalChunks.toLong())
        .bytes(4, servicePayload)
        .finish()

    @Test
    fun `encodeRequest wraps application request in gateway protobuf envelopes`() {
        val t = transport()
        val wire = NoiseCipherState(sendKey)

        val (id1, frames1) = t.encodeRequest(
            verb = "GET",
            path = "/chat/unread-count",
            headers = listOf("x-request-id" to "req-1", "x-app-id" to "hatch-web"),
        )
        assertThat(id1).isEqualTo(1L)
        assertThat(frames1).hasSize(1)

        val nf = protoDecode(wire.decryptWithAd(ByteArray(0), frames1[0]))
        assertThat(nf.field(1)).isNotNull()
        assertThat(nf.field(2)?.intValue).isEqualTo(0L)
        assertThat(nf.field(3)?.intValue).isEqualTo(1L)

        val serviceRequest = protoDecode(nf.field(4)!!.bytesValue!!)
        assertThat(serviceRequest.field(1)).isNull() // SERVICE_DAEMON = 0 omitted on the wire
        val serviceFrame = protoDecode(serviceRequest.field(2)!!.bytesValue!!)
        assertThat(serviceFrame.field(1)?.intValue).isEqualTo(1L)
        val appRequest = protoDecode(serviceFrame.field(2)!!.bytesValue!!)
        assertThat(appRequest.field(1)?.asUtf8()).isEqualTo("GET")
        assertThat(appRequest.field(2)?.asUtf8()).isEqualTo("/chat/unread-count")
        assertThat(appRequest.field(4)).isNull()
        assertThat(appRequest.field(5)?.intValue).isEqualTo(1L)
        val headers = appRequest.filter { it.field == 3 }.map { h ->
            val hf = protoDecode(h.bytesValue!!)
            hf.field(1)?.asUtf8() to hf.field(2)?.asUtf8()
        }
        assertThat(headers).containsExactly("x-request-id" to "req-1", "x-app-id" to "hatch-web")

        val (id2, frames2) = t.encodeRequest(
            verb = "POST",
            path = "/chat/subscribe",
            headers = listOf("Content-Type" to "application/json"),
            body = "{}".toByteArray(),
        )
        assertThat(id2).isEqualTo(2L)
        assertThat(frames2).hasSize(1)
        val nf2 = protoDecode(wire.decryptWithAd(ByteArray(0), frames2[0]))
        val serviceFrame2 = protoDecode(protoDecode(nf2.field(4)!!.bytesValue!!).field(2)!!.bytesValue!!)
        assertThat(serviceFrame2.field(1)?.intValue).isEqualTo(2L)
        val appRequest2 = protoDecode(serviceFrame2.field(2)!!.bytesValue!!)
        assertThat(appRequest2.field(1)?.asUtf8()).isEqualTo("POST")
        assertThat(appRequest2.field(4)?.bytesValue).isEqualTo("{}".toByteArray())
    }

    @Test
    fun `decrypt returns response body chunks and reset frames`() {
        val t = transport()
        val serverTx = NoiseCipherState(recvKey)

        val appResponse = ProtoWriter()
            .uint(1, 200)
            .bytes(3, "{\"ok\":true}".toByteArray())
            .bool(4, true)
            .finish()
        val responseFrame = noiseTransportFrame(buildServiceResponse(7, 3, appResponse))
        val decoded = t.decrypt(serverTx.encryptWithAd(ByteArray(0), responseFrame))
        assertThat(decoded).isInstanceOf(GatewayFrame.Response::class.java)
        decoded as GatewayFrame.Response
        assertThat(decoded.streamId).isEqualTo(7L)
        assertThat(decoded.status).isEqualTo(200)
        assertThat(decoded.body.toString(Charsets.UTF_8)).isEqualTo("{\"ok\":true}")
        assertThat(decoded.endBody).isTrue()

        val chunk = ProtoWriter().bytes(1, "line\n".toByteArray()).bool(2, true).finish()
        val chunkFrame = noiseTransportFrame(buildServiceResponse(7, 4, chunk))
        val decodedChunk = t.decrypt(serverTx.encryptWithAd(ByteArray(0), chunkFrame))
        decodedChunk as GatewayFrame.BodyChunk
        assertThat(decodedChunk.streamId).isEqualTo(7L)
        assertThat(decodedChunk.data).isEqualTo("line\n".toByteArray())
        assertThat(decodedChunk.endBody).isTrue()

        val reset = ProtoWriter().uint(1, 1).string(2, "cancelled").finish()
        val resetFrame = noiseTransportFrame(buildServiceResponse(8, 5, reset))
        val decodedReset = t.decrypt(serverTx.encryptWithAd(ByteArray(0), resetFrame))
        assertThat(decodedReset).isEqualTo(
            GatewayFrame.Reset(streamId = 8L, code = 1, reason = "cancelled")
        )
    }

    @Test
    fun `multi chunk responses are assembled before decoding`() {
        val t = transport()
        val serverTx = NoiseCipherState(recvKey)

        val body = ByteArray(70_000) { (it % 251).toByte() }
        val appResponse = ProtoWriter()
            .uint(1, 200)
            .bytes(3, body)
            .bool(4, true)
            .finish()
        val serviceResponse = buildServiceResponse(9, 3, appResponse)
        val cut = 65_489
        val first = noiseTransportFrame(
            serviceResponse.copyOfRange(0, cut),
            chunkId = 42,
            chunkIndex = 0,
            totalChunks = 2,
        )
        val second = noiseTransportFrame(
            serviceResponse.copyOfRange(cut, serviceResponse.size),
            chunkId = 42,
            chunkIndex = 1,
            totalChunks = 2,
        )
        assertThat(t.decrypt(serverTx.encryptWithAd(ByteArray(0), first))).isNull()
        val decoded = t.decrypt(serverTx.encryptWithAd(ByteArray(0), second))
        decoded as GatewayFrame.Response
        assertThat(decoded.streamId).isEqualTo(9L)
        assertThat(decoded.status).isEqualTo(200)
        assertThat(decoded.body).isEqualTo(body)
        assertThat(decoded.endBody).isTrue()
    }

    @Test
    fun `replayed chunk index and bad tag are rejected`() {
        val t = transport()
        val serverTx = NoiseCipherState(recvKey)
        val serviceResponse = buildServiceResponse(
            10,
            3,
            ProtoWriter().uint(1, 200).bool(4, false).finish(),
        )
        val part0 = noiseTransportFrame(serviceResponse, chunkId = 5, chunkIndex = 0, totalChunks = 2)
        assertThat(t.decrypt(serverTx.encryptWithAd(ByteArray(0), part0))).isNull()
        assertThrows(NoiseException::class.java) {
            t.decrypt(serverTx.encryptWithAd(ByteArray(0), part0))
        }

        val badTag = serverTx.encryptWithAd(ByteArray(0), noiseTransportFrame(serviceResponse))
        badTag[badTag.size - 1] = (badTag[badTag.size - 1].toInt() xor 0x55).toByte()
        assertThrows(NoiseException::class.java) { transport().decrypt(badTag) }
    }
}
