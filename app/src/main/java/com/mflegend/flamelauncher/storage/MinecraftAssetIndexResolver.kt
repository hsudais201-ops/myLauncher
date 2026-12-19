package com.mflegend.flamelauncher.storage

/**
 * One entry decoded from Mojang's asset-index JSON "objects" map.
 * The JSON parser/network layer supplies these values; this resolver performs
 * validation and converts them into content-addressed download descriptors.
 */
data class MinecraftAssetIndexObject(
    val logicalName: String,
    val hash: String,
    val sizeBytes: Long
)

sealed interface MinecraftAssetIndexResolution {
    data class Ready(val downloads: List<MinecraftDownload>) : MinecraftAssetIndexResolution
    data class Invalid(val reason: Reason) : MinecraftAssetIndexResolution

    enum class Reason {
        EMPTY_LOGICAL_NAME,
        INVALID_SHA1,
        INVALID_SIZE,
        CONFLICTING_SIZE_FOR_HASH
    }
}

/**
 * Resolves a fully decoded asset-index object map into Mojang object URLs.
 *
 * Objects are sorted by logical name for deterministic plans, then deduplicated
 * by SHA-1 because distinct logical names may share identical content. A hash
 * repeated with different sizes is rejected rather than underestimating space.
 */
fun resolveMinecraftAssetIndexObjects(
    objects: Collection<MinecraftAssetIndexObject>
): MinecraftAssetIndexResolution {
    if (objects.any { it.logicalName.isBlank() }) {
        return MinecraftAssetIndexResolution.Invalid(
            MinecraftAssetIndexResolution.Reason.EMPTY_LOGICAL_NAME
        )
    }
    if (objects.any { !it.hash.matches(Regex("[a-fA-F0-9]{40}")) }) {
        return MinecraftAssetIndexResolution.Invalid(
            MinecraftAssetIndexResolution.Reason.INVALID_SHA1
        )
    }
    if (objects.any { it.sizeBytes < 0L }) {
        return MinecraftAssetIndexResolution.Invalid(
            MinecraftAssetIndexResolution.Reason.INVALID_SIZE
        )
    }

    val normalized = objects.map { it.copy(hash = it.hash.lowercase()) }
    val byHash = normalized.groupBy { it.hash }
    if (byHash.values.any { entries -> entries.map { it.sizeBytes }.distinct().size > 1 }) {
        return MinecraftAssetIndexResolution.Invalid(
            MinecraftAssetIndexResolution.Reason.CONFLICTING_SIZE_FOR_HASH
        )
    }

    val downloads = byHash.entries
        .sortedBy { (_, entries) -> entries.minOf { it.logicalName } }
        .map { (hash, entries) ->
            MinecraftDownload(
                url = "https://resources.download.minecraft.net/${hash.take(2)}/$hash",
                sha1 = hash,
                sizeBytes = entries.first().sizeBytes
            )
        }
    return MinecraftAssetIndexResolution.Ready(downloads)
}
