package com.mflegend.flamelauncher.catalog

/**
 * A file the install would add to the selected game tree.
 *
 * [storageKey] identifies the final destination, not the source URL. Repeated
 * content-addressed objects must use the same key so they are counted once.
 * Materialized copies use their own destination key because each copy consumes
 * additional storage even when it shares source bytes with another file.
 */
internal data class InstallStorageArtifact(
    val storageKey: String,
    val sizeBytes: Long,
    val kind: Kind,
    val verifiedReusable: Boolean = false
) {
    enum class Kind { DOWNLOAD, MATERIALIZATION }
}

internal data class InstallStorageEstimate(
    val downloadBytes: Long,
    val materializationBytes: Long,
    val largestStagedFileBytes: Long,
    val safetyMarginBytes: Long
) {
    val additionalBytes: Long
        get() = safeAdd(downloadBytes, materializationBytes)

    /** Final new data plus one in-flight temporary file and a conservative reserve. */
    val requiredAvailableBytes: Long
        get() = safeAdd(safeAdd(additionalBytes, largestStagedFileBytes), safetyMarginBytes)

    private fun safeAdd(left: Long, right: Long): Long {
        require(left >= 0 && right >= 0 && left <= Long.MAX_VALUE - right) {
            "Storage estimate exceeds the supported byte range."
        }
        return left + right
    }
}

internal sealed interface InstallStorageDecision {
    data class Sufficient(val requiredBytes: Long, val availableBytes: Long) : InstallStorageDecision
    data class Insufficient(val requiredBytes: Long, val availableBytes: Long) : InstallStorageDecision
    data class Unknown(val requiredBytes: Long) : InstallStorageDecision
}

/**
 * Pure, fail-closed arithmetic for the SAF install storage preflight.
 *
 * Provider capacity is deliberately supplied by the caller. A missing or
 * invalid reading remains Unknown; this policy never assumes it is sufficient.
 */
internal object InstallStoragePreflight {
    const val MINIMUM_RESERVE_BYTES = 32L * 1024L * 1024L

    fun estimate(
        artifacts: Iterable<InstallStorageArtifact>,
        safetyMarginBytes: Long = MINIMUM_RESERVE_BYTES
    ): InstallStorageEstimate {
        require(safetyMarginBytes >= MINIMUM_RESERVE_BYTES) {
            "The storage safety margin cannot be smaller than 32 MiB."
        }

        val unique = LinkedHashMap<String, InstallStorageArtifact>()
        artifacts.forEach { artifact ->
            require(artifact.storageKey.isNotBlank()) { "Storage artifact key is required." }
            require(artifact.sizeBytes >= 0) { "Storage artifact size cannot be negative." }
            val previous = unique[artifact.storageKey]
            if (previous == null) {
                unique[artifact.storageKey] = artifact
            } else {
                require(previous.sizeBytes == artifact.sizeBytes && previous.kind == artifact.kind) {
                    "Conflicting storage declarations share destination key: ${artifact.storageKey}"
                }
                // A verified destination is reusable regardless of how many
                // metadata references point to the same content-addressed file.
                if (artifact.verifiedReusable && !previous.verifiedReusable) {
                    unique[artifact.storageKey] = previous.copy(verifiedReusable = true)
                }
            }
        }

        var downloads = 0L
        var materializations = 0L
        var largestStaged = 0L
        unique.values.filterNot { it.verifiedReusable }.forEach { artifact ->
            when (artifact.kind) {
                InstallStorageArtifact.Kind.DOWNLOAD ->
                    downloads = safeAdd(downloads, artifact.sizeBytes)
                InstallStorageArtifact.Kind.MATERIALIZATION ->
                    materializations = safeAdd(materializations, artifact.sizeBytes)
            }
            largestStaged = maxOf(largestStaged, artifact.sizeBytes)
        }

        return InstallStorageEstimate(
            downloadBytes = downloads,
            materializationBytes = materializations,
            largestStagedFileBytes = largestStaged,
            safetyMarginBytes = safetyMarginBytes
        )
    }

    fun evaluate(estimate: InstallStorageEstimate, availableBytes: Long?): InstallStorageDecision {
        val required = estimate.requiredAvailableBytes
        if (availableBytes == null || availableBytes < 0) {
            return InstallStorageDecision.Unknown(required)
        }
        return if (availableBytes >= required) {
            InstallStorageDecision.Sufficient(required, availableBytes)
        } else {
            InstallStorageDecision.Insufficient(required, availableBytes)
        }
    }

    private fun safeAdd(left: Long, right: Long): Long {
        require(left >= 0 && right >= 0 && left <= Long.MAX_VALUE - right) {
            "Storage estimate exceeds the supported byte range."
        }
        return left + right
    }
}
