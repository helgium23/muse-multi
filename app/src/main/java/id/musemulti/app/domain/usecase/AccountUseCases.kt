package id.musemulti.app.domain.usecase

import id.musemulti.app.core.AccountValidator
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.AvatarKey
import id.musemulti.app.core.Clock
import id.musemulti.app.core.ConflictReason
import id.musemulti.app.core.IdGenerator
import id.musemulti.app.core.LabelValidation
import id.musemulti.app.core.Lang
import id.musemulti.app.core.NameSuggester
import id.musemulti.app.core.NameValidation
import id.musemulti.app.core.RollbackException
import id.musemulti.app.core.Texts
import id.musemulti.app.core.ToastKey
import id.musemulti.app.core.UiText
import id.musemulti.app.core.ValidationCode
import id.musemulti.app.core.fail
import id.musemulti.app.data.ActionGate
import id.musemulti.app.data.PurgeExecutor
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.data.db.AppDatabase
import id.musemulti.app.data.db.GroupMemberEntity
import id.musemulti.app.data.db.PendingPurgeEntity
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.data.prefs.PreferencesRepository
import id.musemulti.app.domain.AccountIdentity
import id.musemulti.app.domain.CompleteResult
import id.musemulti.app.domain.GroupDetailModel
import id.musemulti.app.domain.GroupSummary
import id.musemulti.app.domain.HomeItem
import id.musemulti.app.domain.HomeModel
import id.musemulti.app.domain.LoginMode
import id.musemulti.app.domain.LoginSessionRegistry
import id.musemulti.app.domain.LoginTarget
import id.musemulti.app.domain.LoginTicket
import id.musemulti.app.domain.ProfileDraft
import id.musemulti.app.domain.Projections
import id.musemulti.app.domain.SessionRequest
import id.musemulti.app.domain.SessionState
import id.musemulti.app.domain.UndoKind
import id.musemulti.app.domain.session
import id.musemulti.app.domain.undo.UndoCommand
import id.musemulti.app.domain.undo.UndoManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.text.Normalizer
import java.util.Locale

class BeginNewAccountUseCase(
    private val db: AppDatabase,
    private val registry: LoginSessionRegistry,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val gate: ActionGate,
) {
    suspend fun invoke(draft: ProfileDraft, target: LoginTarget): AppResult<LoginTicket> = gate.withGate {
        val now = clock.now()
        val outcome = runTx(db) {
            val taken = takenNames(db)
            val name = when (val v = AccountValidator.validateName(draft.name, taken)) {
                is NameValidation.Valid -> v.value
                is NameValidation.Invalid -> throw RollbackException(AppError.Validation(v.code))
            }
            val label = when (val v = AccountValidator.validateLabel(draft.label)) {
                is LabelValidation.Valid -> v.value
                is LabelValidation.Invalid -> throw RollbackException(AppError.Validation(v.code))
            }
            if (target is LoginTarget.ExistingGroup) {
                db.groupDao().getById(target.groupId) ?: throw RollbackException(AppError.NotFound)
            }
            val accountId = ids.newId()
            val profileName = "muse_$accountId"
            val minOrder = db.accountDao().getAll().minOfOrNull { it.orderIndex } ?: 0
            val avatar = AvatarKey.parse(draft.avatarKey).key.id
            val account = AccountEntity(
                id = accountId,
                name = name,
                label = label,
                avatarKey = avatar,
                profileName = profileName,
                sessionState = SessionStates.PENDING_LOGIN,
                tokens = null,
                unreadCount = 0,
                isNew = false,
                previewText = null,
                previewAt = null,
                activityFetchedAt = null,
                lastOpenedAt = null,
                createdAt = now,
                updatedAt = now,
                orderIndex = minOrder - 1,
                pinIndex = null,
            )
            db.accountDao().insert(account)
            LoginTicket(
                accountId = accountId,
                profileName = profileName,
                mode = LoginMode.NEW_PROFILE,
                target = target,
                placeholderName = null,
                startedAt = now,
            )
        }
        if (outcome is AppResult.Success) {
            registry.put(outcome.value)
            AppResult.Success(outcome.value)
        } else {
            outcome
        }
    }
}

class BeginQuickLoginUseCase(
    private val db: AppDatabase,
    private val registry: LoginSessionRegistry,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val gate: ActionGate,
) {
    suspend fun invoke(): AppResult<LoginTicket> = gate.withGate {
        val now = clock.now()
        val outcome = runTx(db) {
            val taken = takenNames(db)
            val placeholder = NameSuggester.placeholder(taken)
            val accountId = ids.newId()
            val profileName = "muse_$accountId"
            val minOrder = db.accountDao().getAll().minOfOrNull { it.orderIndex } ?: 0
            db.accountDao().insert(
                AccountEntity(
                    id = accountId,
                    name = placeholder,
                    label = null,
                    avatarKey = AvatarKey.INDIGO.id,
                    profileName = profileName,
                    sessionState = SessionStates.PENDING_LOGIN,
                    createdAt = now,
                    updatedAt = now,
                    orderIndex = minOrder - 1,
                    pinIndex = null,
                ),
            )
            LoginTicket(
                accountId = accountId,
                profileName = profileName,
                mode = LoginMode.QUICK_LOGIN,
                target = LoginTarget.Home,
                placeholderName = placeholder,
                startedAt = now,
            )
        }
        if (outcome is AppResult.Success) {
            registry.put(outcome.value)
            AppResult.Success(outcome.value)
        } else {
            outcome
        }
    }
}

class CompleteLoginUseCase(
    private val db: AppDatabase,
    private val registry: LoginSessionRegistry,
    private val clock: Clock,
    private val gate: ActionGate,
    private val undoManager: UndoManager,
    private val purgeExecutor: PurgeExecutor,
) {
    private data class OfferSpec(val command: UndoCommand, val message: UiText)

    suspend fun invoke(accountId: String, identity: AccountIdentity? = null): AppResult<CompleteResult> {
        val tx = gate.withGate {
            val r = runTx(db) {
                val acc = db.accountDao().getById(accountId) ?: throw RollbackException(AppError.NotFound)
                if (acc.sessionState == SessionStates.ACTIVE) {
                    TxOutcome(CompleteResult(activated = false, noChange = true), null, removeTicket = true)
                } else {
                    completeTx(acc, identity)
                }
            }
            if (r is AppResult.Success && r.value.removeTicket) registry.remove(accountId)
            r
        }
        val outcome = when (tx) {
            is AppResult.Success -> tx.value
            is AppResult.Failure -> return tx
        }
        // Offered outside ActionGate: UndoManager takes the same gate for its slot.
        val offer = outcome.offerSpec?.let { undoManager.offer(it.command, it.message) }
        return AppResult.Success(outcome.result.copy(undoOffer = offer))
    }

    private data class TxOutcome(val result: CompleteResult, val offerSpec: OfferSpec?, val removeTicket: Boolean)

    private suspend fun completeTx(acc: AccountEntity, identity: AccountIdentity?): TxOutcome {
        val ticket = registry.get(acc.id)
        val mode = ticket?.mode ?: LoginMode.RELOGIN
        val target = ticket?.target ?: LoginTarget.Home
        val now = clock.now()
        val taken = takenNames(db).toMutableSet()
        // Own name is never "taken" for rename comparison; the detected name may collide with others only.
        taken.remove(AccountValidator.nameKey(acc.name))

        var newName = acc.name
        var renamedTo: String? = null
        var newLabel = acc.label

        if (mode == LoginMode.QUICK_LOGIN && !acc.nameLocked) {
            val cleaned = identity?.detectedName?.let { AccountValidator.normalizeName(it) }.orEmpty()
            val cut = id.musemulti.app.core.Texts.truncateCodePoints(cleaned, AccountValidator.MAX_NAME).trim()
            if (cut.isNotEmpty()) {
                val unique = NameSuggester.unique(cut, taken)
                if (AccountValidator.nameKey(unique) != AccountValidator.nameKey(acc.name)) {
                    newName = unique
                    renamedTo = unique
                }
            }
        }
        if (newLabel.isNullOrBlank() && identity?.identityHint != null) {
            val cleanedHint = id.musemulti.app.core.Texts.cleanInline(identity.identityHint)
            val cutHint = id.musemulti.app.core.Texts.truncateCodePoints(cleanedHint, AccountValidator.MAX_LABEL).trim()
            if (cutHint.isNotEmpty()) newLabel = cutHint
        }

        // Relogin keeps name/label untouched.
        if (mode == LoginMode.RELOGIN) {
            newName = acc.name
            newLabel = acc.label
            renamedTo = null
        }

        var placedGroupId: String? = null
        var groupMissing = false
        var offerSpec: OfferSpec? = null
        var updated = acc.copy(
            name = newName,
            label = newLabel,
            sessionState = SessionStates.ACTIVE,
            isNew = if (mode == LoginMode.RELOGIN) acc.isNew else true,
            updatedAt = now,
        )

        if (mode != LoginMode.RELOGIN) {
            when (target) {
                is LoginTarget.ExistingGroup -> {
                    val group = db.groupDao().getById(target.groupId)
                    if (group == null) {
                        groupMissing = true
                    } else {
                        val existing = db.groupMemberDao().getByAccount(acc.id)
                        if (existing == null) {
                            val maxPos = db.groupMemberDao().getByGroup(group.id).maxOfOrNull { it.position } ?: -1
                            db.groupMemberDao().insert(
                                GroupMemberEntity(
                                    accountId = acc.id,
                                    groupId = group.id,
                                    position = maxPos + 1,
                                    joinedAt = now,
                                ),
                            )
                            updated = updated.copy(pinIndex = null)
                            placedGroupId = group.id
                            offerSpec = OfferSpec(
                                command = removeNewGroupMemberCommand(acc.id, acc.pinIndex, acc.orderIndex),
                                message = UiText.Template(ToastKey.ACCOUNT_ADDED_TO_GROUP, listOf(newName, group.name)),
                            )
                        } else {
                            placedGroupId = existing.groupId
                        }
                    }
                }
                is LoginTarget.Home, is LoginTarget.GroupDraft -> Unit
            }
            if (placedGroupId == null && mode != LoginMode.RELOGIN) {
                if (target is LoginTarget.Home || (target is LoginTarget.ExistingGroup && groupMissing)) {
                    offerSpec = OfferSpec(
                        command = removeNewAccountCommand(acc.id, acc.profileName, now),
                        message = UiText.Template(ToastKey.ACCOUNT_ADDED, listOf(newName)),
                    )
                }
            }
        }

        db.accountDao().upsert(updated)
        val kind = offerSpec?.let {
            if (placedGroupId != null) UndoKind.REMOVE_NEW_GROUP_MEMBER else UndoKind.REMOVE_NEW_ACCOUNT
        }
        val result = CompleteResult(
            activated = true,
            renamedTo = renamedTo,
            placedInGroupId = placedGroupId,
            groupMissing = groupMissing,
            undoOffered = kind,
            finalName = newName,
            displayName = newName,
        )
        return TxOutcome(result, offerSpec, removeTicket = true)
    }

    private fun removeNewAccountCommand(accountId: String, profileName: String, now: Long): UndoCommand =
        UndoCommand(
            label = "RemoveNewAccount",
            undoAction = {
                val res = runTx(db) {
                    val exists = db.accountDao().getById(accountId) != null
                    if (exists) {
                        db.accountDao().deleteById(accountId)
                        db.purgeDao().upsert(
                            PendingPurgeEntity(
                                profileName = profileName,
                                accountId = accountId,
                                purgeAfter = now,
                                createdAt = now,
                            ),
                        )
                    }
                }
                purgeExecutor.runDue(listOf(profileName))
                res
            },
            finish = {},
        )

    private fun removeNewGroupMemberCommand(accountId: String, snapshotPin: Int?, snapshotOrder: Int): UndoCommand =
        UndoCommand(
            label = "RemoveNewGroupMember",
            undoAction = {
                runTx(db) {
                    val membership = db.groupMemberDao().getByAccount(accountId)
                    if (membership != null) db.groupMemberDao().deleteByAccount(accountId)
                    val current = db.accountDao().getById(accountId)
                    if (current != null) {
                        db.accountDao().upsert(current.copy(pinIndex = snapshotPin, orderIndex = snapshotOrder))
                    }
                }
            },
        )
}

/** Back from the Login screen: roll back a still-pending account and schedule its profile purge. */
class CancelNewAccountUseCase(
    private val db: AppDatabase,
    private val registry: LoginSessionRegistry,
    private val clock: Clock,
    private val purgeExecutor: PurgeExecutor,
) {
    suspend fun invoke(accountId: String): AppResult<Boolean> {
        val now = clock.now()
        var profileToPurge: String? = null
        val res = runTx(db) {
            val acc = db.accountDao().getById(accountId)
            if (acc == null || acc.sessionState != SessionStates.PENDING_LOGIN) {
                false
            } else {
                db.accountDao().deleteById(accountId)
                val purge = PendingPurgeEntity(
                    profileName = acc.profileName,
                    accountId = acc.id,
                    purgeAfter = now,
                    createdAt = now,
                )
                db.purgeDao().upsert(purge)
                profileToPurge = acc.profileName
                true
            }
        }
        registry.remove(accountId)
        if (res is AppResult.Success && res.value && profileToPurge != null) {
            purgeExecutor.runDue(listOf(profileToPurge!!))
        }
        return res
    }
}

class AbandonLoginUseCase(
    private val db: AppDatabase,
    private val registry: LoginSessionRegistry,
    private val clock: Clock,
    private val gate: ActionGate,
) {
    suspend fun invoke(accountId: String): AppResult<Unit> = gate.withGate {
        val res = runTx(db) {
            val acc = db.accountDao().getById(accountId) ?: throw RollbackException(AppError.NotFound)
            if (acc.sessionState == SessionStates.PENDING_LOGIN) {
                db.accountDao().upsert(
                    acc.copy(sessionState = SessionStates.NEEDS_LOGIN, isNew = false, updatedAt = clock.now()),
                )
            }
        }
        registry.remove(accountId)
        res
    }
}

class OpenSessionUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val gate: ActionGate,
) {
    suspend fun invoke(accountId: String): AppResult<SessionRequest> = gate.withGate {
        runTx(db) {
            val acc = db.accountDao().getById(accountId) ?: throw RollbackException(AppError.NotFound)
            val now = clock.now()
            db.accountDao().upsert(acc.copy(lastOpenedAt = now, isNew = false, unreadCount = 0, updatedAt = now))
            SessionRequest(
                accountId = acc.id,
                profileName = acc.profileName,
                startUrl = SessionRequest.MUSE_HOME_URL,
                sessionState = acc.session(),
            )
        }
    }
}

class UpdateAccountUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val gate: ActionGate,
) {
    suspend fun invoke(id: String, name: String? = null, label: String? = null, avatarKey: String? = null): AppResult<AccountEntity> =
        gate.withGate {
            runTx(db) {
                val acc = db.accountDao().getById(id) ?: throw RollbackException(AppError.NotFound)
                var updated = acc
                if (name != null) {
                    val taken = takenNames(db).toMutableSet()
                    taken.remove(AccountValidator.nameKey(acc.name))
                    val v = when (val r = AccountValidator.validateName(name, taken)) {
                        is NameValidation.Valid -> r.value
                        is NameValidation.Invalid -> throw RollbackException(AppError.Validation(r.code))
                    }
                    updated = updated.copy(
                        name = v,
                        // A manual rename wins over any later detected Muse identity.
                        nameLocked = if (v != acc.name) true else acc.nameLocked,
                    )
                }
                if (label != null) {
                    when (val r = AccountValidator.validateLabel(label)) {
                        is LabelValidation.Valid -> updated = updated.copy(label = r.value)
                        is LabelValidation.Invalid -> throw RollbackException(AppError.Validation(r.code))
                    }
                } else if (avatarKey != null) {
                    // label untouched
                }
                if (label == null && avatarKey == null) {
                    // explicit label clearing is not distinguishable via nullable param; no-op
                }
                if (avatarKey != null) {
                    updated = updated.copy(avatarKey = AvatarKey.parse(avatarKey).key.id)
                }
                updated = updated.copy(updatedAt = clock.now())
                db.accountDao().upsert(updated)
                updated
            }
        }
}

class ObserveHomeUseCase(
    private val db: AppDatabase,
    private val prefs: PreferencesRepository,
    private val clock: Clock,
) {
    fun invoke(lang: Lang, query: String): Flow<HomeModel> =
        combine(
            db.accountDao().observeAll(),
            db.groupDao().observeAll(),
            db.groupMemberDao().observeAll(),
            db.permissionDao().observeAll(),
            prefs.flow,
        ) { accounts, groups, members, permissions, appPrefs ->
            val now = clock.now()
            val (allItems, summaries) = Projections.buildHomeItems(accounts, groups, members, permissions, lang, now)
            val filtered = SearchAccountsUseCase.filter(allItems, query, lang)
            HomeModel(
                items = filtered,
                unreadTotal = Projections.unreadTotal(allItems),
                showCircles = appPrefs.showCircles,
                query = query,
                allItems = allItems,
                allGroups = summaries,
                pendingPermissionCount = permissions.size,
            )
        }.distinctUntilChanged()
}

class ObserveGroupDetailUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
) {
    fun invoke(groupId: String, lang: Lang): Flow<GroupDetailModel?> =
        combine(
            db.accountDao().observeAll(),
            db.groupDao().observeAll(),
            db.groupMemberDao().observeAll(),
            db.permissionDao().observeAll(),
        ) { accounts, groups, members, permissions ->
            val group = groups.firstOrNull { it.id == groupId } ?: return@combine null
            val memberAccounts = members
                .filter { it.groupId == groupId }
                .sortedBy { it.position }
                .mapNotNull { m -> accounts.firstOrNull { it.id == m.accountId } }
            val summary = Projections.groupSummary(
                group = group,
                membersByPosition = memberAccounts,
                permissionsByAccount = permissions.groupBy { it.accountId },
                lang = lang,
                now = clock.now(),
            )
            GroupDetailModel(group, summary, permissions.groupBy { it.accountId })
        }.distinctUntilChanged()
}

class ObservePickCandidatesUseCase(
    private val db: AppDatabase,
) {
    fun invoke(): Flow<List<AccountEntity>> =
        combine(
            db.accountDao().observeAll(),
            db.groupMemberDao().observeAll(),
        ) { accounts, members ->
            val grouped = members.mapTo(mutableSetOf()) { it.accountId }
            val candidates = accounts.filter { it.id !in grouped }
            val pinned = candidates.filter { it.pinIndex != null }
                .sortedWith(compareBy<AccountEntity> { it.pinIndex ?: Int.MAX_VALUE }.thenBy { it.orderIndex })
            val rest = candidates.filter { it.pinIndex == null }.sortedWith(compareBy<AccountEntity> { it.orderIndex }.thenBy { it.id })
            pinned + rest
        }.distinctUntilChanged()
}

// ---------------------------------------------------------------------------
// Activity refresh (contract §3.4). Depends on session.ActivitySnapshot.
/**
 * Persists a latest-message snippet for the Home row, sourced from the read-only Muse gateway
 * (session-list snippet or completed message text). Only local Room state is written; nothing is
 * sent to Muse, logged, or placed in notification bodies.
 */
class RecordAccountPreviewUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val gate: ActionGate,
) {
    suspend fun invoke(
        accountId: String,
        text: String,
        atMs: Long,
        unreadDelta: Int = 0,
    ): AppResult<Unit> = gate.withGate {
        val clean = Texts.cleanText(text, MAX_PREVIEW_CHARS).trim()
        if (clean.isEmpty()) return@withGate AppResult.Success(Unit)
        runTx(db) {
            val acc = db.accountDao().getById(accountId) ?: throw RollbackException(AppError.NotFound)
            if (acc.sessionState != SessionStates.ACTIVE) return@runTx Unit
            val now = clock.now()
            val ts = when {
                atMs <= 0L -> now
                atMs > now + FUTURE_SKEW_MS -> now
                else -> atMs
            }
            val prevAt = acc.previewAt ?: 0L
            val hasEarlier = !acc.previewText.isNullOrBlank()
            // Gateway timestamps are server epoch and comparable among themselves; a preview left
            // by the legacy DOM scrape carries a client timestamp and is always replaceable.
            val applyText = !hasEarlier || !acc.previewFromGateway || ts >= prevAt
            val newText = if (applyText) clean else acc.previewText
            val newAt = if (applyText) ts else acc.previewAt
            val inc = if (unreadDelta > 0) unreadDelta.coerceAtMost(9999) else 0
            val newUnread = if (inc > 0) (acc.unreadCount + inc).coerceIn(0, 9999) else acc.unreadCount
            if (newText == acc.previewText && newAt == acc.previewAt &&
                newUnread == acc.unreadCount && acc.previewFromGateway
            ) {
                return@runTx Unit
            }
            db.accountDao().upsert(
                acc.copy(
                    previewText = newText,
                    previewAt = newAt,
                    unreadCount = newUnread,
                    previewFromGateway = true,
                    updatedAt = now,
                ),
            )
        }
        AppResult.Success(Unit)
    }

    private companion object {
        const val MAX_PREVIEW_CHARS = 160
        const val FUTURE_SKEW_MS = 5 * 60 * 1000L
    }
}

// ---------------------------------------------------------------------------
class RefreshActivityUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val gate: ActionGate,
) {
    suspend fun invoke(
        accountId: String,
        snapshot: id.musemulti.app.session.ActivitySnapshot,
        fetchedAt: Long,
    ): AppResult<Unit> = gate.withGate {
        runTx(db) {
            val acc = db.accountDao().getById(accountId) ?: throw RollbackException(AppError.NotFound)
            val prevFetched = acc.activityFetchedAt
            if (prevFetched != null && fetchedAt < prevFetched) {
                return@runTx Unit // stale snapshot → no-op
            }
            val now = clock.now()
            if (!snapshot.loggedIn) {
                // Logout signal: ACTIVE → NEEDS_LOGIN; unread 0; pending permissions cleared.
                val newState = if (acc.sessionState == SessionStates.ACTIVE) SessionStates.NEEDS_LOGIN else acc.sessionState
                db.permissionDao().deleteByAccount(accountId)
                db.accountDao().upsert(
                    acc.copy(
                        sessionState = newState,
                        unreadCount = 0,
                        activityFetchedAt = fetchedAt,
                        updatedAt = now,
                    ),
                )
                return@runTx Unit
            }
            val newState = SessionStates.ACTIVE
            val domPreview = snapshot.preview?.takeIf { !it.text.isNullOrBlank() }
            db.accountDao().upsert(
                acc.copy(
                    // The live chat page exposes no token element, so activity extraction returns
                    // null there; tokens come from RefreshUsageUseCase and must not be wiped here.
                    tokens = snapshot.tokens?.toLong() ?: acc.tokens,
                    unreadCount = snapshot.unread.coerceIn(0, 9999),
                    // A DOM snapshot without a preview (new Muse page markup) must not erase the
                    // last snippet persisted by the read-only gateway preview sync.
                    previewText = domPreview?.text ?: acc.previewText,
                    previewAt = domPreview?.at ?: acc.previewAt,
                    previewFromGateway = if (domPreview != null) false else acc.previewFromGateway,
                    activityFetchedAt = fetchedAt,
                    sessionState = newState,
                    updatedAt = now,
                ),
            )
            db.permissionDao().deleteByAccount(accountId)
            val p = snapshot.permission
            if (p != null) {
                db.permissionDao().insert(
                    id.musemulti.app.data.db.PendingPermissionEntity(
                        id = p.id,
                        accountId = accountId,
                        action = p.action,
                        summary = p.summary,
                        recipient = p.recipient,
                        subject = p.subject,
                        bodyPreview = p.bodyPreview,
                        requestedAt = p.requestedAt,
                    ),
                )
            }
            Unit
        }
    }
}

// ---------------------------------------------------------------------------
// Live token balance (UsagePoller → in-page subscription read)
// ---------------------------------------------------------------------------
class RefreshUsageUseCase(
    private val db: AppDatabase,
    private val clock: Clock,
    private val gate: ActionGate,
) {
    /**
     * Stores the token balance read from Muse's subscription endpoint. [UsageSnapshot.tokensLeft]
     * may legitimately be null when the account has no top-up pool (`topupTotal == 0`), in which
     * case the token chip is hidden again. A missing account (deleted while the poll was in
     * flight) yields [AppError.NotFound] so the caller can log it. Unchanged balances are a no-op
     * so the 5 s poll does not churn the database or re-emit unchanged rows.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun invoke(
        accountId: String,
        snapshot: id.musemulti.app.session.UsageSnapshot,
        fetchedAt: Long,
    ): AppResult<Unit> = gate.withGate {
        runTx(db) {
            val acc = db.accountDao().getById(accountId) ?: throw RollbackException(AppError.NotFound)
            if (acc.tokens == snapshot.tokensLeft) return@runTx Unit
            db.accountDao().upsert(
                acc.copy(
                    tokens = snapshot.tokensLeft,
                    updatedAt = clock.now(),
                ),
            )
        }
    }
}
