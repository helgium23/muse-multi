package id.musemulti.app.domain.lock

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.data.prefs.PreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** L1 (Robolectric) - AppLockManager with real file-backed DataStore and PBKDF2 hashing (T-LOCK-01..14). */
class AppLockManagerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private class Env(dir: File) {
        val file: File = File(dir, "prefs.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefs = PreferencesRepository.createForFile(file, scope)
        var now: Long = 1_700_000_000_000L
        fun manager(): AppLockManager = AppLockManager(prefs, { now }, Dispatchers.IO)
        fun close() {
            scope.cancel()
        }
    }

    private fun newEnv(): Env = Env(tmp.newFolder())

    private fun containsAscii(haystack: ByteArray, needle: String): Boolean {
        val n = needle.toByteArray(Charsets.US_ASCII)
        if (n.isEmpty() || haystack.size < n.size) return false
        outer@ for (i in 0..haystack.size - n.size) {
            for (j in n.indices) if (haystack[i + j] != n[j]) continue@outer
            return true
        }
        return false
    }

    private fun ByteArray.isAllZero(): Boolean = all { it.toInt() == 0 }

    // ------------------------------------------------------------------ T-LOCK-01
    @Test
    fun `T-LOCK-01 default preferences are unlocked with lock disabled`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val p = env.prefs.current()
            assertThat(p.appLockEnabled).isFalse()
            assertThat(p.pinHash).isNull()
            assertThat(p.pinSalt).isNull()
            assertThat(p.autoLockTimeoutSec).isEqualTo(60)
            val m = env.manager()
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            m.initialize()
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            assertThat(m.needsSetup).isFalse()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-02
    @Test
    fun `T-LOCK-02 setEnabled stores PBKDF2 hash and 16-byte salt with no plaintext pin`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            val res = m.setEnabled(true, "123456")
            assertThat(res).isEqualTo(PinResult(success = true))
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)

            val p = env.prefs.current()
            assertThat(p.appLockEnabled).isTrue()
            val hash = Base64Codec.decode(p.pinHash!!)
            val salt = Base64Codec.decode(p.pinSalt!!)
            assertThat(hash).isNotNull()
            assertThat(salt).isNotNull()
            assertThat(hash!!).hasLength(32) // 256-bit PBKDF2-HMAC-SHA256 output
            assertThat(salt!!).hasLength(16)
            assertThat(salt.isAllZero()).isFalse()
            // Stored hash is exactly PBKDF2(pin, salt) with production parameters.
            assertThat(hash).isEqualTo(PinHasher.hash("123456", salt))
            assertThat(PinHasher.verify("123456", salt, hash)).isTrue()
            assertThat(PinHasher.verify("654321", salt, hash)).isFalse()

            // Plaintext PIN never appears in the DataStore file.
            val bytes = env.file.readBytes()
            assertThat(containsAscii(bytes, "123456")).isFalse()
            assertThat(containsAscii(bytes, p.pinHash!!)).isTrue() // hash itself is stored, as expected
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-03
    @Test
    fun `T-LOCK-03 setEnabled rejects invalid pins and stores nothing`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            val bad = listOf<String?>("12345", "1234567", "12345a", "", "abcdef", " 12345", "123 456", null)
            for (pin in bad) {
                val res = if (pin == null) m.setEnabled(true, null) else m.setEnabled(true, pin)
                assertThat(res.success).isFalse()
                assertThat(res.validationError).isTrue()
            }
            val p = env.prefs.current()
            assertThat(p.appLockEnabled).isFalse()
            assertThat(p.pinHash).isNull()
            assertThat(p.pinSalt).isNull()
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            assertThat(env.file.exists()).isFalse() // nothing was ever written
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-04
    @Test
    fun `T-LOCK-04 verifyPin accepts the right pin and counts failures for the wrong one`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            assertThat(m.verifyPin("123456")).isEqualTo(PinResult(success = true))
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)

            val wrong = m.verifyPin("111111")
            assertThat(wrong.success).isFalse()
            assertThat(wrong.attemptsLeft).isEqualTo(4)
            assertThat(wrong.lockoutRemainingMs).isEqualTo(0L)
            assertThat(wrong.validationError).isFalse()

            // Malformed pin is a validation error and does not consume an attempt.
            val malformed = m.verifyPin("abc")
            assertThat(malformed.success).isFalse()
            assertThat(malformed.validationError).isTrue()
            val nextWrong = m.verifyPin("222222")
            assertThat(nextWrong.attemptsLeft).isEqualTo(3) // 5 - 2 failures
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-05
    @Test
    fun `T-LOCK-05 five consecutive failures lock for 30 seconds and the right pin is rejected during lockout`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            val t0 = env.now
            assertThat(m.verifyPin("000000").attemptsLeft).isEqualTo(4)
            assertThat(m.verifyPin("000001").attemptsLeft).isEqualTo(3)
            assertThat(m.verifyPin("000002").attemptsLeft).isEqualTo(2)
            assertThat(m.verifyPin("000003").attemptsLeft).isEqualTo(1)
            val fifth = m.verifyPin("000004")
            assertThat(fifth.success).isFalse()
            assertThat(fifth.attemptsLeft).isEqualTo(0)
            assertThat(fifth.lockoutRemainingMs).isEqualTo(AppLockManager.LOCKOUT_MS)
            assertThat(AppLockManager.LOCKOUT_MS).isEqualTo(30_000L)
            assertThat(AppLockManager.MAX_FAILURES).isEqualTo(5)

            // Right PIN during lockout is rejected without hashing/accepting.
            val during = m.verifyPin("123456")
            assertThat(during.success).isFalse()
            assertThat(during.attemptsLeft).isEqualTo(0)
            assertThat(during.lockoutRemainingMs).isEqualTo(30_000L)

            env.now = t0 + 10_000L
            val later = m.verifyPin("123456")
            assertThat(later.success).isFalse()
            assertThat(later.lockoutRemainingMs).isEqualTo(20_000L)

            env.now = t0 + 29_999L
            val justBefore = m.verifyPin("123456")
            assertThat(justBefore.success).isFalse()
            assertThat(justBefore.lockoutRemainingMs).isEqualTo(1L)

            // After 30 s the lockout expires: the right PIN is accepted and the counter is reset.
            env.now = t0 + 30_000L
            assertThat(m.verifyPin("123456")).isEqualTo(PinResult(success = true))
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            // Counter reset: a single wrong PIN afterwards leaves 4 attempts again.
            assertThat(m.verifyPin("000000").attemptsLeft).isEqualTo(4)
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-06
    @Test
    fun `T-LOCK-06 a success before five failures resets the failure counter`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            assertThat(m.verifyPin("000000").attemptsLeft).isEqualTo(4)
            assertThat(m.verifyPin("000001").attemptsLeft).isEqualTo(3)
            assertThat(m.verifyPin("000002").attemptsLeft).isEqualTo(2)
            assertThat(m.verifyPin("123456").success).isTrue()
            // Back to a fresh counter.
            assertThat(m.verifyPin("000000").attemptsLeft).isEqualTo(4)
            assertThat(m.verifyPin("000001").attemptsLeft).isEqualTo(3)
            assertThat(m.verifyPin("000002").attemptsLeft).isEqualTo(2)
            assertThat(m.verifyPin("000003").attemptsLeft).isEqualTo(1)
            // Still not locked after 4 failures following the reset.
            val fourth = m.verifyPin("123456")
            assertThat(fourth.success).isTrue()
            assertThat(m.verifyPin("000004").attemptsLeft).isEqualTo(4)
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-07
    @Test
    fun `T-LOCK-07 changePin requires the old pin validates the new one and rotates hash and salt`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            val before = env.prefs.current()
            val oldSalt = Base64Codec.decode(before.pinSalt!!)!!
            val oldHash = Base64Codec.decode(before.pinHash!!)!!

            // Wrong old pin: no change.
            val wrongOld = m.changePin("000000", "654321")
            assertThat(wrongOld.success).isFalse()
            assertThat(env.prefs.current().pinHash).isEqualTo(before.pinHash)
            assertThat(env.prefs.current().pinSalt).isEqualTo(before.pinSalt)
            assertThat(m.verifyPin("123456").success).isTrue()

            // Right old pin, invalid new pin: validation error, no change.
            val badNew = m.changePin("123456", "12345")
            assertThat(badNew.success).isFalse()
            assertThat(badNew.validationError).isTrue()
            assertThat(env.prefs.current().pinHash).isEqualTo(before.pinHash)
            assertThat(env.prefs.current().pinSalt).isEqualTo(before.pinSalt)

            // Wrong old and malformed new: old failure wins (no validationError).
            val malformedOld = m.changePin("abc", "12")
            assertThat(malformedOld.success).isFalse()
            assertThat(malformedOld.validationError).isFalse()

            // Success: hash and salt both rotate; old pin no longer verifies.
            assertThat(m.changePin("123456", "654321")).isEqualTo(PinResult(success = true))
            val after = env.prefs.current()
            assertThat(after.appLockEnabled).isTrue()
            val newSalt = Base64Codec.decode(after.pinSalt!!)!!
            val newHash = Base64Codec.decode(after.pinHash!!)!!
            assertThat(newSalt).isNotEqualTo(oldSalt)
            assertThat(newHash).isNotEqualTo(oldHash)
            assertThat(PinHasher.verify("654321", newSalt, newHash)).isTrue()
            assertThat(PinHasher.verify("123456", newSalt, newHash)).isFalse()
            assertThat(m.verifyPin("123456").success).isFalse()
            assertThat(m.verifyPin("654321").success).isTrue()
        } finally {
            env.close()
        }
    }

    @Test
    fun `changePin is rejected during lockout and when no pin is stored`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            // No PIN material yet.
            assertThat(m.changePin("123456", "654321")).isEqualTo(PinResult(success = false))
            m.setEnabled(true, "123456")
            val t0 = env.now
            repeat(5) { m.verifyPin("000000") }
            val locked = m.changePin("123456", "654321")
            assertThat(locked.success).isFalse()
            assertThat(locked.lockoutRemainingMs).isEqualTo(30_000L)
            env.now = t0 + 30_000L
            assertThat(m.changePin("123456", "654321").success).isTrue()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-08/09/14 via manager lifecycle
    @Test
    fun `T-LOCK-08 foreground after timeout locks only when elapsed reaches the configured timeout`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            env.prefs.setAutoLockTimeoutSec(60)

            m.onAppBackgrounded(1_000L)
            m.onAppForegrounded(1_000L + 30_000L)
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)

            // Foreground clears backgroundedAt: a later foreground without backgrounding never locks.
            m.onAppForegrounded(1_000L + 120_000L)
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)

            // Fresh background: 61 s elapsed with timeout 60 => locked.
            m.onAppBackgrounded(200_000L)
            m.onAppForegrounded(261_000L)
            assertThat(m.state.value).isEqualTo(LockState.Locked)

            // Unlock again, then timeout 0 locks immediately even with zero elapsed time.
            assertThat(m.verifyPin("123456").success).isTrue()
            env.prefs.setAutoLockTimeoutSec(0)
            m.onAppBackgrounded(300_000L)
            m.onAppForegrounded(300_000L)
            assertThat(m.state.value).isEqualTo(LockState.Locked)

            // Timeout 300: 30 s does not lock, 300 s locks.
            m.verifyPin("123456")
            env.prefs.setAutoLockTimeoutSec(300)
            m.onAppBackgrounded(400_000L)
            m.onAppForegrounded(430_000L)
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            m.onAppBackgrounded(500_000L)
            m.onAppForegrounded(800_000L)
            assertThat(m.state.value).isEqualTo(LockState.Locked)

            // Timeout 900.
            m.verifyPin("123456")
            env.prefs.setAutoLockTimeoutSec(900)
            m.onAppBackgrounded(1_000_000L)
            m.onAppForegrounded(1_899_999L)
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            m.onAppBackgrounded(1_000_000L)
            m.onAppForegrounded(1_900_000L)
            assertThat(m.state.value).isEqualTo(LockState.Locked)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-LOCK-09 background shorter than one second never locks for positive timeouts`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            for (timeout in listOf(60, 300, 900)) {
                env.prefs.setAutoLockTimeoutSec(timeout)
                m.onAppBackgrounded(10_000L)
                m.onAppForegrounded(10_999L)
                assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            }
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-LOCK-14 invalid autoLockTimeoutSec falls back to 60 seconds both in storage and lock decision`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            env.prefs.setAutoLockTimeoutSec(120) // not in {0, 60, 300, 900}
            assertThat(env.prefs.current().autoLockTimeoutSec).isEqualTo(60)
            env.prefs.setAutoLockTimeoutSec(-1)
            assertThat(env.prefs.current().autoLockTimeoutSec).isEqualTo(60)
            env.prefs.setAutoLockTimeoutSec(120)
            m.onAppBackgrounded(1_000L)
            m.onAppForegrounded(31_000L) // 30 s would be enough only if 120 were honoured as... not for 60 either: stays unlocked
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            m.onAppBackgrounded(40_000L)
            m.onAppForegrounded(40_000L + 60_000L)
            assertThat(m.state.value).isEqualTo(LockState.Locked)
            for (valid in listOf(0, 60, 300, 900)) {
                env.prefs.setAutoLockTimeoutSec(valid)
                assertThat(env.prefs.current().autoLockTimeoutSec).isEqualTo(valid)
            }
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-10
    @Test
    fun `T-LOCK-10 cold start with lock enabled starts Locked disabled starts Unlocked`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m1 = env.manager()
            m1.setEnabled(true, "123456")
            // Simulated process death: brand new manager on the same persisted DataStore.
            val m2 = env.manager()
            assertThat(m2.state.value).isEqualTo(LockState.Unlocked) // default before initialize
            m2.initialize()
            assertThat(m2.state.value).isEqualTo(LockState.Locked)
            assertThat(m2.verifyPin("123456").success).isTrue()
            assertThat(m2.state.value).isEqualTo(LockState.Unlocked)

            // lockIfEnabled mirrors persisted state.
            m2.lockIfEnabled()
            assertThat(m2.state.value).isEqualTo(LockState.Locked)

            // Disabled lock: new manager initializes Unlocked.
            m1.setEnabled(false, null)
            val m3 = env.manager()
            m3.initialize()
            assertThat(m3.state.value).isEqualTo(LockState.Unlocked)
            m3.lockIfEnabled()
            assertThat(m3.state.value).isEqualTo(LockState.Unlocked)
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-11
    @Test
    fun `T-LOCK-11 biometric success unlocks Locked and failure or cancel keeps it locked`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            // 5 wrong PINs -> lockout, then biometric success clears failures and lockout.
            repeat(5) { m.verifyPin("000000") }
            val lockedOut = m.verifyPin("123456")
            assertThat(lockedOut.success).isFalse()
            assertThat(lockedOut.lockoutRemainingMs).isEqualTo(30_000L)

            val m2 = env.manager()
            m2.initialize()
            assertThat(m2.state.value).isEqualTo(LockState.Locked)
            m2.onBiometricResult(false) // fail/cancel/error
            assertThat(m2.state.value).isEqualTo(LockState.Locked)
            m2.onBiometricResult(true)
            assertThat(m2.state.value).isEqualTo(LockState.Unlocked)
            // Calling with success while already unlocked is harmless.
            m2.onBiometricResult(true)
            assertThat(m2.state.value).isEqualTo(LockState.Unlocked)

            // Biometric success bypasses an active PIN lockout (lockout state is in-memory on the same manager).
            repeat(5) { m.verifyPin("000000") }
            assertThat(m.verifyPin("123456").success).isFalse()
            m.onBiometricResult(false)
            assertThat(m.state.value).isEqualTo(LockState.Unlocked) // m was never Locked: biometric result does not change Unlocked
            m.onBiometricResult(true)
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            // After biometric success on a locked manager the lockout counters are cleared.
            val m3 = env.manager()
            m3.initialize()
            repeat(5) { m3.verifyPin("000000") }
            assertThat(m3.verifyPin("123456").success).isFalse() // locked out
            m3.onBiometricResult(true)
            assertThat(m3.state.value).isEqualTo(LockState.Unlocked)
            assertThat(m3.verifyPin("123456").success).isTrue() // lockout cleared by biometric success
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-12
    @Test
    fun `T-LOCK-12 lockNow locks an unlocked manager and requires pin or biometric afterwards`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            m.lockNow()
            assertThat(m.state.value).isEqualTo(LockState.Locked)
            assertThat(m.verifyPin("000000").success).isFalse()
            assertThat(m.state.value).isEqualTo(LockState.Locked) // wrong pin does not unlock
            assertThat(m.verifyPin("123456").success).isTrue()
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            // lockNow again works.
            m.lockNow()
            assertThat(m.state.value).isEqualTo(LockState.Locked)
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-LOCK-13
    @Test
    fun `T-LOCK-13 disableWithPin requires verification and removes hash and salt`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            val before = env.prefs.current()

            // Wrong PIN keeps the lock enabled.
            val wrong = m.disableWithPin("000000")
            assertThat(wrong.success).isFalse()
            assertThat(env.prefs.current().appLockEnabled).isTrue()
            assertThat(env.prefs.current().pinHash).isEqualTo(before.pinHash)
            assertThat(env.prefs.current().pinSalt).isEqualTo(before.pinSalt)

            // Malformed PIN is a validation error and does not disable.
            val malformed = m.disableWithPin("12")
            assertThat(malformed.success).isFalse()
            assertThat(malformed.validationError).isTrue()
            assertThat(env.prefs.current().appLockEnabled).isTrue()

            // Right PIN disables and clears the stored material.
            assertThat(m.disableWithPin("123456")).isEqualTo(PinResult(success = true))
            val after = env.prefs.current()
            assertThat(after.appLockEnabled).isFalse()
            assertThat(after.pinHash).isNull()
            assertThat(after.pinSalt).isNull()
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            // Cold start after disabling is Unlocked.
            val m2 = env.manager()
            m2.initialize()
            assertThat(m2.state.value).isEqualTo(LockState.Unlocked)
        } finally {
            env.close()
        }
    }

    @Test
    fun `enabled flag without usable pin material surfaces as NeedsSetup on verify`(): Unit = runBlocking {
        val env = newEnv()
        try {
            // Enabled flag with no hash/salt.
            env.prefs.setAppLock(true, null, null)
            val m = env.manager()
            m.initialize()
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
            val res = m.verifyPin("123456")
            assertThat(res.success).isFalse()
            assertThat(m.state.value).isEqualTo(LockState.NeedsSetup)
            assertThat(m.needsSetup).isTrue()

            // Corrupt (non-Base64) hash material is treated the same way, without crashing.
            env.prefs.setAppLock(true, "!!!not-base64!!!", Base64Codec.encode(ByteArray(16)))
            val m2 = env.manager()
            val res2 = m2.verifyPin("123456")
            assertThat(res2.success).isFalse()
            assertThat(m2.state.value).isEqualTo(LockState.NeedsSetup)
        } finally {
            env.close()
        }
    }

    @Test
    fun `disabling clears background timestamp so a later foreground never locks`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val m = env.manager()
            m.setEnabled(true, "123456")
            m.onAppBackgrounded(1_000L)
            m.setEnabled(false, null)
            m.onAppForegrounded(1_000_000L)
            assertThat(m.state.value).isEqualTo(LockState.Unlocked)
        } finally {
            env.close()
        }
    }
}
