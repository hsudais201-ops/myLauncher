package com.mflegend.flamelauncher.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads capacity only when a SAF provider explicitly exposes COLUMN_AVAILABLE_BYTES.
 *
 * A missing column/value, negative value, provider exception, or revoked URI is
 * UNKNOWN. Never substitute filesystem-wide StatFs data: the selected tree may
 * be backed by a remote or virtual provider.
 */
sealed interface SafCapacityResult {
    data class Known(val availableBytes: Long) : SafCapacityResult
    data class Unknown(val reason: Reason) : SafCapacityResult

    enum class Reason {
        COLUMN_UNSUPPORTED,
        VALUE_UNAVAILABLE,
        INVALID_VALUE,
        PERMISSION_OR_PROVIDER_ERROR
    }
}

class SafStorageCapacityReader(
    private val contentResolver: ContentResolver
) {
    suspend fun read(treeUri: Uri): SafCapacityResult = withContext(Dispatchers.IO) {
        try {
            val documentId = DocumentsContract.getTreeDocumentId(treeUri)
            val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
            contentResolver.query(
                documentUri,
                arrayOf(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES),
                null,
                null,
                null
            )?.use { cursor ->
                val column = cursor.getColumnIndex(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES)
                if (column < 0) {
                    return@withContext SafCapacityResult.Unknown(
                        SafCapacityResult.Reason.COLUMN_UNSUPPORTED
                    )
                }
                if (!cursor.moveToFirst() || cursor.isNull(column)) {
                    return@withContext SafCapacityResult.Unknown(
                        SafCapacityResult.Reason.VALUE_UNAVAILABLE
                    )
                }
                val bytes = cursor.getLong(column)
                if (bytes < 0L) {
                    SafCapacityResult.Unknown(SafCapacityResult.Reason.INVALID_VALUE)
                } else {
                    SafCapacityResult.Known(bytes)
                }
            } ?: SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE)
        } catch (_: Exception) {
            // SAF providers are external and may throw for stale or revoked trees.
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            )
        }
    }
}
