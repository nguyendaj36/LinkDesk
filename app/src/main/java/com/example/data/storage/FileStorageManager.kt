package com.example.data.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.example.data.local.TransferItemType
import com.example.data.preferences.LinkDeskSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

data class FileMeta(
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val itemType: TransferItemType
)

data class SavedFileResult(
    val uriString: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val itemType: TransferItemType,
    val savedFolderLabel: String
)

class FileStorageManager(private val context: Context) {

    fun inspectUri(uri: Uri): FileMeta {
        var displayName = "tep_${System.currentTimeMillis()}"
        var size = 0L
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) {
                    cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
                if (sizeIdx >= 0) {
                    size = cursor.getLong(sizeIdx)
                }
            }
        }
        val mime = context.contentResolver.getType(uri)
            ?: guessMimeType(displayName)
        return FileMeta(
            displayName = displayName,
            mimeType = mime,
            sizeBytes = size,
            itemType = classifyMime(mime, displayName)
        )
    }

    fun classifyMime(mimeType: String?, fileName: String): TransferItemType {
        val m = (mimeType ?: guessMimeType(fileName)).lowercase(Locale.ROOT)
        return when {
            m.startsWith("image/") -> TransferItemType.IMAGE
            m.startsWith("video/") -> TransferItemType.VIDEO
            else -> TransferItemType.FILE
        }
    }

    fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        }
        return when (ext) {
            "mp4", "mkv", "mov", "webm", "avi" -> "video/mp4"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "pdf" -> "application/pdf"
            "txt", "md", "log", "py", "json" -> "text/plain"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }
    }

    fun formatTreeUriDisplayName(treeUri: Uri): String {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            when {
                docId.startsWith("primary:") -> {
                    val rel = docId.removePrefix("primary:").ifBlank { "Thư mục gốc" }
                    "Bộ nhớ trong / $rel"
                }
                docId.contains(":") -> {
                    val parts = docId.split(":", limit = 2)
                    "${parts[0]} / ${parts.getOrElse(1) { "" }}"
                }
                else -> docId
            }
        } catch (_: Exception) {
            treeUri.lastPathSegment ?: "Thư mục tùy chỉnh"
        }
    }

    suspend fun saveIncomingStream(
        rawFileName: String,
        rawMimeType: String?,
        inputStream: InputStream,
        expectedBytes: Long,
        settings: LinkDeskSettings,
        onProgress: ((Long, Long) -> Unit)? = null
    ): SavedFileResult = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(rawFileName)
        val mime = rawMimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: guessMimeType(safeName)
        val itemType = classifyMime(mime, safeName)
        val subFolder = if (settings.organizeByType) {
            when (itemType) {
                TransferItemType.IMAGE -> "Images"
                TransferItemType.VIDEO -> "Videos"
                TransferItemType.FILE -> "Files"
                TransferItemType.TEXT -> "Texts"
            }
        } else {
            null
        }

        // Try user-selected SAF directory first if configured
        if (settings.saveTreeUri.isNotBlank()) {
            val safResult = runCatching {
                saveToSafTree(
                    treeUri = Uri.parse(settings.saveTreeUri),
                    baseLabel = settings.saveFolderDisplayName,
                    subFolder = subFolder,
                    fileName = safeName,
                    mimeType = mime,
                    itemType = itemType,
                    inputStream = inputStream,
                    expectedBytes = expectedBytes,
                    onProgress = onProgress
                )
            }.getOrNull()
            if (safResult != null) return@withContext safResult
        }

        // Fallback to MediaStore Downloads/LinkDesk (API 29+) or app external downloads
        saveToDefaultDownloads(
            subFolder = subFolder,
            fileName = safeName,
            mimeType = mime,
            itemType = itemType,
            inputStream = inputStream,
            expectedBytes = expectedBytes,
            onProgress = onProgress
        )
    }

    private fun saveToSafTree(
        treeUri: Uri,
        baseLabel: String,
        subFolder: String?,
        fileName: String,
        mimeType: String,
        itemType: TransferItemType,
        inputStream: InputStream,
        expectedBytes: Long,
        onProgress: ((Long, Long) -> Unit)?
    ): SavedFileResult? {
        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)

        val targetParentUri = if (subFolder != null) {
            findOrCreateSafSubfolder(treeUri, rootDocUri, subFolder) ?: rootDocUri
        } else {
            rootDocUri
        }

        val createdUri = DocumentsContract.createDocument(
            resolver,
            targetParentUri,
            mimeType,
            fileName
        ) ?: return null

        var written = 0L
        resolver.openOutputStream(createdUri)?.use { output ->
            written = copyWithProgress(inputStream, output, expectedBytes, onProgress)
        } ?: return null

        val folderLabel = if (subFolder != null) "$baseLabel / $subFolder" else baseLabel
        return SavedFileResult(
            uriString = createdUri.toString(),
            fileName = fileName,
            mimeType = mimeType,
            sizeBytes = written,
            itemType = itemType,
            savedFolderLabel = folderLabel
        )
    }

    private fun findOrCreateSafSubfolder(treeUri: Uri, parentDocUri: Uri, folderName: String): Uri? {
        val resolver = context.contentResolver
        val parentId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val docId = cursor.getString(0)
                val name = cursor.getString(1)
                val mime = cursor.getString(2)
                if (name.equals(folderName, ignoreCase = true) &&
                    mime == DocumentsContract.Document.MIME_TYPE_DIR
                ) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                }
            }
        }
        return runCatching {
            DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                folderName
            )
        }.getOrNull()
    }

    private fun saveToDefaultDownloads(
        subFolder: String?,
        fileName: String,
        mimeType: String,
        itemType: TransferItemType,
        inputStream: InputStream,
        expectedBytes: Long,
        onProgress: ((Long, Long) -> Unit)?
    ): SavedFileResult {
        val relSub = if (subFolder != null) "LinkDesk/$subFolder" else "LinkDesk"
        val displayFolder = "Downloads/$relSub"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$relSub"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val insertedUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (insertedUri != null) {
                var written = 0L
                resolver.openOutputStream(insertedUri)?.use { out ->
                    written = copyWithProgress(inputStream, out, expectedBytes, onProgress)
                }
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(insertedUri, doneValues, null, null)
                return SavedFileResult(
                    uriString = insertedUri.toString(),
                    fileName = fileName,
                    mimeType = mimeType,
                    sizeBytes = written,
                    itemType = itemType,
                    savedFolderLabel = displayFolder
                )
            }
        }

        val baseDir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir,
            relSub
        ).apply { mkdirs() }
        val targetFile = uniqueFile(baseDir, fileName)
        var written = 0L
        FileOutputStream(targetFile).use { out ->
            written = copyWithProgress(inputStream, out, expectedBytes, onProgress)
        }
        return SavedFileResult(
            uriString = Uri.fromFile(targetFile).toString(),
            fileName = targetFile.name,
            mimeType = mimeType,
            sizeBytes = written,
            itemType = itemType,
            savedFolderLabel = displayFolder
        )
    }

    private fun copyWithProgress(
        input: InputStream,
        output: OutputStream,
        expectedBytes: Long,
        onProgress: ((Long, Long) -> Unit)?
    ): Long {
        val buffer = ByteArray(64 * 1024)
        var totalRead = 0L
        var lastReport = 0L
        while (true) {
            val remaining = if (expectedBytes > 0) expectedBytes - totalRead else buffer.size.toLong()
            if (expectedBytes > 0 && remaining <= 0L) break
            val toRead = if (expectedBytes > 0) minOf(buffer.size.toLong(), remaining).toInt() else buffer.size
            val read = input.read(buffer, 0, toRead)
            if (read <= 0) break
            output.write(buffer, 0, read)
            totalRead += read
            if (onProgress != null && (totalRead - lastReport >= 128 * 1024 || totalRead == expectedBytes)) {
                lastReport = totalRead
                onProgress(totalRead, expectedBytes)
            }
        }
        output.flush()
        onProgress?.invoke(totalRead, if (expectedBytes > 0) expectedBytes else totalRead)
        return totalRead
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$index$ext")
            index++
        }
        return candidate
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
        return cleaned.ifBlank { "linkdesk_${System.currentTimeMillis()}.bin" }
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val units = arrayOf("B", "KB", "MB", "GB")
            var value = bytes.toDouble()
            var idx = 0
            while (value >= 1024.0 && idx < units.lastIndex) {
                value /= 1024.0
                idx++
            }
            return if (idx == 0) "${value.toLong()} B"
            else String.format(Locale.US, "%.1f %s", value, units[idx])
        }
    }
}
