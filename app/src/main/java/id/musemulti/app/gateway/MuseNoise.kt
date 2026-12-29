package id.musemulti.app.gateway

import org.bouncycastle.math.ec.rfc7748.X25519
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Minimal Noise_XX_25519_AESGCM_SHA256 initiator matching the protocol used by the Muse web
 * client's hatch gateway. Owned by the experimental gateway probe; not wired into the app yet.
 *
 * Reference note from the public protocol port: AES-GCM transport nonce is the 64-bit counter
 * written big-endian at IV bytes 4..11 (with 4 zero bytes in front), and XX uses an empty
 * prologue with an ephemeral static key generated in message 3.
 */
internal class NoiseException(message: String) : Exception(message)

internal class X25519KeyPair private constructor(
    val privateKey: ByteArray,
    val publicKey: ByteArray,
) {
    fun agreement(remotePublicKey: ByteArray): ByteArray {
        if (remotePublicKey.size != 32) throw NoiseException("bad x25519 public key length")
        val shared = ByteArray(32)
        val ok = X25519.calculateAgreement(privateKey, 0, remotePublicKey, 0, shared, 0)
        if (!ok) throw NoiseException("x25519 agreement failed")
        return shared
    }

    companion object {
        fun generate(random: SecureRandom): X25519KeyPair {
            val priv = ByteArray(32)
            X25519.generatePrivateKey(random, priv)
            val pub = ByteArray(32)
            X25519.generatePublicKey(priv, 0, pub, 0)
            return X25519KeyPair(priv, pub)
        }
    }
}

internal class NoiseCipherState(key: ByteArray? = null) {
    private var key: ByteArray? = key?.copyOf()
    private var nonce: Long = 0

    fun hasKey(): Boolean = key != null

    private fun nextIv(): ByteArray {
        if (nonce >= NONCE_HARD_LIMIT) throw NoiseException("nonce exhausted")
        val iv = ByteArray(12)
        var n = nonce
        for (i in 11 downTo 4) {
            iv[i] = (n and 0xffL).toByte()
            n = n ushr 8
        }
        nonce++
        return iv
    }

    fun encryptWithAd(ad: ByteArray, plaintext: ByteArray): ByteArray {
        val k = key ?: return plaintext
        val iv = nextIv()
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, iv))
            if (ad.isNotEmpty()) cipher.updateAAD(ad)
            cipher.doFinal(plaintext)
        } catch (e: Exception) {
            throw NoiseException("encrypt failed")
        }
    }

    fun decryptWithAd(ad: ByteArray, ciphertext: ByteArray): ByteArray {
        val k = key ?: return ciphertext
        if (ciphertext.size < 16) throw NoiseException("ciphertext too short")
        val iv = nextIv()
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, iv))
            if (ad.isNotEmpty()) cipher.updateAAD(ad)
            cipher.doFinal(ciphertext)
        } catch (e: Exception) {
            throw NoiseException("decrypt failed")
        }
    }

    fun clear() {
        key?.fill(0)
        key = null
    }

    private companion object {
        const val NONCE_HARD_LIMIT = 1L shl 32
    }
}

internal class NoiseSymmetricState(prologue: ByteArray = ByteArray(0)) {
    private var h = ByteArray(32)
    private var ck = ByteArray(32)
    private var cs = NoiseCipherState()

    init {
        val name = PROTOCOL_NAME.toByteArray(Charsets.US_ASCII)
        if (name.size > 32) throw NoiseException("protocol name too long")
        name.copyInto(h)
        ck = h.copyOf()
        mixHash(prologue)
    }

    fun mixHash(data: ByteArray) {
        h = sha256(concat(h, data))
    }

    fun mixKey(ikm: ByteArray) {
        val (nextCk, tempK) = hkdf2(ck, ikm)
        ck = nextCk
        cs.clear()
        cs = NoiseCipherState(tempK)
        tempK.fill(0)
    }

    fun encryptAndHash(plaintext: ByteArray): ByteArray {
        val c = cs.encryptWithAd(h, plaintext)
        mixHash(c)
        return c
    }

    fun decryptAndHash(ciphertext: ByteArray): ByteArray {
        val p = cs.decryptWithAd(h, ciphertext)
        mixHash(ciphertext)
        return p
    }

    fun split(): Pair<NoiseCipherState, NoiseCipherState> {
        val (k1, k2) = hkdf2(ck, ByteArray(0))
        val first = NoiseCipherState(k1)
        val second = NoiseCipherState(k2)
        k1.fill(0)
        k2.fill(0)
        return first to second
    }

    fun handshakeHash(): ByteArray = h.copyOf()

    fun clear() {
        h.fill(0)
        ck.fill(0)
        cs.clear()
    }

    companion object {
        const val PROTOCOL_NAME = "Noise_XX_25519_AESGCM_SHA256"
    }
}

internal class NoiseXXInitiator(random: SecureRandom = SecureRandom()) {
    private val random = random
    private val ss = NoiseSymmetricState()
    private var e: X25519KeyPair? = null
    private var s: X25519KeyPair? = null
    private var re: ByteArray? = null
    private var phase = 1

    fun writeMessage1(payload: ByteArray = ByteArray(0)): ByteArray {
        if (phase != 1) throw NoiseException("writeMessage1 wrong phase")
        val pair = X25519KeyPair.generate(random)
        e = pair
        ss.mixHash(pair.publicKey)
        val c = ss.encryptAndHash(payload)
        phase = 2
        return concat(pair.publicKey, c)
    }

    fun readMessage2(message: ByteArray): ByteArray {
        if (phase != 2) throw NoiseException("readMessage2 wrong phase")
        val eph = e ?: throw NoiseException("missing ephemeral key")
        if (message.size < 96) throw NoiseException("message 2 too short")
        val remoteEphemeral = message.copyOfRange(0, 32)
        re = remoteEphemeral
        ss.mixHash(remoteEphemeral)
        ss.mixKey(eph.agreement(remoteEphemeral))
        val remoteStatic = ss.decryptAndHash(message.copyOfRange(32, 80))
        if (remoteStatic.size != 32) throw NoiseException("bad remote static key")
        ss.mixKey(eph.agreement(remoteStatic))
        val payload = ss.decryptAndHash(message.copyOfRange(80, message.size))
        phase = 3
        return payload
    }

    fun writeMessage3(payload: ByteArray = ByteArray(0)): ByteArray {
        if (phase != 3) throw NoiseException("writeMessage3 wrong phase")
        val remoteEphemeral = re ?: throw NoiseException("missing remote ephemeral key")
        val localStatic = X25519KeyPair.generate(random)
        s = localStatic
        val c1 = ss.encryptAndHash(localStatic.publicKey)
        ss.mixKey(localStatic.agreement(remoteEphemeral))
        val c2 = ss.encryptAndHash(payload)
        phase = 4
        return concat(c1, c2)
    }

    fun split(): Pair<NoiseCipherState, NoiseCipherState> {
        if (phase != 4) throw NoiseException("split wrong phase")
        phase = 5
        return ss.split()
    }

    fun clear() {
        ss.clear()
        e?.privateKey?.fill(0)
        s?.privateKey?.fill(0)
        e = null
        s = null
        re = null
    }
}

internal fun concat(vararg parts: ByteArray): ByteArray {
    var total = 0
    for (p in parts) total += p.size
    val out = ByteArray(total)
    var offset = 0
    for (p in parts) {
        p.copyInto(out, offset)
        offset += p.size
    }
    return out
}

private fun sha256(data: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(data)

private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return mac.doFinal(data)
}

internal fun hkdf2(chainingKey: ByteArray, inputKeyMaterial: ByteArray): Pair<ByteArray, ByteArray> {
    val temp = hmacSha256(chainingKey, inputKeyMaterial)
    try {
        val o1 = hmacSha256(temp, byteArrayOf(1))
        val o2 = hmacSha256(temp, concat(o1, byteArrayOf(2)))
        return o1 to o2
    } finally {
        temp.fill(0)
    }
}
