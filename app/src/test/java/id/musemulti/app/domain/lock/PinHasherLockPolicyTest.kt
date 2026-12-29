package id.musemulti.app.domain.lock

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** L0 - pure PIN hashing and lock-timeout policy (T-LOCK-03/04/08/09 parts). */
class PinHasherLockPolicyTest {
    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    // ------------------------------------------------------------------ PIN format
    @Test
    fun `T-LOCK-03 only exactly six ASCII digits are accepted as PIN`() {
        assertThat(PinHasher.isSixDigits("123456")).isTrue()
        assertThat(PinHasher.isSixDigits("000000")).isTrue()
        assertThat(PinHasher.isSixDigits("999999")).isTrue()
        val bad = listOf(
            "", " ", "12345", "1234567", "12345a", "a12345", "abcdef", "123 45", " 123456", "123456 ",
            "12345\n", "12.456", "+12345", "-12345", "１２３４５６", "\u0661\u0662\u0663\u0664\u0665\u0666",
            "12345\u0000",
        )
        for (pin in bad) assertThat(PinHasher.isSixDigits(pin)).isFalse()
    }

    // ------------------------------------------------------------------ salt
    @Test
    fun `newSalt returns 16 random bytes and differs between calls`() {
        val a = PinHasher.newSalt()
        val b = PinHasher.newSalt()
        assertThat(a).hasLength(PinHasher.SALT_BYTES)
        assertThat(PinHasher.SALT_BYTES).isEqualTo(16)
        assertThat(b).hasLength(16)
        assertThat(a).isNotEqualTo(b)
        // Also not all zero.
        assertThat(a.any { it.toInt() != 0 }).isTrue()
    }

    // ------------------------------------------------------------------ PBKDF2
    @Test
    fun `hash matches the PBKDF2-HMAC-SHA256 reference vector with configurable iterations and key size`() {
        // RFC 7914 / well-known PBKDF2-HMAC-SHA256 vector: P="password", S="salt", c=1, dkLen=32.
        val dk = PinHasher.hash("password", "salt".toByteArray(), iterations = 1, keyBits = 256)
        assertThat(hex(dk)).isEqualTo("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b")
        // 2 iterations variant: first 32 bytes of the 64-byte known vector.
        val dk2 = PinHasher.hash("password", "salt".toByteArray(), iterations = 2, keyBits = 256)
        assertThat(hex(dk2)).isEqualTo("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43")
    }

    @Test
    fun `production parameters are at least 120k iterations 16-byte salt and 256-bit output`() {
        assertThat(PinHasher.ITERATIONS).isAtLeast(120_000)
        assertThat(PinHasher.SALT_BYTES).isEqualTo(16)
        assertThat(PinHasher.KEY_BITS).isEqualTo(256)
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash("123456", salt)
        assertThat(hash).hasLength(32)
        // Default invocation uses the production iteration count: differs from a 1-iteration hash.
        assertThat(hash).isNotEqualTo(PinHasher.hash("123456", salt, iterations = 1))
    }

    @Test
    fun `T-LOCK-04 hash is deterministic per salt and verify accepts only the matching pin salt and hash`() {
        val salt = PinHasher.newSalt()
        val otherSalt = PinHasher.newSalt()
        val hash = PinHasher.hash("123456", salt)
        assertThat(PinHasher.hash("123456", salt)).isEqualTo(hash) // deterministic
        assertThat(PinHasher.hash("123456", otherSalt)).isNotEqualTo(hash) // salt matters
        assertThat(PinHasher.hash("123457", salt)).isNotEqualTo(hash) // pin matters

        assertThat(PinHasher.verify("123456", salt, hash)).isTrue()
        assertThat(PinHasher.verify("123457", salt, hash)).isFalse()
        assertThat(PinHasher.verify("123456", otherSalt, hash)).isFalse()
        assertThat(PinHasher.verify("123456", salt, PinHasher.hash("654321", salt))).isFalse()
        // A truncated/tampered expected hash must not verify (size is part of the comparison).
        assertThat(PinHasher.verify("123456", salt, hash.copyOf(16))).isFalse()
    }

    @Test
    fun `two different pins with independent salts produce unrelated hashes`() {
        val saltA = PinHasher.newSalt()
        val saltB = PinHasher.newSalt()
        val hashA = PinHasher.hash("111111", saltA)
        val hashB = PinHasher.hash("111111", saltB)
        assertThat(hashA).isNotEqualTo(hashB)
        assertThat(PinHasher.verify("111111", saltA, hashA)).isTrue()
        assertThat(PinHasher.verify("111111", saltB, hashB)).isTrue()
        assertThat(PinHasher.verify("111111", saltA, hashB)).isFalse()
    }

    // ------------------------------------------------------------------ LockPolicy
    @Test
    fun `T-LOCK-08 LockPolicy never locks without a background timestamp`() {
        assertThat(LockPolicy.shouldLock(now = 1_000_000L, backgroundedAt = null, timeoutSec = 0)).isFalse()
        assertThat(LockPolicy.shouldLock(now = 1_000_000L, backgroundedAt = null, timeoutSec = 60)).isFalse()
        assertThat(LockPolicy.shouldLock(now = 1_000_000L, backgroundedAt = null, timeoutSec = 900)).isFalse()
    }

    @Test
    fun `T-LOCK-08 timeout 60 locks at exactly 60 seconds not before`() {
        val bg = 1_000_000L
        assertThat(LockPolicy.shouldLock(bg, bg, 60)).isFalse()
        assertThat(LockPolicy.shouldLock(bg + 500L, bg, 60)).isFalse() // T-LOCK-09 background < 1 s
        assertThat(LockPolicy.shouldLock(bg + 30_000L, bg, 60)).isFalse()
        assertThat(LockPolicy.shouldLock(bg + 59_999L, bg, 60)).isFalse()
        assertThat(LockPolicy.shouldLock(bg + 60_000L, bg, 60)).isTrue()
        assertThat(LockPolicy.shouldLock(bg + 61_000L, bg, 60)).isTrue()
        assertThat(LockPolicy.shouldLock(bg + 86_400_000L, bg, 60)).isTrue()
    }

    @Test
    fun `T-LOCK-08 timeout 0 locks immediately and 300 and 900 follow their second counts`() {
        val bg = 5_000_000L
        // timeout 0 => immediate, even with zero elapsed time.
        assertThat(LockPolicy.shouldLock(bg, bg, 0)).isTrue()
        assertThat(LockPolicy.shouldLock(bg + 1L, bg, 0)).isTrue()

        // timeout 300
        assertThat(LockPolicy.shouldLock(bg + 299_999L, bg, 300)).isFalse()
        assertThat(LockPolicy.shouldLock(bg + 300_000L, bg, 300)).isTrue()
        assertThat(LockPolicy.shouldLock(bg + 30_000L, bg, 300)).isFalse()

        // timeout 900
        assertThat(LockPolicy.shouldLock(bg + 899_999L, bg, 900)).isFalse()
        assertThat(LockPolicy.shouldLock(bg + 900_000L, bg, 900)).isTrue()
        assertThat(LockPolicy.shouldLock(bg + 899_000L, bg, 900)).isFalse()
        assertThat(LockPolicy.shouldLock(bg + 600_000L, bg, 900)).isFalse()
    }

    @Test
    fun `T-LOCK-08 any other timeout value follows the same seconds rule`() {
        val bg = 10_000L
        assertThat(LockPolicy.shouldLock(bg + 119_999L, bg, 120)).isFalse()
        assertThat(LockPolicy.shouldLock(bg + 120_000L, bg, 120)).isTrue()
        // Negative timeout behaves like "immediately".
        assertThat(LockPolicy.shouldLock(bg, bg, -5)).isTrue()
        // Clock moved backwards (now < backgroundedAt): elapsed negative => not locked for positive timeouts.
        assertThat(LockPolicy.shouldLock(bg - 1_000L, bg, 60)).isFalse()
    }
}
