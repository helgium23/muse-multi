package id.musemulti.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts")
    suspend fun getAll(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getById(id: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<AccountEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(account: AccountEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(accounts: List<AccountEntity>)

    @Upsert
    suspend fun upsert(account: AccountEntity)

    @Upsert
    suspend fun upsertAll(accounts: List<AccountEntity>)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM accounts WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)
}

@Dao
interface GroupDao {
    @Query("SELECT * FROM groups")
    fun observeAll(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM groups")
    suspend fun getAll(): List<GroupEntity>

    @Query("SELECT * FROM groups WHERE id = :id")
    suspend fun getById(id: String): GroupEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(group: GroupEntity)

    @Upsert
    suspend fun upsert(group: GroupEntity)

    @Query("DELETE FROM groups WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface GroupMemberDao {
    @Query("SELECT * FROM group_members ORDER BY groupId, position")
    fun observeAll(): Flow<List<GroupMemberEntity>>

    @Query("SELECT * FROM group_members ORDER BY groupId, position")
    suspend fun getAll(): List<GroupMemberEntity>

    @Query("SELECT * FROM group_members WHERE accountId = :accountId")
    suspend fun getByAccount(accountId: String): GroupMemberEntity?

    @Query("SELECT * FROM group_members WHERE accountId = :accountId")
    fun observeByAccount(accountId: String): Flow<GroupMemberEntity?>

    @Query("SELECT * FROM group_members WHERE groupId = :groupId ORDER BY position")
    suspend fun getByGroup(groupId: String): List<GroupMemberEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(member: GroupMemberEntity)

    @Upsert
    suspend fun upsert(member: GroupMemberEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(members: List<GroupMemberEntity>)

    @Query("DELETE FROM group_members WHERE accountId = :accountId")
    suspend fun deleteByAccount(accountId: String)

    @Query("DELETE FROM group_members WHERE accountId IN (:ids)")
    suspend fun deleteByAccounts(ids: List<String>)

    @Query("DELETE FROM group_members WHERE groupId = :groupId")
    suspend fun deleteByGroup(groupId: String)
}

@Dao
interface PermissionDao {
    @Query("SELECT * FROM pending_permissions")
    fun observeAll(): Flow<List<PendingPermissionEntity>>

    @Query("SELECT * FROM pending_permissions WHERE accountId = :accountId ORDER BY requestedAt DESC, id")
    suspend fun getByAccount(accountId: String): List<PendingPermissionEntity>

    @Query("SELECT * FROM pending_permissions WHERE accountId = :accountId AND id = :id")
    suspend fun getById(accountId: String, id: String): PendingPermissionEntity?

    @Query("SELECT * FROM pending_permissions WHERE id = :id")
    suspend fun getByIdOnly(id: String): PendingPermissionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(permission: PendingPermissionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(permissions: List<PendingPermissionEntity>)

    @Query("DELETE FROM pending_permissions WHERE accountId = :accountId")
    suspend fun deleteByAccount(accountId: String)

    @Query("DELETE FROM pending_permissions WHERE accountId = :accountId AND id = :id")
    suspend fun deleteById(accountId: String, id: String)
}

@Dao
interface PurgeDao {
    @Query("SELECT * FROM pending_purges ORDER BY createdAt")
    suspend fun getAll(): List<PendingPurgeEntity>

    @Query("SELECT * FROM pending_purges")
    fun observeAll(): Flow<List<PendingPurgeEntity>>

    @Query("SELECT * FROM pending_purges WHERE profileName = :profileName")
    suspend fun getByProfile(profileName: String): PendingPurgeEntity?

    @Upsert
    suspend fun upsert(purge: PendingPurgeEntity)

    @Query("DELETE FROM pending_purges WHERE profileName = :profileName")
    suspend fun deleteByProfile(profileName: String)

    @Query("DELETE FROM pending_purges WHERE profileName IN (:profileNames)")
    suspend fun deleteByProfiles(profileNames: List<String>)
}
