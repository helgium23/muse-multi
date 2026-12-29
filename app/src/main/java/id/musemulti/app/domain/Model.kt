package id.musemulti.app.domain

import id.musemulti.app.core.Lang
import id.musemulti.app.core.RelativeTimeFormatter
import id.musemulti.app.core.Texts
import id.musemulti.app.core.UiText
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.data.db.GroupEntity
import id.musemulti.app.data.db.GroupMemberEntity
import id.musemulti.app.data.db.PendingPermissionEntity
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.domain.undo.UndoOffer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class SessionState {
    PENDING_LOGIN, ACTIVE, NEEDS_LOGIN;

    companion object {
        fun from(raw: String): SessionState = when (raw) {
            SessionStates.ACTIVE -> ACTIVE
            SessionStates.NEEDS_LOGIN -> NEEDS_LOGIN
            else -> PENDING_LOGIN
        }
    }
}

fun AccountEntity.session(): SessionState = SessionState.from(sessionState)

// ---------------------------------------------------------------------------
// Login tickets
// ---------------------------------------------------------------------------
enum class LoginMode { NEW_PROFILE, QUICK_LOGIN, RELOGIN }

sealed interface LoginTarget {
    data object Home : LoginTarget
    data object GroupDraft : LoginTarget
    data class ExistingGroup(val groupId: String) : LoginTarget
}

data class LoginTicket(
    val accountId: String,
    val profileName: String,
    val mode: LoginMode,
    val target: LoginTarget,
    val placeholderName: String?,
    val startedAt: Long,
)

/** In-memory map of active login tickets (app-scoped). Nothing is persisted to Room. */
class LoginSessionRegistry {
    private val mutex = Mutex()
    private val tickets = mutableMapOf<String, LoginTicket>()

    suspend fun put(ticket: LoginTicket) = mutex.withLock { tickets[ticket.accountId] = ticket }

    suspend fun get(accountId: String): LoginTicket? = mutex.withLock { tickets[accountId] }

    suspend fun remove(accountId: String): LoginTicket? = mutex.withLock { tickets.remove(accountId) }

    suspend fun snapshot(): Map<String, LoginTicket> = mutex.withLock { tickets.toMap() }
}

data class ProfileDraft(
    val name: String,
    val label: String? = null,
    val avatarKey: String = "indigo",
)

data class AccountIdentity(
    val detectedName: String? = null,
    val identityHint: String? = null,
)

enum class UndoKind { REMOVE_NEW_ACCOUNT, REMOVE_NEW_GROUP_MEMBER }

data class CompleteResult(
    val activated: Boolean,
    val noChange: Boolean = false,
    val renamedTo: String? = null,
    val placedInGroupId: String? = null,
    val groupMissing: Boolean = false,
    val undoOffered: UndoKind? = null,
    val undoOffer: UndoOffer? = null,
    val finalName: String? = null,
    val displayName: String? = null,
)

data class SessionRequest(
    val accountId: String,
    val profileName: String,
    val startUrl: String = MUSE_HOME_URL,
    val sessionState: SessionState,
) {
    companion object {
        const val MUSE_HOME_URL = "https://muse.ai/"
    }
}

// ---------------------------------------------------------------------------
// Home / group projections
// ---------------------------------------------------------------------------
enum class PreviewKind { PERMISSION, UNREAD, READ }

data class GroupSummary(
    val id: String,
    val name: String,
    val members: List<AccountEntity>,
    val memberCount: Int,
    val totalTokens: Long?,
    val tokenAccountCount: Int,
    val unreadTotal: Int,
    val hasPendingPermission: Boolean,
    val previewKind: PreviewKind,
    val previewText: String,
    val previewMemberId: String?,
    val previewMemberName: String?,
    val previewAt: Long?,
    val previewPermissionSummary: String?,
    val timeText: String,
)

sealed interface HomeItem {
    data class Account(
        val account: AccountEntity,
        val pinned: Boolean,
        val permission: PendingPermissionEntity? = null,
    ) : HomeItem

    data class Group(val summary: GroupSummary) : HomeItem
}

data class HomeModel(
    val items: List<HomeItem>,
    val unreadTotal: Int,
    val showCircles: Boolean,
    val query: String,
    val allItems: List<HomeItem>,
    val allGroups: List<GroupSummary>,
    val pendingPermissionCount: Int = 0,
)

data class GroupDetailModel(
    val group: GroupEntity,
    val summary: GroupSummary,
    val permissionsByAccount: Map<String, List<PendingPermissionEntity>> = emptyMap(),
)

// ---------------------------------------------------------------------------
// Selection
// ---------------------------------------------------------------------------
enum class PinAction { NONE, PIN, UNPIN }

data class SelectionState(
    val count: Int = 0,
    val canDelete: Boolean = false,
    val canMove: Boolean = false,
    val pinAction: PinAction = PinAction.NONE,
    val allPinned: Boolean = false,
)

object SelectionPolicy {
    fun compute(selectedIds: Collection<String>, homeAccounts: List<AccountEntity>): SelectionState {
        val selected = selectedIds.toSet()
        val chosen = homeAccounts.filter { it.id in selected }
        if (chosen.isEmpty()) return SelectionState()
        val allPinned = chosen.all { it.pinIndex != null }
        return SelectionState(
            count = chosen.size,
            canDelete = true,
            canMove = true,
            pinAction = if (allPinned) PinAction.UNPIN else PinAction.PIN,
            allPinned = allPinned,
        )
    }
}

// ---------------------------------------------------------------------------
// Projection helpers (pure, unit-testable)
// ---------------------------------------------------------------------------
object Projections {
    private const val EXPIRED_ID = "Sesi berakhir — masuk lagi untuk lanjut."
    private const val EXPIRED_EN = "Session expired — sign in again."
    private const val ACTIVE_ID = "Sesi aktif · siap menerima pesan."
    private const val ACTIVE_EN = "Session active · ready for messages."
    private const val NO_MEMBERS_ID = "Belum ada anggota."
    private const val NO_MEMBERS_EN = "No members yet."

    fun permissionSummary(p: PendingPermissionEntity): String =
        Texts.cleanText(p.summary?.ifBlank { null } ?: p.action, 80)

    fun accountPreviewKind(account: AccountEntity, permission: PendingPermissionEntity?): PreviewRow {
        val session = account.session()
        return when {
            permission != null -> PreviewRow(
                kind = PreviewKind.PERMISSION,
                text = permissionText(permission, Lang.ID),
                time = permission.requestedAt,
            )
            session != SessionState.ACTIVE -> PreviewRow(
                kind = PreviewKind.UNREAD,
                text = EXPIRED_ID,
                time = account.previewAt,
                expired = true,
            )
            else -> PreviewRow(
                kind = PreviewKind.UNREAD,
                text = account.previewText?.takeIf { it.isNotBlank() } ?: ACTIVE_ID,
                time = account.previewAt,
            )
        }
    }

    /** Language-aware row preview used by the UI layer. */
    fun accountRow(account: AccountEntity, permission: PendingPermissionEntity?, lang: Lang, now: Long): AccountRow {
        val session = account.session()
        val permissionText = if (lang == Lang.EN) "Permission · ${permission?.let { permissionSummary(it) }.orEmpty()}" else "Minta izin · ${permission?.let { permissionSummary(it) }.orEmpty()}"
        val timeSource: Long?
        val (kind, text, expired) = when {
            permission != null -> {
                timeSource = permission.requestedAt
                Triple(PreviewKind.PERMISSION, permissionText, false)
            }
            session != SessionState.ACTIVE -> {
                timeSource = account.previewAt
                Triple(PreviewKind.UNREAD, if (lang == Lang.EN) EXPIRED_EN else EXPIRED_ID, true)
            }
            else -> {
                timeSource = account.previewAt
                val fallback = if (lang == Lang.EN) ACTIVE_EN else ACTIVE_ID
                Triple(PreviewKind.UNREAD, account.previewText?.takeIf { it.isNotBlank() } ?: fallback, false)
            }
        }
        return AccountRow(
            kind = kind,
            text = text,
            expired = expired,
            timeText = RelativeTimeFormatter.format(timeSource, now, lang),
            unread = if (session == SessionState.ACTIVE) account.unreadCount.coerceIn(0, 9999) else 0,
        )
    }

    /** Generic preview text (no language dependency) used by group summaries. */
    private fun permissionText(p: PendingPermissionEntity, lang: Lang): String =
        if (lang == Lang.EN) "Permission · ${permissionSummary(p)}" else "Minta izin · ${permissionSummary(p)}"

    fun groupSummary(
        group: GroupEntity,
        membersByPosition: List<AccountEntity>,
        permissionsByAccount: Map<String, List<PendingPermissionEntity>>,
        lang: Lang,
        now: Long,
    ): GroupSummary {
        val firstPermMember = membersByPosition.firstOrNull { !permissionsByAccount[it.id].isNullOrEmpty() }
        val firstUnread = membersByPosition.firstOrNull {
            it.id != firstPermMember?.id && it.session() == SessionState.ACTIVE && it.unreadCount > 0
        }
        val hasPending = firstPermMember != null
        val totalTokens = membersByPosition.mapNotNull { it.tokens }.takeIf { it.isNotEmpty() }?.sum()
        val tokenCount = membersByPosition.count { it.tokens != null }
        val unreadTotal = membersByPosition.filter { it.session() == SessionState.ACTIVE }.sumOf { it.unreadCount.coerceAtLeast(0) }

        val previewMember: AccountEntity? = firstPermMember ?: firstUnread ?: membersByPosition.firstOrNull()
        val previewKind: PreviewKind
        val previewText: String
        var previewPermissionSummary: String? = null
        if (firstPermMember != null) {
            val perm = permissionsByAccount[firstPermMember.id]!!.first()
            previewKind = PreviewKind.PERMISSION
            previewPermissionSummary = permissionSummary(perm)
            previewText = if (lang == Lang.EN) {
                "${firstPermMember.name} needs OK · $previewPermissionSummary"
            } else {
                "${firstPermMember.name} minta izin · $previewPermissionSummary"
            }
        } else if (firstUnread != null) {
            previewKind = PreviewKind.UNREAD
            previewText = "${firstUnread.name}: ${firstUnread.previewText.orEmpty()}"
        } else if (previewMember != null) {
            previewKind = PreviewKind.READ
            val body = when {
                previewMember.session() != SessionState.ACTIVE -> if (lang == Lang.EN) EXPIRED_EN else EXPIRED_ID
                !previewMember.previewText.isNullOrBlank() -> previewMember.previewText
                else -> if (lang == Lang.EN) ACTIVE_EN else ACTIVE_ID
            }
            previewText = body
        } else {
            previewKind = PreviewKind.READ
            previewText = if (lang == Lang.EN) NO_MEMBERS_EN else NO_MEMBERS_ID
        }
        val previewAt = previewMember?.previewAt
        return GroupSummary(
            id = group.id,
            name = group.name,
            members = membersByPosition,
            memberCount = membersByPosition.size,
            totalTokens = totalTokens,
            tokenAccountCount = tokenCount,
            unreadTotal = unreadTotal,
            hasPendingPermission = hasPending,
            previewKind = previewKind,
            previewText = previewText,
            previewMemberId = previewMember?.id,
            previewMemberName = previewMember?.name,
            previewAt = previewAt,
            previewPermissionSummary = previewPermissionSummary,
            timeText = RelativeTimeFormatter.format(previewAt, now, lang),
        )
    }

    /**
     * Home order: pinned accounts (pinIndex asc, not in a group) → groups (orderIndex asc) →
     * other accounts (orderIndex asc, not pinned, not in a group).
     */
    fun buildHomeItems(
        accounts: List<AccountEntity>,
        groups: List<GroupEntity>,
        members: List<GroupMemberEntity>,
        permissions: List<PendingPermissionEntity>,
        lang: Lang,
        now: Long,
    ): Pair<List<HomeItem>, List<GroupSummary>> {
        val membershipByAccount = members.associateBy { it.accountId }
        val permsByAccount = permissions.groupBy { it.accountId }
        val sortedAccounts = accounts.sortedWith(compareBy<AccountEntity> { it.orderIndex }.thenBy { it.id })
        val sortedGroups = groups.sortedWith(compareBy<GroupEntity> { it.orderIndex }.thenBy { it.id })

        val pinned = sortedAccounts
            .filter { it.pinIndex != null && membershipByAccount[it.id] == null }
            .sortedWith(compareBy<AccountEntity> { it.pinIndex ?: Int.MAX_VALUE }.thenBy { it.orderIndex })
            .map { HomeItem.Account(it, pinned = true, permission = permsByAccount[it.id]?.minByOrNull { p -> p.requestedAt }) }

        val summaries = sortedGroups.map { g ->
            val memberAccounts = members
                .filter { it.groupId == g.id }
                .sortedBy { it.position }
                .mapNotNull { m -> accounts.firstOrNull { it.id == m.accountId } }
            groupSummary(g, memberAccounts, permsByAccount, lang, now)
        }
        val groupItems = summaries.map { HomeItem.Group(it) }

        val others = sortedAccounts
            .filter { it.pinIndex == null && membershipByAccount[it.id] == null }
            .map { HomeItem.Account(it, pinned = false, permission = permsByAccount[it.id]?.minByOrNull { p -> p.requestedAt }) }

        return (pinned + groupItems + others) to summaries
    }

    fun unreadTotal(items: List<HomeItem>): Int = items.sumOf { item ->
        when (item) {
            is HomeItem.Account -> if (item.account.session() == SessionState.ACTIVE) item.account.unreadCount.coerceAtLeast(0) else 0
            is HomeItem.Group -> item.summary.unreadTotal
        }
    }
}

data class PreviewRow(
    val kind: PreviewKind,
    val text: String,
    val time: Long?,
    val expired: Boolean = false,
)

data class AccountRow(
    val kind: PreviewKind,
    val text: String,
    val expired: Boolean,
    val timeText: String,
    val unread: Int,
)
