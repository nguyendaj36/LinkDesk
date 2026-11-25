package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "paired_pcs")
data class PairedPcEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val ipAddress: String,
    val port: Int = 8767,
    val pin: String = "",
    val osType: String = "Desktop",
    val pcSavePath: String = "~/Downloads/LinkDesk",
    val lastConnectedAt: Long = System.currentTimeMillis()
)

enum class TransferDirection {
    SENT,
    RECEIVED
}

enum class TransferItemType {
    IMAGE,
    VIDEO,
    FILE,
    TEXT
}

enum class TransferStatus {
    IN_PROGRESS,
    COMPLETED,
    FAILED
}

@Entity(tableName = "transfer_items")
data class TransferItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transferUid: String,
    val direction: String, // TransferDirection.name
    val itemType: String,  // TransferItemType.name
    val title: String,
    val textContent: String = "",
    val mimeType: String = "*/*",
    val fileSizeBytes: Long = 0L,
    val localUri: String = "",
    val savedFolderLabel: String = "",
    val peerName: String = "PC",
    val status: String = TransferStatus.COMPLETED.name,
    val progress: Float = 1f,
    val timestamp: Long = System.currentTimeMillis()
)
