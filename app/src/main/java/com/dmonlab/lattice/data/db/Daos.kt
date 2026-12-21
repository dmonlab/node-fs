package com.dmonlab.lattice.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RemoteConnectionDao {
    @Query("SELECT * FROM remote_connections ORDER BY name COLLATE NOCASE, id")
    fun observeAll(): Flow<List<RemoteConnectionEntity>>

    @Query("SELECT * FROM remote_connections WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): RemoteConnectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RemoteConnectionEntity): Long

    @Query("DELETE FROM remote_connections WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC, id DESC")
    suspend fun getAll(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM bookmarks WHERE remoteId = :remoteId")
    suspend fun deleteForRemote(remoteId: Long)

    @Query("SELECT * FROM bookmarks WHERE path = :path AND ((:remoteId IS NULL AND remoteId IS NULL) OR remoteId = :remoteId) LIMIT 1")
    suspend fun find(path: String, remoteId: Long?): BookmarkEntity?
}

@Dao
interface PendingOperationDao {
    @Query("SELECT * FROM pending_operations ORDER BY createdAt ASC, id ASC")
    fun observeAll(): Flow<List<PendingOperationEntity>>

    @Query("SELECT * FROM pending_operations ORDER BY createdAt ASC, id ASC")
    suspend fun getAll(): List<PendingOperationEntity>

    @Query("SELECT * FROM pending_operations WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PendingOperationEntity?

    @Query("SELECT * FROM pending_operations WHERE status = 'PENDING' ORDER BY createdAt ASC, id ASC")
    suspend fun getPending(): List<PendingOperationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: PendingOperationEntity): Long

    @Update
    suspend fun update(entity: PendingOperationEntity)

    @Query("DELETE FROM pending_operations WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM pending_operations WHERE status IN ('DONE', 'SKIPPED')")
    suspend fun clearFinished()

    @Query("DELETE FROM pending_operations WHERE status NOT IN ('PENDING', 'RUNNING', 'CONFLICT', 'FAILED')")
    suspend fun clearInactive()

    @Query("UPDATE pending_operations SET status = 'PENDING', conflictPolicy = NULL, message = NULL, updatedAt = :now WHERE status = 'RUNNING'")
    suspend fun recoverInterrupted(now: Long)
}

@Dao
interface TrashItemDao {
    @Query("SELECT * FROM trash_items ORDER BY deletedAt DESC, id DESC")
    fun observeAll(): Flow<List<TrashItemEntity>>

    @Query("SELECT * FROM trash_items ORDER BY deletedAt DESC, id DESC")
    suspend fun getAll(): List<TrashItemEntity>

    @Query("SELECT * FROM trash_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TrashItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TrashItemEntity): Long

    @Query("DELETE FROM trash_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM trash_items")
    suspend fun deleteAll()
}
