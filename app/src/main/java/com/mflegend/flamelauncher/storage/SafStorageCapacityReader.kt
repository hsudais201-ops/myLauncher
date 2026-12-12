package com.mflegend.flamelauncher.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads capacity from the SAF roots table, where COLUMN_AVAILABLE_BYTES is defined.
 * A tree URI identifies its provider root; querying the document URI is incorrect
 * because root-only columns are not part of DocumentsContract.Document metadata.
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

internal fun capacityForRoot(
    requestedRootId: String,
    rootRows: List<Pair<String, Long?>>
): SafCapacityResult {
    val row = rootRows.firstOrNull { it.first == requestedRootId }
        ?: return SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE)
    val bytes = row.second
        ?: return SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE)
    return if (bytes < 0L) {
        SafCapacityResult.Unknown(SafCapacityResult.Reason.INVALID_VALUE)
    } else {
        SafCapacityResult.Known(bytes)
    }
}

class SafStorageCapacityReader(
    private val contentResolver: ContentResolver
) {
    suspend fun read(treeUri: Uri): SafCapacityResult = withContext(Dispatchers.IO) {
        try {
            val authority = treeUri.authority
                ?: return@withContext SafCapacityResult.Unknown(
                    SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
                )
            val rootId = DocumentsContract.getRootId(treeUri)
            val projection = arrayOf(
                DocumentsContract.Root.COLUMN_ROOT_ID,
                DocumentsContract.Root.COLUMN_AVAILABLE_BYTES
            )
            contentResolver.query(
                DocumentsContract.buildRootsUri(authority),
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val rootIdColumn = cursor.getColumnIndex(DocumentsContract.Root.COLUMN_ROOT_ID)
                val bytesColumn = cursor.getColumnIndex(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES)
                if (rootIdColumn < 0 || bytesColumn < 0) {
                    return@withContext SafCapacityResult.Unknown(
                        SafCapacityResult.Reason.COLUMN_UNSUPPORTED
                    )
                }
                val rows = buildList {
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(rootIdColumn) ?: continue
                        val bytes = if (cursor.isNull(bytesColumn)) null else cursor.getLong(bytesColumn)
                        add(id to bytes)
                    }
                }
                capacityForRoot(rootId, rows)
            } ?: SafCapacityResult.Unknown(SafCapacityResult.Reason.VALUE_UNAVAILABLE)
        } catch (_: Exception) {
            // SAF providers are external and may throw for stale or revoked trees.
            SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            )
        }
    }
}
