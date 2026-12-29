package id.musemulti.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "accounts",
    indices = [
        Index(value = ["profileName"], unique = true),
        Index(value = ["pinIndex"]),
        Index(value = ["orderIndex"]),
    ],
)
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val label: String? = null,
    val avatarKey: String = "indigo",
    val profileName: String,
    val sessionState: String = SessionStates.PENDING_LOGIN,
    /** Tokens left in the account's top-up pool (Muse: `25 * topupBalance`); null = unknown/hidden. */
    val tokens: Long? = null,
    val unreadCount: Int = 0,
    val isNew: Boolean = false,
    val previewText: String? = null,
    val previewAt: Long? = null,
    val activityFetchedAt: Long? = null,
    val lastOpenedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val orderIndex: Int,
    val pinIndex: Int? = null,
    /** User renamed this account manually; detected identity must never overwrite the name. */
    val nameLocked: Boolean = false,
    /**
     * Preview came from the read-only gateway sync (server timestamp) rather than the legacy
     * DOM scrape (client timestamp). Legacy DOM previews may be replaced by an older gateway
     * snippet, which lets upgrades heal stale/poisoned preview timestamps.
     */
    val previewFromGateway: Boolean = false,
)

object SessionStates {
    const val PENDING_LOGIN = "PENDING_LOGIN"
    const val ACTIVE = "ACTIVE"
    const val NEEDS_LOGIN = "NEEDS_LOGIN"
}

@Entity(tableName = "groups")
data class GroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val nameKey: String,
    val createdAt: Long,
    val updatedAt: Long,
    val orderIndex: Int,
)

@Entity(
    tableName = "group_members",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = GroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["groupId"])],
)
data class GroupMemberEntity(
    @PrimaryKey val accountId: String,
    val groupId: String,
    val position: Int,
    val joinedAt: Long,
)

@Entity(
    tableName = "pending_permissions",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["accountId"])],
)
data class PendingPermissionEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val action: String,
    val summary: String? = null,
    val recipient: String? = null,
    val subject: String? = null,
    val bodyPreview: String? = null,
    val requestedAt: Long,
)

@Entity(tableName = "pending_purges")
data class PendingPurgeEntity(
    @PrimaryKey val profileName: String,
    val accountId: String,
    val purgeAfter: Long,
    val createdAt: Long,
    val attempts: Int = 0,
    val lastError: String? = null,
)

/** Snapshot used by Undo to restore deleted accounts with all relations. */
data class AccountSnapshot(
    val account: AccountEntity,
    val membership: GroupMemberEntity?,
    val permissions: List<PendingPermissionEntity>,
)
