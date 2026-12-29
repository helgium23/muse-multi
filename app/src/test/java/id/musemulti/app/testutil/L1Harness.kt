package id.musemulti.app.testutil

import android.content.Context
import androidx.room.Room
import id.musemulti.app.core.Lang
import id.musemulti.app.core.SafeLog
import id.musemulti.app.data.ActionGate
import id.musemulti.app.data.PurgeExecutor
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.data.db.AppDatabase
import id.musemulti.app.data.db.GroupEntity
import id.musemulti.app.data.db.GroupMemberEntity
import id.musemulti.app.data.db.PendingPermissionEntity
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.data.prefs.PreferencesRepository
import id.musemulti.app.domain.LoginSessionRegistry
import id.musemulti.app.domain.ProfileDraft
import id.musemulti.app.domain.undo.UndoManager
import id.musemulti.app.domain.usecase.AbandonLoginUseCase
import id.musemulti.app.domain.usecase.AddMembersToGroupUseCase
import id.musemulti.app.domain.usecase.BeginNewAccountUseCase
import id.musemulti.app.domain.usecase.BeginQuickLoginUseCase
import id.musemulti.app.domain.usecase.CancelNewAccountUseCase
import id.musemulti.app.domain.usecase.CompleteLoginUseCase
import id.musemulti.app.domain.usecase.CreateGroupUseCase
import id.musemulti.app.domain.usecase.DeleteAccountsUseCase
import id.musemulti.app.domain.usecase.DeleteGroupUseCase
import id.musemulti.app.domain.usecase.MoveAccountsToGroupUseCase
import id.musemulti.app.domain.usecase.ObserveChatUseCase
import id.musemulti.app.domain.usecase.ObserveGroupDetailUseCase
import id.musemulti.app.domain.usecase.ObserveHomeUseCase
import id.musemulti.app.domain.usecase.ObservePickCandidatesUseCase
import id.musemulti.app.domain.usecase.OpenSessionUseCase
import id.musemulti.app.domain.usecase.RecordAccountPreviewUseCase
import id.musemulti.app.domain.usecase.RefreshActivityUseCase
import id.musemulti.app.domain.usecase.RefreshUsageUseCase
import id.musemulti.app.domain.usecase.TogglePinForSelectionUseCase
import id.musemulti.app.domain.usecase.UpdateAccountUseCase
import id.musemulti.app.session.InMemoryProfileSessionTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File

/**
 * L1 test harness: real Room (in-memory), real file-backed DataStore, real use cases, fake engine /
 * clock / IDs / network. Uses the production ActionGate + UndoManager + PurgeExecutor wiring.
 */
class L1Env(
    context: Context,
    prefsFile: File,
    /**
     * Scope for [UndoManager]'s TTL timer. Defaults to a real-time scope so virtual-time schedulers
     * in tests that also perform real Room/DataStore I/O never fire the undo timer accidentally.
     * Undo-window tests pass the `runTest` backgroundScope to control time explicitly.
     */
    undoScope: CoroutineScope? = null,
    /** Real-time default is generous so slow first-run Robolectric I/O never expires an offer mid-test. */
    undoWindowMs: Long = 60_000L,
) {
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(context.applicationContext, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val prefs: PreferencesRepository = PreferencesRepository.createForFile(prefsFile, prefsScope)
    val clock = FakeClock()
    val ids = SeqIdGenerator()
    val gate = ActionGate()
    val tracker = InMemoryProfileSessionTracker()
    val engine = FakeProfileEngine(tracker = tracker)
    val log = SafeLog()
    val purgeExecutor = PurgeExecutor(db, engine, tracker, clock, log)
    private val ownUndoScope: CoroutineScope? = if (undoScope == null) CoroutineScope(SupervisorJob() + Dispatchers.Default) else null
    val undoManager = UndoManager(gate, undoScope ?: ownUndoScope!!, undoWindowMs, log)
    val registry = LoginSessionRegistry()

    val beginNewAccount = BeginNewAccountUseCase(db, registry, clock, ids, gate)
    val beginQuickLogin = BeginQuickLoginUseCase(db, registry, clock, ids, gate)
    val completeLogin = CompleteLoginUseCase(db, registry, clock, gate, undoManager, purgeExecutor)
    val cancelNewAccount = CancelNewAccountUseCase(db, registry, clock, purgeExecutor)
    val abandonLogin = AbandonLoginUseCase(db, registry, clock, gate)
    val openSession = OpenSessionUseCase(db, clock, gate)
    val updateAccount = UpdateAccountUseCase(db, clock, gate)
    val observeHome = ObserveHomeUseCase(db, prefs, clock)
    val observeGroupDetail = ObserveGroupDetailUseCase(db, clock)
    val observePickCandidates = ObservePickCandidatesUseCase(db)
    val observeChat = ObserveChatUseCase(db)
    val recordPreview = RecordAccountPreviewUseCase(db, clock, gate)
    val refreshActivity = RefreshActivityUseCase(db, clock, gate)
    val refreshUsage = RefreshUsageUseCase(db, clock, gate)
    val deleteAccounts = DeleteAccountsUseCase(db, clock, gate, undoManager, purgeExecutor)
    val togglePin = TogglePinForSelectionUseCase(db, clock, gate, undoManager)
    val moveAccounts = MoveAccountsToGroupUseCase(db, clock, gate, undoManager)
    val createGroup = CreateGroupUseCase(db, clock, ids, gate, undoManager)
    val addMembers = AddMembersToGroupUseCase(db, clock, gate, undoManager)
    val deleteGroup = DeleteGroupUseCase(db, clock, gate, undoManager)

    fun close() {
        ownUndoScope?.cancel()
        db.close()
        prefsScope.cancel()
    }

    // ------------------------------------------------------------------ seeds
    suspend fun seedAccount(
        id: String,
        name: String = id,
        label: String? = null,
        order: Int = 0,
        pin: Int? = null,
        state: String = SessionStates.ACTIVE,
        tokens: Long? = null,
        unread: Int = 0,
        preview: String? = null,
        previewAt: Long? = null,
        isNew: Boolean = false,
        profileName: String = "muse_$id",
        activityFetchedAt: Long? = null,
        previewFromGateway: Boolean = false,
    ): AccountEntity {
        val a = AccountEntity(
            id = id,
            name = name,
            label = label,
            avatarKey = "indigo",
            profileName = profileName,
            sessionState = state,
            tokens = tokens,
            unreadCount = unread,
            isNew = isNew,
            previewText = preview,
            previewAt = previewAt,
            activityFetchedAt = activityFetchedAt,
            lastOpenedAt = null,
            createdAt = clock.now(),
            updatedAt = clock.now(),
            orderIndex = order,
            pinIndex = pin,
            previewFromGateway = previewFromGateway,
        )
        db.accountDao().insert(a)
        return a
    }

    suspend fun seedGroup(id: String, name: String, order: Int = 0): GroupEntity {
        val g = GroupEntity(
            id = id,
            name = name,
            nameKey = name.lowercase(),
            createdAt = clock.now(),
            updatedAt = clock.now(),
            orderIndex = order,
        )
        db.groupDao().insert(g)
        return g
    }

    suspend fun seedMember(accountId: String, groupId: String, position: Int = 0) {
        db.groupMemberDao().insert(GroupMemberEntity(accountId, groupId, position, clock.now()))
    }

    suspend fun seedPermission(
        id: String,
        accountId: String,
        action: String = "Kirim email",
        summary: String? = null,
        requestedAt: Long = clock.now(),
    ): PendingPermissionEntity {
        val p = PendingPermissionEntity(
            id = id,
            accountId = accountId,
            action = action,
            summary = summary,
            recipient = null,
            subject = null,
            bodyPreview = null,
            requestedAt = requestedAt,
        )
        db.permissionDao().insert(p)
        return p
    }
}

fun draft(name: String, label: String? = null, avatarKey: String = "indigo") =
    ProfileDraft(name = name, label = label, avatarKey = avatarKey)

fun Lang.other(): Lang = if (this == Lang.ID) Lang.EN else Lang.ID
