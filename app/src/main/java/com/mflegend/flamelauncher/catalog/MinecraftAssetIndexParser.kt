package com.mflegend.flamelauncher.catalog

import org.json.JSONObject

/** One content-addressed object referenced by a Mojang asset index. */
internal data class MinecraftAssetObject(
    val hash: String,
    val size: Long,
    val relativePath: String
)

/**
 * Parses the objects map from a Mojang asset-index document.
 *
 * The resulting paths use Mojang's SHA-1 layout (objects/ab/hash). Repeated
 * hashes are represented once, so aliases in the index are never double-counted.
 * This class does not perform I/O or claim that an existing object is verified.
 */
internal object MinecraftAssetIndexParser {
    fun parse(json: String): List<MinecraftAssetObject> {
        val root = JSONObject(json)
        val objects = root.optJSONObject("objects")
            ?: throw IllegalArgumentException("Asset index is missing its objects map.")

        val byHash = linkedMapOf<String, MinecraftAssetObject>()
        val keys = objects.keys()
        while (keys.hasNext()) {
            val logicalName = keys.next()
            require(logicalName.isNotBlank()) { "Asset index contains a blank logical name." }
            val descriptor = objects.getJSONObject(logicalName)
            val hash = descriptor.optString("hash").trim().lowercase()
            requireSha1Value(hash, "asset object")
            val rawSize = descriptor.opt("size")
            require(rawSize is Int || rawSize is Long) {
                "Asset object $logicalName must declare size as a whole JSON integer."
            }
            val size = (rawSize as Number).toLong()
            require(size >= 0L) { "Asset object $logicalName has an invalid size." }

            val objectPath = "objects/${hash.substring(0, 2)}/$hash"
            val candidate = MinecraftAssetObject(hash, size, objectPath)
            val previous = byHash[hash]
            require(previous == null || previous.size == size) {
                "Asset index declares conflicting sizes for content hash $hash."
            }
            if (previous == null) byHash[hash] = candidate
        }
        return byHash.values.toList()
    }
}
