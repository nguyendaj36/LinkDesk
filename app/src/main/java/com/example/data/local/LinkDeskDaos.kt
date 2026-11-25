package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PairedPcDao {
    @Query("SELECT * FROM paired_pcs ORDER BY lastConnectedAt DESC")
    fun observeAll(): Flow<List<PairedPcEntity>>

    @Query("SELECT * FROM paired_pcs WHERE ipAddress = :ip AND port = :port LIMIT 1")
    suspend fun findByEndpoint(ip: String, port: Int): PairedPcEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pc: PairedPcEntity): Long

    @Query("UPDATE paired_pcs SET pcSavePath = :savePath WHERE id = :id")
    suspend fun updatePcSavePath(id: Long, savePath: String)

    @Query("DELETE FROM paired_pcs WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TransferItemDao {
    @Query("SELECT * FROM transfer_items ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<TransferItemEntity>>

    @Query("SELECT * FROM transfer_items WHERE direction = 'SENT' ORDER BY timestamp DESC LIMIT 50")
    suspend fun getRecentSentItems(): List<TransferItemEntity>

    @Query("SELECT * FROM transfer_items WHERE transferUid = :uid LIMIT 1")
    suspend fun findByUid(uid: String): TransferItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: TransferItemEntity): Long

    @Query("UPDATE transfer_items SET status = :status, progress = :progress WHERE transferUid = :uid")
    suspend fun updateProgress(uid: String, status: String, progress: Float)

    @Query("DELETE FROM transfer_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM transfer_items")
    suspend fun clearAll()
}
