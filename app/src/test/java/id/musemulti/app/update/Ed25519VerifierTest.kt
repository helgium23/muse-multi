package id.musemulti.app.update

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Base64

/** L0 — Ed25519 verification against RFC 8032 §7.1 test vectors (T-UPD-MAN-15). */
class Ed25519VerifierTest {
    private val verifier = BouncyCastleEd25519Verifier()

    private fun hex(s: String): ByteArray {
        val clean = s.replace(" ", "").replace("\n", "")
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    /** Ed25519 SubjectPublicKeyInfo DER prefix (OID 1.3.101.112) followed by the raw 32-byte key. */
    private fun spki(rawPublicHex: String): ByteArray =
        hex("302a300506032b6570032100") + hex(rawPublicHex)

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    // RFC 8032 TEST 1 (empty message)
    private val pub1 = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"
    private val msg1 = ""
    private val sig1 = "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
        "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"

    // RFC 8032 TEST 2 (one byte message 0x72)
    private val pub2 = "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c"
    private val msg2 = "72"
    private val sig2 = "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da" +
        "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00"

    // RFC 8032 TEST 3 (two byte message 0xaf82)
    private val pub3 = "fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025"
    private val msg3 = "af82"
    private val sig3 = "6291d657deec24024827e69c3abe01a30ce548a284743a445e3680d7db5ac3ac" +
        "18ff9b538d16f290ae67f760984dc6594a7c15e9716ed28dc027beceea1ec40a"

    @Test
    fun `T-UPD-MAN-15 rfc 8032 test vectors 1 to 3 verify`() {
        assertThat(verifier.verify(spki(pub1), msg1.toByteArray(), hex(sig1))).isTrue()
        assertThat(verifier.verify(spki(pub2), hex(msg2), hex(sig2))).isTrue()
        assertThat(verifier.verify(spki(pub3), hex(msg3), hex(sig3))).isTrue()
    }

    @Test
    fun `T-UPD-MAN-15 rfc 8032 vectors reject modified message signature or key`() {
        // Modified message
        assertThat(verifier.verify(spki(pub2), hex("73"), hex(sig2))).isFalse()
        assertThat(verifier.verify(spki(pub3), hex("af83"), hex(sig3))).isFalse()
        // Modified signature byte
        val badSig = hex(sig2).also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertThat(verifier.verify(spki(pub2), hex(msg2), badSig)).isFalse()
        // Wrong public key
        assertThat(verifier.verify(spki(pub3), hex(msg2), hex(sig2))).isFalse()
        // Truncated / oversized signature
        assertThat(verifier.verify(spki(pub2), hex(msg2), hex(sig2).copyOf(63))).isFalse()
        assertThat(verifier.verify(spki(pub2), hex(msg2), hex(sig2) + byteArrayOf(0))).isFalse()
        // Bad public key bytes never throw
        assertThat(verifier.verify(ByteArray(0), hex(msg2), hex(sig2))).isFalse()
        assertThat(verifier.verify(byteArrayOf(1, 2, 3), hex(msg2), hex(sig2))).isFalse()
    }

    @Test
    fun `T-UPD-MAN-15 verifier accepts base64 keys through signer roundtrip`() {
        // Cross-check with JDK key generation: SPKI encoding is the same 44 bytes for Ed25519.
        val gen = java.security.KeyPairGenerator.getInstance("Ed25519")
        val kp = gen.generateKeyPair()
        val sig = java.security.Signature.getInstance("Ed25519").run {
            initSign(kp.private)
            update("hello".toByteArray())
            sign()
        }
        assertThat(b64(kp.public.encoded)).isNotEmpty()
        assertThat(verifier.verify(kp.public.encoded, "hello".toByteArray(), sig)).isTrue()
        assertThat(verifier.verify(kp.public.encoded, "hello!".toByteArray(), sig)).isFalse()
    }
}
