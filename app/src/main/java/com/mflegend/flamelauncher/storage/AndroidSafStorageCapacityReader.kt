package com.mflegend.flamelauncher.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads capacity available through the selected SAF tree grant.
 *
 * Android's standard DocumentsProvider root metadata (including
 * COLUMN_AVAILABLE_BYTES) is returned by queryRoots(), but an app's
 * ACTION_OPEN_DOCUMENT_TREE grant authorizes the selected tree and its
 * descendants, not direct access to the provider's protected roots endpoint.
 * Therefore the generic SAF adapter must not call buildRootsUri/queryRoots:
 * doing so is a privileged provider call and normally fails for third-party apps.
 *
 * Without a provider-specific, explicitly authorized capacity API, report
 * capacity as unknown. The existing preflight decision gate then asks the user
 * before staging downloads; it must never treat unknown as sufficient.
 */
class AndroidSafStorageCapacityReader {
    private val reader = SafStorageCapacityReader()

    suspend fun read(treeUri: String): SafCapacityResult = withContext(Dispatchers.IO) {
        reader.read(treeUri)
    }
}
