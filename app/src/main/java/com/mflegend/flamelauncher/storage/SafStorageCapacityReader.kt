package com.mflegend.flamelauncher.storage

import android.net.Uri

/**
 * A normal ACTION_OPEN_DOCUMENT_TREE grant does not grant access to the
 * provider's protected roots endpoint. COLUMN_AVAILABLE_BYTES belongs to
 * DocumentsContract.Root, not Document metadata, so querying /root from an
 * ordinary app is not a valid generic SAF capacity check.
 *
 * Until a provider-specific, permission-safe capacity API is available, report
 * capacity as unknown. The install decision gate then requires explicit user
 * confirmation instead of silently assuming there is enough space.
 */
sealed interface SafCapacityResult {
    data class Known(val availableBytes: Long) : SafCapacityResult
    data class Unknown(val reason: Reason) : SafCapacityResult

    enum class Reason {
        CAPACITY_NOT_EXPOSED_BY_TREE_GRANT,
        VALUE_UNAVAILABLE,
        INVALID_VALUE,
        PERMISSION_OR_PROVIDER_ERROR
    }
}

class SafStorageCapacityReader {
    suspend fun read(treeUri: Uri): SafCapacityResult {
        // Validate that the caller supplied a SAF content URI, but do not query
        // the protected roots table using a tree grant.
        if (treeUri.scheme != "content" || treeUri.authority.isNullOrBlank()) {
            return SafCapacityResult.Unknown(
                SafCapacityResult.Reason.PERMISSION_OR_PROVIDER_ERROR
            )
        }
        return SafCapacityResult.Unknown(
            SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
        )
    }
}
