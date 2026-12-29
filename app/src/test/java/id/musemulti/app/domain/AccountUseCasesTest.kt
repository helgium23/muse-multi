package id.musemulti.app.domain

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Lang
import id.musemulti.app.core.ToastKey
import id.musemulti.app.core.UiText
import id.musemulti.app.core.ValidationCode
import id.musemulti.app.core.errorOrNull
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.testutil.L1Env
import id.musemulti.app.testutil.draft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** L1 - account & login use cases on real Room + DataStore (T-ACC-01..29). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AccountUseCasesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun newEnv(): L1Env =
        L1Env(context, File(tmp.newFolder(), "muse_prefs.preferences_pb"))

    private suspend fun L1Env.takenNames(): Set<String> {
        val out = mutableSetOf<String>()
        db.accountDao().getAll().forEach { out += id.musemulti.app.core.AccountValidator.nameKey(it.name) }
        db.groupDao().getAll().forEach { out += it.nameKey }
        return out
    }

    private fun <T> AppResult<T>.ok(): T {
        assertThat(this).isInstanceOf(AppResult.Success::class.java)
        return (this as AppResult.Success).value
    }

    private fun AppResult<*>.err(): AppError {
        assertThat(this).isInstanceOf(AppResult.Failure::class.java)
        return (this as AppResult.Failure).error
    }

    private suspend fun L1Env.completeNew(name: String = "Studio", target: LoginTarget = LoginTarget.Home, identity: AccountIdentity? = null): Pair<LoginTicket, CompleteResult> {
        val ticket = beginNewAccount.invoke(draft(name), target).ok()
        val result = completeLogin.invoke(ticket.accountId, identity).ok()
        return ticket to result
    }

    // ------------------------------------------------------------------ T-ACC-01..05
    @Test
    fun `T-ACC-01 BeginNewAccount Home inserts pending row and ticket without touching engine`() = runTest {
        val env = newEnv()
        try {
            val existing = env.seedAccount("old", name = "Lama", order = 3)
            env.clock.now = 1_000L
            val t = env.beginNewAccount.invoke(draft("  Studio ", label = " kerja@email.com ", avatarKey = "teal"), LoginTarget.Home).ok()
            assertThat(t.accountId).isEqualTo("id-1")
            assertThat(t.profileName).isEqualTo("muse_id-1")
            assertThat(t.mode).isEqualTo(LoginMode.NEW_PROFILE)
            assertThat(t.target).isEqualTo(LoginTarget.Home)
            assertThat(t.placeholderName).isNull()
            assertThat(t.startedAt).isEqualTo(1_000L)
            val row = env.db.accountDao().getById("id-1")!!
            assertThat(row.name).isEqualTo("Studio")
            assertThat(row.label).isEqualTo("kerja@email.com")
            assertThat(row.avatarKey).isEqualTo("teal")
            assertThat(row.sessionState).isEqualTo(SessionStates.PENDING_LOGIN)
            assertThat(row.profileName).isEqualTo("muse_id-1")
            assertThat(row.orderIndex).isEqualTo(2) // minOrder(3) - 1
            assertThat(row.pinIndex).isNull()
            assertThat(row.isNew).isFalse()
            assertThat(row.createdAt).isEqualTo(1_000L)
            assertThat(row.updatedAt).isEqualTo(1_000L)
            assertThat(row.tokens).isNull()
            assertThat(row.unreadCount).isEqualTo(0)
            assertThat(env.registry.get("id-1")).isEqualTo(t)
            assertThat(env.engine.ensureCalls).isEmpty()
            assertThat(env.engine.purgeCalls).isEmpty()
            assertThat(existing.orderIndex).isEqualTo(3)
            // First account on an empty DB gets orderIndex = -1.
            val env2 = newEnv()
            try {
                val t2 = env2.beginQuickLogin.invoke().ok()
                assertThat(env2.db.accountDao().getById(t2.accountId)!!.orderIndex).isEqualTo(-1)
            } finally { env2.close() }
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-02 BeginNewAccount invalid or duplicate name fails without row ticket or engine call`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Studio")
            env.seedGroup("g", name = "Tim Riset")
            val cases = listOf(
                draft("   ") to ValidationCode.EMPTY,
                draft("\u202E\u0007") to ValidationCode.EMPTY,
                draft("x".repeat(33)) to ValidationCode.TOO_LONG,
                draft("studio") to ValidationCode.TAKEN,
                draft("STUDIO") to ValidationCode.TAKEN,
                draft("tim riset") to ValidationCode.TAKEN,
                draft("Baru", label = "l".repeat(49)) to ValidationCode.TOO_LONG,
            )
            cases.forEach { (d, code) ->
                val e = env.beginNewAccount.invoke(d, LoginTarget.Home).err()
                assertThat(e).isEqualTo(AppError.Validation(code))
            }
            env.beginNewAccount.invoke(draft("Baru"), LoginTarget.ExistingGroup("missing")).err().let {
                assertThat(it).isEqualTo(AppError.NotFound)
            }
            assertThat(env.db.accountDao().getAll().map { it.id }).containsExactly("a")
            assertThat(env.registry.snapshot()).isEmpty()
            assertThat(env.engine.ensureCalls).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-03 BeginNewAccount ExistingGroup exists or missing`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g1", name = "Tim")
            val t = env.beginNewAccount.invoke(draft("Baru"), LoginTarget.ExistingGroup("g1")).ok()
            assertThat(t.target).isEqualTo(LoginTarget.ExistingGroup("g1"))
            assertThat(env.db.accountDao().getById(t.accountId)).isNotNull()
            assertThat(env.db.groupMemberDao().getByAccount(t.accountId)).isNull()
            assertThat(env.registry.get(t.accountId)).isEqualTo(t)
            val missing = env.beginNewAccount.invoke(draft("Lain"), LoginTarget.ExistingGroup("nope")).err()
            assertThat(missing).isEqualTo(AppError.NotFound)
            assertThat(env.db.accountDao().getAll()).hasSize(1)
            assertThat(env.registry.snapshot().keys).containsExactly(t.accountId)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-04 BeginNewAccount GroupDraft creates row and ticket without membership`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g1", name = "Tim")
            val t = env.beginNewAccount.invoke(draft("Baru"), LoginTarget.GroupDraft).ok()
            assertThat(t.target).isEqualTo(LoginTarget.GroupDraft)
            assertThat(env.db.accountDao().getById(t.accountId)!!.sessionState).isEqualTo(SessionStates.PENDING_LOGIN)
            assertThat(env.db.groupMemberDao().getAll()).isEmpty()
            assertThat(env.registry.get(t.accountId)).isEqualTo(t)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-05 BeginNewAccount rollback on insert error leaves no ticket and never reuses profileName`() = runTest {
        val env = newEnv()
        try {
            // Pre-occupying the profileName that the next generated ID will produce forces the insert to fail.
            env.seedAccount("squatter", name = "Penghuni", order = 0, profileName = "muse_id-1")
            val failed = env.beginNewAccount.invoke(draft("Studio"), LoginTarget.Home)
            assertThat(failed).isInstanceOf(AppResult.Failure::class.java)
            assertThat(failed.err()).isInstanceOf(AppError.Unexpected::class.java)
            assertThat(env.registry.snapshot()).isEmpty()
            assertThat(env.db.accountDao().getAll().map { it.name }).containsExactly("Penghuni")
            assertThat(env.ids.issued).containsExactly("id-1").inOrder()
            // Next attempt gets a fresh ID/profileName and succeeds.
            val ok = env.beginNewAccount.invoke(draft("Studio"), LoginTarget.Home).ok()
            assertThat(ok.accountId).isEqualTo("id-2")
            assertThat(ok.profileName).isEqualTo("muse_id-2")
            assertThat(env.db.accountDao().getById("id-2")!!.profileName).isEqualTo("muse_id-2")
        } finally { env.close() }
    }

    // ------------------------------------------------------------------ T-ACC-06..08 (quick login)
    @Test
    fun `T-ACC-06 BeginQuickLogin first creates Muse with indigo avatar and quick ticket`() = runTest {
        val env = newEnv()
        try {
            env.clock.now = 500L
            val t = env.beginQuickLogin.invoke().ok()
            assertThat(t.mode).isEqualTo(LoginMode.QUICK_LOGIN)
            assertThat(t.target).isEqualTo(LoginTarget.Home)
            assertThat(t.placeholderName).isEqualTo("Muse")
            assertThat(t.startedAt).isEqualTo(500L)
            val row = env.db.accountDao().getById(t.accountId)!!
            assertThat(row.name).isEqualTo("Muse")
            assertThat(row.avatarKey).isEqualTo("indigo")
            assertThat(row.label).isNull()
            assertThat(row.sessionState).isEqualTo(SessionStates.PENDING_LOGIN)
            assertThat(row.orderIndex).isEqualTo(-1)
            assertThat(env.registry.get(t.accountId)).isEqualTo(t)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-07 BeginQuickLogin skips taken Muse variants`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Muse")
            env.seedAccount("b", name = "muse 2")
            env.seedGroup("g", name = "Tim")
            val t = env.beginQuickLogin.invoke().ok()
            assertThat(t.placeholderName).isEqualTo("Muse 3")
            assertThat(env.db.accountDao().getById(t.accountId)!!.name).isEqualTo("Muse 3")
            // Names inside groups count as taken too (T-ACC-08).
            env.seedAccount("c", name = "X", order = 0)
            env.db.groupMemberDao().insert(id.musemulti.app.data.db.GroupMemberEntity("c", "g", 0, 0))
            env.seedAccount("d", name = "Muse 4")
            val t2 = env.beginQuickLogin.invoke().ok()
            assertThat(t2.placeholderName).isEqualTo("Muse 5")
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-08 Muse inside a group is still taken for quick login`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("member", name = "Muse", order = 0)
            env.seedMember("member", "g", 0)
            val t = env.beginQuickLogin.invoke().ok()
            assertThat(t.placeholderName).isEqualTo("Muse 2")
        } finally { env.close() }
    }

    // ------------------------------------------------------------------ T-ACC-09..16 (complete login)
    @Test
    fun `T-ACC-09 CompleteLogin Home keeps user name fills label hint activates and offers undo`() = runTest {
        val env = newEnv()
        try {
            val t = env.beginNewAccount.invoke(draft("Studio"), LoginTarget.Home).ok()
            env.clock.advance(1_000)
            val r = env.completeLogin.invoke(
                t.accountId,
                AccountIdentity(detectedName = "Akun Lain", identityHint = "  kerja@email.com  "),
            ).ok()
            assertThat(r.activated).isTrue()
            assertThat(r.noChange).isFalse()
            assertThat(r.renamedTo).isNull()
            assertThat(r.finalName).isEqualTo("Studio")
            assertThat(r.displayName).isEqualTo("Studio")
            assertThat(r.placedInGroupId).isNull()
            assertThat(r.groupMissing).isFalse()
            assertThat(r.undoOffered).isEqualTo(UndoKind.REMOVE_NEW_ACCOUNT)
            assertThat(r.undoOffer).isNotNull()
            assertThat(r.undoOffer!!.message).isEqualTo(UiText.Template(ToastKey.ACCOUNT_ADDED, listOf("Studio")))
            val row = env.db.accountDao().getById(t.accountId)!!
            assertThat(row.name).isEqualTo("Studio")
            assertThat(row.label).isEqualTo("kerja@email.com")
            assertThat(row.sessionState).isEqualTo(SessionStates.ACTIVE)
            assertThat(row.isNew).isTrue()
            assertThat(row.updatedAt).isEqualTo(env.clock.now)
            assertThat(env.registry.get(t.accountId)).isNull()
            // Undo removes the account and purges the (never instantiated) profile immediately.
            env.undoManager.undo(r.undoOffer!!.id).ok()
            assertThat(env.db.accountDao().getById(t.accountId)).isNull()
            assertThat(env.engine.purgeCalls).containsExactly("muse_id-1")
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            // Existing label is never overwritten by identityHint.
            val env2 = newEnv()
            try {
                val t2 = env2.beginNewAccount.invoke(draft("Bisnis", label = "label lama"), LoginTarget.Home).ok()
                val r2 = env2.completeLogin.invoke(t2.accountId, AccountIdentity(identityHint = "baru@email.com")).ok()
                assertThat(env2.db.accountDao().getById(t2.accountId)!!.label).isEqualTo("label lama")
                assertThat(r2.undoOffer).isNotNull()
            } finally { env2.close() }
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-10 CompleteLogin QuickLogin renames from detected name uniquely`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("existing", name = "Akun Kerja", order = 0)
            val t = env.beginQuickLogin.invoke().ok()
            val r = env.completeLogin.invoke(t.accountId, AccountIdentity(detectedName = "Akun Kerja")).ok()
            val row = env.db.accountDao().getById(t.accountId)!!
            assertThat(r.renamedTo).isEqualTo("Akun Kerja 2")
            assertThat(row.name).isEqualTo("Akun Kerja 2")
            assertThat(row.sessionState).isEqualTo(SessionStates.ACTIVE)
            assertThat(row.isNew).isTrue()
            assertThat(r.undoOffered).isEqualTo(UndoKind.REMOVE_NEW_ACCOUNT)

            // Clean renamed result.
            val t2 = env.beginQuickLogin.invoke().ok()
            val r2 = env.completeLogin.invoke(t2.accountId, AccountIdentity(detectedName = "  Akun   Pribadi ")).ok()
            assertThat(r2.renamedTo).isEqualTo("Akun Pribadi")
            assertThat(env.db.accountDao().getById(t2.accountId)!!.name).isEqualTo("Akun Pribadi")

            // Both earlier quick-login rows were renamed, so the placeholder "Muse" is free again.
            val t3 = env.beginQuickLogin.invoke().ok()
            assertThat(t3.placeholderName).isEqualTo("Muse")
            // Blank / invalid detected name stays on the placeholder.
            val r3 = env.completeLogin.invoke(t3.accountId, AccountIdentity(detectedName = "   \u0007 ")).ok()
            assertThat(r3.renamedTo).isNull()
            assertThat(env.db.accountDao().getById(t3.accountId)!!.name).isEqualTo("Muse")

            // Next quick login skips the now-occupied "Muse" and uses "Muse 2".
            val t4 = env.beginQuickLogin.invoke().ok()
            assertThat(t4.placeholderName).isEqualTo("Muse 2")
            // Detected name equal to placeholder (case-insensitive) => no rename.
            val r4 = env.completeLogin.invoke(t4.accountId, AccountIdentity(detectedName = "  muse 2 ")).ok()
            assertThat(r4.renamedTo).isNull()
            assertThat(env.db.accountDao().getById(t4.accountId)!!.name).isEqualTo("Muse 2")
            // No identity at all is fine: stays "Muse 3".
            val t5 = env.beginQuickLogin.invoke().ok()
            assertThat(t5.placeholderName).isEqualTo("Muse 3")
            val r5 = env.completeLogin.invoke(t5.accountId, null).ok()
            assertThat(r5.renamedTo).isNull()
            assertThat(env.db.accountDao().getById(t5.accountId)!!.name).isEqualTo("Muse 3")
            assertThat(env.db.accountDao().getById(t5.accountId)!!.sessionState).isEqualTo(SessionStates.ACTIVE)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-11 CompleteLogin on already active account is a no-op`() = runTest {
        val env = newEnv()
        try {
            env.clock.now = 10_000L
            env.seedAccount("a", name = "Studio", state = SessionStates.ACTIVE, isNew = false, label = "lbl")
            env.clock.now = 20_000L
            val r = env.completeLogin.invoke("a", AccountIdentity(detectedName = "Ganti", identityHint = "hint")).ok()
            assertThat(r.activated).isFalse()
            assertThat(r.noChange).isTrue()
            assertThat(r.undoOffered).isNull()
            assertThat(r.undoOffer).isNull()
            val row = env.db.accountDao().getById("a")!!
            assertThat(row.name).isEqualTo("Studio")
            assertThat(row.label).isEqualTo("lbl")
            assertThat(row.updatedAt).isEqualTo(10_000L)
            assertThat(row.isNew).isFalse()
            assertThat(env.undoManager.current.value).isNull()
            assertThat(env.completeLogin.invoke("missing").err()).isEqualTo(AppError.NotFound)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-12 CompleteLogin into ExistingGroup places member last clears pin and offers group undo`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim Studio")
            env.seedAccount("m1", name = "Satu", order = 1)
            env.seedAccount("m2", name = "Dua", order = 2)
            env.seedMember("m1", "g", 0)
            env.seedMember("m2", "g", 1)
            val t = env.beginNewAccount.invoke(draft("Bisnis"), LoginTarget.ExistingGroup("g")).ok()
            // Programmatically pin the pending row to verify pin gets cleared on placement.
            env.db.accountDao().upsert(env.db.accountDao().getById(t.accountId)!!.copy(pinIndex = 2))
            env.clock.now = 5_000L
            val r = env.completeLogin.invoke(t.accountId).ok()
            assertThat(r.placedInGroupId).isEqualTo("g")
            assertThat(r.groupMissing).isFalse()
            assertThat(r.undoOffered).isEqualTo(UndoKind.REMOVE_NEW_GROUP_MEMBER)
            assertThat(r.undoOffer!!.message).isEqualTo(UiText.Template(ToastKey.ACCOUNT_ADDED_TO_GROUP, listOf("Bisnis", "Tim Studio")))
            val m = env.db.groupMemberDao().getByAccount(t.accountId)!!
            assertThat(m.groupId).isEqualTo("g")
            assertThat(m.position).isEqualTo(2)
            val row = env.db.accountDao().getById(t.accountId)!!
            assertThat(row.sessionState).isEqualTo(SessionStates.ACTIVE)
            assertThat(row.pinIndex).isNull()
            assertThat(row.isNew).isTrue()
            assertThat(row.orderIndex).isEqualTo(0) // minOrder(1) - 1, unchanged by placement
            // Undo removes membership and restores pin/order.
            env.undoManager.undo(r.undoOffer!!.id).ok()
            assertThat(env.db.groupMemberDao().getByAccount(t.accountId)).isNull()
            val after = env.db.accountDao().getById(t.accountId)!!
            assertThat(after.pinIndex).isEqualTo(2)
            assertThat(after.orderIndex).isEqualTo(0)
            assertThat(after.sessionState).isEqualTo(SessionStates.ACTIVE)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-13 CompleteLogin into deleted group falls back to Home with groupMissing`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            val t = env.beginNewAccount.invoke(draft("Bisnis"), LoginTarget.ExistingGroup("g")).ok()
            env.db.groupDao().deleteById("g")
            val r = env.completeLogin.invoke(t.accountId).ok()
            assertThat(r.activated).isTrue()
            assertThat(r.placedInGroupId).isNull()
            assertThat(r.groupMissing).isTrue()
            assertThat(r.undoOffered).isEqualTo(UndoKind.REMOVE_NEW_ACCOUNT)
            assertThat(r.undoOffer!!.message).isEqualTo(UiText.Template(ToastKey.ACCOUNT_ADDED, listOf("Bisnis")))
            assertThat(env.db.groupMemberDao().getByAccount(t.accountId)).isNull()
            assertThat(env.db.accountDao().getById(t.accountId)!!.sessionState).isEqualTo(SessionStates.ACTIVE)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-14 CompleteLogin for GroupDraft activates without membership or undo`() = runTest {
        val env = newEnv()
        try {
            val t = env.beginNewAccount.invoke(draft("Bisnis"), LoginTarget.GroupDraft).ok()
            val r = env.completeLogin.invoke(t.accountId).ok()
            assertThat(r.activated).isTrue()
            assertThat(r.placedInGroupId).isNull()
            assertThat(r.undoOffered).isNull()
            assertThat(r.undoOffer).isNull()
            val row = env.db.accountDao().getById(t.accountId)!!
            assertThat(row.sessionState).isEqualTo(SessionStates.ACTIVE)
            assertThat(row.isNew).isTrue()
            assertThat(env.db.groupMemberDao().getByAccount(t.accountId)).isNull()
            assertThat(env.undoManager.current.value).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-15 CompleteLogin for relogin restores active without touching name membership pin or undo`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("m", name = "Studio", label = "lama", order = 4, pin = null, state = SessionStates.NEEDS_LOGIN, isNew = false)
            env.seedMember("m", "g", 0)
            env.db.accountDao().upsert(env.db.accountDao().getById("m")!!.copy(name = "Studio", pinIndex = 1, orderIndex = 4))
            env.clock.now = 99_000L
            val r = env.completeLogin.invoke("m", AccountIdentity(detectedName = "Nama Baru", identityHint = "hint@x.com")).ok()
            assertThat(r.activated).isTrue()
            assertThat(r.renamedTo).isNull()
            assertThat(r.undoOffered).isNull()
            assertThat(r.undoOffer).isNull()
            assertThat(r.placedInGroupId).isNull()
            val row = env.db.accountDao().getById("m")!!
            assertThat(row.sessionState).isEqualTo(SessionStates.ACTIVE)
            assertThat(row.name).isEqualTo("Studio")
            assertThat(row.label).isEqualTo("lama")
            assertThat(row.pinIndex).isEqualTo(1)
            assertThat(row.orderIndex).isEqualTo(4)
            assertThat(row.isNew).isFalse()
            assertThat(row.updatedAt).isEqualTo(99_000L)
            assertThat(env.db.groupMemberDao().getByAccount("m")!!.groupId).isEqualTo("g")
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-16 concurrent CompleteLogin calls produce one membership and one undo offer`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            val t = env.beginNewAccount.invoke(draft("Bisnis"), LoginTarget.ExistingGroup("g")).ok()
            val results = listOf(
                async { env.completeLogin.invoke(t.accountId) },
                async { env.completeLogin.invoke(t.accountId) },
            ).awaitAll()
            val oks = results.map { it.ok() }
            assertThat(oks.count { it.activated }).isEqualTo(1)
            assertThat(oks.count { it.noChange }).isEqualTo(1)
            assertThat(oks.count { it.undoOffer != null }).isEqualTo(1)
            assertThat(env.db.groupMemberDao().getByGroup("g")).hasSize(1)
            // A third call after both is also a no-op.
            val third = env.completeLogin.invoke(t.accountId).ok()
            assertThat(third.noChange).isTrue()
        } finally { env.close() }
    }

    // ------------------------------------------------------------------ T-ACC-17..21
    @Test
    fun `T-ACC-17 AbandonLogin pending becomes needs login others unchanged or not found`() = runTest {
        val env = newEnv()
        try {
            val t = env.beginNewAccount.invoke(draft("Studio"), LoginTarget.Home).ok()
            env.db.accountDao().upsert(env.db.accountDao().getById(t.accountId)!!.copy(isNew = true))
            env.clock.now = 7_000L
            env.abandonLogin.invoke(t.accountId).ok()
            val row = env.db.accountDao().getById(t.accountId)!!
            assertThat(row.sessionState).isEqualTo(SessionStates.NEEDS_LOGIN)
            assertThat(row.isNew).isFalse()
            assertThat(row.updatedAt).isEqualTo(7_000L)
            assertThat(env.registry.get(t.accountId)).isNull()
            assertThat(env.db.accountDao().getAll()).hasSize(1)

            env.seedAccount("active", name = "Aktif", state = SessionStates.ACTIVE, order = 5)
            env.clock.now = 8_000L
            env.abandonLogin.invoke("active").ok()
            val active = env.db.accountDao().getById("active")!!
            assertThat(active.sessionState).isEqualTo(SessionStates.ACTIVE)
            assertThat(active.updatedAt).isEqualTo(8_000L.minus(1_000)) // seed time = 7_000L
            assertThat(env.abandonLogin.invoke("ghost").err()).isEqualTo(AppError.NotFound)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-18 CancelNewAccount removes pending row ticket and purges uninstantiated profile`() = runTest {
        val env = newEnv()
        try {
            val t = env.beginNewAccount.invoke(draft("Studio"), LoginTarget.Home).ok()
            val res = env.cancelNewAccount.invoke(t.accountId).ok()
            assertThat(res).isTrue()
            assertThat(env.db.accountDao().getById(t.accountId)).isNull()
            assertThat(env.registry.get(t.accountId)).isNull()
            assertThat(env.engine.purgeCalls).containsExactly(t.profileName)
            assertThat(env.db.purgeDao().getAll()).isEmpty()
            // Second call is a harmless false.
            assertThat(env.cancelNewAccount.invoke(t.accountId).ok()).isFalse()
            // A never existing id also returns false without touching the engine.
            assertThat(env.cancelNewAccount.invoke("ghost").ok()).isFalse()
            assertThat(env.engine.purgeCalls).hasSize(1)
            assertThat(env.engine.ensureCalls).isEmpty()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-19 CancelNewAccount with instantiated profile keeps pending purge and active account unchanged`() = runTest {
        val env = newEnv()
        try {
            val t = env.beginNewAccount.invoke(draft("Studio"), LoginTarget.Home).ok()
            env.tracker.markInstantiated(t.profileName)
            env.engine.knownProfiles += t.profileName
            val res = env.cancelNewAccount.invoke(t.accountId).ok()
            assertThat(res).isTrue()
            assertThat(env.db.accountDao().getById(t.accountId)).isNull()
            val purge = env.db.purgeDao().getByProfile(t.profileName)!!
            assertThat(purge.accountId).isEqualTo(t.accountId)
            assertThat(purge.purgeAfter).isEqualTo(env.clock.now)
            assertThat(env.engine.purgeCalls).isEmpty() // never called for instantiated profile

            val active = env.seedAccount("act", name = "Aktif", state = SessionStates.ACTIVE, order = 0)
            env.registry.put(LoginTicket("act", active.profileName, LoginMode.NEW_PROFILE, LoginTarget.Home, null, 1L))
            val r = env.cancelNewAccount.invoke("act").ok()
            assertThat(r).isFalse()
            assertThat(env.db.accountDao().getById("act")).isNotNull()
            assertThat(env.db.purgeDao().getByProfile(active.profileName)).isNull()
            assertThat(env.registry.get("act")).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-20 OpenSession returns session request and clears isNew without changing state`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "Studio", state = SessionStates.NEEDS_LOGIN, isNew = true, order = 0)
            env.clock.now = 42_000L
            val req = env.openSession.invoke("a").ok()
            assertThat(req.accountId).isEqualTo("a")
            assertThat(req.profileName).isEqualTo("muse_a")
            assertThat(req.startUrl).isEqualTo("https://muse.ai/")
            assertThat(req.sessionState).isEqualTo(SessionState.NEEDS_LOGIN)
            val row = env.db.accountDao().getById("a")!!
            assertThat(row.lastOpenedAt).isEqualTo(42_000L)
            assertThat(row.isNew).isFalse()
            assertThat(row.sessionState).isEqualTo(SessionStates.NEEDS_LOGIN)
            assertThat(env.openSession.invoke("missing").err()).isEqualTo(AppError.NotFound)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-21 UpdateAccount validates name excludes self updates label and avatar leaving session intact`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim")
            env.seedAccount("a", name = "Studio", label = "awal", state = SessionStates.ACTIVE, order = 0, tokens = 480, unread = 2)
            env.seedAccount("b", name = "Bisnis", order = 1)
            env.seedMember("a", "g", 0)
            env.clock.now = 11_000L
            // Own name with different capitalization is allowed.
            val renamed = env.updateAccount.invoke("a", name = "  STUDIO ").ok()
            assertThat(renamed.name).isEqualTo("STUDIO")
            assertThat(renamed.updatedAt).isEqualTo(11_000L)
            // Rename to another existing name => TAKEN.
            assertThat(env.updateAccount.invoke("a", name = "bisnis").err()).isEqualTo(AppError.Validation(ValidationCode.TAKEN))
            assertThat(env.updateAccount.invoke("a", name = "   ").err()).isEqualTo(AppError.Validation(ValidationCode.EMPTY))
            assertThat(env.updateAccount.invoke("a", name = "x".repeat(33)).err()).isEqualTo(AppError.Validation(ValidationCode.TOO_LONG))
            // Label + avatar.
            val l1 = env.updateAccount.invoke("a", label = " kerja@email.com ").ok()
            assertThat(l1.label).isEqualTo("kerja@email.com")
            val l2 = env.updateAccount.invoke("a", label = "  ").ok()
            assertThat(l2.label).isNull()
            val l3 = env.updateAccount.invoke("a", label = "l".repeat(49)).err()
            assertThat(l3).isEqualTo(AppError.Validation(ValidationCode.TOO_LONG))
            val av = env.updateAccount.invoke("a", avatarKey = "teal").ok()
            assertThat(av.avatarKey).isEqualTo("teal")
            val avBad = env.updateAccount.invoke("a", avatarKey = "rainbow").ok()
            assertThat(avBad.avatarKey).isEqualTo("indigo")
            // Session and membership untouched.
            val row = env.db.accountDao().getById("a")!!
            assertThat(row.profileName).isEqualTo("muse_a")
            assertThat(row.sessionState).isEqualTo(SessionStates.ACTIVE)
            assertThat(row.tokens).isEqualTo(480)
            assertThat(row.unreadCount).isEqualTo(2)
            assertThat(row.label).isNull()
            assertThat(row.name).isEqualTo("STUDIO")
            assertThat(env.db.groupMemberDao().getByAccount("a")!!.groupId).isEqualTo("g")
            assertThat(env.updateAccount.invoke("ghost", name = "X").err()).isEqualTo(AppError.NotFound)
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-21b manual rename locks name and quick login completion keeps it`() = runTest {
        val env = newEnv()
        try {
            val t = env.beginQuickLogin.invoke().ok()
            val initial = env.db.accountDao().getById(t.accountId)!!
            assertThat(initial.name).isEqualTo("Muse")
            assertThat(initial.nameLocked).isFalse()
            // Label-only and identical-name edits do not lock the name.
            assertThat(env.updateAccount.invoke(t.accountId, label = "catatan").ok().nameLocked).isFalse()
            assertThat(env.updateAccount.invoke(t.accountId, name = "Muse").ok().nameLocked).isFalse()
            // A real rename locks it; later label edits and same-name saves keep it locked.
            val renamed = env.updateAccount.invoke(t.accountId, name = "  Kerja  ").ok()
            assertThat(renamed.name).isEqualTo("Kerja")
            assertThat(renamed.nameLocked).isTrue()
            assertThat(env.updateAccount.invoke(t.accountId, label = "baru").ok().nameLocked).isTrue()
            assertThat(env.updateAccount.invoke(t.accountId, name = "Kerja").ok().nameLocked).isTrue()
            // Completing quick login must not overwrite the manual name with detected identity.
            val r = env.completeLogin.invoke(t.accountId, AccountIdentity(detectedName = "Nama Terdeteksi")).ok()
            assertThat(r.activated).isTrue()
            assertThat(r.renamedTo).isNull()
            assertThat(r.finalName).isEqualTo("Kerja")
            val row = env.db.accountDao().getById(t.accountId)!!
            assertThat(row.name).isEqualTo("Kerja")
            assertThat(row.nameLocked).isTrue()
            assertThat(row.label).isEqualTo("baru")
            // Quick login without a manual rename still adopts the detected name.
            val t2 = env.beginQuickLogin.invoke().ok()
            val r2 = env.completeLogin.invoke(t2.accountId, AccountIdentity(detectedName = "Akun Lain")).ok()
            assertThat(r2.renamedTo).isEqualTo("Akun Lain")
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-28 CompleteLogin sanitizes detected name and identity hint`() = runTest {
        val env = newEnv()
        try {
            // Detected name with bidi, controls, newline and 40 code points.
            val t = env.beginQuickLogin.invoke().ok()
            val r = env.completeLogin.invoke(
                t.accountId,
                AccountIdentity(
                    detectedName = "\u202E  Tim\u0007\nRiset " + "Z".repeat(40),
                    identityHint = "\u2066" + "h".repeat(60) + "\n",
                ),
            ).ok()
            val row = env.db.accountDao().getById(t.accountId)!!
            assertThat(row.name).isEqualTo("Tim Riset " + "Z".repeat(22))
            assertThat(id.musemulti.app.core.Texts.codePointLength(row.name)).isEqualTo(32)
            assertThat(row.name).doesNotContain("\u202E")
            assertThat(row.name).doesNotContain("\u0007")
            assertThat(row.name).doesNotContain("\n")
            assertThat(r.renamedTo).isEqualTo(row.name)
            assertThat(row.label).isEqualTo("h".repeat(48))
            assertThat(id.musemulti.app.core.Texts.codePointLength(row.label!!)).isEqualTo(48)
            assertThat(row.label!!).doesNotContain("\u2066")

            // Sanitized detected name that collides gets a suffix within 32 code points.
            val t2 = env.beginQuickLogin.invoke().ok()
            val colliding = env.completeLogin.invoke(t2.accountId, AccountIdentity(detectedName = "\u0001 Tim   Riset " + "Z".repeat(40))).ok()
            val row2 = env.db.accountDao().getById(t2.accountId)!!
            assertThat(colliding.renamedTo).isEqualTo("Tim Riset " + "Z".repeat(20) + " 2")
            assertThat(id.musemulti.app.core.Texts.codePointLength(row2.name)).isAtMost(32)

            // Empty after sanitizing => placeholder stays, no label.
            val t3 = env.beginQuickLogin.invoke().ok()
            val r3 = env.completeLogin.invoke(t3.accountId, AccountIdentity(detectedName = "\u202E\u0007 ", identityHint = "\n\u2066  ")).ok()
            assertThat(r3.renamedTo).isNull()
            val row3 = env.db.accountDao().getById(t3.accountId)!!
            assertThat(row3.name).isEqualTo("Muse") // placeholders were freed by the renames above
            assertThat(row3.label).isNull()
        } finally { env.close() }
    }

    @Test
    fun `T-ACC-29 second BeginNewAccount with same pending name is rejected as taken`() = runTest {
        val env = newEnv()
        try {
            val first = env.beginNewAccount.invoke(draft("Studio"), LoginTarget.Home).ok()
            val second = env.beginNewAccount.invoke(draft("studio"), LoginTarget.Home)
            assertThat(second.err()).isEqualTo(AppError.Validation(ValidationCode.TAKEN))
            assertThat(env.db.accountDao().getAll()).hasSize(1)
            assertThat(env.registry.snapshot()).containsExactly(first.accountId, first)
            assertThat(env.ids.issued).containsExactly(first.accountId)
            // Different name in the meantime is allowed and gets its own ticket.
            val third = env.beginNewAccount.invoke(draft("Bisnis"), LoginTarget.Home).ok()
            assertThat(env.registry.snapshot().keys).containsExactly(first.accountId, third.accountId)
            assertThat(first).isEqualTo(env.registry.get(first.accountId))
        } finally { env.close() }
    }

}
