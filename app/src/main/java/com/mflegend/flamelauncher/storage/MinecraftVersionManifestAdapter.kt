package com.mflegend.flamelauncher.storage

import java.net.URI

/**
 * Minimal, transport-independent projection of Mojang's version metadata.
 * JSON/network parsing belongs to the manifest repository; this adapter only
 * converts validated metadata into install artifacts and their exact SAF paths.
 */
data class MinecraftVersionDetail(
    val id: String,
    val client: MinecraftDownload,
    val libraries: List<MinecraftLibrary>,
    val assetIndex: MinecraftDownload?,
    /** Resolved objects from the asset index; hashes deduplicate shared assets. */
    val assetObjects: List<MinecraftDownload> = emptyList(),
    /** True only after every asset-index object has been parsed and validated. */
    val assetObjectsResolved: Boolean = false,
    /** Mojang asset-index identifier, used under assets/indexes/. */
    val assetIndexId: String? = null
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

/** relativePath is required for library artifacts and is ignored for derived paths. */
data class MinecraftDownload(
    val url: String,
    val sha1: String,
    val sizeBytes: Long,
    val relativePath: String? = null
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
        UNRESOLVED_REQUIRED_LIBRARY,
        MISSING_LIBRARY_PATH,
        MISSING_ASSET_INDEX_ID,
        INVALID_ARTIFACT_PATH,
        DUPLICATE_ARTIFACT_PATH
    }
}

/**
 * Converts a resolved Minecraft Java version detail into preflight inputs.
 * Native classifiers and downloads without a resolved artifact are deliberately
 * not guessed here; a later resolver must supply those concrete artifacts.
 *
 * Exact relative paths are carried into the request so SAF reuse checks can
 * match the selected tree by full path, never by basename or content hash alone.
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
    if (detail.assetIndex != null && !detail.assetObjectsResolved) {
        return MinecraftManifestPlanResult.Invalid(
            MinecraftManifestPlanResult.Reason.ASSET_OBJECTS_NOT_RESOLVED
        )
    }
    if (detail.libraries.any { it.required && it.artifact == null }) {
        return MinecraftManifestPlanResult.Invalid(
            MinecraftManifestPlanResult.Reason.UNRESOLVED_REQUIRED_LIBRARY
        )
    }
    if (detail.assetIndex != null && detail.assetIndexId.isNullOrBlank()) {
        return MinecraftManifestPlanResult.Invalid(
            MinecraftManifestPlanResult.Reason.MISSING_ASSET_INDEX_ID
        )
    }

    val pathDownloads = mutableListOf<Pair<String, MinecraftDownload>>()
    pathDownloads += "versions/${detail.id}/${detail.id}.jar" to detail.client
    for (library in detail.libraries) {
        val artifact = library.artifact ?: continue
        val path = artifact.relativePath
            ?: return MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.MISSING_LIBRARY_PATH
            )
        pathDownloads += path to artifact
    }
    detail.assetIndex?.let { index ->
        pathDownloads += "assets/indexes/${detail.assetIndexId}.json" to index
    }
    for (asset in detail.assetObjects) {
        val hash = asset.sha1.lowercase()
        pathDownloads += "assets/objects/${hash.take(2)}/$hash" to asset
    }

    val expectedByPath = linkedMapOf<String, InstallArtifact>()
    for ((path, download) in pathDownloads) {
        if (!isSafeRelativeArtifactPath(path)) {
            return MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.INVALID_ARTIFACT_PATH
            )
        }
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
        val artifact = InstallArtifact(\n            contentKey = "sha1:${download.sha1.lowercase()}",\n            sizeBytes = download.sizeBytes,\n            relativePath = path,\n            downloadUrl = download.url\n        )
        if (path in expectedByPath) {
            return MinecraftManifestPlanResult.Invalid(
                MinecraftManifestPlanResult.Reason.DUPLICATE_ARTIFACT_PATH
            )
        }
        expectedByPath[path] = artifact
    }

    val artifacts = expectedByPath.values.toList()
    return MinecraftManifestPlanResult.Ready(
        InstallPreflightRequest(
            versionId = detail.id,
            artifacts = artifacts,
            verifiedReusableContentKeys = verifiedReusableContentKeys,
            capacity = capacity,
            expectedArtifactsByRelativePath = expectedByPath
        )
    )
}

private fun isSafeRelativeArtifactPath(path: String): Boolean {
    if (path.isBlank() || path.startsWith('/') || '\\' in path) return false
    val segments = path.split('/')
    return segments.all { it.isNotBlank() && it != "." && it != ".." }
}

private fun isHttpsUrl(value: String): Boolean = try {
    val uri = URI(value)
    uri.scheme.equals("https", ignoreCase = true) &&
        !uri.host.isNullOrBlank() &&
        uri.userInfo == null
} catch (_: Exception) {
    false
}
