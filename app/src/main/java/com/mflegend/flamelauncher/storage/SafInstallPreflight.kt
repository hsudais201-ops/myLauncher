package com.mflegend.flamelauncher.storage

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pure projection of an Android persisted URI permission for testable grant checks. */
data class SafPersistedReadGrant(
    val uri: String,
    val canRead: Boolean,
    val canWrite: Boolean = false
)

sealed interface SafInstallPreflightResult {
    data class Ready(
        val plan: InstallPreflightPlan,
        val reuseScan: VerifiedArtifactReuseScan
    ) : SafInstallPreflightResult

    data object MissingPersistedReadGrant : SafInstallPreflightResult
    data object MissingPersistedWriteGrant : SafInstallPreflightResult
    data object ProviderUnavailable : SafInstallPreflightResult
}

/** Checks that the exact selected tree still has a persisted read grant. */
fun hasPersistedReadGrant(
    selectedTreeUri: String,
    grants: Collection<SafPersistedReadGrant>
): Boolean = grants.any { it.uri == selectedTreeUri && it.canRead }

/** A writable grant is required before any installation document can be created. */
fun hasPersistedWriteGrant(
    selectedTreeUri: String,
    grants: Collection<SafPersistedReadGrant>
): Boolean = grants.any { it.uri == selectedTreeUri && it.canRead && it.canWrite }

/**
 * Runs the SAF scan and storage estimate as one preflight operation.
 *
 * The persisted grant is checked before provider access. Tree enumeration
 * and document reads run on IO. A standard tree grant does not authorize a
 * direct query of the provider's protected roots endpoint, so generic Android
 * SAF capacity remains unknown and must pass through the explicit
 * user-confirmation gate.
 *
 * Cancellation is propagated, and provider failures never return a partial
 * reusable set or a falsely sufficient capacity result.
 */
suspend fun prepareSafInstallPreflight(
    context: Context,
    treeUri: Uri,
    request: InstallPreflightRequest
): SafInstallPreflightResult {
    val grants = context.contentResolver.persistedUriPermissions.map { permission ->
        SafPersistedReadGrant(
            uri = permission.uri.toString(),
            canRead = permission.isReadPermission,
            canWrite = permission.isWritePermission
        )
    }
    if (!hasPersistedReadGrant(treeUri.toString(), grants)) {
        return SafInstallPreflightResult.MissingPersistedReadGrant
    }
    if (!hasPersistedWriteGrant(treeUri.toString(), grants)) {
        return SafInstallPreflightResult.MissingPersistedWriteGrant
    }

    return try {
        withContext(Dispatchers.IO) {
            val reuseScan = SafDocumentTreeReader.scanReusableArtifacts(
                contentResolver = context.contentResolver,
                treeUri = treeUri,
                expectedArtifactsByRelativePath = request.expectedArtifactsByRelativePath
            )
            val capacity = AndroidSafStorageCapacityReader().read(treeUri.toString())
            val prepared = prepareInstallPreflight(
                request.copy(
                    verifiedReusableContentKeys =
                        request.verifiedReusableContentKeys + reuseScan.verifiedContentKeys,
                    capacity = capacity
                )
            )
            SafInstallPreflightResult.Ready(prepared, reuseScan)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        SafInstallPreflightResult.ProviderUnavailable
    }
}
