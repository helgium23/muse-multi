package id.musemulti.app.data.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.Lang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** L1 (Robolectric) - DataStore-backed preferences on a real file (T-PREF-01..08, 10). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PreferencesRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private class Env(val file: File) {
        var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var repo: PreferencesRepository = PreferencesRepository.createForFile(file, scope)

        /** Simulates process restart: closes the DataStore scope and opens a new instance on the same file. */
        suspend fun restart() {
            scope.coroutineContext[Job]?.cancelAndJoin()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            repo = PreferencesRepository.createForFile(file, scope)
        }

        suspend fun close() {
            scope.coroutineContext[Job]?.cancelAndJoin()
        }
    }

    private fun newEnv(): Env = Env(File(tmp.newFolder(), "muse_prefs.preferences_pb"))

    /** Opens the raw DataStore on [file] (exclusive) to inspect or tamper with stored keys. */
    private suspend fun rawEdit(file: File, block: suspend (androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>) -> Unit) {
        val rawScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val ds = PreferenceDataStoreFactory.create(scope = rawScope, produceFile = { file })
            block(ds)
        } finally {
            rawScope.coroutineContext[Job]?.cancelAndJoin()
        }
    }

    // ------------------------------------------------------------------ T-PREF-01
    @Test
    fun `T-PREF-01 fresh DataStore exposes all documented defaults`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val p = env.repo.current()
            assertThat(p).isEqualTo(AppPreferences())
            assertThat(p.showCircles).isTrue()
            assertThat(p.darkTheme).isFalse()
            assertThat(p.language).isEqualTo(Lang.ID)
            assertThat(p.autoCheckUpdate).isTrue()
            assertThat(p.lastUpdateCheckAt).isEqualTo(0L)
            assertThat(p.dismissedUpdateVersionCode).isEqualTo(0)
            assertThat(p.appLockEnabled).isFalse()
            assertThat(p.autoLockTimeoutSec).isEqualTo(60)
            assertThat(p.pinHash).isNull()
            assertThat(p.pinSalt).isNull()
            assertThat(env.file.exists()).isFalse() // reading alone never creates the file
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PREF-02
    @Test
    fun `T-PREF-02 SetShowCircles false then true emits and persists across repository recreation`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val events = Channel<AppPreferences>(Channel.UNLIMITED)
            val job = launch { env.repo.flow.collect { events.send(it) } }
            try {
                val initial = withTimeout(5_000) { events.receive() }
                assertThat(initial.showCircles).isTrue()

                env.repo.setShowCircles(false)
                val off = withTimeout(5_000) { events.receive() }
                assertThat(off.showCircles).isFalse()

                env.repo.setShowCircles(true)
                val on = withTimeout(5_000) { events.receive() }
                assertThat(on.showCircles).isTrue()
            } finally {
                job.cancel()
                events.close()
            }
            assertThat(env.repo.current().showCircles).isTrue()

            env.repo.setShowCircles(false)
            env.restart()
            assertThat(env.repo.current().showCircles).isFalse()
            env.repo.setShowCircles(true)
            env.restart()
            assertThat(env.repo.current().showCircles).isTrue()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PREF-03
    @Test
    fun `T-PREF-03 SetDarkTheme toggles default false and persists`(): Unit = runBlocking {
        val env = newEnv()
        try {
            assertThat(env.repo.current().darkTheme).isFalse()
            env.repo.setDarkTheme(true)
            assertThat(env.repo.current().darkTheme).isTrue()
            env.restart()
            assertThat(env.repo.current().darkTheme).isTrue()
            env.repo.setDarkTheme(false)
            assertThat(env.repo.current().darkTheme).isFalse()
            env.restart()
            assertThat(env.repo.current().darkTheme).isFalse()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PREF-04
    @Test
    fun `T-PREF-04 SetLanguage stores en and an unknown stored language reads as id`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.repo.setLanguage(Lang.EN)
            assertThat(env.repo.current().language).isEqualTo(Lang.EN)
            env.close()

            // Stored raw value is "en"; then simulate an unknown/corrupt value "fr".
            rawEdit(env.file) { ds ->
                assertThat(ds.data.first()[stringPreferencesKey("language")]).isEqualTo("en")
                ds.edit { it[stringPreferencesKey("language")] = "fr" }
            }

            env.scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            env.repo = PreferencesRepository.createForFile(env.file, env.scope)
            assertThat(env.repo.current().language).isEqualTo(Lang.ID)
            // Overwriting with a valid language works again.
            env.repo.setLanguage(Lang.EN)
            assertThat(env.repo.current().language).isEqualTo(Lang.EN)
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PREF-05
    @Test
    fun `T-PREF-05 writing the same value twice is idempotent and emits once`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val events = Channel<AppPreferences>(Channel.UNLIMITED)
            val job = launch { env.repo.flow.collect { events.send(it) } }
            try {
                val initial = withTimeout(5_000) { events.receive() }
                assertThat(initial.showCircles).isTrue()

                env.repo.setShowCircles(false)
                assertThat(withTimeout(5_000) { events.receive() }.showCircles).isFalse()
                env.repo.setShowCircles(false) // same value again: no error
                assertThat(env.repo.current().showCircles).isFalse()

                // No duplicate emission for the idempotent write (distinctUntilChanged).
                env.repo.setDarkTheme(true) // unrelated key changes the model, so drain that emission first
                // The dark-theme change itself is allowed to emit once; make sure there is no extra emission from the repeated write.
                val next = withTimeout(5_000) { events.receive() }
                assertThat(next.darkTheme).isTrue()
                env.repo.setShowCircles(false)
                assertThat(withTimeoutOrNull(300) { events.receive() }).isNull()
                assertThat(env.repo.current().showCircles).isFalse()
            } finally {
                job.cancel()
                events.close()
            }
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PREF-06
    @Test
    fun `T-PREF-06 concurrent writes to different keys are both applied without lost update`(): Unit = runBlocking {
        val env = newEnv()
        try {
            coroutineScope {
                awaitAll(
                    async { env.repo.setShowCircles(false) },
                    async { env.repo.setLanguage(Lang.EN) },
                    async { env.repo.setDarkTheme(true) },
                    async { env.repo.setAutoLockTimeoutSec(300) },
                )
            }
            val p = env.repo.current()
            assertThat(p.showCircles).isFalse()
            assertThat(p.language).isEqualTo(Lang.EN)
            assertThat(p.darkTheme).isTrue()
            assertThat(p.autoLockTimeoutSec).isEqualTo(300)

            // A second burst of concurrent writes on the same key leaves one of the written values (no corruption).
            coroutineScope {
                awaitAll(
                    async { env.repo.setLastUpdateCheckAt(111L) },
                    async { env.repo.setLastUpdateCheckAt(222L) },
                )
            }
            assertThat(env.repo.current().lastUpdateCheckAt).isAnyOf(111L, 222L)
            assertThat(env.repo.current().showCircles).isFalse()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PREF-07
    @Test
    fun `T-PREF-07 corrupt DataStore file recovers to defaults without crashing`(): Unit = runBlocking {
        val env = newEnv()
        try {
            // Garbage bytes that are not a valid Preferences protobuf.
            env.file.writeBytes(ByteArray(64) { (it * 7 + 3).toByte() })
            val p = env.repo.current()
            assertThat(p).isEqualTo(AppPreferences())
            // The corruption handler replaced the file: normal writes/reads work afterwards.
            env.repo.setDarkTheme(true)
            env.repo.setLanguage(Lang.EN)
            assertThat(env.repo.current().darkTheme).isTrue()
            assertThat(env.repo.current().language).isEqualTo(Lang.EN)
            env.restart()
            assertThat(env.repo.current().darkTheme).isTrue()
            assertThat(env.repo.current().language).isEqualTo(Lang.EN)
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PREF-08
    @Test
    fun `T-PREF-08 restart with a new instance on the same file keeps every preference`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.repo.setShowCircles(false)
            env.repo.setDarkTheme(true)
            env.repo.setLanguage(Lang.EN)
            env.repo.setAutoCheckUpdate(false)
            env.repo.setLastUpdateCheckAt(1_700_000_123_456L)
            env.repo.setDismissedUpdateVersionCode(7)
            env.repo.setAutoLockTimeoutSec(900)
            env.repo.setAppLock(true, "aGFzaC1oZXJl", "c2FsdC1oZXJl")

            env.restart()
            val p = env.repo.current()
            assertThat(p.showCircles).isFalse()
            assertThat(p.darkTheme).isTrue()
            assertThat(p.language).isEqualTo(Lang.EN)
            assertThat(p.autoCheckUpdate).isFalse()
            assertThat(p.lastUpdateCheckAt).isEqualTo(1_700_000_123_456L)
            assertThat(p.dismissedUpdateVersionCode).isEqualTo(7)
            assertThat(p.autoLockTimeoutSec).isEqualTo(900)
            assertThat(p.appLockEnabled).isTrue()
            assertThat(p.pinHash).isEqualTo("aGFzaC1oZXJl")
            assertThat(p.pinSalt).isEqualTo("c2FsdC1oZXJl")

            // Disabling the lock removes the stored PIN material.
            env.repo.setAppLock(false, null, null)
            env.restart()
            val off = env.repo.current()
            assertThat(off.appLockEnabled).isFalse()
            assertThat(off.pinHash).isNull()
            assertThat(off.pinSalt).isNull()
            // Remaining preferences survive the lock toggle.
            assertThat(off.darkTheme).isTrue()
            assertThat(off.showCircles).isFalse()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PREF-10
    @Test
    fun `T-PREF-10 only timeouts in the valid set are kept others fall back to 60`(): Unit = runBlocking {
        val env = newEnv()
        try {
            for (valid in listOf(0, 60, 300, 900)) {
                env.repo.setAutoLockTimeoutSec(valid)
                assertThat(env.repo.current().autoLockTimeoutSec).isEqualTo(valid)
            }
            for (invalid in listOf(120, -1, 1, 59, 61, 299, 301, 899, 901, Int.MAX_VALUE, Int.MIN_VALUE)) {
                env.repo.setAutoLockTimeoutSec(900) // start from a non-default valid value
                env.repo.setAutoLockTimeoutSec(invalid)
                assertThat(env.repo.current().autoLockTimeoutSec).isEqualTo(60)
            }
            env.close()

            // A corrupt raw timeout value also reads back as the 60 s default.
            rawEdit(env.file) { ds -> ds.edit { it[intPreferencesKey("autoLockTimeoutSec")] = 120 } }
            env.scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            env.repo = PreferencesRepository.createForFile(env.file, env.scope)
            assertThat(env.repo.current().autoLockTimeoutSec).isEqualTo(60)
        } finally {
            env.close()
        }
    }

    @Test
    fun `internal usageActionId roundtrips across restart without changing AppPreferences equality`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val before = env.repo.current()
            assertThat(env.repo.usageActionId()).isNull()
            val id = "0123456789abcdef0123456789abcdef01234567"
            env.repo.setUsageActionId(id)
            assertThat(env.repo.usageActionId()).isEqualTo(id)
            // Internal key is not part of AppPreferences and does not alter the settings model.
            assertThat(env.repo.current()).isEqualTo(before)

            env.restart()
            assertThat(env.repo.usageActionId()).isEqualTo(id)
            env.repo.setUsageActionId("b".repeat(40))
            assertThat(env.repo.usageActionId()).isEqualTo("b".repeat(40))
        } finally {
            env.close()
        }
    }

    @Test
    fun `notifications preference defaults off and roundtrips across restart`(): Unit = runBlocking {
        val env = newEnv()
        try {
            assertThat(env.repo.current().notificationsEnabled).isFalse()
            env.repo.setNotificationsEnabled(true)
            assertThat(env.repo.current().notificationsEnabled).isTrue()
            env.restart()
            assertThat(env.repo.current().notificationsEnabled).isTrue()
            env.repo.setNotificationsEnabled(false)
            assertThat(env.repo.current().notificationsEnabled).isFalse()
        } finally {
            env.close()
        }
    }

    @Test
    fun `notification cursors roundtrip per account and prune removed accounts`(): Unit = runBlocking {
        val env = newEnv()
        try {
            assertThat(env.repo.notificationCursors()).isEmpty()
            env.repo.saveNotificationCursors("a1", mapOf("m" to 12L, "s:abc" to 4L))
            env.repo.saveNotificationCursors("a2", mapOf("m" to 0L))
            assertThat(env.repo.notificationCursors()).isEqualTo(
                mapOf("a1" to mapOf("m" to 12L, "s:abc" to 4L), "a2" to mapOf("m" to 0L)),
            )
            env.restart()
            assertThat(env.repo.notificationCursors()["a1"]).isEqualTo(mapOf("m" to 12L, "s:abc" to 4L))

            // Saving an empty map removes that account's cursor row.
            env.repo.saveNotificationCursors("a2", emptyMap())
            assertThat(env.repo.notificationCursors().keys).containsExactly("a1")

            env.repo.pruneNotificationCursors(setOf("a1"))
            assertThat(env.repo.notificationCursors().keys).containsExactly("a1")
            env.repo.pruneNotificationCursors(setOf("zzz"))
            assertThat(env.repo.notificationCursors()).isEmpty()
        } finally {
            env.close()
        }
    }
}
