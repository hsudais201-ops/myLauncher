package com.mflegend.flamelauncher.storage

import org.json.JSONObject

/** Strict decoder for the top-level Mojang asset-index "objects" map. */
sealed interface MinecraftAssetIndexDocumentResult {
    data class Ready(val objects: List<MinecraftAssetIndexObject>) : MinecraftAssetIndexDocumentResult
    data class Invalid(val reason: Reason) : MinecraftAssetIndexDocumentResult

    enum class Reason {
        MALFORMED_JSON,
        MISSING_OBJECTS_MAP,
        INVALID_OBJECT_ENTRY,
        INVALID_HASH_TYPE,
        INVALID_SIZE_TYPE
    }
}

/**
 * Parses an already-fetched asset-index response body. HTTP retrieval remains
 * the repository's responsibility. Hash format and duplicate-content rules
 * are delegated to the existing resolver so preflight cannot accept bad data.
 */
fun parseMinecraftAssetIndexDocument(json: String): MinecraftAssetIndexDocumentResult {
    val root = try {
        JSONObject(json)
    } catch (_: Exception) {
        return MinecraftAssetIndexDocumentResult.Invalid(
            MinecraftAssetIndexDocumentResult.Reason.MALFORMED_JSON
        )
    }

    val objectMap = root.opt("objects") as? JSONObject
        ?: return MinecraftAssetIndexDocumentResult.Invalid(
            MinecraftAssetIndexDocumentResult.Reason.MISSING_OBJECTS_MAP
        )

    val decoded = mutableListOf<MinecraftAssetIndexObject>()
    val keys = objectMap.keys()
    while (keys.hasNext()) {
        val logicalName = keys.next()
        val entry = objectMap.opt(logicalName) as? JSONObject
            ?: return MinecraftAssetIndexDocumentResult.Invalid(
                MinecraftAssetIndexDocumentResult.Reason.INVALID_OBJECT_ENTRY
            )

        val hash = entry.opt("hash")
        if (hash !is String) {
            return MinecraftAssetIndexDocumentResult.Invalid(
                MinecraftAssetIndexDocumentResult.Reason.INVALID_HASH_TYPE
            )
        }

        val rawSize = entry.opt("size")
        if (rawSize !is Number) {
            return MinecraftAssetIndexDocumentResult.Invalid(
                MinecraftAssetIndexDocumentResult.Reason.INVALID_SIZE_TYPE
            )
        }
        val size = rawSize.toString().toLongOrNull()
            ?: return MinecraftAssetIndexDocumentResult.Invalid(
                MinecraftAssetIndexDocumentResult.Reason.INVALID_SIZE_TYPE
            )

        decoded += MinecraftAssetIndexObject(logicalName, hash, size)
    }

    return when (val resolution = resolveMinecraftAssetIndexObjects(decoded)) {
        is MinecraftAssetIndexResolution.Ready ->
            MinecraftAssetIndexDocumentResult.Ready(decoded.sortedBy { it.logicalName })
        is MinecraftAssetIndexResolution.Invalid ->
            MinecraftAssetIndexDocumentResult.Invalid(
                when (resolution.reason) {
                    MinecraftAssetIndexResolution.Reason.INVALID_SIZE ->
                        MinecraftAssetIndexDocumentResult.Reason.INVALID_SIZE_TYPE
                    MinecraftAssetIndexResolution.Reason.EMPTY_LOGICAL_NAME,
                    MinecraftAssetIndexResolution.Reason.INVALID_SHA1,
                    MinecraftAssetIndexResolution.Reason.CONFLICTING_SIZE_FOR_HASH ->
                        MinecraftAssetIndexDocumentResult.Reason.INVALID_OBJECT_ENTRY
                }
            )
    }
}
