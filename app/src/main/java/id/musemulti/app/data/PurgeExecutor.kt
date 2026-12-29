package id.musemulti.app.data

import id.musemulti.app.core.Clock
import id.musemulti.app.core.SafeLog
import id.musemulti.app.data.db.AppDatabase
import id.musemulti.app.data.db.PendingPurgeEntity
import id.musemulti.app.session.ProfileEngine
import id.musemulti.app.session.ProfileNames
import id.musemulti.app.session.ProfileSessionTracker
import id.musemulti.app.session.PurgeOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Processes the pending-profiledeletion queue.
 * - Cold start: every row is purged before any profile can be loaded (no Undo survives process death).
 * - During a process: rows become due after the Undo window (5 s) and are purged only if the profile was
 *   never instantiated in this process; otherwise the row waits for the next cold start.
 */
class PurgeExecutor(
    private val db: AppDatabase,
    private val engine: ProfileEngine,
    private val tracker: ProfileSessionTracker,
    private val clock: Clock,
    private val log: SafeLog = SafeLog(),
) {
    private val mutex = Mutex()

    suspend fun onColdStart() {
        mutex.withLock {
            for (row in db.purgeDao().getAll()) purgeLocked(row)
        }
    }

    /** Purge rows whose [PendingPurgeEntity.purgeAfter] <= now, or explicitly named profiles. */
    suspend fun runDue(profileNames: Collection<String>? = null) {
        mutex.withLock {
            val now = clock.now()
            val rows = db.purgeDao().getAll().filter { row ->
                if (profileNames != null) row.profileName in profileNames else row.purgeAfter <= now
            }
            for (row in rows) purgeLocked(row, now)
        }
    }

    private suspend fun purgeLocked(row: PendingPurgeEntity, now: Long = clock.now()) {
        val dao = db.purgeDao()
        if (!ProfileNames.isValid(row.profileName)) {
            // Never pass the default profile or an arbitrary name to the engine.
            dao.upsert(row.copy(attempts = row.attempts + 1, lastError = "INVALID_PROFILE_NAME"))
            log.w(TAG, "Rejected invalid profile name for purge")
            return
        }
        if (tracker.isInstantiated(row.profileName)) {
            // Cannot delete a profile already loaded in this process; keep the row for next cold start.
            return
        }
        val outcome: PurgeOutcome = try {
            engine.purgeProfileNow(row.profileName)
        } catch (e: Exception) {
            PurgeOutcome.Failed(e.javaClass.simpleName)
        }
        when (outcome) {
            is PurgeOutcome.Success, is PurgeOutcome.NotFound -> dao.deleteByProfile(row.profileName)
            is PurgeOutcome.Failed -> {
                dao.upsert(
                    row.copy(
                        attempts = row.attempts + 1,
                        lastError = outcome.reason.take(120),
                    ),
                )
                log.w(TAG, "Profile purge failed (attempt ${row.attempts + 1})")
            }
        }
    }

    /** True when a retained purge row exceeded the attempt threshold (surfaced in app info; P2). */
    suspend fun needsAttention(): Boolean = db.purgeDao().getAll().any { it.attempts >= 3 }

    companion object {
        private const val TAG = "PurgeExecutor"
        const val UNDO_WINDOW_MS = 5_000L
    }
}

/** Held closed until the cold-start purge pass has finished; session screens await this gate. */
class StartupGate {
    private val done = CompletableDeferred<Unit>()

    val isDone: Boolean get() = done.isCompleted

    fun markDone() {
        done.complete(Unit)
    }

    suspend fun await() {
        done.await()
    }
}
