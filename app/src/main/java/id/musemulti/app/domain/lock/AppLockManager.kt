package id.musemulti.app.domain.lock

import id.musemulti.app.data.prefs.AppPreferences
import id.musemulti.app.data.prefs.PreferencesRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PBKDF2-HMAC-SHA256 PIN hashing (>= 120k iterations, 16-byte salt, constant-time compare). */
object PinHasher {
    const val ITERATIONS = 120_000
    const val SALT_BYTES = 16
    const val KEY_BITS = 256
    private val PIN_RE = Regex("^\\d{6}$")

    fun isSixDigits(pin: String): Boolean = PIN_RE.matches(pin)

    fun newSalt(random: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(SALT_BYTES)
        random.nextBytes(salt)
        return salt
    }

    fun hash(pin: String, salt: ByteArray, iterations: Int = ITERATIONS, keyBits: Int = KEY_BITS): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, keyBits)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun verify(pin: String, salt: ByteArray, expectedHash: ByteArray, iterations: Int = ITERATIONS): Boolean {
        // Always derive the full 256-bit key; a truncated/oversized expected hash can never verify.
        if (expectedHash.size != KEY_BITS / 8) return false
        val actual = hash(pin, salt, iterations, KEY_BITS)
        return MessageDigest.isEqual(actual, expectedHash)
    }
}

object LockPolicy {
    /** Lock when elapsed time since backgrounding reached the timeout (0 = immediately). */
    fun shouldLock(now: Long, backgroundedAt: Long?, timeoutSec: Int): Boolean {
        if (backgroundedAt == null) return false
        if (timeoutSec <= 0) return true
        return now - backgroundedAt >= timeoutSec * 1000L
    }
}

sealed interface LockState {
    data object Unlocked : LockState
    data object Locked : LockState
    data object NeedsSetup : LockState
}

data class PinResult(
    val success: Boolean,
    val attemptsLeft: Int = 0,
    val lockoutRemainingMs: Long = 0L,
    val validationError: Boolean = false,
)

/**
 * App-scoped lock state machine (P1). Lock-out after 5 consecutive failures lasts 30 s and is kept
 * in memory only. No plaintext PIN is ever stored; only PBKDF2 hash + salt persisted in DataStore.
 */
class AppLockManager(
    private val prefs: PreferencesRepository,
    private val now: () -> Long,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow<LockState>(LockState.Unlocked)
    val state: StateFlow<LockState> = _state.asStateFlow()

    private var failures = 0
    private var lockoutUntil = 0L
    private var backgroundedAt: Long? = null
    private val random = SecureRandom()

    /** Reads persisted prefs to decide the cold-start state (Locked when lock is enabled). */
    suspend fun initialize() {
        val p = prefs.current()
        _state.value = if (p.appLockEnabled && p.pinHash != null && p.pinSalt != null) {
            LockState.Locked
        } else {
            LockState.Unlocked
        }
    }

    /** Enabled without verifiable PIN material is treated as NeedsSetup. */
    val needsSetup: Boolean
        get() = _state.value == LockState.NeedsSetup

    suspend fun setEnabled(enabled: Boolean, pin: String?): PinResult {
        if (enabled) {
            if (pin == null || !PinHasher.isSixDigits(pin)) {
                return PinResult(success = false, validationError = true)
            }
            val salt = PinHasher.newSalt(random)
            val hash = withContext(ioDispatcher) { PinHasher.hash(pin, salt) }
            prefs.setAppLock(true, Base64Codec.encode(hash), Base64Codec.encode(salt))
            failures = 0
            lockoutUntil = 0L
            _state.value = LockState.Unlocked
            return PinResult(success = true)
        }
        prefs.setAppLock(false, null, null)
        backgroundedAt = null
        _state.value = LockState.Unlocked
        return PinResult(success = true)
    }

    /** Disable requires verification of the current PIN first (T-LOCK-13). */
    suspend fun disableWithPin(pin: String): PinResult {
        val r = verifyPin(pin)
        if (!r.success) return r
        return setEnabled(false, null)
    }

    suspend fun verifyPin(pin: String): PinResult {
        val t = now()
        if (t < lockoutUntil) {
            return PinResult(success = false, attemptsLeft = 0, lockoutRemainingMs = lockoutUntil - t)
        }
        if (!PinHasher.isSixDigits(pin)) {
            return PinResult(success = false, validationError = true)
        }
        val p: AppPreferences = prefs.current()
        val hash = p.pinHash?.let { Base64Codec.decode(it) }
        val salt = p.pinSalt?.let { Base64Codec.decode(it) }
        if (hash == null || salt == null) {
            _state.value = LockState.NeedsSetup
            return PinResult(success = false)
        }
        val ok = withContext(ioDispatcher) { PinHasher.verify(pin, salt, hash) }
        if (ok) {
            failures = 0
            lockoutUntil = 0L
            backgroundedAt = null
            _state.value = LockState.Unlocked
            return PinResult(success = true)
        }
        failures++
        if (failures >= MAX_FAILURES) {
            failures = 0
            lockoutUntil = t + LOCKOUT_MS
            return PinResult(success = false, attemptsLeft = 0, lockoutRemainingMs = LOCKOUT_MS)
        }
        return PinResult(success = false, attemptsLeft = MAX_FAILURES - failures)
    }

    suspend fun changePin(oldPin: String, newPin: String): PinResult {
        val t = now()
        if (t < lockoutUntil) {
            return PinResult(success = false, lockoutRemainingMs = lockoutUntil - t)
        }
        val p = prefs.current()
        val hash = p.pinHash?.let { Base64Codec.decode(it) }
        val salt = p.pinSalt?.let { Base64Codec.decode(it) }
        if (hash == null || salt == null) return PinResult(success = false)
        val oldOk = PinHasher.isSixDigits(oldPin) &&
            withContext(ioDispatcher) { PinHasher.verify(oldPin, salt, hash) }
        if (!oldOk) return PinResult(success = false)
        if (!PinHasher.isSixDigits(newPin)) return PinResult(success = false, validationError = true)
        val newSalt = PinHasher.newSalt(random)
        val newHash = withContext(ioDispatcher) { PinHasher.hash(newPin, newSalt) }
        prefs.setAppLock(true, Base64Codec.encode(newHash), Base64Codec.encode(newSalt))
        return PinResult(success = true)
    }

    fun onBiometricResult(success: Boolean) {
        if (success && _state.value == LockState.Locked) {
            failures = 0
            lockoutUntil = 0L
            backgroundedAt = null
            _state.value = LockState.Unlocked
        }
    }

    fun onAppBackgrounded(now: Long) {
        backgroundedAt = now
    }

    suspend fun onAppForegrounded(now: Long) {
        val p = prefs.current()
        if (!p.appLockEnabled) {
            _state.value = LockState.Unlocked
            return
        }
        val bg = backgroundedAt
        if (bg != null && LockPolicy.shouldLock(now, bg, p.autoLockTimeoutSec)) {
            _state.value = LockState.Locked
        }
        backgroundedAt = null
    }

    fun lockNow() {
        if (_state.value == LockState.Unlocked && lockoutUntil == 0L) {
            // Only lock when a lock had been configured; callers check prefs first.
            _state.value = LockState.Locked
        }
    }

    suspend fun lockIfEnabled() {
        val p = prefs.current()
        _state.value = if (p.appLockEnabled && p.pinHash != null && p.pinSalt != null) LockState.Locked else LockState.Unlocked
    }

    companion object {
        const val MAX_FAILURES = 5
        const val LOCKOUT_MS = 30_000L
    }
}

/** Minimal Base64 helper (java.util.Base64 requires API 26+, which is our minSdk). */
object Base64Codec {
    fun encode(bytes: ByteArray): String = java.util.Base64.getEncoder().encodeToString(bytes)
    fun decode(text: String): ByteArray? = try {
        java.util.Base64.getDecoder().decode(text)
    } catch (e: IllegalArgumentException) {
        null
    }
}
