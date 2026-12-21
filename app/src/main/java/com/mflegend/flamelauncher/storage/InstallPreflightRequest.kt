package com.mflegend.flamelauncher.storage

/**
 * Immutable inputs needed to estimate one Minecraft version installation.
 *
 * [verifiedReusableContentKeys] must contain only artifacts whose content has
 * already been verified. A filename match alone must never be added here.
 */
data class InstallPreflightRequest(
    val versionId: String,
    val artifacts: List<InstallArtifact>,
    val verifiedReusableContentKeys: Set<String>,
    val capacity: SafCapacityResult,
    /** Exact Minecraft-relative paths used to map expected artifacts into SAF. */
    val expectedArtifactsByRelativePath: Map<String, InstallArtifact> = emptyMap()
)

/** A prepared, side-effect-free plan. Preparing it never creates SAF documents. */
data class InstallPreflightPlan(
    val versionId: String,
    val missingArtifacts: List<InstallArtifact>,
    val estimate: StoragePreflightEstimate
)

/** Builds the storage plan from a single version's manifest and verified cache. */
fun prepareInstallPreflight(request: InstallPreflightRequest): InstallPreflightPlan {
    val missing = StoragePreflight.missingArtifacts(
        request.artifacts,
        request.verifiedReusableContentKeys
    )
    val estimate = if (request.versionId.isBlank()) {
        StoragePreflightEstimate(
            additionalBytes = 0L,
            availableBytes = (request.capacity as? SafCapacityResult.Known)?.availableBytes,
            status = StoragePreflightEstimate.Status.INVALID_METADATA
        )
    } else {
        StoragePreflight.estimate(missing, request.capacity)
    }
    return InstallPreflightPlan(
        versionId = request.versionId,
        missingArtifacts = missing,
        estimate = estimate
    )
}
