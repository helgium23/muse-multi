package id.musemulti.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.SafeLog
import id.musemulti.app.data.db.AppDatabase
import id.musemulti.app.data.db.PendingPurgeEntity
import id.musemulti.app.domain.LoginTarget
import id.musemulti.app.session.EngineSupport
import id.musemulti.app.session.InMemoryProfileSessionTracker
import id.musemulti.app.session.ProfileEngine
import id.musemulti.app.session.ProfileNames
import id.musemulti.app.session.PurgeOutcome
import id.musemulti.app.testutil.FakeClock
import id.musemulti.app.testutil.FakeProfileEngine
import id.musemulti.app.testutil.L1Env
import id.musemulti.app.testutil.draft
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** L1 (Robolectric + in-memory Room) - PurgeExecutor, StartupGate and the pending-purge integration (T-PUR-01..13). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PurgeExecutorTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private class Env {
        val db: AppDatabase = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        val clock = FakeClock(1_000_000L)
        val tracker = InMemoryProfileSessionTracker()
        val engine = FakeProfileEngine(tracker = tracker)
        val logs = mutableListOf<String>()
        val log = SafeLog { tag, msg -> logs += "$tag:$msg" }
        val executor = PurgeExecutor(db, engine, tracker, clock, log)

        suspend fun row(
            profile: String,
            purgeAfter: Long = clock.now - 1,
            createdAt: Long = purgeAfter - 5_000L,
            accountId: String = "acc-$profile",
            attempts: Int = 0,
            lastError: String? = null,
        ) {
            db.purgeDao().upsert(
                PendingPurgeEntity(
                    profileName = profile,
                    accountId = accountId,
                    purgeAfter = purgeAfter,
                    createdAt = createdAt,
                    attempts = attempts,
                    lastError = lastError,
                ),
            )
        }

        fun close() {
            db.close()
        }
    }

    private fun newEnv(): Env = Env()

    private fun newL1(): L1Env =
        L1Env(context, File(tmp.newFolder(), "muse_prefs.preferences_pb"))

    // ------------------------------------------------------------------ T-PUR-01
    @Test
    fun `T-PUR-01 runDue purges uninstantiated due profiles and deletes rows for Success and NotFound`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.engine.knownProfiles += "muse_success"
            env.row("muse_success", purgeAfter = env.clock.now - 1, createdAt = 1)
            env.row("muse_notfound", purgeAfter = env.clock.now, createdAt = 2) // due exactly now, unknown profile -> NotFound
            env.row("muse_future", purgeAfter = env.clock.now + 1, createdAt = 3)

            env.executor.runDue()

            assertThat(env.engine.purgeCalls).containsExactly("muse_success", "muse_notfound").inOrder()
            assertThat(env.db.purgeDao().getByProfile("muse_success")).isNull()
            assertThat(env.db.purgeDao().getByProfile("muse_notfound")).isNull() // NotFound clears the row too
            val future = env.db.purgeDao().getByProfile("muse_future")
            assertThat(future).isNotNull()
            assertThat(future!!.attempts).isEqualTo(0)
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-02
    @Test
    fun `T-PUR-02 runDue keeps rows for instantiated profiles without calling the engine`(): Unit = runBlocking {
        val env = newEnv()
        try {
            // (a) The tracker knows the profile was loaded in this process: the engine is never called.
            env.engine.knownProfiles += "muse_live"
            env.tracker.markInstantiated("muse_live")
            env.row("muse_live", purgeAfter = env.clock.now - 10)
            env.executor.runDue()
            assertThat(env.engine.purgeCalls).isEmpty()
            assertThat(env.db.purgeDao().getByProfile("muse_live")).isNotNull()

            // Later passes still do not call the engine again and never crash.
            env.clock.advance(60_000L)
            env.executor.runDue()
            env.executor.runDue(profileNames = listOf("muse_live"))
            assertThat(env.engine.purgeCalls).isEmpty()
            val kept = env.db.purgeDao().getByProfile("muse_live")!!
            assertThat(kept.attempts).isEqualTo(0)
            assertThat(kept.lastError).isNull()

            // (b) The engine itself refuses (e.g. instantiated between the tracker check and the call): row retained
            // with one recorded attempt; other rows are unaffected.
            env.engine.knownProfiles += "muse_other"
            env.engine.purgeOverride = { name ->
                if (name == "muse_refuse") PurgeOutcome.Failed("PROFILE_IN_MEMORY") else null
            }
            env.row("muse_refuse", purgeAfter = env.clock.now - 10, createdAt = 5)
            env.row("muse_other", purgeAfter = env.clock.now - 10, createdAt = 6)
            env.clock.advance(1_000L)
            env.executor.runDue()
            assertThat(env.engine.purgeCalls).containsExactly("muse_refuse", "muse_other").inOrder()
            val refused = env.db.purgeDao().getByProfile("muse_refuse")!!
            assertThat(refused.attempts).isEqualTo(1)
            assertThat(refused.lastError).isEqualTo("PROFILE_IN_MEMORY")
            assertThat(env.db.purgeDao().getByProfile("muse_other")).isNull()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-03
    @Test
    fun `T-PUR-03 NotFound or Success from the engine both clear the row`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.engine.knownProfiles += "muse_ok"
            env.row("muse_ok", createdAt = 1)
            env.row("muse_missing", createdAt = 2) // not known -> FakeProfileEngine returns NotFound
            env.row("muse_override", createdAt = 3)
            env.engine.purgeOverride = { name -> if (name == "muse_override") PurgeOutcome.NotFound else null }

            env.executor.runDue()

            assertThat(env.engine.purgeCalls).containsExactly("muse_ok", "muse_missing", "muse_override").inOrder()
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            assertThat(env.executor.needsAttention()).isFalse()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-04
    @Test
    fun `T-PUR-04 purge exception keeps the row increments attempts stores a safe reason and does not crash`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.engine.purgeExceptions["muse_boom"] = IllegalStateException("cookie=SESSION_SECRET token=tok_123")
            env.row("muse_boom", purgeAfter = env.clock.now - 1, createdAt = 1)

            env.executor.runDue()

            val row = env.db.purgeDao().getByProfile("muse_boom")!!
            assertThat(row.attempts).isEqualTo(1)
            assertThat(row.lastError).isEqualTo("IllegalStateException")
            assertThat(row.lastError).doesNotContain("SECRET")
            assertThat(row.lastError).doesNotContain("cookie")
            // Logs carry only the tag/attempt count, never exception messages or profile secrets.
            assertThat(env.logs).hasSize(1)
            assertThat(env.logs.single()).contains("Profile purge failed (attempt 1)")
            assertThat(env.logs.single()).doesNotContain("SECRET")
            assertThat(env.logs.single()).doesNotContain("muse_boom")

            // A long engine reason is truncated to 120 characters.
            env.engine.purgeExceptions.clear()
            env.engine.purgeOverride = { PurgeOutcome.Failed("X".repeat(500)) }
            env.row("muse_long", purgeAfter = env.clock.now - 1, createdAt = 2)
            env.executor.runDue()
            val longRow = env.db.purgeDao().getByProfile("muse_long")!!
            assertThat(longRow.attempts).isEqualTo(1)
            assertThat(longRow.lastError).hasLength(120)
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-05
    @Test
    fun `T-PUR-05 onColdStart processes every row including not yet due in creation order`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.engine.knownProfiles += listOf("muse_3", "muse_1", "muse_2")
            env.row("muse_3", purgeAfter = env.clock.now + 100_000, createdAt = 30)
            env.row("muse_1", purgeAfter = env.clock.now - 5_000, createdAt = 10)
            env.row("muse_2", purgeAfter = env.clock.now + 5_000, createdAt = 20)

            env.executor.onColdStart()

            assertThat(env.engine.purgeCalls).containsExactly("muse_1", "muse_2", "muse_3").inOrder()
            assertThat(env.db.purgeDao().getAll()).isEmpty()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-06
    @Test
    fun `T-PUR-06 one failing profile during cold start does not stop the others and the gate still completes`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.engine.knownProfiles += listOf("muse_a", "muse_b", "muse_c")
            env.engine.purgeOverride = { name ->
                if (name == "muse_b") PurgeOutcome.Failed("PROFILE_IN_MEMORY") else null
            }
            env.row("muse_a", createdAt = 1)
            env.row("muse_b", createdAt = 2)
            env.row("muse_c", createdAt = 3)

            val gate = StartupGate()
            val runner = launch {
                try {
                    env.executor.onColdStart()
                } finally {
                    gate.markDone()
                }
            }
            runner.join()

            assertThat(env.engine.purgeCalls).containsExactly("muse_a", "muse_b", "muse_c").inOrder()
            assertThat(env.db.purgeDao().getByProfile("muse_a")).isNull()
            assertThat(env.db.purgeDao().getByProfile("muse_c")).isNull()
            val failed = env.db.purgeDao().getByProfile("muse_b")!!
            assertThat(failed.attempts).isEqualTo(1)
            assertThat(failed.lastError).isEqualTo("PROFILE_IN_MEMORY")
            assertThat(gate.isDone).isTrue()
            // Waiting on a finished gate returns immediately.
            withTimeout(1_000) { gate.await() }
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-07
    @Test
    fun `T-PUR-07 next cold start retries a previously failed row and removes it on success`(): Unit = runBlocking {
        val env = newEnv()
        try {
            // First process: purge fails.
            env.engine.purgeOverride = { PurgeOutcome.Failed("LOCKED") }
            env.row("muse_retry", createdAt = 1)
            env.executor.onColdStart()
            assertThat(env.db.purgeDao().getByProfile("muse_retry")!!.attempts).isEqualTo(1)

            // Second process (new engine/tracker/executor, same database): retry succeeds.
            val tracker2 = InMemoryProfileSessionTracker()
            val engine2 = FakeProfileEngine(tracker = tracker2).apply { knownProfiles += "muse_retry" }
            val executor2 = PurgeExecutor(env.db, engine2, tracker2, env.clock, env.log)
            executor2.onColdStart()

            assertThat(engine2.purgeCalls).containsExactly("muse_retry")
            assertThat(env.db.purgeDao().getAll()).isEmpty()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-08
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `T-PUR-08 StartupGate suspends session work until the cold-start purge marks it done`() = runTest {
        val gate = StartupGate()
        val engine = FakeProfileEngine()
        val order = mutableListOf<String>()
        assertThat(gate.isDone).isFalse()

        // Simulates a session screen that must await the gate before touching a profile.
        val job = launch {
            gate.await()
            order += "gate-open"
            engine.ensureProfile("muse_a")
            order += "profile-ensured"
        }
        runCurrent()
        assertThat(gate.isDone).isFalse()
        assertThat(job.isActive).isTrue()
        assertThat(order).isEmpty()
        assertThat(engine.ensureCalls).isEmpty() // no profile is created before purge completes

        gate.markDone()
        runCurrent()
        assertThat(job.isCompleted).isTrue()
        assertThat(engine.ensureCalls).containsExactly("muse_a")
        assertThat(order).containsExactly("gate-open", "profile-ensured").inOrder()

        // await() after completion returns immediately for every caller; markDone is idempotent.
        gate.markDone()
        gate.await()
        val waiters = List(3) { launch { gate.await(); order += "waiter" } }
        runCurrent()
        assertThat(waiters.all { it.isCompleted }).isTrue()
        assertThat(order.count { it == "waiter" }).isEqualTo(3)
        assertThat(gate.isDone).isTrue()
    }

    // ------------------------------------------------------------------ T-PUR-09
    @Test
    fun `T-PUR-09 undo cancels the pending purge row before runDue so the engine is never called`(): Unit = runBlocking {
        val env = newL1()
        try {
            env.engine.knownProfiles += "muse_a"
            env.seedAccount("a", name = "Studio", order = 0, profileName = "muse_a")
            val offer = (env.deleteAccounts.invoke(listOf("a")) as AppResult.Success).value
            assertThat(env.db.purgeDao().getByProfile("muse_a")).isNotNull()

            assertThat(env.undoManager.undo(offer.id)).isEqualTo(AppResult.Success(Unit))
            assertThat(env.db.purgeDao().getByProfile("muse_a")).isNull()
            assertThat(env.db.accountDao().getById("a")).isNotNull()

            // After the undo window the scheduler runs: nothing left to purge.
            env.clock.advance(PurgeExecutor.UNDO_WINDOW_MS + 10_000L)
            env.purgeExecutor.runDue()
            assertThat(env.engine.purgeCalls).isEmpty()
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-10
    @Test
    fun `T-PUR-10 purgeAfter uses FakeClock plus 5000ms and invalid profile names are rejected before the engine`(): Unit = runBlocking {
        // Part 1: purgeAfter = now + 5000 on the real delete path.
        val l1 = newL1()
        try {
            l1.clock.now = 1_234_567L
            l1.seedAccount("a", name = "Studio", order = 0, profileName = "muse_a", pin = 2)
            l1.deleteAccounts.invoke(listOf("a"))
            val row = l1.db.purgeDao().getByProfile("muse_a")!!
            assertThat(row.purgeAfter).isEqualTo(1_234_567L + PurgeExecutor.UNDO_WINDOW_MS)
            assertThat(row.purgeAfter).isEqualTo(1_239_567L)
            assertThat(row.createdAt).isEqualTo(1_234_567L)
            assertThat(row.accountId).isEqualTo("a")
            assertThat(l1.engine.purgeCalls).isEmpty()
        } finally {
            l1.close()
        }

        // Part 2: default profile name and other invalid names are refused without touching the engine.
        val env = newEnv()
        try {
            val invalid = listOf(
                "Default",
                "evil",
                "muse_a/b",
                "muse_",
                "muse_" + "a".repeat(65),
                "../muse_a",
                "muse_a b",
                "muse-a",
                "muse_a;drop",
            )
            invalid.forEachIndexed { index, name ->
                assertThat(ProfileNames.isValid(name)).isFalse()
                env.row(name, purgeAfter = env.clock.now - 1, createdAt = index.toLong())
            }
            env.executor.runDue()
            assertThat(env.engine.purgeCalls).isEmpty()
            for (name in invalid) {
                val row = env.db.purgeDao().getByProfile(name)
                assertThat(row).isNotNull()
                assertThat(row!!.attempts).isEqualTo(1)
                assertThat(row.lastError).isEqualTo("INVALID_PROFILE_NAME")
            }
            // runDue(profileNames = ...) explicit targeting also refuses invalid names.
            env.executor.runDue(profileNames = listOf("Default"))
            assertThat(env.engine.purgeCalls).isEmpty()
            assertThat(env.db.purgeDao().getByProfile("Default")!!.attempts).isEqualTo(2)
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-11
    @Test
    fun `T-PUR-11 three failed attempts flag needsAttention while the row is kept and other work continues`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.engine.purgeOverride = { name ->
                if (name == "muse_stuck") PurgeOutcome.Failed("PROFILE_IN_MEMORY") else null
            }
            env.row("muse_stuck", purgeAfter = env.clock.now - 1, createdAt = 1)
            assertThat(env.executor.needsAttention()).isFalse()

            env.executor.runDue()
            assertThat(env.db.purgeDao().getByProfile("muse_stuck")!!.attempts).isEqualTo(1)
            assertThat(env.executor.needsAttention()).isFalse()

            env.executor.runDue()
            assertThat(env.db.purgeDao().getByProfile("muse_stuck")!!.attempts).isEqualTo(2)
            assertThat(env.executor.needsAttention()).isFalse()

            env.executor.runDue()
            val stuck = env.db.purgeDao().getByProfile("muse_stuck")!!
            assertThat(stuck.attempts).isEqualTo(3)
            assertThat(stuck.lastError).isEqualTo("PROFILE_IN_MEMORY")
            assertThat(env.executor.needsAttention()).isTrue()

            env.executor.runDue()
            assertThat(env.db.purgeDao().getByProfile("muse_stuck")!!.attempts).isEqualTo(4)
            assertThat(env.executor.needsAttention()).isTrue()

            // The stuck row does not block other due rows from being purged.
            env.engine.knownProfiles += "muse_free"
            env.row("muse_free", purgeAfter = env.clock.now - 1, createdAt = env.clock.now + 10)
            env.executor.runDue()
            assertThat(env.db.purgeDao().getByProfile("muse_free")).isNull()
            assertThat(env.db.purgeDao().getByProfile("muse_stuck")).isNotNull()
            assertThat(env.engine.purgeCalls.count { it == "muse_free" }).isEqualTo(1)
        } finally {
            env.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-12
    private class SuspendingEngine(private val gate: CompletableDeferred<Unit>) : ProfileEngine {
        val started = CompletableDeferred<Unit>()
        val purgeCalls = mutableListOf<String>()

        override fun support(): EngineSupport = EngineSupport.Supported
        override suspend fun ensureProfile(profileName: String): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun wipeSessionData(profileName: String): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun purgeProfileNow(profileName: String): PurgeOutcome {
            purgeCalls += profileName
            started.complete(Unit)
            gate.await()
            return PurgeOutcome.Success
        }

        override suspend fun clearHttpCache(): Boolean = true
    }

    @Test
    fun `T-PUR-12 concurrent runDue and onColdStart serialize on the mutex without double delete`(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val clock = FakeClock(500_000L)
            val gate = CompletableDeferred<Unit>()
            val engine = SuspendingEngine(gate)
            val tracker = InMemoryProfileSessionTracker()
            val executor = PurgeExecutor(db, engine, tracker, clock)
            db.purgeDao().upsert(PendingPurgeEntity("muse_a", "acc-a", purgeAfter = 100L, createdAt = 1L))

            // Cold start grabs the mutex and blocks inside the engine.
            val cold = launch { executor.onColdStart() }
            withTimeout(5_000) { engine.started.await() }
            // A due pass started concurrently must wait for the mutex.
            val due = launch { executor.runDue() }
            yield()
            assertThat(due.isCompleted).isFalse()
            assertThat(engine.purgeCalls).containsExactly("muse_a")
            // A new pending row added while the purge is running is stored normally and does not deadlock.
            db.purgeDao().upsert(PendingPurgeEntity("muse_b", "acc-b", purgeAfter = 900_000L, createdAt = 2L))

            gate.complete(Unit)
            withTimeout(5_000) {
                cold.join()
                due.join()
            }

            // Exactly one purge call for muse_a; the second pass saw the row already gone.
            assertThat(engine.purgeCalls).containsExactly("muse_a")
            assertThat(db.purgeDao().getByProfile("muse_a")).isNull()
            assertThat(db.purgeDao().getByProfile("muse_b")).isNotNull() // not due yet

            // Advancing the clock lets the second row be purged exactly once.
            clock.now = 1_000_000L
            executor.runDue()
            assertThat(engine.purgeCalls).containsExactly("muse_a", "muse_b").inOrder()
            assertThat(db.purgeDao().getAll()).isEmpty()
        } finally {
            db.close()
        }
    }

    // ------------------------------------------------------------------ T-PUR-13
    @Test
    fun `T-PUR-13 CancelNewAccount purges an uninstantiated profile once and removes the row`(): Unit = runBlocking {
        val env = newL1()
        try {
            val ticket = (env.beginNewAccount.invoke(draft("Studio"), LoginTarget.Home) as AppResult.Success).value
            env.engine.knownProfiles += ticket.profileName
            assertThat(env.db.purgeDao().getByProfile(ticket.profileName)).isNull()
            assertThat(env.engine.purgeCalls).isEmpty()

            val res = env.cancelNewAccount.invoke(ticket.accountId)
            assertThat(res).isEqualTo(AppResult.Success(true))
            assertThat(env.engine.purgeCalls).containsExactly(ticket.profileName) // exactly once
            assertThat(env.db.purgeDao().getByProfile(ticket.profileName)).isNull()
            assertThat(env.db.accountDao().getById(ticket.accountId)).isNull()

            // A second cancel is a no-op and never purges again.
            assertThat(env.cancelNewAccount.invoke(ticket.accountId)).isEqualTo(AppResult.Success(false))
            assertThat(env.engine.purgeCalls).containsExactly(ticket.profileName)
        } finally {
            env.close()
        }
    }
}
