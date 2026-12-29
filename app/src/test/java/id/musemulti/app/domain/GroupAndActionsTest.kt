package id.musemulti.app.domain

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.ConflictReason
import id.musemulti.app.core.Lang
import id.musemulti.app.core.ToastKey
import id.musemulti.app.core.UiText
import id.musemulti.app.core.ValidationCode
import id.musemulti.app.data.db.GroupMemberEntity
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.testutil.L1Env
import id.musemulti.app.testutil.draft
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** L1 — delete / pin / move / group use cases + Undo integration (T-ACC-30..46, T-GRP-01..20, T-UND-*). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupAndActionsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun newEnv(undoScope: TestScope? = null, undoWindowMs: Long = 60_000L): L1Env =
        L1Env(context, File(tmp.newFolder(), "muse_prefs.preferences_pb"), undoScope = undoScope, undoWindowMs = undoWindowMs)

    private fun <T> AppResult<T>.ok(): T {
        assertThat(this).isInstanceOf(AppResult.Success::class.java)
        return (this as AppResult.Success).value
    }

    private fun AppResult<*>.err(): AppError {
        assertThat(this).isInstanceOf(AppResult.Failure::class.java)
        return (this as AppResult.Failure).error
    }

    private suspend fun awaitGate(env: L1Env) {
        env.gate.withGate { }
    }

    // ===================================================================Delete (T-ACC-30..36)
    @Test
    fun `T-ACC-30 delete one account removes row creates pending purge and undo offer`() = runTest {
        val env = newEnv()
        try {
            env.clock.now = 50_000L
            env.seedAccount("a", name = "Studio", order = 0, tokens = 100, unread = 2, preview = "Halo")
            val before = env.db.accountDao().getById("a")!!
            env.clock.now = 60_000L
            val offer = env.deleteAccounts.invoke(listOf("a")).ok()
            assertThat(env.db.accountDao().getById("a")).isNull()
            val purge = env.db.purgeDao().getAll().single()
            assertThat(purge.profileName).isEqualTo("muse_a")
            assertThat(purge.accountId).isEqualTo("a")
            assertThat(purge.purgeAfter).isEqualTo(65_000L) // now + 5000
            assertThat(purge.createdAt).isEqualTo(60_000L)
            assertThat(purge.attempts).isEqualTo(0)
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.ACCOUNT_DELETED, listOf("Studio")))
            assertThat(env.undoManager.current.value).isEqualTo(offer)
            assertThat(env.engine.purgeCalls).isEmpty() // engine not touched during the undo window
            // Undo restores the exact snapshot and removes the purge row without calling the engine.
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getById("a")).isEqualTo(before)
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            assertThat(env.engine.purgeCalls).isEmpty()
            assertThat(env.undoManager.current.value).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-31 delete two accounts creates two purge rows and plural toast`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Studio", order = 0)
            env.seedAccount("b", name = "Bisnis", order = 1)
            val beforeA = env.db.accountDao().getById("a")!!
            val beforeB = env.db.accountDao().getById("b")!!
            val offer = env.deleteAccounts.invoke(listOf("a", "b")).ok()
            assertThat(env.db.accountDao().getAll()).isEmpty()
            assertThat(env.db.purgeDao().getAll().map { it.profileName }).containsExactly("muse_a", "muse_b")
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.ACCOUNTS_DELETED, listOf("2")))
            assertThat(offer.message.resolve(Lang.EN)).isEqualTo("2 accounts deleted")
            assertThat(offer.message.resolve(Lang.ID)).isEqualTo("2 akun dihapus")
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getById("a")).isEqualTo(beforeA)
            assertThat(env.db.accountDao().getById("b")).isEqualTo(beforeB)
            assertThat(env.db.purgeDao().getAll()).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-32 delete pinned account leaves other pins untouched and undo restores pin`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 0, pin = 0)
            env.seedAccount("b", name = "B", order = 1, pin = 1)
            env.seedAccount("c", name = "C", order = 2, pin = null)
            val offer = env.deleteAccounts.invoke(listOf("a")).ok()
            val b = env.db.accountDao().getById("b")!!
            assertThat(b.pinIndex).isEqualTo(1)
            assertThat(env.db.accountDao().getById("c")!!.pinIndex).isNull()
            env.undoManager.undo(offer.id).ok()
            val a = env.db.accountDao().getById("a")!!
            assertThat(a.pinIndex).isEqualTo(0)
            assertThat(a.orderIndex).isEqualTo(0)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-33 delete foreign id fails atomically and duplicates are deduped`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Studio", order = 0)
            assertThat(env.deleteAccounts.invoke(listOf("a", "ghost")).err()).isEqualTo(AppError.NotFound)
            assertThat(env.db.accountDao().getById("a")).isNotNull()
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            assertThat(env.undoManager.current.value).isNull()
            // Duplicates collapse to a single deletion.
            val offer = env.deleteAccounts.invoke(listOf("a", "a", "a")).ok()
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.ACCOUNT_DELETED, listOf("Studio")))
            assertThat(env.db.purgeDao().getAll()).hasSize(1)
            assertThat(env.db.accountDao().getAll()).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-34 delete empty list fails with empty selection`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Studio", order = 0)
            assertThat(env.deleteAccounts.invoke(emptyList()).err()).isEqualTo(AppError.Validation(ValidationCode.EMPTY_SELECTION))
            assertThat(env.db.accountDao().getAll()).hasSize(1)
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            assertThat(env.undoManager.current.value).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-35 delete mixed accounts snapshots membership permissions and pin then undo restores all`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("other", name = "Lain", order = 0, pin = 0, unread = 7, tokens = 999)
            env.seedAccount("m", name = "Anggota", order = -2, state = SessionStates.ACTIVE, tokens = 480, unread = 3, preview = "Halo", previewAt = 1234L)
            env.seedAccount("u", name = "Bebas", order = 5, isNew = true, state = SessionStates.NEEDS_LOGIN)
            env.seedMember("m", "g", 0)
            env.db.accountDao().upsert(env.db.accountDao().getById("m")!!.copy(pinIndex = 4))
            env.seedPermission("p1", "m", action = "Kirim email", summary = "Kirim laporan", requestedAt = 77L)
            val beforeM = env.db.accountDao().getById("m")!!
            val beforeU = env.db.accountDao().getById("u")!!
            val beforeOther = env.db.accountDao().getById("other")!!
            val beforeMembership = env.db.groupMemberDao().getByAccount("m")!!
            val beforePerm = env.db.permissionDao().getByAccount("m").single()

            val offer = env.deleteAccounts.invoke(listOf("m", "u")).ok()
            assertThat(env.db.accountDao().getById("m")).isNull()
            assertThat(env.db.groupMemberDao().getByAccount("m")).isNull() // cascade
            assertThat(env.db.permissionDao().getByAccount("m")).isEmpty() // cascade
            assertThat(env.db.accountDao().getById("other")).isEqualTo(beforeOther)

            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getById("m")).isEqualTo(beforeM)
            assertThat(env.db.accountDao().getById("u")).isEqualTo(beforeU)
            assertThat(env.db.groupMemberDao().getByAccount("m")).isEqualTo(beforeMembership)
            assertThat(env.db.permissionDao().getByAccount("m").single()).isEqualTo(beforePerm)
            assertThat(env.db.accountDao().getById("other")).isEqualTo(beforeOther)
            // If the group disappeared before Undo, the account is restored without membership.
            val offer2 = env.deleteAccounts.invoke(listOf("m")).ok()
            env.db.groupDao().deleteById("g")
            env.undoManager.undo(offer2.id).ok()
            assertThat(env.db.accountDao().getById("m")).isNotNull()
            assertThat(env.db.groupMemberDao().getByAccount("m")).isNull()
            assertThat(env.db.permissionDao().getByAccount("m")).hasSize(1)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-36 delete does not touch tokens unread login tickets or other groups`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g1", name = "Tim Satu")
            env.seedGroup("g2", name = "Tim Dua")
            env.seedAccount("a", name = "Studio", order = 0, state = SessionStates.ACTIVE, tokens = 480, unread = 2, preview = "Halo", previewAt = 10L)
            env.seedAccount("other", name = "Tetangga", order = 1, state = SessionStates.NEEDS_LOGIN, tokens = 715, unread = 9, preview = "Lama", previewAt = 20L, isNew = true)
            val beforeOther = env.db.accountDao().getById("other")!!
            val ticket = LoginTicket("a", "muse_a", LoginMode.NEW_PROFILE, LoginTarget.Home, null, 5L)
            env.registry.put(ticket)
            val offer = env.deleteAccounts.invoke(listOf("a")).ok()
            assertThat(env.db.accountDao().getById("other")).isEqualTo(beforeOther)
            assertThat(env.db.groupDao().getById("g1")).isNotNull()
            assertThat(env.db.groupDao().getById("g2")).isNotNull()
            assertThat(env.registry.get("a")).isEqualTo(ticket)
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getById("a")!!.tokens).isEqualTo(480)
            assertThat(env.db.accountDao().getById("a")!!.unreadCount).isEqualTo(2)
            assertThat(env.registry.get("a")).isEqualTo(ticket)
        } finally { env.close() }
    }

    // =================================================================== TogglePin (T-ACC-37..41)
    @Test
    fun `T-ACC-37 pin one unpinned account gets next pin index and offers undo`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("p", name = "Pin", order = 0, pin = 2)
            env.seedAccount("b", name = "B", order = 7, pin = 5)
            env.seedAccount("a", name = "Studio", order = 5, pin = null, isNew = true)
            env.clock.now = 90_000L
            val offer = env.togglePin.invoke(listOf("a")).ok()
            val a = env.db.accountDao().getById("a")!!
            assertThat(a.pinIndex).isEqualTo(6) // max(2,5)+1
            assertThat(a.isNew).isFalse()
            assertThat(a.updatedAt).isEqualTo(90_000L)
            assertThat(a.orderIndex).isEqualTo(5)
            assertThat(env.db.accountDao().getById("p")!!.pinIndex).isEqualTo(2)
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isEqualTo(5)
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.ACCOUNT_PINNED, listOf("Studio")))
            val home = env.observeHome.invoke(Lang.ID, "").first()
            assertThat(home.items.map { (it as HomeItem.Account).account.id }).containsExactly("p", "b", "a").inOrder()
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("a")!!.orderIndex).isEqualTo(5)
            assertThat(env.db.accountDao().getById("a")!!.isNew).isTrue()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-38 unpin one pinned account returns it to non-pinned order and undo restores pin`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Studio", order = 2, pin = 0)
            env.seedAccount("b", name = "Bisnis", order = 1, pin = null)
            env.seedAccount("c", name = "C", order = 3, pin = null)
            val offer = env.togglePin.invoke(listOf("a")).ok()
            val a = env.db.accountDao().getById("a")!!
            assertThat(a.pinIndex).isNull()
            assertThat(a.isNew).isFalse()
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.ACCOUNT_UNPINNED, listOf("Studio")))
            val home = env.observeHome.invoke(Lang.ID, "").first()
            assertThat(home.items.map { (it as HomeItem.Account).account.id }).containsExactly("b", "a", "c").inOrder()
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isEqualTo(0)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-39 toggle mixed selection pins only unpinned accounts in order and undo restores old pins`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("p1", name = "P1", order = 0, pin = 1)
            env.seedAccount("p2", name = "P2", order = 1, pin = 4)
            env.seedAccount("u1", name = "U1", order = 3, pin = null)
            env.seedAccount("u2", name = "U2", order = 2, pin = null)
            env.seedAccount("untouched", name = "Lain", order = 4, pin = null)
            val offer = env.togglePin.invoke(listOf("u1", "p2", "u2", "p1")).ok()
            // Home order: p1(pin1), p2(pin4), u2(order2), u1(order3).
            assertThat(env.db.accountDao().getById("p1")!!.pinIndex).isEqualTo(1)
            assertThat(env.db.accountDao().getById("p2")!!.pinIndex).isEqualTo(4)
            assertThat(env.db.accountDao().getById("u2")!!.pinIndex).isEqualTo(5)
            assertThat(env.db.accountDao().getById("u1")!!.pinIndex).isEqualTo(6)
            assertThat(env.db.accountDao().getById("untouched")!!.pinIndex).isNull()
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.ACCOUNTS_PINNED, listOf("4")))
            assertThat(offer.message.resolve(Lang.EN)).isEqualTo("4 accounts pinned to top")
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getById("p1")!!.pinIndex).isEqualTo(1)
            assertThat(env.db.accountDao().getById("p2")!!.pinIndex).isEqualTo(4)
            assertThat(env.db.accountDao().getById("u1")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("u2")!!.pinIndex).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-40 pin index assignment is deterministic following home order regardless of input order`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("p1", name = "P1", order = 5, pin = 2)
            env.seedAccount("p2", name = "P2", order = 9, pin = 1)
            env.seedAccount("u1", name = "U1", order = 3, pin = null)
            env.seedAccount("u2", name = "U2", order = 1, pin = null)
            env.togglePin.invoke(listOf("u1", "p1", "u2", "p2")).ok()
            // Home order among selected: p2(pin1), p1(pin2), u2(order1), u1(order3).
            assertThat(env.db.accountDao().getById("u2")!!.pinIndex).isEqualTo(3)
            assertThat(env.db.accountDao().getById("u1")!!.pinIndex).isEqualTo(4)
            assertThat(env.undoManager.current.value!!.command.label).isEqualTo("RestorePin")
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-41 toggle pin foreign id or empty list fails atomically`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 0, pin = null)
            assertThat(env.togglePin.invoke(emptyList()).err()).isEqualTo(AppError.Validation(ValidationCode.EMPTY_SELECTION))
            assertThat(env.togglePin.invoke(listOf("a", "ghost")).err()).isEqualTo(AppError.NotFound)
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isNull()
            assertThat(env.undoManager.current.value).isNull()
            // All selected pinned → unpin path also fails atomically on foreign id.
            env.db.accountDao().upsert(env.db.accountDao().getById("a")!!.copy(pinIndex = 0))
            assertThat(env.togglePin.invoke(listOf("a", "ghost")).err()).isEqualTo(AppError.NotFound)
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isEqualTo(0)
        } finally { env.close() }
    }

    // =================================================================== Move (T-ACC-42..46)
    @Test
    fun `T-ACC-42 move one account inserts membership last clears pin and undo brings it home`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim Studio")
            env.seedAccount("m0", name = "Awal", order = 0)
            env.seedMember("m0", "g", 0)
            env.seedAccount("a", name = "Bisnis", order = 2, pin = null, isNew = true)
            env.clock.now = 30_000L
            val offer = env.moveAccounts.invoke(listOf("a"), "g").ok()
            val a = env.db.accountDao().getById("a")!!
            val m = env.db.groupMemberDao().getByAccount("a")!!
            assertThat(m.groupId).isEqualTo("g")
            assertThat(m.position).isEqualTo(1)
            assertThat(a.pinIndex).isNull()
            assertThat(a.orderIndex).isEqualTo(2)
            assertThat(a.isNew).isFalse()
            assertThat(a.sessionState).isEqualTo(SessionStates.ACTIVE)
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.ACCOUNT_MOVED, listOf("Bisnis", "Tim Studio")))
            assertThat(offer.command.label).isEqualTo("RestoreMemberships")
            assertThat(env.observeHome.invoke(Lang.ID, "").first().items.map { it::class.simpleName })
                .containsExactly("Group")
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.groupMemberDao().getByAccount("a")).isNull()
            val after = env.db.accountDao().getById("a")!!
            assertThat(after.pinIndex).isNull()
            assertThat(after.orderIndex).isEqualTo(2)
            assertThat(after.isNew).isTrue()
            assertThat(env.observeHome.invoke(Lang.ID, "").first().items.filterIsInstance<HomeItem.Account>().map { it.account.id })
                .containsExactly("a")
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-43 move multiple partially pinned accounts assigns sequential positions and clears pins`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("m0", name = "Awal", order = 0)
            env.seedMember("m0", "g", 0)
            env.seedAccount("a", name = "Bebas", order = 4, pin = null)
            env.seedAccount("b", name = "Pin", order = 6, pin = 3)
            env.seedAccount("c", name = "Lain", order = 7)
            val offer = env.moveAccounts.invoke(listOf("a", "b"), "g").ok()
            // Home order among selected: b (pinned) first, then a.
            assertThat(env.db.groupMemberDao().getByAccount("b")!!.position).isEqualTo(1)
            assertThat(env.db.groupMemberDao().getByAccount("a")!!.position).isEqualTo(2)
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("b")!!.orderIndex).isEqualTo(6)
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.ACCOUNTS_MOVED, listOf("2", "Tim")))
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.groupMemberDao().getByAccount("a")).isNull()
            assertThat(env.db.groupMemberDao().getByAccount("b")).isNull()
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isEqualTo(3)
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("c")!!.orderIndex).isEqualTo(7)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-44 move failures are atomic`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("m", name = "Anggota", order = 0)
            env.seedMember("m", "g", 0)
            env.seedAccount("a", name = "Bebas", order = 1, pin = 2)
            assertThat(env.moveAccounts.invoke(listOf("a"), "nope").err()).isEqualTo(AppError.NotFound)
            assertThat(env.moveAccounts.invoke(listOf("a", "m"), "g").err()).isEqualTo(AppError.Conflict(ConflictReason.ALREADY_IN_GROUP))
            assertThat(env.moveAccounts.invoke(listOf("a", "ghost"), "g").err()).isEqualTo(AppError.NotFound)
            assertThat(env.moveAccounts.invoke(emptyList(), "g").err()).isEqualTo(AppError.Validation(ValidationCode.EMPTY_SELECTION))
            assertThat(env.db.groupMemberDao().getByAccount("a")).isNull()
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isEqualTo(2)
            assertThat(env.db.groupMemberDao().getByGroup("g")).hasSize(1)
            assertThat(env.undoManager.current.value).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-45 moving last ungrouped account leaves home with only groups and correct unread total`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("m", name = "Anggota", order = 0, unread = 4, preview = "Rapat", previewAt = 100L)
            env.seedMember("m", "g", 0)
            env.seedAccount("last", name = "Terakhir", order = 1, unread = 3, preview = "Halo", previewAt = 200L)
            env.moveAccounts.invoke(listOf("last"), "g").ok()
            val home = env.observeHome.invoke(Lang.ID, "").first()
            assertThat(home.items).hasSize(1)
            assertThat(home.items[0]).isInstanceOf(HomeItem.Group::class.java)
            assertThat(home.items.filterIsInstance<HomeItem.Account>()).isEmpty()
            assertThat(home.unreadTotal).isEqualTo(7)
            assertThat((home.items[0] as HomeItem.Group).summary.unreadTotal).isEqualTo(7)
            assertThat((home.items[0] as HomeItem.Group).summary.memberCount).isEqualTo(2)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-46 double move yields one membership and keeps first undo offer valid`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("a", name = "Bebas", order = 1, pin = 1)
            val first = env.moveAccounts.invoke(listOf("a"), "g").ok()
            val second = env.moveAccounts.invoke(listOf("a"), "g")
            assertThat(second.err()).isEqualTo(AppError.Conflict(ConflictReason.ALREADY_IN_GROUP))
            assertThat(env.db.groupMemberDao().getByAccount("a")!!.position).isEqualTo(0)
            assertThat(env.db.groupMemberDao().getByGroup("g")).hasSize(1)
            assertThat(env.undoManager.current.value).isEqualTo(first)
            env.undoManager.undo(first.id).ok()
            assertThat(env.db.groupMemberDao().getByAccount("a")).isNull()
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isEqualTo(1)
        } finally { env.close() }
    }

    // =================================================================== CreateGroup (T-GRP-01..08)
    @Test
    fun `T-GRP-01 create group with one member`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Studio", order = 0, pin = null, isNew = true)
            env.seedGroup("existing", name = "Lama", order = 2)
            env.clock.now = 40_000L
            val offer = env.createGroup.invoke("  Tim   Riset ", listOf("a")).ok()
            val group = env.db.groupDao().getAll().first { it.name == "Tim Riset" }
            assertThat(group.orderIndex).isEqualTo(3) // max(2)+1
            assertThat(group.nameKey).isEqualTo("tim riset")
            assertThat(group.id).isEqualTo("id-1")
            assertThat(group.createdAt).isEqualTo(40_000L)
            val m = env.db.groupMemberDao().getByAccount("a")!!
            assertThat(m.groupId).isEqualTo(group.id)
            assertThat(m.position).isEqualTo(0)
            val a = env.db.accountDao().getById("a")!!
            assertThat(a.pinIndex).isNull()
            assertThat(a.isNew).isFalse()
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.GROUP_CREATED, listOf("Tim Riset")))
            assertThat(offer.command.label).isEqualTo("RemoveCreatedGroup")
            assertThat(env.engine.ensureCalls).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-02 create group with multiple members follows memberIds order and clears pins`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 1, pin = 0)
            env.seedAccount("b", name = "B", order = 2, pin = null)
            env.seedAccount("c", name = "C", order = 3, pin = 1, isNew = true)
            val offer = env.createGroup.invoke("Tim", listOf("c", "a", "b")).ok()
            val g = env.db.groupDao().getAll().single()
            assertThat(env.db.groupMemberDao().getByGroup(g.id).map { it.accountId to it.position })
                .containsExactly("c" to 0, "a" to 1, "b" to 2).inOrder()
            assertThat(env.db.accountDao().getAll().all { it.pinIndex == null }).isTrue()
            assertThat(env.db.accountDao().getById("c")!!.isNew).isFalse()
            val home = env.observeHome.invoke(Lang.ID, "").first()
            assertThat(home.items.filterIsInstance<HomeItem.Account>()).isEmpty()
            assertThat(home.items.filterIsInstance<HomeItem.Group>()).hasSize(1)
            // Undo removes group + membership and restores pins/orders/new flags.
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.groupDao().getById(g.id)).isNull()
            assertThat(env.db.groupMemberDao().getAll()).isEmpty()
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isEqualTo(0)
            assertThat(env.db.accountDao().getById("c")!!.pinIndex).isEqualTo(1)
            assertThat(env.db.accountDao().getById("c")!!.isNew).isTrue()
            assertThat(env.db.accountDao().getById("b")!!.orderIndex).isEqualTo(2)
            val homeAfter = env.observeHome.invoke(Lang.ID, "").first()
            assertThat(homeAfter.items.map { (it as HomeItem.Account).account.id }).containsExactly("a", "c", "b").inOrder()
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-03 create group invalid names are rejected`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 0)
            val cases = listOf(
                "   " to ValidationCode.EMPTY,
                "\u202E\u0007" to ValidationCode.EMPTY,
                "x".repeat(33) to ValidationCode.TOO_LONG,
            )
            cases.forEach { (name, code) ->
                assertThat(env.createGroup.invoke(name, listOf("a")).err()).isEqualTo(AppError.Validation(code))
            }
            assertThat(env.db.groupDao().getAll()).isEmpty()
            assertThat(env.db.groupMemberDao().getAll()).isEmpty()
            assertThat(env.undoManager.current.value).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-04 create group name collides with group or account`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim Riset")
            env.seedAccount("a", name = "Studio", order = 0)
            assertThat(env.createGroup.invoke("tim riset", listOf("a")).err()).isEqualTo(AppError.Validation(ValidationCode.TAKEN))
            assertThat(env.createGroup.invoke("  STUDIO ", listOf("a")).err()).isEqualTo(AppError.Validation(ValidationCode.TAKEN))
            assertThat(env.db.groupDao().getAll()).hasSize(1)
            assertThat(env.db.groupMemberDao().getAll()).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-05 create group without members fails`() = runTest {
        val env = newEnv()
        try {
            assertThat(env.createGroup.invoke("Tim", emptyList()).err()).isEqualTo(AppError.Validation(ValidationCode.NO_MEMBERS))
            assertThat(env.db.groupDao().getAll()).isEmpty()
            assertThat(env.undoManager.current.value).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-06 create group with member already in another group conflicts atomically`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g0", name = "Lama")
            env.seedAccount("taken", name = "Taken", order = 0)
            env.seedAccount("free", name = "Free", order = 1, pin = 2)
            env.seedMember("taken", "g0", 0)
            assertThat(env.createGroup.invoke("Tim", listOf("free", "taken")).err())
                .isEqualTo(AppError.Conflict(ConflictReason.MEMBER_IN_GROUP))
            assertThat(env.db.groupDao().getAll()).hasSize(1)
            assertThat(env.db.groupMemberDao().getByAccount("free")).isNull()
            assertThat(env.db.accountDao().getById("free")!!.pinIndex).isEqualTo(2)
            assertThat(env.undoManager.current.value).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-07 create group with missing member fails atomically`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("free", name = "Free", order = 0, pin = 1)
            assertThat(env.createGroup.invoke("Tim", listOf("free", "ghost")).err()).isEqualTo(AppError.NotFound)
            assertThat(env.db.groupDao().getAll()).isEmpty()
            assertThat(env.db.groupMemberDao().getAll()).isEmpty()
            assertThat(env.db.accountDao().getById("free")!!.pinIndex).isEqualTo(1)
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-08 create group dedupes member ids and keeps positions tight`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 0)
            env.seedAccount("b", name = "B", order = 1)
            env.createGroup.invoke("Tim", listOf("b", "a", "b", "a")).ok()
            val g = env.db.groupDao().getAll().single()
            val members = env.db.groupMemberDao().getByGroup(g.id)
            assertThat(members.map { it.accountId to it.position }).containsExactly("b" to 0, "a" to 1).inOrder()
        } finally { env.close() }
    }

    // =================================================================== AddMembers (T-GRP-09..13)
    private suspend fun addSetup(env: L1Env) {
        env.seedGroup("g", name = "Tim Studio", order = 0)
        env.seedAccount("m0", name = "Awal", order = 0)
        env.seedMember("m0", "g", 0)
    }

    @Test
    fun `T-GRP-09 add members adds one account at the end clears pin and offers undo`() = runTest {
        val env = newEnv()
        try {
            addSetup(env)
            env.seedAccount("a", name = "Bisnis", order = 4, pin = 3, isNew = true)
            val offer = env.addMembers.invoke("g", listOf("a")).ok()
            val m = env.db.groupMemberDao().getByAccount("a")!!
            assertThat(m.groupId).isEqualTo("g")
            assertThat(m.position).isEqualTo(1) // max(0)+1
            val a = env.db.accountDao().getById("a")!!
            assertThat(a.pinIndex).isNull()
            assertThat(a.isNew).isFalse()
            assertThat(a.orderIndex).isEqualTo(4)
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.MEMBER_ADDED, listOf("Bisnis", "Tim Studio")))
            assertThat(offer.command.label).isEqualTo("RestoreMemberships")
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.groupMemberDao().getByAccount("a")).isNull()
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isEqualTo(3)
            assertThat(env.db.accountDao().getById("a")!!.isNew).isTrue()
            assertThat(env.db.groupMemberDao().getByAccount("m0")).isNotNull() // existing member untouched
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-10 add multiple members with pinned follows home order and undo restores`() = runTest {
        val env = newEnv()
        try {
            addSetup(env)
            env.seedAccount("u", name = "U", order = 2, pin = null)
            env.seedAccount("p", name = "P", order = 5, pin = 1)
            env.seedAccount("stay", name = "Stay", order = 0)
            val offer = env.addMembers.invoke("g", listOf("u", "p")).ok()
            assertThat(env.db.groupMemberDao().getByAccount("p")!!.position).isEqualTo(1)
            assertThat(env.db.groupMemberDao().getByAccount("u")!!.position).isEqualTo(2)
            assertThat(env.db.accountDao().getById("p")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("u")!!.pinIndex).isNull()
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.MEMBERS_ADDED, listOf("2", "Tim Studio")))
            assertThat(env.observeHome.invoke(Lang.ID, "").first().items.filterIsInstance<HomeItem.Account>().map { it.account.id })
                .containsExactly("stay")
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getById("p")!!.pinIndex).isEqualTo(1)
            assertThat(env.db.accountDao().getById("u")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("p")!!.orderIndex).isEqualTo(5)
            assertThat(env.db.groupMemberDao().getByAccount("m0")).isNotNull()
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-11 add members already grouped or empty fails atomically`() = runTest {
        val env = newEnv()
        try {
            addSetup(env)
            env.seedAccount("free", name = "Free", order = 3, pin = 2)
            assertThat(env.addMembers.invoke("g", emptyList()).err()).isEqualTo(AppError.Validation(ValidationCode.EMPTY_SELECTION))
            assertThat(env.addMembers.invoke("g", listOf("free", "m0")).err()).isEqualTo(AppError.Conflict(ConflictReason.ALREADY_IN_GROUP))
            assertThat(env.db.groupMemberDao().getByAccount("free")).isNull()
            assertThat(env.db.accountDao().getById("free")!!.pinIndex).isEqualTo(2)
            assertThat(env.db.groupMemberDao().getByGroup("g")).hasSize(1)
            assertThat(env.undoManager.current.value).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-12 add members to missing group or missing account fails`() = runTest {
        val env = newEnv()
        try {
            addSetup(env)
            env.seedAccount("free", name = "Free", order = 3, pin = 2)
            assertThat(env.addMembers.invoke("nope", listOf("free")).err()).isEqualTo(AppError.NotFound)
            assertThat(env.addMembers.invoke("g", listOf("free", "ghost")).err()).isEqualTo(AppError.NotFound)
            assertThat(env.db.groupMemberDao().getByAccount("free")).isNull()
            assertThat(env.db.accountDao().getById("free")!!.pinIndex).isEqualTo(2)
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-13 CompleteLogin ExistingGroup and AddMembers place last with different undo commands`() = runTest {
        val env = newEnv()
        try {
            addSetup(env)
            env.seedAccount("a", name = "Lewat Add", order = 5)
            val addOffer = env.addMembers.invoke("g", listOf("a")).ok()
            assertThat(env.db.groupMemberDao().getByAccount("a")!!.position).isEqualTo(1)
            assertThat(addOffer.command.label).isEqualTo("RestoreMemberships")
            // CompleteLogin ExistingGroup path.
            val t = env.beginNewAccount.invoke(draft("Lewat Login"), LoginTarget.ExistingGroup("g")).ok()
            val r = env.completeLogin.invoke(t.accountId).ok()
            assertThat(env.db.groupMemberDao().getByAccount(t.accountId)!!.position).isEqualTo(2)
            assertThat(r.undoOffered).isEqualTo(UndoKind.REMOVE_NEW_GROUP_MEMBER)
            assertThat(r.undoOffer!!.command.label).isEqualTo("RemoveNewGroupMember")
            assertThat(r.undoOffer!!.message).isEqualTo(UiText.Template(ToastKey.ACCOUNT_ADDED_TO_GROUP, listOf("Lewat Login", "Tim Studio")))
        } finally { env.close() }
    }

    // =================================================================== DeleteGroup (T-GRP-14..20)
    @Test
    fun `T-GRP-14 delete group with three members reassigns front order and undo restores everything`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim", order = 3)
            env.seedAccount("o1", name = "O1", order = 10)
            env.seedAccount("o2", name = "O2", order = 20)
            env.seedAccount("m1", name = "M1", order = -3)
            env.seedAccount("m2", name = "M2", order = -2)
            env.seedAccount("m3", name = "M3", order = -1)
            env.seedMember("m1", "g", 0)
            env.seedMember("m2", "g", 1)
            env.seedMember("m3", "g", 2)
            env.seedPermission("p1", "m1", action = "A")
            val offer = env.deleteGroup.invoke("g").ok()
            assertThat(env.db.groupDao().getById("g")).isNull()
            assertThat(env.db.groupMemberDao().getByGroup("g")).isEmpty()
            // minOtherOrder = 10; 3 members → 10-3+i = 7, 8, 9.
            assertThat(env.db.accountDao().getById("m1")!!.orderIndex).isEqualTo(7)
            assertThat(env.db.accountDao().getById("m2")!!.orderIndex).isEqualTo(8)
            assertThat(env.db.accountDao().getById("m3")!!.orderIndex).isEqualTo(9)
            assertThat(env.db.accountDao().getAll().all { it.pinIndex == null }).isTrue()
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.GROUP_DELETED, listOf("3")))
            assertThat(offer.message.resolve(Lang.ID)).isEqualTo("Grup dihapus · 3 akun kembali")
            assertThat(offer.message.resolve(Lang.EN)).isEqualTo("Group deleted · 3 accounts back")
            // Undo reinserts group + memberships (positions) and restores group/member order.
            env.undoManager.undo(offer.id).ok()
            val g = env.db.groupDao().getById("g")!!
            assertThat(g.orderIndex).isEqualTo(3)
            assertThat(env.db.groupMemberDao().getByGroup("g").map { it.accountId to it.position })
                .containsExactly("m1" to 0, "m2" to 1, "m3" to 2).inOrder()
            assertThat(env.db.accountDao().getById("m1")!!.orderIndex).isEqualTo(-3)
            assertThat(env.db.accountDao().getById("m2")!!.orderIndex).isEqualTo(-2)
            assertThat(env.db.accountDao().getById("m3")!!.orderIndex).isEqualTo(-1)
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-15 delete group with previously pinned members returns them unpinned and undo restores pins`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("o1", name = "O1", order = 5)
            env.seedAccount("m1", name = "M1", order = 0)
            env.seedAccount("m2", name = "M2", order = 1)
            env.seedMember("m1", "g", 0)
            env.seedMember("m2", "g", 1)
            env.db.accountDao().upsert(env.db.accountDao().getById("m2")!!.copy(pinIndex = 4))
            val offer = env.deleteGroup.invoke("g").ok()
            val m2 = env.db.accountDao().getById("m2")!!
            assertThat(m2.pinIndex).isNull()
            assertThat(m2.orderIndex).isEqualTo(4) // 5 - 2 + 1
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getById("m2")!!.pinIndex).isEqualTo(4)
            assertThat(env.db.accountDao().getById("m2")!!.orderIndex).isEqualTo(1)
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-16 delete one member group leaves other group and accounts untouched`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedGroup("g2", name = "Lain", order = 2)
            env.seedAccount("o1", name = "O1", order = 5)
            env.seedAccount("o2", name = "O2", order = 6)
            env.seedAccount("x", name = "X", order = -5)
            env.seedMember("x", "g2", 0)
            env.seedAccount("m", name = "M", order = -20)
            env.seedMember("m", "g", 0)
            val beforeX = env.db.accountDao().getById("x")!!
            val offer = env.deleteGroup.invoke("g").ok()
            val m = env.db.accountDao().getById("m")!!
            // minOrder is taken over all remaining accounts (x still belongs to g2, order -5) => -5 - 1.
            assertThat(m.orderIndex).isEqualTo(-6)
            assertThat(env.db.accountDao().getById("x")).isEqualTo(beforeX)
            assertThat(env.db.groupMemberDao().getByAccount("x")!!.groupId).isEqualTo("g2")
            assertThat(env.db.groupDao().getById("g2")).isNotNull()
            assertThat(env.db.groupDao().getById("g")).isNull()
            // On the home screen the returned member appears in front of the other ungrouped accounts.
            val home = env.observeHome.invoke(Lang.ID, "").first()
            val ungrouped = home.items.filterIsInstance<HomeItem.Account>().map { it.account.id }
            assertThat(ungrouped).containsExactly("m", "o1", "o2").inOrder()
            assertThat(home.items.filterIsInstance<HomeItem.Group>().map { it.summary.id }).containsExactly("g2")
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.GROUP_DELETED, listOf("1")))
            assertThat(offer.message.resolve(Lang.EN)).isEqualTo("Group deleted · 1 account back")
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-17 delete missing group returns not found`() = runTest {
        val env = newEnv()
        try {
            assertThat(env.deleteGroup.invoke("nope").err()).isEqualTo(AppError.NotFound)
            assertThat(env.undoManager.current.value).isNull()
            assertThat(env.db.purgeDao().getAll()).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-18 delete empty group succeeds and undo reinserts the empty group`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Kosong", order = 7)
            env.seedAccount("o", name = "O", order = 1)
            val offer = env.deleteGroup.invoke("g").ok()
            assertThat(env.db.groupDao().getById("g")).isNull()
            assertThat(env.db.accountDao().getById("o")!!.orderIndex).isEqualTo(1)
            assertThat(offer.message).isEqualTo(UiText.Template(ToastKey.GROUP_DELETED, listOf("0")))
            env.undoManager.undo(offer.id).ok()
            val g = env.db.groupDao().getById("g")!!
            assertThat(g.orderIndex).isEqualTo(7)
            assertThat(env.db.groupMemberDao().getByGroup("g")).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-19 delete group does not change activity data permissions or sessions`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount(
                "m1", name = "M1", order = 0, tokens = 480, unread = 3, preview = "Halo", previewAt = 123L,
                state = SessionStates.ACTIVE, isNew = true, activityFetchedAt = 456L,
            )
            env.seedAccount("m2", name = "M2", order = 1, tokens = null, unread = 1, preview = "Yo", state = SessionStates.NEEDS_LOGIN)
            env.seedMember("m1", "g", 0)
            env.seedMember("m2", "g", 1)
            env.seedPermission("p1", "m1", action = "Kirim email", summary = "Laporan")
            val before = env.db.accountDao().getById("m1")!!
            val offer = env.deleteGroup.invoke("g").ok()
            val after = env.db.accountDao().getById("m1")!!
            assertThat(after.tokens).isEqualTo(480)
            assertThat(after.unreadCount).isEqualTo(3)
            assertThat(after.previewText).isEqualTo("Halo")
            assertThat(after.previewAt).isEqualTo(123L)
            assertThat(after.activityFetchedAt).isEqualTo(456L)
            assertThat(after.sessionState).isEqualTo(SessionStates.ACTIVE)
            assertThat(after.isNew).isTrue()
            assertThat(after.createdAt).isEqualTo(before.createdAt)
            assertThat(env.db.permissionDao().getByAccount("m1")).hasSize(1)
            assertThat(env.db.accountDao().getById("m2")!!.sessionState).isEqualTo(SessionStates.NEEDS_LOGIN)
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.permissionDao().getByAccount("m1")).hasSize(1)
            assertThat(env.db.accountDao().getById("m1")!!.tokens).isEqualTo(480)
            assertThat(env.db.groupMemberDao().getByGroup("g")).hasSize(2)
        } finally { env.close() }
    }

    @Test
    fun `T-GRP-20 after delete group relative order of existing non-pinned accounts is preserved`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("m1", name = "M1", order = -3)
            env.seedAccount("m2", name = "M2", order = -2)
            env.seedAccount("m3", name = "M3", order = -1)
            env.seedMember("m1", "g", 0)
            env.seedMember("m2", "g", 1)
            env.seedMember("m3", "g", 2)
            env.seedAccount("o1", name = "O1", order = 5)
            env.seedAccount("o2", name = "O2", order = 9)
            env.seedAccount("o3", name = "O3", order = 12)
            env.deleteGroup.invoke("g").ok()
            val ids = env.observeHome.invoke(Lang.ID, "").first().items.map { (it as HomeItem.Account).account.id }
            assertThat(ids).containsExactly("m1", "m2", "m3", "o1", "o2", "o3").inOrder()
        } finally { env.close() }
    }

    // =================================================================== Undo integration (T-UND-*)
    @Test
    fun `T-UND-01 delete then undo within window restores accounts permissions memberships and positions without engine`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("m1", name = "M1", order = 1)
            env.seedAccount("m2", name = "M2", order = 2)
            env.seedMember("m1", "g", 0)
            env.seedMember("m2", "g", 1)
            env.db.accountDao().upsert(env.db.accountDao().getById("m2")!!.copy(pinIndex = 3))
            env.seedPermission("p1", "m1", action = "A")
            env.seedPermission("p2", "m2", action = "B")
            val before = env.db.accountDao().getAll().associateBy { it.id }
            val beforeMembers = env.db.groupMemberDao().getAll().associateBy { it.accountId }
            val beforePerms = env.db.permissionDao().observeAll().first().associateBy { it.id }
            val offer = env.deleteAccounts.invoke(listOf("m1", "m2")).ok()
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getAll().associateBy { it.id }).isEqualTo(before)
            assertThat(env.db.groupMemberDao().getAll().associateBy { it.accountId }).isEqualTo(beforeMembers)
            assertThat(env.db.permissionDao().observeAll().first().associateBy { it.id }).isEqualTo(beforePerms)
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            assertThat(env.engine.purgeCalls).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-UND-02 offer expiry finalizes purge immediately for uninstantiated profile and keeps row for instantiated one`() = runTest {
        val env = newEnv(undoScope = this, undoWindowMs = 5_000L)
        try {
            env.seedAccount("a", name = "A", order = 0)
            env.seedAccount("b", name = "B", order = 1, isNew = true)
            env.tracker.markInstantiated("muse_b")
            env.engine.knownProfiles += "muse_b"
            val offerA = env.deleteAccounts.invoke(listOf("a")).ok()
            testScheduler.advanceTimeBy(5_000L)
            testScheduler.runCurrent()
            awaitGate(env)
            assertThat(env.undoManager.current.value).isNull()
            assertThat(env.engine.purgeCalls).containsExactly("muse_a")
            assertThat(env.engine.knownProfiles).doesNotContain("muse_a")
            assertThat(env.db.purgeDao().getByProfile("muse_a")).isNull()
            assertThat(env.undoManager.undo(offerA.id).err()).isEqualTo(AppError.NotFound)

            val offerB = env.deleteAccounts.invoke(listOf("b")).ok()
            testScheduler.advanceTimeBy(5_000L)
            testScheduler.runCurrent()
            awaitGate(env)
            assertThat(env.undoManager.current.value).isNull()
            assertThat(env.engine.purgeCalls).containsExactly("muse_a") // engine never called for instantiated profile
            assertThat(env.db.purgeDao().getByProfile("muse_b")).isNotNull()
            assertThat(env.undoManager.undo(offerB.id).err()).isEqualTo(AppError.NotFound)
        } finally { env.close() }
    }

    @Test
    fun `T-UND-03 undo at 4999 ms succeeds and at 5000 ms is rejected and finalized`() = runTest {
        val env = newEnv(undoScope = this, undoWindowMs = 5_000L)
        try {
            env.seedAccount("a", name = "A", order = 0)
            env.seedAccount("b", name = "B", order = 1)
            val offerA = env.deleteAccounts.invoke(listOf("a")).ok()
            testScheduler.advanceTimeBy(4_999L)
            testScheduler.runCurrent()
            assertThat(env.undoManager.current.value).isEqualTo(offerA)
            env.undoManager.undo(offerA.id).ok()
            assertThat(env.db.accountDao().getById("a")).isNotNull()
            assertThat(env.engine.purgeCalls).isEmpty()

            val offerB = env.deleteAccounts.invoke(listOf("b")).ok()
            testScheduler.advanceTimeBy(5_000L)
            testScheduler.runCurrent()
            awaitGate(env)
            assertThat(env.undoManager.current.value).isNull()
            assertThat(env.undoManager.undo(offerB.id).err()).isEqualTo(AppError.NotFound)
            assertThat(env.engine.purgeCalls).containsExactly("muse_b")
            assertThat(env.db.accountDao().getById("b")).isNull()
            assertThat(env.db.purgeDao().getAll()).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-UND-04 undo twice second call fails and no double restore`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 0)
            env.seedPermission("p1", "a", action = "A")
            val offer = env.deleteAccounts.invoke(listOf("a")).ok()
            env.undoManager.undo(offer.id).ok()
            assertThat(env.undoManager.undo(offer.id).err()).isEqualTo(AppError.NotFound)
            assertThat(env.db.accountDao().getAll()).hasSize(1)
            assertThat(env.db.permissionDao().getByAccount("a")).hasSize(1)
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            assertThat(env.engine.purgeCalls).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-UND-05 undo delete when name was taken rolls back and finalizes offer`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Studio", order = 0)
            env.seedPermission("p1", "a", action = "A")
            val offer = env.deleteAccounts.invoke(listOf("a")).ok()
            // Another object takes the name before Undo.
            env.seedAccount("squatter", name = "  studio ", order = 1)
            val res = env.undoManager.undo(offer.id)
            assertThat(res.err()).isEqualTo(AppError.Conflict(ConflictReason.NAME_TAKEN))
            assertThat(env.db.accountDao().getById("a")).isNull()
            assertThat(env.db.accountDao().getAll().map { it.id }).containsExactly("squatter")
            assertThat(env.db.permissionDao().getByAccount("a")).isEmpty() // cascade + rollback: not left half-restored
            assertThat(env.undoManager.current.value).isNull()
            // Offer was finalized → purge ran.
            assertThat(env.engine.purgeCalls).containsExactly("muse_a")
            assertThat(env.db.purgeDao().getAll()).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-UND-06 undo delete still succeeds when pending purge row is already gone`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Studio", order = 0)
            val offer = env.deleteAccounts.invoke(listOf("a")).ok()
            env.db.purgeDao().deleteByProfile("muse_a")
            env.undoManager.undo(offer.id).ok()
            assertThat(env.db.accountDao().getById("a")).isNotNull()
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            assertThat(env.engine.purgeCalls).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-UND-07 new offer finalizes previous delete and undo only restores the new pin`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 0)
            env.seedAccount("b", name = "B", order = 1)
            val deleteOffer = env.deleteAccounts.invoke(listOf("a")).ok()
            assertThat(env.engine.purgeCalls).isEmpty()
            val pinOffer = env.togglePin.invoke(listOf("b")).ok()
            assertThat(pinOffer.command.label).isEqualTo("RestorePin")
            assertThat(env.undoManager.current.value).isEqualTo(pinOffer)
            // Previous delete was finalized → purge ran.
            assertThat(env.engine.purgeCalls).containsExactly("muse_a")
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            assertThat(env.db.accountDao().getById("a")).isNull()
            env.undoManager.undo(pinOffer.id).ok()
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("a")).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-UND-08 dismiss clears the offer and finalizes exactly once`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 0)
            val offer = env.deleteAccounts.invoke(listOf("a")).ok()
            env.undoManager.dismiss()
            assertThat(env.undoManager.current.value).isNull()
            assertThat(env.engine.purgeCalls).containsExactly("muse_a")
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            env.undoManager.dismiss()
            assertThat(env.engine.purgeCalls).hasSize(1)
            assertThat(env.undoManager.undo(offer.id).err()).isEqualTo(AppError.NotFound)
        } finally { env.close() }
    }

    @Test
    fun `T-UND-09 stale offer id is ignored and current offer unaffected`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 0)
            env.seedAccount("b", name = "B", order = 1)
            val deleteOffer = env.deleteAccounts.invoke(listOf("a")).ok()
            val pinOffer = env.togglePin.invoke(listOf("b")).ok()
            assertThat(env.undoManager.undo(deleteOffer.id).err()).isEqualTo(AppError.NotFound)
            assertThat(env.undoManager.current.value).isEqualTo(pinOffer)
            assertThat(env.db.accountDao().getById("a")).isNull() // not restored by the stale undo
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isNotNull()
            // Current offer still works.
            env.undoManager.undo(pinOffer.id).ok()
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-UND-10 during active window engine purge is never called`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 0)
            env.deleteAccounts.invoke(listOf("a")).ok()
            // Multiple unrelated reads/writes during the window must not trigger purge.
            env.observeHome.invoke(Lang.ID, "").first()
            env.seedAccount("b", name = "B", order = 1)
            env.updateAccount.invoke("b", name = "B2").ok()
            assertThat(env.engine.purgeCalls).isEmpty()
            assertThat(env.db.purgeDao().getByProfile("muse_a")).isNotNull()
            assertThat(env.undoManager.current.value).isNotNull()
        } finally { env.close() }
    }

    @Test
    fun `undo delete-group rolls back when group name is taken again`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("m", name = "M", order = 0)
            env.seedMember("m", "g", 0)
            val offer = env.deleteGroup.invoke("g").ok()
            env.seedGroup("g2", name = "tim", order = 5)
            assertThat(env.undoManager.undo(offer.id).err()).isEqualTo(AppError.Conflict(ConflictReason.NAME_TAKEN))
            assertThat(env.db.groupDao().getById("g")).isNull()
            assertThat(env.db.groupMemberDao().getByAccount("m")).isNull()
            assertThat(env.undoManager.current.value).isNull()
        } finally { env.close() }
    }
}
