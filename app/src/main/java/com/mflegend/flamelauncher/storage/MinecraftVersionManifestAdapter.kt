package com.mflegend.flamelauncher.storage

import java.net.URI

/**
 * Minimal, transport-independent projection of Mojang's version metadata.
 * JSON/network parsing belongs to the manifest repository; this adapter only
 * converts validated metadata into the install preflight's artifact model.
 */
data class MinecraftVersionDetail(
    val id: String,
    val client: MinecraftDownload,
    val libraries: List<MinecraftLibrary>,
    val assetIndex: MinecraftDownload?,
    /** Resolved objects from the asset index; hashes deduplicate shared assets. */
    val assetObjects: List<MinecraftDownload> = emptyList(),
    /** True only after every asset-index object has been parsed and validated. */
    val assetObjectsResolved: Boolean = false
)

/**
 * [required] is false only when the current platform/rule evaluation proves
 * this library entry is inapplicable. A required entry with no resolved
 * artifact is incomplete metadata and must block preflight.
 */
data class MinecraftLibrary(
    val artifact: MinecraftDownload?,
    val required: Boolean = true
)

data class MinecraftDownload(
    val url: String,
    val sha1: String,
    val sizeBytes: Long
)

sealed interface MinecraftManifestPlanResult {
    data class Ready(val request: InstallPreflightRequest) : MinecraftManifestPlanResult
    data class Invalid(val reason: Reason) : MinecraftManifestPlanResult

    enum class Reason {
        VERSION_ID_MISMATCH,
        INVALID_VERSION_ID,
        INVALID_DOWNLOAD_URL,
        INVALID_SHA1,
        INVALID_SIZE,
        ASSET_OBJECTS_NOT_RESOLVED,
        UNRESOLVED_REQUIRED_LIBRARY
    }
}

/**
 * Converts a resolved Minecraft Java version detail into preflight inputs.
 * Native classifiers and downloads without a resolved artifact are deliberately
 * not guessed here; a later resolver must supply those concrete artifacts.
 */
fun adaptMinecraftVersionDetail(
    selectedVersionId: String,
    detail: MinecraftVersionDetail,
    capacity: SafCapacityResult,
    verifiedReusableContentKeys: Set<String> = emptySet()
): MinecraftManifestPlanResult {
    if (selectedVersionId.isBlank() || detail.id.isBlank()) {
        return MinecraftManifestPlanResult.Invalid(
            MinecraftManifestPlanResult.Reason.INVALID_VERSION_ID
        )
    }
    if (selectedVersionId != detail.id) {
        return MinecraftManifestPlanResult.Invalid(
            MinecraftManifestPlanResult.Reason.VERSION_ID_MISMATCH
        )
    }
    // The asset-index JSON lists the actual downloadable objects. Counting only
    // the index file would understate required space, so fail closed until resolved.
    if (detail.assetIndex != null && !detail.assetObjectsResolved) {
        return MinecraftManifestPlanResult.Invalid(
            MinecraftManifestPlanResult.Reason.ASSET_OBJECTS_NOT_RESOLVED
        )
    }
    // A missing artifact is skippable only when platform/rule evaluation has
    // explicitly marked that library entry inapplicable. Required libraries
    // (including unresolved native classifiers) must never disappear silently.
    if (detail.libraries.any { it.required && it.artifact == null }) {
        return MinecraftManifestPlanResult.Invalid(
            MinecraftManifestPlanResult.Reason.UNRESOLVED_REQUIRED_LIBRARY
        )
    }

    if (detail.libraries.any { it.required && it.artifact == null }) {
        return MinecraftManifestPlanResult.Invalid(
            MinecraftManifestPlanResult.Reason.UNRESOLVED_REQUIRED_LIBRARY
        )
    }

    val downloads = buildList {
        add(detail.client)
        detail.libraries.mapNotNullTo(this) { it.artifact }
        detail.assetIndex?.let(::add)
        addAll(detail.assetObjects)
    }

    val artifacts = downloads.map { download ->
        if (!isHttpsUrl(download.url)) {
            return MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.INVALID_DOWNLOAD_URL
            )
        }
        if (!download.sha1.matches(Regex("[a-fA-F0-9]{40}"))) {
            return MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.INVALID_SHA1
            )
        }
        if (download.sizeBytes < 0L) {
            return MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.INVALID_SIZE
            )
        }
        InstallArtifact("sha1:${download.sha1.lowercase()}", download.sizeBytes)
    }

    return MinecraftManifestPlanResult.Ready(
        InstallPreflightRequest(
            versionId = detail.id,
            artifacts = artifacts,
            verifiedReusableContentKeys = verifiedReusableContentKeys,
            capacity = capacity
        )
    )
}

private fun isHttpsUrl(value: String): Boolean = try {
    val uri = URI(value)
    uri.scheme.equals("https", ignoreCase = true) &&
        !uri.host.isNullOrBlank() &&
        uri.userInfo == null
} catch (_: Exception) {
    false
}
