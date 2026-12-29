package id.musemulti.app.domain

import android.app.job.JobScheduler
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Lang
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.domain.usecase.AppInfoProvider
import id.musemulti.app.domain.usecase.SetShowCirclesUseCase
import id.musemulti.app.notifications.PreviewSyncJobService
import id.musemulti.app.notifications.PreviewSyncScheduler
import id.musemulti.app.session.ActivitySnapshot
import id.musemulti.app.session.PermissionPayload
import id.musemulti.app.session.PreviewPayload
import id.musemulti.app.session.UsageSnapshot
import id.musemulti.app.testutil.L1Env
import kotlinx.coroutines.channels.Channel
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.time.Duration.Companion.seconds

/** L1 (Robolectric + real Room/DataStore) - RefreshActivityUseCase (T-EXT-13..17) and observe use cases. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RefreshAndObserveTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun newEnv(): L1Env =
        L1Env(context, File(tmp.newFolder(), "muse_prefs.preferences_pb"))

    private fun <T> AppResult<T>.ok(): T = (this as AppResult.Success).value

    private fun AppResult<*>.err(): AppError = (this as AppResult.Failure).error

    /**
     * Waits for the next HomeModel emission matching [predicate]. Room invalidation for a multi-table
     * transaction can surface transient intermediate models while the per-table flows catch up, so tests
     * look for the settled model instead of assuming the very next emission is final.
     */
    private suspend fun awaitHomeEvent(events: Channel<HomeModel>, timeoutMs: Long = 10_000, predicate: (HomeModel) -> Boolean): HomeModel =
        withTimeout(timeoutMs) {
            var model = events.receive()
            while (!predicate(model)) model = events.receive()
            model
        }

    private fun snap(
        loggedIn: Boolean = true,
        tokens: Int? = 480,
        unread: Int = 2,
        permission: PermissionPayload? = null,
        preview: PreviewPayload? = null,
    ) = ActivitySnapshot(schema = 1, loggedIn = loggedIn, tokens = tokens, unread = unread, permission = permission, preview = preview)

    private fun perm(
        id: String = "p1",
        action: String = "Kirim email",
        summary: String? = "Kirim laporan mingguan",
        requestedAt: Long = 55_000L,
    ) = PermissionPayload(
        id = id, action = action, summary = summary, recipient = "tim@studio.id",
        subject = "Laporan", bodyPreview = "Isi singkat", requestedAt = requestedAt,
    )

    // =================================================================== RefreshActivityUseCase
    @Test
    fun `T-EXT-13 RefreshActivity happy path updates activity fields and replaces permissions`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.clock.now = 50_000L
            env.seedAccount(
                "a", name = "Studio", order = 3, state = SessionStates.NEEDS_LOGIN, tokens = 100, unread = 1,
                preview = "Lama", previewAt = 1_000L, isNew = true, label = "kerja@email.com",
            )
            env.seedPermission("old", "a", action = "Izin lama", requestedAt = 10L)
            val fetchedAt = 60_000L
            val res = env.refreshActivity.invoke(
                "a",
                snap(tokens = 480, unread = 2, permission = perm(), preview = PreviewPayload("Rapat jam 3", 59_000L)),
                fetchedAt,
            )
            assertThat(res).isEqualTo(AppResult.Success(Unit))
            val row = env.db.accountDao().getById("a")!!
            assertThat(row.tokens).isEqualTo(480)
            assertThat(row.unreadCount).isEqualTo(2)
            assertThat(row.previewText).isEqualTo("Rapat jam 3")
            assertThat(row.previewAt).isEqualTo(59_000L)
            assertThat(row.activityFetchedAt).isEqualTo(fetchedAt)
            assertThat(row.sessionState).isEqualTo(SessionStates.ACTIVE)
            // Login state refresh does not touch identity, placement, flags or timestamps other than updatedAt.
            assertThat(row.isNew).isTrue()
            assertThat(row.name).isEqualTo("Studio")
            assertThat(row.label).isEqualTo("kerja@email.com")
            assertThat(row.orderIndex).isEqualTo(3)
            assertThat(row.profileName).isEqualTo("muse_a")
            assertThat(row.updatedAt).isEqualTo(50_000L)
            assertThat(row.lastOpenedAt).isNull()
            val perms = env.db.permissionDao().getByAccount("a")
            assertThat(perms).hasSize(1)
            val p = perms.single()
            assertThat(p.id).isEqualTo("p1")
            assertThat(p.action).isEqualTo("Kirim email")
            assertThat(p.summary).isEqualTo("Kirim laporan mingguan")
            assertThat(p.recipient).isEqualTo("tim@studio.id")
            assertThat(p.subject).isEqualTo("Laporan")
            assertThat(p.bodyPreview).isEqualTo("Isi singkat")
            assertThat(p.requestedAt).isEqualTo(55_000L)
            assertThat(env.db.permissionDao().getById("a", "old")).isNull()
            assertThat(env.db.permissionDao().observeAll().first().map { it.id }).containsExactly("p1")
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-EXT-14 RefreshActivity without permission removes old permissions and group preview falls back`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim Studio", order = 0)
            env.seedAccount("m1", name = "Studio", order = 0, unread = 2, preview = "Pesan baru", previewAt = 5_000L, tokens = 480)
            env.seedAccount("m2", name = "Bisnis", order = 1, unread = 4, preview = "Rapat", previewAt = 6_000L, tokens = 715)
            env.seedMember("m1", "g", 0)
            env.seedMember("m2", "g", 1)
            env.seedPermission("p1", "m1", action = "Kirim email", summary = "Laporan", requestedAt = 7_000L)

            val before = env.observeGroupDetail.invoke("g", Lang.ID).first()!!
            assertThat(before.summary.hasPendingPermission).isTrue()
            assertThat(before.summary.previewKind).isEqualTo(PreviewKind.PERMISSION)
            assertThat(before.summary.previewMemberId).isEqualTo("m1")
            val homeBefore = env.observeHome.invoke(Lang.ID, "").first()
            assertThat(homeBefore.pendingPermissionCount).isEqualTo(1)

            // New snapshot: no permission, unread still 2 -> group preview falls back to the unread preview of m1.
            assertThat(env.refreshActivity.invoke("m1", snap(tokens = 480, unread = 2, permission = null, preview = PreviewPayload("Pesan baru", 9_000L)), 9_000L)).isEqualTo(AppResult.Success(Unit))
            assertThat(env.db.permissionDao().getByAccount("m1")).isEmpty()
            val after = env.observeGroupDetail.invoke("g", Lang.ID).first()!!
            assertThat(after.summary.hasPendingPermission).isFalse()
            assertThat(after.summary.previewKind).isEqualTo(PreviewKind.UNREAD)
            assertThat(after.summary.previewMemberId).isEqualTo("m1")
            assertThat(after.summary.previewPermissionSummary).isNull()
            assertThat(after.summary.previewText).isEqualTo("Studio: Pesan baru")
            assertThat(after.permissionsByAccount).isEmpty()
            assertThat(env.observeHome.invoke(Lang.ID, "").first().pendingPermissionCount).isEqualTo(0)

            // New snapshot for m1: unread 0 -> the preview moves to the next member with unread > 0 (m2).
            assertThat(env.refreshActivity.invoke("m1", snap(tokens = 480, unread = 0, permission = null, preview = PreviewPayload("Pesan baru", 10_000L)), 10_000L)).isEqualTo(AppResult.Success(Unit))
            val m2Preview = env.observeGroupDetail.invoke("g", Lang.ID).first()!!
            assertThat(m2Preview.summary.hasPendingPermission).isFalse()
            assertThat(m2Preview.summary.previewKind).isEqualTo(PreviewKind.UNREAD)
            assertThat(m2Preview.summary.previewMemberId).isEqualTo("m2")
            assertThat(m2Preview.summary.previewText).isEqualTo("Bisnis: Rapat")
            assertThat(m2Preview.summary.unreadTotal).isEqualTo(4) // only m2 unread remains

            // Also clear m2 unread -> no permission and no unread anywhere: preview falls back to the first member (READ).
            assertThat(env.refreshActivity.invoke("m2", snap(tokens = 715, unread = 0, permission = null, preview = PreviewPayload("Rapat", 11_000L)), 11_000L)).isEqualTo(AppResult.Success(Unit))
            val read = env.observeGroupDetail.invoke("g", Lang.ID).first()!!
            assertThat(read.summary.hasPendingPermission).isFalse()
            assertThat(read.summary.previewKind).isEqualTo(PreviewKind.READ)
            assertThat(read.summary.previewMemberId).isEqualTo("m1") // first member by position when no perm and no unread
            assertThat(read.summary.previewText).isEqualTo("Pesan baru")
            assertThat(read.summary.unreadTotal).isEqualTo(0)
            assertThat(read.summary.totalTokens).isEqualTo(1195)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-EXT-15 RefreshActivity logout signal marks ACTIVE account as needs login clears unread and permissions keeps tokens and preview`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.clock.now = 70_000L
            env.seedAccount("a", name = "Studio", order = 0, state = SessionStates.ACTIVE, tokens = 480, unread = 3, preview = "Halo", previewAt = 1_000L, isNew = true)
            env.seedPermission("p1", "a", action = "Kirim", requestedAt = 100L)
            val fetchedAt = 80_000L
            // Even if the payload carries tokens/unread/permission, logout ignores them.
            val res = env.refreshActivity.invoke(
                "a",
                snap(loggedIn = false, tokens = 999, unread = 7, permission = perm(id = "pX"), preview = PreviewPayload("Abaikan", 5L)),
                fetchedAt,
            )
            assertThat(res).isEqualTo(AppResult.Success(Unit))
            val row = env.db.accountDao().getById("a")!!
            assertThat(row.sessionState).isEqualTo(SessionStates.NEEDS_LOGIN)
            assertThat(row.unreadCount).isEqualTo(0)
            assertThat(row.tokens).isEqualTo(480) // kept
            assertThat(row.previewText).isEqualTo("Halo") // kept
            assertThat(row.previewAt).isEqualTo(1_000L)
            assertThat(row.activityFetchedAt).isEqualTo(fetchedAt)
            assertThat(row.updatedAt).isEqualTo(70_000L)
            assertThat(row.isNew).isTrue()
            assertThat(env.db.permissionDao().getByAccount("a")).isEmpty()
            assertThat(env.db.permissionDao().getById("a", "pX")).isNull()

            // PENDING_LOGIN stays PENDING_LOGIN (not demoted to NEEDS_LOGIN), unread 0, permissions cleared.
            env.seedAccount("b", name = "Baru", order = 1, state = SessionStates.PENDING_LOGIN, unread = 4, preview = "X", tokens = 50)
            env.seedPermission("pb", "b", action = "Izin", requestedAt = 1L)
            assertThat(env.refreshActivity.invoke("b", snap(loggedIn = false, tokens = 0, unread = 9), 90_000L)).isEqualTo(AppResult.Success(Unit))
            val b = env.db.accountDao().getById("b")!!
            assertThat(b.sessionState).isEqualTo(SessionStates.PENDING_LOGIN)
            assertThat(b.unreadCount).isEqualTo(0)
            assertThat(b.tokens).isEqualTo(50)
            assertThat(b.activityFetchedAt).isEqualTo(90_000L)
            assertThat(env.db.permissionDao().getByAccount("b")).isEmpty()

            // NEEDS_LOGIN stays NEEDS_LOGIN.
            env.seedAccount("c", name = "Keluar", order = 2, state = SessionStates.NEEDS_LOGIN, unread = 2)
            assertThat(env.refreshActivity.invoke("c", snap(loggedIn = false, unread = 5), 91_000L)).isEqualTo(AppResult.Success(Unit))
            assertThat(env.db.accountDao().getById("c")!!.sessionState).isEqualTo(SessionStates.NEEDS_LOGIN)
            assertThat(env.db.accountDao().getById("c")!!.unreadCount).isEqualTo(0)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-EXT-16 RefreshActivity rejects older fetchedAt as no-op and accepts equal or newer`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.clock.now = 20_000L
            env.seedAccount(
                "a", name = "Studio", order = 0, state = SessionStates.ACTIVE, tokens = 100, unread = 1,
                preview = "Awal", previewAt = 500L, activityFetchedAt = 5_000L, isNew = true,
            )
            env.seedPermission("p1", "a", action = "Asli", requestedAt = 400L)
            val before = env.db.accountDao().getById("a")!!
            val permsBefore = env.db.permissionDao().getByAccount("a")

            // Older timestamp: no-op at all.
            env.clock.now = 30_000L
            val stale = env.refreshActivity.invoke("a", snap(tokens = 999, unread = 9, permission = perm(id = "pNew"), preview = PreviewPayload("Baru", 1L)), 4_999L)
            assertThat(stale).isEqualTo(AppResult.Success(Unit))
            assertThat(env.db.accountDao().getById("a")).isEqualTo(before)
            assertThat(env.db.permissionDao().getByAccount("a")).isEqualTo(permsBefore)

            // Logout signal with stale timestamp is also a no-op.
            env.refreshActivity.invoke("a", snap(loggedIn = false), 1_000L).ok()
            assertThat(env.db.accountDao().getById("a")).isEqualTo(before)

            // Equal timestamp: processed.
            env.clock.now = 31_000L
            env.refreshActivity.invoke("a", snap(tokens = 200, unread = 2, permission = null, preview = PreviewPayload("Sama", 600L)), 5_000L).ok()
            var row = env.db.accountDao().getById("a")!!
            assertThat(row.tokens).isEqualTo(200)
            assertThat(row.unreadCount).isEqualTo(2)
            assertThat(row.activityFetchedAt).isEqualTo(5_000L)
            assertThat(row.updatedAt).isEqualTo(31_000L)
            assertThat(env.db.permissionDao().getByAccount("a")).isEmpty()

            // Newer timestamp: processed.
            env.refreshActivity.invoke("a", snap(tokens = 300, unread = 3, permission = perm(id = "p2"), preview = PreviewPayload("Baru", 700L)), 5_001L).ok()
            row = env.db.accountDao().getById("a")!!
            assertThat(row.tokens).isEqualTo(300)
            assertThat(row.unreadCount).isEqualTo(3)
            assertThat(row.previewText).isEqualTo("Baru")
            assertThat(row.activityFetchedAt).isEqualTo(5_001L)
            assertThat(env.db.permissionDao().getByAccount("a").map { it.id }).containsExactly("p2")

            // Account without activityFetchedAt accepts any timestamp.
            env.seedAccount("fresh", name = "Fresh", order = 1, state = SessionStates.ACTIVE)
            env.refreshActivity.invoke("fresh", snap(tokens = 1, unread = 0), 1L).ok()
            assertThat(env.db.accountDao().getById("fresh")!!.activityFetchedAt).isEqualTo(1L)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-EXT-17 RefreshActivity for unknown account fails with NotFound and creates nothing`(): Unit = runBlocking {
        val env = newEnv()
        try {
            val res = env.refreshActivity.invoke("ghost", snap(permission = perm(id = "p1")), 10_000L)
            assertThat(res.err()).isEqualTo(AppError.NotFound)
            assertThat(env.db.accountDao().getAll()).isEmpty()
            assertThat(env.db.permissionDao().observeAll().first()).isEmpty()
            // Unknown account with logout signal behaves the same.
            assertThat(env.refreshActivity.invoke("ghost", snap(loggedIn = false), 10_000L).err()).isEqualTo(AppError.NotFound)
        } finally {
            env.close()
        }
    }

    @Test
    fun `RefreshActivity clamps unread keeps tokens when snapshot has none and preserves preview when snapshot preview is null`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Studio", order = 0, tokens = 480, unread = 5, preview = "Lama", previewAt = 1_000L, activityFetchedAt = 10L)
            env.refreshActivity.invoke("a", snap(tokens = null, unread = 99_999, permission = null, preview = null), 20L).ok()
            var row = env.db.accountDao().getById("a")!!
            // Live chat page has no token element: tokens come from RefreshUsageUseCase and must survive.
            assertThat(row.tokens).isEqualTo(480)
            assertThat(row.unreadCount).isEqualTo(9999)
            // The live chat page also exposes no preview element; the gateway snippet must survive.
            assertThat(row.previewText).isEqualTo("Lama")
            assertThat(row.previewAt).isEqualTo(1_000L)
            // A legacy/fixture DOM token element still overrides the stored balance.
            env.refreshActivity.invoke("a", snap(tokens = 0, unread = -5, permission = null, preview = null), 30L).ok()
            row = env.db.accountDao().getById("a")!!
            assertThat(row.tokens).isEqualTo(0)
            assertThat(row.unreadCount).isEqualTo(0)
            assertThat(row.previewText).isEqualTo("Lama")
            assertThat(row.previewAt).isEqualTo(1_000L)
        } finally {
            env.close()
        }
    }

    @Test
    fun `RecordAccountPreview stores cleaned snippet increments unread and ignores older or blank updates`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.clock.now = 50_000L
            env.seedAccount("a", name = "Studio", unread = 1)
            env.recordPreview.invoke("a", "  Halo\n\ndunia\u200E  ", 45_000L, unreadDelta = 2).ok()
            var row = env.db.accountDao().getById("a")!!
            assertThat(row.previewText).isEqualTo("Halo dunia")
            assertThat(row.previewAt).isEqualTo(45_000L)
            assertThat(row.unreadCount).isEqualTo(3)
            assertThat(row.updatedAt).isEqualTo(50_000L)

            // Identical preview with no unread delta is a true no-op (no Room write).
            env.clock.now = 51_000L
            env.recordPreview.invoke("a", "Halo dunia", 45_000L).ok()
            row = env.db.accountDao().getById("a")!!
            assertThat(row.updatedAt).isEqualTo(50_000L)
            assertThat(row.unreadCount).isEqualTo(3)

            // Older snippet (e.g. a late session-list poll) cannot regress the stored preview.
            env.recordPreview.invoke("a", "Pesan lama", 40_000L).ok()
            row = env.db.accountDao().getById("a")!!
            assertThat(row.previewText).isEqualTo("Halo dunia")
            assertThat(row.previewAt).isEqualTo(45_000L)

            // Equal timestamp accepts newer text.
            env.recordPreview.invoke("a", "Halo dunia lagi", 45_000L).ok()
            row = env.db.accountDao().getById("a")!!
            assertThat(row.previewText).isEqualTo("Halo dunia lagi")

            // Newer timestamp replaces text without touching unread when delta is zero.
            env.recordPreview.invoke("a", "Pesan baru", 49_000L).ok()
            row = env.db.accountDao().getById("a")!!
            assertThat(row.previewText).isEqualTo("Pesan baru")
            assertThat(row.previewAt).isEqualTo(49_000L)
            assertThat(row.unreadCount).isEqualTo(3)

            // Blank text is ignored, and a future timestamp is clamped to now.
            env.recordPreview.invoke("a", "   ", 60_000L, unreadDelta = 5).ok()
            row = env.db.accountDao().getById("a")!!
            assertThat(row.previewText).isEqualTo("Pesan baru")
            assertThat(row.unreadCount).isEqualTo(3)
            env.clock.now = 60_000L
            env.recordPreview.invoke("a", "Masa depan", 60_000L + 6 * 60_000L, unreadDelta = 1).ok()
            row = env.db.accountDao().getById("a")!!
            assertThat(row.previewText).isEqualTo("Masa depan")
            assertThat(row.previewAt).isEqualTo(60_000L)
            assertThat(row.unreadCount).isEqualTo(4)
        } finally {
            env.close()
        }
    }

    @Test
    fun `RecordAccountPreview truncates long text without splitting code points and skips non-active accounts`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.clock.now = 10_000L
            env.seedAccount("a", name = "Aktif", state = SessionStates.ACTIVE)
            env.seedAccount("b", name = "Keluar", state = SessionStates.NEEDS_LOGIN, unread = 4, preview = "Tetap", previewAt = 5_000L)
            val long = "a".repeat(159) + "\uD83D\uDE00" + "z".repeat(20)
            env.recordPreview.invoke("a", long, 9_000L).ok()
            val row = env.db.accountDao().getById("a")!!
            // 160 code points (159 ASCII + one surrogate pair) => 161 UTF-16 chars, no split pair.
            assertThat(row.previewText!!.codePointCount(0, row.previewText!!.length)).isEqualTo(160)
            assertThat(row.previewText!!.length).isEqualTo(161)
            assertThat(row.previewText!!.endsWith("\uD83D\uDE00")).isTrue()

            env.recordPreview.invoke("b", "Tidak boleh", 9_500L, unreadDelta = 2).ok()
            val b = env.db.accountDao().getById("b")!!
            assertThat(b.previewText).isEqualTo("Tetap")
            assertThat(b.unreadCount).isEqualTo(4)
            assertThat(b.previewAt).isEqualTo(5_000L)
        } finally {
            env.close()
        }
    }

    @Test
    fun `RecordAccountPreview replaces legacy DOM preview with older gateway snippet then keeps gateway ordering`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.clock.now = 60_000L
            // Legacy DOM preview: client timestamp 50s, marked as not gateway-sourced.
            env.seedAccount("a", name = "Studio", preview = "Basi", previewAt = 50_000L, previewFromGateway = false)
            env.recordPreview.invoke("a", "Snippet gateway", 40_000L).ok()
            var row = env.db.accountDao().getById("a")!!
            assertThat(row.previewText).isEqualTo("Snippet gateway")
            assertThat(row.previewAt).isEqualTo(40_000L)
            assertThat(row.previewFromGateway).isTrue()

            // Now gateway ordering applies: older server timestamps no longer regress the preview.
            env.recordPreview.invoke("a", "Gateway lebih lama", 30_000L).ok()
            row = env.db.accountDao().getById("a")!!
            assertThat(row.previewText).isEqualTo("Snippet gateway")
            assertThat(row.previewAt).isEqualTo(40_000L)
            assertThat(row.previewFromGateway).isTrue()

            // Identical gateway preview is a no-op.
            env.clock.now = 61_000L
            env.recordPreview.invoke("a", "Snippet gateway", 40_000L).ok()
            assertThat(env.db.accountDao().getById("a")!!.updatedAt).isEqualTo(60_000L)
        } finally {
            env.close()
        }
    }

    @Test
    fun `PreviewSyncScheduler schedules persisted 15-minute job only when notifications are off`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val jobScheduler = context.getSystemService(JobScheduler::class.java)
        val shadow = shadowOf(jobScheduler)

        PreviewSyncScheduler.update(context, notificationsEnabled = false)
        val job = shadow.getPendingJob(0x4D5601)
        assertThat(job).isNotNull()
        assertThat(job.service.className).isEqualTo(PreviewSyncJobService::class.java.name)
        assertThat(job.isPeriodic).isTrue()
        assertThat(job.intervalMillis).isEqualTo(15 * 60 * 1000L)
        assertThat(job.isPersisted).isTrue()

        // Idempotent while already scheduled.
        PreviewSyncScheduler.update(context, notificationsEnabled = false)
        assertThat(shadow.getPendingJob(0x4D5601)).isNotNull()

        // Turning notifications on cancels the background preview job (FGS watcher takes over).
        PreviewSyncScheduler.update(context, notificationsEnabled = true)
        assertThat(shadow.getPendingJob(0x4D5601)).isNull()
    }

    @Test
    fun `OpenSession clears unread count while keeping preview and state`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.clock.now = 42_000L
            env.seedAccount("a", name = "Studio", state = SessionStates.ACTIVE, unread = 3, preview = "Halo", previewAt = 7_000L, isNew = true)
            val req = env.openSession.invoke("a").ok()
            assertThat(req.accountId).isEqualTo("a")
            val row = env.db.accountDao().getById("a")!!
            assertThat(row.unreadCount).isEqualTo(0)
            assertThat(row.previewText).isEqualTo("Halo")
            assertThat(row.previewAt).isEqualTo(7_000L)
            assertThat(row.isNew).isFalse()
            assertThat(row.lastOpenedAt).isEqualTo(42_000L)
            assertThat(row.sessionState).isEqualTo(SessionStates.ACTIVE)
        } finally {
            env.close()
        }
    }

    // =================================================================== ObserveHomeUseCase
    @Test
    fun `T-ACC-25 ObserveHome orders pinned accounts then groups then other accounts and hides group members`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedGroup("g1", name = "Riset", order = 1)
            env.seedGroup("g2", name = "Studio", order = 0)
            env.seedAccount("p1", name = "P1", order = 5, pin = 2)
            env.seedAccount("p2", name = "P2", order = 9, pin = 1)
            env.seedAccount("u1", name = "U1", order = 0)
            env.seedAccount("u2", name = "U2", order = 3)
            env.seedAccount("m1", name = "M1", order = -5, unread = 2, preview = "Halo", previewAt = 1_000L)
            env.seedAccount("m2", name = "M2", order = -6)
            env.seedAccount("pm", name = "PM", order = -10, pin = 0) // pinned but grouped: must not show as pinned
            env.seedMember("m1", "g1", 0)
            env.seedMember("pm", "g1", 1)
            env.seedMember("m2", "g2", 0)
            env.seedPermission("perm-u1", "u1", action = "Kirim", requestedAt = 50L)
            env.seedPermission("perm-g1", "m1", action = "Hapus", requestedAt = 60L)
            env.seedPermission("perm-g1b", "m1", action = "Balas", requestedAt = 40L) // earliest wins on the row

            val home = env.observeHome.invoke(Lang.ID, "").first()
            assertThat(home.items.map { it::class.simpleName }).containsExactly("Account", "Account", "Group", "Group", "Account", "Account").inOrder()
            val ids = home.items.map {
                when (it) {
                    is HomeItem.Account -> it.account.id
                    is HomeItem.Group -> "group:" + it.summary.id
                }
            }
            assertThat(ids).containsExactly("p2", "p1", "group:g2", "group:g1", "u1", "u2").inOrder()
            // Pinned flag: only the two top-level pinned accounts; group members never appear as account items.
            val accountItems = home.items.filterIsInstance<HomeItem.Account>()
            assertThat(accountItems.filter { it.pinned }.map { it.account.id }).containsExactly("p2", "p1").inOrder()
            assertThat(accountItems.filterNot { it.pinned }.map { it.account.id }).containsExactly("u1", "u2").inOrder()
            assertThat(accountItems.map { it.account.id }).containsNoneOf("m1", "m2", "pm")
            // Row permission attachment: earliest requestedAt.
            assertThat(accountItems.first { it.account.id == "u1" }.permission?.id).isEqualTo("perm-u1")
            assertThat(accountItems.first { it.account.id == "u2" }.permission).isNull()
            // Group summaries in orderIndex order; members ordered by position.
            assertThat(home.allGroups.map { it.id }).containsExactly("g2", "g1").inOrder()
            assertThat(home.allGroups.first { it.id == "g1" }.members.map { it.id }).containsExactly("m1", "pm").inOrder()
            assertThat(home.allGroups.first { it.id == "g2" }.members.map { it.id }).containsExactly("m2")
            assertThat(home.pendingPermissionCount).isEqualTo(3)
            assertThat(home.unreadTotal).isEqualTo(2)
            assertThat(home.query).isEmpty()
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-ACC-26 ObserveHome re-emits on changes and suppresses identical models`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.clock.now = 1_700_000_000_000L
            env.seedAccount("a", name = "Studio", order = 0, unread = 1, preview = "Halo", previewAt = env.clock.now - 10_000L)
            // Collect into a channel so an "expect no emission" window can time out without cancelling the collector.
            val events = Channel<HomeModel>(Channel.UNLIMITED)
            val job = launch { env.observeHome.invoke(Lang.ID, "").collect { events.send(it) } }
            try {
                val first = withTimeoutOrNull(10_000) { events.receive() } ?: error("no initial emission")
                assertThat(first.showCircles).isTrue()
                assertThat((first.items.single() as HomeItem.Account).account.name).isEqualTo("Studio")

                // Account change -> re-emit.
                env.updateAccount.invoke("a", name = "Bisnis").ok()
                val second = awaitHomeEvent(events) { (it.items.singleOrNull() as? HomeItem.Account)?.account?.name == "Bisnis" }
                assertThat((second.items.single() as HomeItem.Account).account.name).isEqualTo("Bisnis")

                // Relevant preference change -> re-emit.
                SetShowCirclesUseCase(env.prefs).invoke(false)
                val third = awaitHomeEvent(events) { !it.showCircles }
                assertThat(third.showCircles).isFalse()

                // Irrelevant preference change -> combine re-runs, but the model is identical so nothing is emitted
                // (distinctUntilChanged). Drain the prefs flow itself to prove the write happened.
                env.prefs.setDarkTheme(true)
                assertThat(env.prefs.current().darkTheme).isTrue()
                assertThat(withTimeoutOrNull(500) { events.receive() }).isNull()

                // Permission change -> re-emit with pending permission info.
                env.seedPermission("perm1", "a", action = "Kirim email", summary = "Laporan", requestedAt = 123L)
                val fourth = awaitHomeEvent(events) { it.pendingPermissionCount == 1 }
                assertThat(fourth.pendingPermissionCount).isEqualTo(1)
                assertThat((fourth.items.single() as HomeItem.Account).permission?.id).isEqualTo("perm1")
                assertThat(fourth.showCircles).isFalse()

                // Membership created -> account disappears into the group and a group item appears.
                env.createGroup.invoke("Tim Studio", listOf("a")).ok()
                val fifth = awaitHomeEvent(events) { it.items.size == 1 && it.items[0] is HomeItem.Group }
                assertThat(fifth.items.single()).isInstanceOf(HomeItem.Group::class.java)
                assertThat((fifth.items.single() as HomeItem.Group).summary.members.map { it.id }).containsExactly("a")

                // Query filtering is applied per emission: a non-matching query yields an empty item list
                // while totals and allItems stay complete.
                val filtered = env.observeHome.invoke(Lang.ID, "zzz-no-match").first()
                assertThat(filtered.items).isEmpty()
                assertThat(filtered.allItems).hasSize(1)
                assertThat(filtered.unreadTotal).isEqualTo(1)
            } finally {
                job.cancel()
                events.close()
            }
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-ACC-27 unreadTotal counts only ACTIVE accounts including group members and ignores expired accounts`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim", order = 0)
            env.seedAccount("a1", name = "Aktif", order = 0, state = SessionStates.ACTIVE, unread = 3)
            env.seedAccount("a2", name = "Kedaluwarsa", order = 1, state = SessionStates.NEEDS_LOGIN, unread = 7)
            env.seedAccount("a3", name = "Tertunda", order = 2, state = SessionStates.PENDING_LOGIN, unread = 2)
            env.seedAccount("m2", name = "M2", order = 3, state = SessionStates.NEEDS_LOGIN, unread = 9, tokens = null)
            env.seedAccount("m1", name = "M1", order = 4, state = SessionStates.ACTIVE, unread = 4, tokens = 480, preview = "Halo", previewAt = 5_000L)
            env.seedMember("m2", "g", 0) // position 0 but logged out: not chosen as preview
            env.seedMember("m1", "g", 1)

            val home = env.observeHome.invoke(Lang.ID, "").first()
            // a1 (3) + group member m1 (4); a2/a3/m2 are not ACTIVE.
            assertThat(home.unreadTotal).isEqualTo(7)
            val g = home.allGroups.single()
            assertThat(g.unreadTotal).isEqualTo(4)
            assertThat(g.totalTokens).isEqualTo(480)
            assertThat(g.tokenAccountCount).isEqualTo(1)
            assertThat(g.memberCount).isEqualTo(2)
            assertThat(g.hasPendingPermission).isFalse()
            assertThat(g.previewKind).isEqualTo(PreviewKind.UNREAD)
            assertThat(g.previewMemberId).isEqualTo("m1")
            assertThat(g.previewText).isEqualTo("M1: Halo")
            // The row model for an expired account never shows unread counts.
            val expiredRow = Projections.accountRow(env.db.accountDao().getById("a2")!!, null, Lang.EN, env.clock.now)
            assertThat(expiredRow.unread).isEqualTo(0)
            assertThat(expiredRow.expired).isTrue()
        } finally {
            env.close()
        }
    }

    // =================================================================== ObserveGroupDetailUseCase
    @Test
    fun `T-GRP-21 ObserveGroupDetail returns members by position null when missing and re-emits on changes`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("m2", name = "M2", order = 2)
            env.seedAccount("m1", name = "M1", order = 1)
            env.seedMember("m2", "g", 1)
            env.seedMember("m1", "g", 0)

            // Missing group -> null.
            assertThat(env.observeGroupDetail.invoke("missing", Lang.ID).first()).isNull()

            env.observeGroupDetail.invoke("g", Lang.ID).test(timeout = 10.seconds) {
                val initial = awaitItem()!!
                assertThat(initial.group.name).isEqualTo("Tim")
                assertThat(initial.summary.id).isEqualTo("g")
                assertThat(initial.summary.members.map { it.id }).containsExactly("m1", "m2").inOrder()
                assertThat(initial.summary.memberCount).isEqualTo(2)

                // A new ungrouped account does not change the detail model -> no emission.
                env.seedAccount("loose", name = "Loose", order = 0)
                // Adding a member re-emits with the new member first by position.
                env.seedAccount("m0", name = "M0", order = 0, tokens = 100)
                env.seedMember("m0", "g", 0)
                val added = awaitItem()!!
                assertThat(added.summary.members.map { it.id }).containsExactly("m0", "m1", "m2").inOrder()
                assertThat(added.summary.totalTokens).isEqualTo(100)
                assertThat(added.summary.tokenAccountCount).isEqualTo(1) // T-GRP-22: only non-null tokens counted

                // A pending permission re-emits and is grouped per account.
                env.seedPermission("p1", "m1", action = "Kirim email", summary = "Laporan", requestedAt = 10L)
                val withPerm = awaitItem()!!
                assertThat(withPerm.summary.hasPendingPermission).isTrue()
                assertThat(withPerm.summary.previewKind).isEqualTo(PreviewKind.PERMISSION)
                assertThat(withPerm.permissionsByAccount.keys).containsExactly("m1")
                assertThat(withPerm.permissionsByAccount["m1"]!!.single().id).isEqualTo("p1")

                // Deleting the group ends with a null model. The cascade delete can surface a transient intermediate
                // model while the group / member / permission flows catch up, so wait for the settled null.
                env.db.groupDao().deleteById("g")
                var deleted: GroupDetailModel? = awaitItem()
                while (deleted != null) deleted = awaitItem()
                assertThat(deleted == null).isTrue()
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-GRP-24 ObserveGroupDetail after a member logout moves the preview to the next member and clears its permissions`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("m1", name = "M1", order = 0, unread = 2, preview = "Halo", previewAt = 1_000L, tokens = 480)
            env.seedAccount("m2", name = "M2", order = 1, unread = 5, preview = "Rapat", previewAt = 2_000L, tokens = 715)
            env.seedMember("m1", "g", 0)
            env.seedMember("m2", "g", 1)
            env.seedPermission("p1", "m1", action = "Kirim email", summary = "Laporan", requestedAt = 1_500L)

            val before = env.observeGroupDetail.invoke("g", Lang.ID).first()!!
            assertThat(before.summary.previewKind).isEqualTo(PreviewKind.PERMISSION)
            assertThat(before.summary.previewMemberId).isEqualTo("m1")
            assertThat(before.summary.hasPendingPermission).isTrue()
            assertThat(before.summary.unreadTotal).isEqualTo(7)
            assertThat(before.summary.totalTokens).isEqualTo(1195)
            assertThat(before.summary.tokenAccountCount).isEqualTo(2)

            env.refreshActivity.invoke("m1", snap(loggedIn = false, tokens = 999, unread = 9), 3_000L).ok()

            val after = env.observeGroupDetail.invoke("g", Lang.ID).first()!!
            val m1 = after.summary.members.first { it.id == "m1" }
            assertThat(m1.sessionState).isEqualTo(SessionStates.NEEDS_LOGIN)
            assertThat(m1.unreadCount).isEqualTo(0)
            assertThat(after.permissionsByAccount["m1"]).isNull()
            assertThat(after.summary.hasPendingPermission).isFalse()
            assertThat(after.summary.previewKind).isEqualTo(PreviewKind.UNREAD)
            assertThat(after.summary.previewMemberId).isEqualTo("m2")
            assertThat(after.summary.previewMemberName).isEqualTo("M2")
            assertThat(after.summary.previewText).isEqualTo("M2: Rapat")
            assertThat(after.summary.unreadTotal).isEqualTo(5)
            // Activity totals of the logged-out member are preserved (tokens kept, preview kept).
            assertThat(m1.tokens).isEqualTo(480)
            assertThat(m1.previewText).isEqualTo("Halo")
            assertThat(after.summary.totalTokens).isEqualTo(1195)
            assertThat(after.summary.tokenAccountCount).isEqualTo(2)
        } finally {
            env.close()
        }
    }

    // =================================================================== Pick candidates / chat
    @Test
    fun `ObservePickCandidates excludes grouped accounts and orders pinned first`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("p1", name = "P1", order = 5, pin = 1)
            env.seedAccount("p0", name = "P0", order = 9, pin = 0)
            env.seedAccount("u2", name = "U2", order = 2)
            env.seedAccount("u1", name = "U1", order = 2)
            env.seedAccount("u0", name = "U0", order = 1)
            env.seedAccount("grp", name = "G", order = -10, pin = 0)
            env.seedMember("grp", "g", 0)
            env.seedAccount("needs", name = "Needs", order = 0, state = SessionStates.NEEDS_LOGIN)

            env.observePickCandidates.invoke().test(timeout = 10.seconds) {
                val initial = awaitItem()
                assertThat(initial.map { it.id }).containsExactly("p0", "p1", "needs", "u0", "u1", "u2").inOrder()
                // Grouping an account removes it from the candidates.
                env.seedMember("u0", "g", 1)
                val next = awaitItem()
                assertThat(next.map { it.id }).containsExactly("p0", "p1", "needs", "u1", "u2").inOrder()
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            env.close()
        }
    }

    @Test
    fun `ObserveChat returns null for missing account and permissions sorted by requestedAt then id`(): Unit = runBlocking {
        val env = newEnv()
        try {
            assertThat(env.observeChat.invoke("missing").first()).isNull()
            env.seedAccount("a", name = "Studio", order = 0)
            env.seedAccount("other", name = "Other", order = 1)
            env.seedPermission("p-late", "a", action = "L", requestedAt = 200L)
            env.seedPermission("p-b", "a", action = "B", requestedAt = 100L)
            env.seedPermission("p-a", "a", action = "A", requestedAt = 100L)
            env.seedPermission("p-other", "other", action = "O", requestedAt = 50L)

            env.observeChat.invoke("a").test(timeout = 10.seconds) {
                val data = awaitItem()!!
                assertThat(data.account.id).isEqualTo("a")
                assertThat(data.permissions.map { it.id }).containsExactly("p-a", "p-b", "p-late").inOrder()
                // Another account's permission does not leak into this chat screen.
                assertThat(data.permissions.all { it.accountId == "a" }).isTrue()

                env.seedPermission("p-early", "a", action = "E", requestedAt = 10L)
                val updated = awaitItem()!!
                assertThat(updated.permissions.map { it.id }).containsExactly("p-early", "p-a", "p-b", "p-late").inOrder()

                env.db.permissionDao().deleteByAccount("a")
                val cleared = awaitItem()!!
                assertThat(cleared.permissions).isEmpty()
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            env.close()
        }
    }

    // =================================================================== RefreshUsageUseCase
    @Test
    fun `T-TOK-22 RefreshUsage persists billion-scale token balances and survives activity refreshes`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.clock.now = 50_000L
            env.seedAccount("a", name = "Studio", order = 0, tokens = null)
            val snapshot = UsageSnapshot(tokensLeft = 3_992_955_550L, tokensTotal = 4_000_000_000L)
            val res = env.refreshUsage.invoke("a", snapshot, fetchedAt = 60_000L)
            assertThat(res).isEqualTo(AppResult.Success(Unit))
            val row = env.db.accountDao().getById("a")!!
            assertThat(row.tokens).isEqualTo(3_992_955_550L)
            assertThat(row.updatedAt).isEqualTo(50_000L)
            // Usage refresh must not touch identity, placement, session state or activity fields.
            assertThat(row.name).isEqualTo("Studio")
            assertThat(row.orderIndex).isEqualTo(0)
            assertThat(row.sessionState).isEqualTo(SessionStates.ACTIVE)
            assertThat(row.unreadCount).isEqualTo(0)
            assertThat(row.activityFetchedAt).isNull()

            // A subsequent live activity snapshot (which has no DOM token element) keeps the balance.
            env.refreshActivity.invoke("a", snap(tokens = null, unread = 3, permission = null, preview = null), 61_000L).ok()
            assertThat(env.db.accountDao().getById("a")!!.tokens).isEqualTo(3_992_955_550L)
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-TOK-23 RefreshUsage updates changed balances, skips unchanged writes and clears on empty pool`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.clock.now = 100_000L
            env.seedAccount("a", name = "Studio", order = 0, tokens = 480)
            // Same balance: no-op (seed set updatedAt = 100_000, clock has moved on to 150_000).
            env.clock.now = 150_000L
            assertThat(env.refreshUsage.invoke("a", UsageSnapshot(480L, 1_000L), 200_000L)).isEqualTo(AppResult.Success(Unit))
            assertThat(env.db.accountDao().getById("a")!!.updatedAt).isEqualTo(100_000L)

            // Changed balance: written together with updatedAt.
            env.clock.now = 101_000L
            assertThat(env.refreshUsage.invoke("a", UsageSnapshot(3_992_955_550L, 4_000_000_000L), 201_000L))
                .isEqualTo(AppResult.Success(Unit))
            val changed = env.db.accountDao().getById("a")!!
            assertThat(changed.tokens).isEqualTo(3_992_955_550L)
            assertThat(changed.updatedAt).isEqualTo(101_000L)

            // No top-up pool (topupTotal == 0 → tokensLeft null): hides the chip again.
            assertThat(env.refreshUsage.invoke("a", UsageSnapshot(null, null), 202_000L)).isEqualTo(AppResult.Success(Unit))
            assertThat(env.db.accountDao().getById("a")!!.tokens).isNull()
        } finally {
            env.close()
        }
    }

    @Test
    fun `T-TOK-24 RefreshUsage reports NotFound for a deleted account and leaves other accounts untouched`(): Unit = runBlocking {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 0, tokens = 100)
            env.seedAccount("b", name = "B", order = 1, tokens = 200)
            val missing = env.refreshUsage.invoke("missing", UsageSnapshot(1_000L, 2_000L), 1L)
            assertThat(missing).isEqualTo(AppResult.Failure(AppError.NotFound))
            assertThat(env.db.accountDao().getById("a")!!.tokens).isEqualTo(100)
            assertThat(env.db.accountDao().getById("b")!!.tokens).isEqualTo(200)
            env.refreshUsage.invoke("b", UsageSnapshot(2_500L, 4_000L), 2L)
            assertThat(env.db.accountDao().getById("a")!!.tokens).isEqualTo(100)
            assertThat(env.db.accountDao().getById("b")!!.tokens).isEqualTo(2_500L)
        } finally {
            env.close()
        }
    }

    // =================================================================== AppInfoProvider
    @Test
    fun `AppInfoProvider falls back when package info is unavailable`() {
        val provider = AppInfoProvider(
            context = context,
            fallbackVersionName = "9.9.9-fallback",
            fallbackVersionCode = 42,
            packageName = "id.musemulti.app.definitely.missing",
        )
        val info = provider.get()
        assertThat(info.versionName).isEqualTo("9.9.9-fallback")
        assertThat(info.versionCode).isEqualTo(42L)
        assertThat(info.packageName).isEqualTo("id.musemulti.app.definitely.missing")

        // The real application package resolves under Robolectric and reports id.musemulti.app.
        val real = AppInfoProvider(context, fallbackVersionName = "fallback", fallbackVersionCode = 1).get()
        assertThat(real.packageName).isEqualTo(context.packageName)
        assertThat(real.versionName).isNotEmpty()
        assertThat(real.versionCode).isAtLeast(1L)
    }
}
