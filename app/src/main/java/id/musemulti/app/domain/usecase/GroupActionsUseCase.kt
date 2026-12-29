package id.musemulti.app.domain.usecase

import id.musemulti.app.core.AccountValidator
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Clock
import id.musemulti.app.core.ConflictReason
import id.musemulti.app.core.GroupNameValidator
import id.musemulti.app.core.IdGenerator
import id.musemulti.app.core.NameValidation
import id.musemulti.app.core.RollbackException
import id.musemulti.app.core.ToastKey
import id.musemulti.app.core.UiText
import id.musemulti.app.core.ValidationCode
import id.musemulti.app.core.fail
import id.musemulti.app.data.ActionGate
import id.musemulti.app.data.PurgeExecutor
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.data.db.AccountSnapshot
import id.musemulti.app.data.db.AppDatabase
import id.musemulti.app.data.db.GroupEntity
import id.musemulti.app.data.db.GroupMemberEntity
import id.musemulti.app.data.db.PendingPurgeEntity
import id.musemulti.app.domain.LoginSessionRegistry
import id.musemulti.app.domain.undo.UndoCommand
import id.musemulti.app.domain.undo.UndoManager
import id.musemulti.app.domain.undo.UndoOffer
import java.util.Locale

private fun AccountEntity.homeSortKey(): Pair<Int, Int> =
    if (pinIndex != null) 0 to (pinIndex ?: Int.MAX_VALUE) else 1 to orderIndex

private fun homeSorted(accounts: List<AccountEntity>): List<AccountEntity> =
    accounts.sortedWith(compareBy<AccountEntity> { it.homeSortKey().first }.thenBy { it.homeSortKey().second }.thenBy { it.id })

class DeleteAccountsUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val gate: ActionGate,
    private val undoManager: UndoManager,
    private val purgeExecutor: PurgeExecutor,
) {
    suspend fun invoke(ids: Collection<String>): AppResult<UndoOffer> {
        val unique = ids.distinct()
        if (unique.isEmpty()) return fail(ValidationCode.EMPTY_SELECTION)
        val now = clock.now()
        val tx = gate.withGate {
            runTx(db) {
                val accounts = unique.map { db.accountDao().getById(it) ?: throw RollbackException(AppError.NotFound) }
                val snapshots = accounts.map { a ->
                    AccountSnapshot(
                        account = a,
                        membership = db.groupMemberDao().getByAccount(a.id),
                        permissions = db.permissionDao().getByAccount(a.id),
                    )
                }
                db.accountDao().deleteByIds(unique)
                for (a in accounts) {
                    db.purgeDao().upsert(
                        PendingPurgeEntity(
                            profileName = a.profileName,
                            accountId = a.id,
                            purgeAfter = now + PurgeExecutor.UNDO_WINDOW_MS,
                            createdAt = now,
                        ),
                    )
                }
                snapshots
            }
        }
        val snapshots = when (tx) {
            is AppResult.Success -> tx.value
            is AppResult.Failure -> return tx
        }
        val command = UndoCommand(
            label = "RestoreAccounts",
            undoAction = { restore(snapshots) },
            finish = { purgeExecutor.runDue(snapshots.map { it.account.profileName }) },
        )
        val msg = if (snapshots.size == 1) {
            UiText.Template(ToastKey.ACCOUNT_DELETED, listOf(snapshots[0].account.name))
        } else {
            UiText.Template(ToastKey.ACCOUNTS_DELETED, listOf(snapshots.size.toString()))
        }
        return AppResult.Success(undoManager.offer(command, msg))
    }

    private suspend fun restore(snapshots: List<AccountSnapshot>): AppResult<Unit> = runTx(db) {
        val taken = takenNames(db)
        snapshots.forEach { s ->
            if (AccountValidator.nameKey(s.account.name) in taken) {
                throw RollbackException(AppError.Conflict(ConflictReason.NAME_TAKEN))
            }
        }
        val existingProfiles = db.accountDao().getAll().map { it.profileName }.toSet()
        if (snapshots.any { it.account.profileName in existingProfiles }) {
            throw RollbackException(AppError.Conflict(ConflictReason.NAME_TAKEN))
        }
        db.accountDao().insertAll(snapshots.map { it.account })
        for (s in snapshots) {
            val m = s.membership
            if (m != null && db.groupDao().getById(m.groupId) != null && db.groupMemberDao().getByAccount(m.accountId) == null) {
                db.groupMemberDao().insert(m)
            }
            for (p in s.permissions) {
                if (db.permissionDao().getByIdOnly(p.id) == null) db.permissionDao().insert(p)
            }
        }
        db.purgeDao().deleteByProfiles(snapshots.map { it.account.profileName })
    }
}

class TogglePinForSelectionUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val gate: ActionGate,
    private val undoManager: UndoManager,
) {
    suspend fun invoke(ids: Collection<String>): AppResult<UndoOffer> {
        val unique = ids.distinct()
        if (unique.isEmpty()) return fail(ValidationCode.EMPTY_SELECTION)
        val tx = gate.withGate {
            runTx(db) {
                val accounts = unique.map { db.accountDao().getById(it) ?: throw RollbackException(AppError.NotFound) }
                val snapshots = accounts.map { PinSnap(it.id, it.pinIndex, it.isNew) }
                val sorted = homeSorted(accounts)
                val allPinned = accounts.all { it.pinIndex != null }
                val now = clock.now()
                if (allPinned) {
                    for (a in sorted) {
                        db.accountDao().upsert(a.copy(pinIndex = null, isNew = false, updatedAt = now))
                    }
                    PinTx(sorted, snapshots, unpinned = true)
                } else {
                    val all = db.accountDao().getAll()
                    var next = (all.mapNotNull { it.pinIndex }.maxOrNull() ?: -1) + 1
                    for (a in sorted) {
                        if (a.pinIndex == null) {
                            db.accountDao().upsert(a.copy(pinIndex = next, isNew = false, updatedAt = now))
                            next++
                        } else {
                            db.accountDao().upsert(a.copy(isNew = false, updatedAt = now))
                        }
                    }
                    PinTx(sorted, snapshots, unpinned = false)
                }
            }
        }
        val info = when (tx) {
            is AppResult.Success -> tx.value
            is AppResult.Failure -> return tx
        }
        val command = UndoCommand(
            label = "RestorePin",
            undoAction = {
                runTx(db) {
                    for (s in info.snapshots) {
                        val cur = db.accountDao().getById(s.id) ?: continue
                        db.accountDao().upsert(cur.copy(pinIndex = s.pinIndex, isNew = s.isNew))
                    }
                }
            },
        )
        val msg = when {
            info.unpinned && info.accounts.size == 1 -> UiText.Template(ToastKey.ACCOUNT_UNPINNED, listOf(info.accounts[0].name))
            info.unpinned -> UiText.Template(ToastKey.ACCOUNTS_UNPINNED, listOf(info.accounts.size.toString()))
            info.accounts.size == 1 -> UiText.Template(ToastKey.ACCOUNT_PINNED, listOf(info.accounts[0].name))
            else -> UiText.Template(ToastKey.ACCOUNTS_PINNED, listOf(info.accounts.size.toString()))
        }
        return AppResult.Success(undoManager.offer(command, msg))
    }

    private data class PinSnap(val id: String, val pinIndex: Int?, val isNew: Boolean)

    private data class PinTx(
        val accounts: List<AccountEntity>,
        val snapshots: List<PinSnap>,
        val unpinned: Boolean,
    )
}

class MoveAccountsToGroupUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val gate: ActionGate,
    private val undoManager: UndoManager,
) {
    private data class Snapshot(val id: String, val pinIndex: Int?, val orderIndex: Int, val isNew: Boolean)

    suspend fun invoke(ids: Collection<String>, groupId: String): AppResult<UndoOffer> {
        val unique = ids.distinct()
        if (unique.isEmpty()) return fail(ValidationCode.EMPTY_SELECTION)
        val tx = gate.withGate {
            runTx(db) {
                val group = db.groupDao().getById(groupId) ?: throw RollbackException(AppError.NotFound)
                val accounts = unique.map { db.accountDao().getById(it) ?: throw RollbackException(AppError.NotFound) }
                if (accounts.any { db.groupMemberDao().getByAccount(it.id) != null }) {
                    throw RollbackException(AppError.Conflict(ConflictReason.ALREADY_IN_GROUP))
                }
                val sorted = homeSorted(accounts)
                val now = clock.now()
                var pos = (db.groupMemberDao().getByGroup(groupId).maxOfOrNull { it.position } ?: -1) + 1
                for (a in sorted) {
                    db.groupMemberDao().insert(
                        GroupMemberEntity(accountId = a.id, groupId = groupId, position = pos++, joinedAt = now),
                    )
                    db.accountDao().upsert(a.copy(pinIndex = null, isNew = false, updatedAt = now))
                }
                MoveTx(
                    group = group,
                    names = sorted.map { it.name },
                    snapshots = sorted.map { Snapshot(it.id, it.pinIndex, it.orderIndex, it.isNew) },
                )
            }
        }
        val info = when (tx) {
            is AppResult.Success -> tx.value
            is AppResult.Failure -> return tx
        }
        val command = UndoCommand(
            label = "RestoreMemberships",
            undoAction = {
                runTx(db) {
                    for (s in info.snapshots) {
                        val m = db.groupMemberDao().getByAccount(s.id)
                        if (m != null && m.groupId == info.group.id) db.groupMemberDao().deleteByAccount(s.id)
                        val cur = db.accountDao().getById(s.id) ?: continue
                        db.accountDao().upsert(cur.copy(pinIndex = s.pinIndex, orderIndex = s.orderIndex, isNew = s.isNew))
                    }
                }
            },
        )
        val msg = if (info.names.size == 1) {
            UiText.Template(ToastKey.ACCOUNT_MOVED, listOf(info.names[0], info.group.name))
        } else {
            UiText.Template(ToastKey.ACCOUNTS_MOVED, listOf(info.names.size.toString(), info.group.name))
        }
        return AppResult.Success(undoManager.offer(command, msg))
    }

    private data class MoveTx(val group: GroupEntity, val names: List<String>, val snapshots: List<Snapshot>)
}

class CreateGroupUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val gate: ActionGate,
    private val undoManager: UndoManager,
) {
    private data class MemberSnap(val id: String, val pinIndex: Int?, val orderIndex: Int, val isNew: Boolean)

    suspend fun invoke(name: String, memberIds: List<String>): AppResult<UndoOffer> {
        val tx = gate.withGate {
            runTx(db) {
                val deduped = memberIds.distinct()
                val taken = takenNames(db)
                val validName = when (val v = GroupNameValidator.validate(name, taken)) {
                    is NameValidation.Valid -> v.value
                    is NameValidation.Invalid -> throw RollbackException(AppError.Validation(v.code))
                }
                if (deduped.isEmpty()) throw RollbackException(AppError.Validation(ValidationCode.NO_MEMBERS))
                val accounts = deduped.map { db.accountDao().getById(it) ?: throw RollbackException(AppError.NotFound) }
                if (accounts.any { db.groupMemberDao().getByAccount(it.id) != null }) {
                    throw RollbackException(AppError.Conflict(ConflictReason.MEMBER_IN_GROUP))
                }
                val now = clock.now()
                val groupId = ids.newId()
                val nextOrder = (db.groupDao().getAll().maxOfOrNull { it.orderIndex } ?: -1) + 1
                val group = GroupEntity(
                    id = groupId,
                    name = validName,
                    nameKey = validName.lowercase(Locale.ROOT),
                    createdAt = now,
                    updatedAt = now,
                    orderIndex = nextOrder,
                )
                db.groupDao().insert(group)
                val snaps = mutableListOf<MemberSnap>()
                accounts.forEachIndexed { index, a ->
                    db.groupMemberDao().insert(
                        GroupMemberEntity(accountId = a.id, groupId = groupId, position = index, joinedAt = now),
                    )
                    db.accountDao().upsert(a.copy(pinIndex = null, isNew = false, updatedAt = now))
                    snaps += MemberSnap(a.id, a.pinIndex, a.orderIndex, a.isNew)
                }
                CreateTx(group, validName, snaps)
            }
        }
        val info = when (tx) {
            is AppResult.Success -> tx.value
            is AppResult.Failure -> return tx
        }
        val command = UndoCommand(
            label = "RemoveCreatedGroup",
            undoAction = {
                runTx(db) {
                    if (db.groupDao().getById(info.group.id) != null) {
                        db.groupDao().deleteById(info.group.id)
                    }
                    for (s in info.snapshots) {
                        val cur = db.accountDao().getById(s.id) ?: continue
                        db.accountDao().upsert(cur.copy(pinIndex = s.pinIndex, orderIndex = s.orderIndex, isNew = s.isNew))
                    }
                }
            },
        )
        val msg = UiText.Template(ToastKey.GROUP_CREATED, listOf(info.name))
        return AppResult.Success(undoManager.offer(command, msg))
    }

    private data class CreateTx(val group: GroupEntity, val name: String, val snapshots: List<MemberSnap>)
}

class AddMembersToGroupUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val gate: ActionGate,
    private val undoManager: UndoManager,
) {
    private data class Snap(val id: String, val pinIndex: Int?, val orderIndex: Int, val isNew: Boolean)

    suspend fun invoke(groupId: String, ids: Collection<String>): AppResult<UndoOffer> {
        val unique = ids.distinct()
        if (unique.isEmpty()) return fail(ValidationCode.EMPTY_SELECTION)
        val tx = gate.withGate {
            runTx(db) {
                val group = db.groupDao().getById(groupId) ?: throw RollbackException(AppError.NotFound)
                val accounts = unique.map { db.accountDao().getById(it) ?: throw RollbackException(AppError.NotFound) }
                if (accounts.any { db.groupMemberDao().getByAccount(it.id) != null }) {
                    throw RollbackException(AppError.Conflict(ConflictReason.ALREADY_IN_GROUP))
                }
                val sorted = homeSorted(accounts)
                val now = clock.now()
                var pos = (db.groupMemberDao().getByGroup(groupId).maxOfOrNull { it.position } ?: -1) + 1
                for (a in sorted) {
                    db.groupMemberDao().insert(
                        GroupMemberEntity(accountId = a.id, groupId = groupId, position = pos++, joinedAt = now),
                    )
                    db.accountDao().upsert(a.copy(pinIndex = null, isNew = false, updatedAt = now))
                }
                AddTx(group, sorted.map { it.name }, sorted.map { Snap(it.id, it.pinIndex, it.orderIndex, it.isNew) })
            }
        }
        val info = when (tx) {
            is AppResult.Success -> tx.value
            is AppResult.Failure -> return tx
        }
        val command = UndoCommand(
            label = "RestoreMemberships",
            undoAction = {
                runTx(db) {
                    for (s in info.snapshots) {
                        val m = db.groupMemberDao().getByAccount(s.id)
                        if (m != null && m.groupId == info.group.id) db.groupMemberDao().deleteByAccount(s.id)
                        val cur = db.accountDao().getById(s.id) ?: continue
                        db.accountDao().upsert(cur.copy(pinIndex = s.pinIndex, orderIndex = s.orderIndex, isNew = s.isNew))
                    }
                }
            },
        )
        val msg = if (info.names.size == 1) {
            UiText.Template(ToastKey.MEMBER_ADDED, listOf(info.names[0], info.group.name))
        } else {
            UiText.Template(ToastKey.MEMBERS_ADDED, listOf(info.names.size.toString(), info.group.name))
        }
        return AppResult.Success(undoManager.offer(command, msg))
    }

    private data class AddTx(val group: GroupEntity, val names: List<String>, val snapshots: List<Snap>)
}

class DeleteGroupUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val gate: ActionGate,
    private val undoManager: UndoManager,
) {
    private data class Snap(val id: String, val pinIndex: Int?, val orderIndex: Int)

    suspend fun invoke(groupId: String): AppResult<UndoOffer> {
        val tx = gate.withGate {
            runTx(db) {
                val group = db.groupDao().getById(groupId) ?: throw RollbackException(AppError.NotFound)
                val memberships = db.groupMemberDao().getByGroup(groupId).sortedBy { it.position }
                val memberIds = memberships.map { it.accountId }.toSet()
                val members = memberships.mapNotNull { db.accountDao().getById(it.accountId) }
                val snaps = members.map { Snap(it.id, it.pinIndex, it.orderIndex) }
                val minOtherOrder = db.accountDao().getAll().filter { it.id !in memberIds }.minOfOrNull { it.orderIndex } ?: 0
                val now = clock.now()
                db.groupDao().deleteById(groupId) // cascades memberships
                memberships.forEachIndexed { index, m ->
                    val cur = db.accountDao().getById(m.accountId) ?: return@forEachIndexed
                    db.accountDao().upsert(
                        cur.copy(
                            orderIndex = minOtherOrder - memberships.size + index,
                            pinIndex = null,
                            updatedAt = now,
                        ),
                    )
                }
                DeleteGroupTx(group, memberships, snaps)
            }
        }
        val info = when (tx) {
            is AppResult.Success -> tx.value
            is AppResult.Failure -> return tx
        }
        val command = UndoCommand(
            label = "RestoreGroup",
            undoAction = {
                runTx(db) {
                    val conflict = db.groupDao().getAll().any { it.id != info.group.id && it.nameKey == info.group.nameKey }
                    if (conflict) throw RollbackException(AppError.Conflict(ConflictReason.NAME_TAKEN))
                    val takenAccount = db.accountDao().getAll().any { AccountValidator.nameKey(it.name) == info.group.nameKey }
                    if (takenAccount) throw RollbackException(AppError.Conflict(ConflictReason.NAME_TAKEN))
                    if (db.groupDao().getById(info.group.id) == null) db.groupDao().insert(info.group)
                    for (m in info.memberships) {
                        val acc = db.accountDao().getById(m.accountId) ?: continue
                        if (db.groupMemberDao().getByAccount(m.accountId) != null) continue
                        db.groupMemberDao().insert(m)
                    }
                    for (s in info.snapshots) {
                        val cur = db.accountDao().getById(s.id) ?: continue
                        db.accountDao().upsert(cur.copy(pinIndex = s.pinIndex, orderIndex = s.orderIndex))
                    }
                }
            },
        )
        val msg = UiText.Template(ToastKey.GROUP_DELETED, listOf(info.memberships.size.toString()))
        return AppResult.Success(undoManager.offer(command, msg))
    }

    private data class DeleteGroupTx(
        val group: GroupEntity,
        val memberships: List<GroupMemberEntity>,
        val snapshots: List<Snap>,
    )
}
