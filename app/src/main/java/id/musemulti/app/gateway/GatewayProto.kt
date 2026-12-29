package id.musemulti.app.gateway

import java.io.ByteArrayOutputStream
import java.security.SecureRandom

/**
 * Minimal proto3 wire codec for the handful of hatch Noise gateway envelopes used by the probe.
 * Field numbers mirror the public descriptors extracted from the Muse web bundle.
 */
internal class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun uint(field: Int, value: Long): ProtoWriter {
        tag(field, 0)
        varint(value)
        return this
    }

    fun bool(field: Int, value: Boolean): ProtoWriter = uint(field, if (value) 1L else 0L)

    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        tag(field, 2)
        varint(value.size.toLong())
        out.write(value)
        return this
    }

    fun string(field: Int, value: String): ProtoWriter =
        bytes(field, value.toByteArray(Charsets.UTF_8))

    fun finish(): ByteArray = out.toByteArray()

    private fun tag(field: Int, wire: Int) {
        varint(((field shl 3) or wire).toLong())
    }

    private fun varint(value: Long) {
        var x = value
        while ((x and 0x7fL.inv()) != 0L) {
            out.write(((x and 0x7fL) or 0x80L).toInt())
            x = x ushr 7
        }
        out.write((x and 0x7fL).toInt())
    }
}

internal data class ProtoField(
    val field: Int,
    val wire: Int,
    val intValue: Long? = null,
    val bytesValue: ByteArray? = null,
)

internal fun protoDecode(buf: ByteArray): List<ProtoField> {
    val out = ArrayList<ProtoField>()
    var pos = 0
    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (pos >= buf.size) throw NoiseException("protobuf truncated varint")
            val b = buf[pos++].toInt() and 0xff
            result = result or ((b and 0x7f).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
            if (shift > 63) throw NoiseException("protobuf varint too long")
        }
    }
    while (pos < buf.size) {
        val key = readVarint()
        val field = (key ushr 3).toInt()
        val wire = (key and 7L).toInt()
        if (field == 0) throw NoiseException("protobuf field 0")
        when (wire) {
            0 -> out += ProtoField(field, wire, intValue = readVarint())
            2 -> {
                val len = readVarint()
                if (len < 0 || len > buf.size - pos) throw NoiseException("protobuf truncated bytes")
                val value = buf.copyOfRange(pos, pos + len.toInt())
                pos += len.toInt()
                out += ProtoField(field, wire, bytesValue = value)
            }
            1 -> {
                if (pos + 8 > buf.size) throw NoiseException("protobuf truncated fixed64")
                pos += 8
            }
            5 -> {
                if (pos + 4 > buf.size) throw NoiseException("protobuf truncated fixed32")
                pos += 4
            }
            else -> throw NoiseException("protobuf unsupported wire type $wire")
        }
    }
    return out
}

internal fun List<ProtoField>.field(number: Int): ProtoField? = firstOrNull { it.field == number }

internal fun ProtoField.asUtf8(): String = bytesValue?.toString(Charsets.UTF_8) ?: ""

internal sealed interface GatewayFrame {
    val streamId: Long

    data class Response(
        override val streamId: Long,
        val status: Int,
        val body: ByteArray,
        val endBody: Boolean,
    ) : GatewayFrame

    data class BodyChunk(
        override val streamId: Long,
        val data: ByteArray,
        val endBody: Boolean,
    ) : GatewayFrame

    data class Reset(
        override val streamId: Long,
        val code: Int,
        val reason: String,
    ) : GatewayFrame
}

internal class NoiseTransport(
    private val send: NoiseCipherState,
    private val recv: NoiseCipherState,
) {
    private var nextStreamId = 1L
    private val random = SecureRandom()
    private val assemblies = HashMap<Long, Assembly>()

    private data class Assembly(
        val total: Int,
        val chunks: MutableMap<Int, ByteArray>,
        var bytes: Int,
        val createdAt: Long,
    )

    fun encodeRequest(
        verb: String,
        path: String,
        headers: List<Pair<String, String>>,
        body: ByteArray? = null,
        service: Int = 0,
    ): Pair<Long, List<ByteArray>> {
        val streamId = nextStreamId++
        val app = ProtoWriter()
            .string(1, verb)
            .string(2, path)
        for ((k, v) in headers) {
            val header = ProtoWriter().string(1, k).string(2, v).finish()
            app.bytes(3, header)
        }
        if (body != null && body.isNotEmpty()) app.bytes(4, body)
        app.bool(5, true)
        val frame = ProtoWriter()
            .uint(1, streamId)
            .bytes(2, app.finish())
            .finish()
        return streamId to wrap(service, frame)
    }

    private fun wrap(service: Int, serviceFrame: ByteArray): List<ByteArray> {
        val sr = ProtoWriter()
        if (service != 0) sr.uint(1, service.toLong())
        sr.bytes(2, serviceFrame)
        val payload = sr.finish()
        val total = maxOf(1, (payload.size + MAX_CHUNK - 1) / MAX_CHUNK)
        if (total > MAX_CHUNKS) throw NoiseException("payload too large")
        val chunkId = random.nextLong() and Long.MAX_VALUE
        val out = ArrayList<ByteArray>(total)
        for (i in 0 until total) {
            val start = i * MAX_CHUNK
            val end = minOf(payload.size, start + MAX_CHUNK)
            val part = payload.copyOfRange(start, end)
            val transport = ProtoWriter()
                .uint(1, chunkId)
                .uint(2, i.toLong())
                .uint(3, total.toLong())
                .bytes(4, part)
                .finish()
            out += send.encryptWithAd(ByteArray(0), transport)
        }
        return out
    }

    /** Decrypts one websocket frame; null while a multi-chunk frame is incomplete. */
    fun decrypt(message: ByteArray): GatewayFrame? {
        val plain = recv.decryptWithAd(ByteArray(0), message)
        val fields = protoDecode(plain)
        val chunkId = fields.field(1)?.intValue ?: 0L
        val index = (fields.field(2)?.intValue ?: 0L).toInt()
        val total = (fields.field(3)?.intValue ?: 1L).toInt()
        val payload = fields.field(4)?.bytesValue ?: ByteArray(0)
        if (total < 1 || total > MAX_CHUNKS || index < 0 || index >= total) {
            throw NoiseException("bad noise chunk header")
        }
        val whole: ByteArray = if (total == 1) {
            payload
        } else {
            val now = System.currentTimeMillis()
            assemblies.entries.removeAll { now - it.value.createdAt > ASSEMBLY_TTL_MS }
            var assembly = assemblies[chunkId]
            if (assembly == null) {
                if (assemblies.size >= 16) throw NoiseException("too many pending assemblies")
                assembly = Assembly(total, HashMap(), 0, now)
                assemblies[chunkId] = assembly
            }
            if (assembly.total != total || assembly.chunks.containsKey(index)) {
                throw NoiseException("inconsistent noise chunks")
            }
            assembly.bytes += payload.size
            if (assembly.bytes > MAX_ASSEMBLY_BYTES) throw NoiseException("assembly too large")
            assembly.chunks[index] = payload
            if (assembly.chunks.size < total) return null
            assemblies.remove(chunkId)
            val joined = ByteArray(assembly.bytes)
            var offset = 0
            for (i in 0 until total) {
                val part = assembly.chunks.getValue(i)
                part.copyInto(joined, offset)
                offset += part.size
            }
            joined
        }
        val serviceResponse = protoDecode(whole).field(1)?.bytesValue
            ?: throw NoiseException("empty ServiceResponse payload")
        val sf = protoDecode(serviceResponse)
        val streamId = sf.field(1)?.intValue ?: 0L
        sf.field(3)?.bytesValue?.let { responseBytes ->
            val rf = protoDecode(responseBytes)
            return GatewayFrame.Response(
                streamId = streamId,
                status = (rf.field(1)?.intValue ?: 0L).toInt(),
                body = rf.field(3)?.bytesValue ?: ByteArray(0),
                endBody = (rf.field(4)?.intValue ?: 0L) != 0L,
            )
        }
        sf.field(4)?.bytesValue?.let { chunkBytes ->
            val cf = protoDecode(chunkBytes)
            return GatewayFrame.BodyChunk(
                streamId = streamId,
                data = cf.field(1)?.bytesValue ?: ByteArray(0),
                endBody = (cf.field(2)?.intValue ?: 0L) != 0L,
            )
        }
        sf.field(5)?.bytesValue?.let { resetBytes ->
            val rf = protoDecode(resetBytes)
            return GatewayFrame.Reset(
                streamId = streamId,
                code = (rf.field(1)?.intValue ?: 0L).toInt(),
                reason = rf.field(2)?.asUtf8() ?: "",
            )
        }
        if (sf.field(2) != null) throw NoiseException("unexpected request frame from server")
        return null
    }

    private companion object {
        const val MAX_CHUNK = 65_489
        const val MAX_CHUNKS = 256
        const val MAX_ASSEMBLY_BYTES = 16 * 1024 * 1024
        const val ASSEMBLY_TTL_MS = 60_000L
    }
}
