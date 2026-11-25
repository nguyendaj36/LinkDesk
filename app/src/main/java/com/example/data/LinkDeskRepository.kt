package com.example.data

import com.example.data.local.PairedPcDao
import com.example.data.local.PairedPcEntity
import com.example.data.local.TransferItemDao
import com.example.data.local.TransferItemEntity
import kotlinx.coroutines.flow.Flow

class LinkDeskRepository(
    private val pairedPcDao: PairedPcDao,
    private val transferItemDao: TransferItemDao
) {
    val pairedPcs: Flow<List<PairedPcEntity>> = pairedPcDao.observeAll()
    val transferItems: Flow<List<TransferItemEntity>> = transferItemDao.observeAll()

    suspend fun saveOrUpdatePc(pc: PairedPcEntity): PairedPcEntity {
        val existing = pairedPcDao.findByEndpoint(pc.ipAddress, pc.port)
        val merged = if (existing != null) {
            existing.copy(
                name = pc.name.ifBlank { existing.name },
                pin = pc.pin.ifBlank { existing.pin },
                osType = pc.osType.ifBlank { existing.osType },
                pcSavePath = pc.pcSavePath.ifBlank { existing.pcSavePath },
                lastConnectedAt = System.currentTimeMillis()
            )
        } else {
            pc.copy(lastConnectedAt = System.currentTimeMillis())
        }
        val id = pairedPcDao.upsert(merged)
        return merged.copy(id = if (merged.id == 0L) id else merged.id)
    }

    suspend fun updatePcSavePath(id: Long, path: String) {
        if (id > 0L) pairedPcDao.updatePcSavePath(id, path)
    }

    suspend fun deletePc(id: Long) = pairedPcDao.deleteById(id)

    suspend fun recordTransfer(item: TransferItemEntity): Long = transferItemDao.insert(item)

    suspend fun updateTransferProgress(uid: String, status: String, progress: Float) =
        transferItemDao.updateProgress(uid, status, progress)

    suspend fun deleteTransfer(id: Long) = transferItemDao.deleteById(id)

    suspend fun clearTransfers() = transferItemDao.clearAll()
}
