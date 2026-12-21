package com.mflegend.flamelauncher.storage

/**
 * Pure, provider-independent storage preflight estimation for an install.
 *
 * The caller must supply only files that are not already verified and reusable.
 * [InstallArtifact.contentKey] should be a stable content hash when available;
 * otherwise it must be a unique key for that artifact.
 */
data class InstallArtifact(
    val contentKey: String,
    val sizeBytes: Long,
    /** Exact Minecraft-relative destination path, when sourced from a manifest. */
    val relativePath: String? = null,
    /** Validated HTTPS download URL, when this artifact still needs downloading. */
    val downloadUrl: String? = null
)

data class StoragePreflightEstimate(
    val additionalBytes: Long,
    val availableBytes: Long?,
    val status: Status
) {
    enum class Status { SUFFICIENT, INSUFFICIENT, UNKNOWN_CAPACITY, INVALID_METADATA }
}

object StoragePreflight {
    /**
     * Removes artifacts whose content keys are already present in the verified,
     * reusable set. Callers must add a key only after hash/size verification;
     * merely finding a file with a matching name is not sufficient.
     *
     * Invalid blank keys are deliberately retained so estimate() can reject
     * malformed metadata instead of silently dropping it as reusable.
     */
    fun missingArtifacts(
        candidates: List<InstallArtifact>,
        verifiedReusableContentKeys: Set<String>
    ): List<InstallArtifact> {
        // Validate manifest consistency before excluding reusable content. If a key
        // has conflicting sizes, retain every row so estimate() rejects the manifest
        // instead of silently hiding the conflict behind the reusable-key set.
        val conflictingKeys = candidates
            .filter { it.contentKey.isNotBlank() && it.sizeBytes >= 0L }
            .groupBy { it.contentKey }
            .filterValues { rows -> rows.map { it.sizeBytes }.distinct().size > 1 }
            .keys

        return candidates.filter { artifact ->
            artifact.contentKey.isBlank() ||
                artifact.sizeBytes < 0L ||
                artifact.contentKey in conflictingKeys ||
                artifact.contentKey !in verifiedReusableContentKeys
        }
    }

    private const val FIXED_SAFETY_MARGIN_BYTES = 16L * 1024 * 1024
    private const val SAFETY_MARGIN_PERCENT = 10L

    /**
     * Estimates final downloaded bytes, one largest-file staging copy (SAF
     * temporary-document promotion can briefly retain both copies), and a
     * conservative safety margin. Duplicate content keys are counted once.
     *
     * Repeated keys must describe the same content size. Conflicting sizes
     * indicate inconsistent metadata and are rejected rather than guessed.
     * A null capacity means the provider could not give a trustworthy reading.
     */
    fun estimate(
        missingArtifacts: List<InstallArtifact>,
        availableBytes: Long?
    ): StoragePreflightEstimate {
        if (availableBytes != null && availableBytes < 0L) {
            return invalid(availableBytes)
        }
        if (missingArtifacts.any { it.contentKey.isBlank() || it.sizeBytes < 0L }) {
            return invalid(availableBytes)
        }

        val groupedArtifacts = missingArtifacts.groupBy { it.contentKey }
        if (groupedArtifacts.values.any { duplicates -> duplicates.map { it.sizeBytes }.distinct().size > 1 }) {
            return invalid(availableBytes)
        }
        val uniqueArtifacts = groupedArtifacts.values.map { duplicates -> duplicates.first().sizeBytes }

        val downloadBytes = uniqueArtifacts.fold(0L) { total, size ->
            if (Long.MAX_VALUE - total < size) return invalid(availableBytes)
            total + size
        }
        val largestStagingCopy = uniqueArtifacts.maxOrNull() ?: 0L
        val percentageMargin = downloadBytes / 10L +
            if (downloadBytes % 10L == 0L) 0L else 1L
        val margin = maxOf(FIXED_SAFETY_MARGIN_BYTES, percentageMargin)
        if (Long.MAX_VALUE - downloadBytes < largestStagingCopy) return invalid(availableBytes)
        val withStaging = downloadBytes + largestStagingCopy
        if (Long.MAX_VALUE - withStaging < margin) return invalid(availableBytes)
        val requiredBytes = withStaging + margin

        val status = when {
            availableBytes == null -> StoragePreflightEstimate.Status.UNKNOWN_CAPACITY
            availableBytes < requiredBytes -> StoragePreflightEstimate.Status.INSUFFICIENT
            else -> StoragePreflightEstimate.Status.SUFFICIENT
        }
        return StoragePreflightEstimate(requiredBytes, availableBytes, status)
    }

    /**
     * Adapts the SAF reader result without treating unknown capacity as free space.
     * Known negative values are passed to the estimator so they become INVALID_METADATA.
     */
    fun estimate(
        missingArtifacts: List<InstallArtifact>,
        capacity: SafCapacityResult
    ): StoragePreflightEstimate = estimate(
        missingArtifacts,
        availableBytes = when (capacity) {
            is SafCapacityResult.Known -> capacity.availableBytes
            is SafCapacityResult.Unknown -> null
        }
    )

    private fun invalid(availableBytes: Long?) = StoragePreflightEstimate(
        additionalBytes = 0L,
        availableBytes = availableBytes,
        status = StoragePreflightEstimate.Status.INVALID_METADATA
    )
}


/**
 * User-facing gate for an install coordinator.
 *
 * UNKNOWN_CAPACITY must never be treated as an automatic pass: the coordinator
 * must surface a warning and obtain an explicit user decision before creating
 * any download/staging documents. Known-insufficient and invalid estimates
 * cannot be overridden by that confirmation.
 */
enum class InstallPreflightDecision {
    PROCEED,
    PROCEED_WITH_UNKNOWN_CAPACITY_WARNING,
    REQUIRE_USER_CONFIRMATION,
    BLOCK_INSUFFICIENT_CAPACITY,
    BLOCK_INVALID_METADATA
}

fun StoragePreflightEstimate.decision(userConfirmedUnknownCapacity: Boolean = false): InstallPreflightDecision =
    when (status) {
        StoragePreflightEstimate.Status.SUFFICIENT -> InstallPreflightDecision.PROCEED
        StoragePreflightEstimate.Status.INSUFFICIENT ->
            InstallPreflightDecision.BLOCK_INSUFFICIENT_CAPACITY
        StoragePreflightEstimate.Status.UNKNOWN_CAPACITY ->
            if (userConfirmedUnknownCapacity) {
                InstallPreflightDecision.PROCEED_WITH_UNKNOWN_CAPACITY_WARNING
            } else {
                InstallPreflightDecision.REQUIRE_USER_CONFIRMATION
            }
        StoragePreflightEstimate.Status.INVALID_METADATA ->
            InstallPreflightDecision.BLOCK_INVALID_METADATA
    }
