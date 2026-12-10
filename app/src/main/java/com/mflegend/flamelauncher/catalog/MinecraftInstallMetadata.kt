package com.mflegend.flamelauncher.catalog

import org.json.JSONArray
import org.json.JSONObject

internal data class MinecraftLibraryArtifact(
    val name: String,
    val path: String,
    val url: String,
    val sha1: String,
    val size: Long
)

internal data class MinecraftLibrary(
    val coordinate: String,
    val artifacts: List<MinecraftLibraryArtifact>,
    val nativeClassifiers: Map<String, MinecraftLibraryArtifact>,
    val excludedPaths: Set<String>
)

internal data class MinecraftAssetIndex(
    val id: String,
    val url: String,
    val sha1: String,
    val size: Long,
    val totalSize: Long?
)

internal data class MinecraftInstallMetadata(
    val id: String,
    val inheritsFrom: String?,
    val mainClass: String,
    val assets: String?,
    val assetIndex: MinecraftAssetIndex,
    val client: MinecraftLibraryArtifact,
    val libraries: List<MinecraftLibrary>,
    val arguments: JSONObject
)

internal data class MinecraftPlatform(
    val osName: String,
    val osVersion: String,
    val architecture: String,
    val features: Map<String, Boolean> = emptyMap()
)

/** Parses install-relevant Mojang metadata without executing metadata-provided code. */
internal object MinecraftInstallMetadataParser {
    fun parse(json: String, expectedId: String, platform: MinecraftPlatform): MinecraftInstallMetadata {
        val root = JSONObject(json)
        val id = root.optString("id").trim()
        require(id == expectedId) { "Metadata id does not match the selected version." }
        val parent = root.optString("inheritsFrom").trim().takeIf { it.isNotEmpty() }
        val mainClass = root.optString("mainClass").trim()
        require(mainClass.isNotEmpty()) { "Version $id is missing its main class." }

        val index = root.getJSONObject("assetIndex")
        val assetIndex = MinecraftAssetIndex(
            id = index.optString("id").trim().also { require(it.isNotEmpty()) },
            url = index.optString("url").trim().also { requireMojangHttpsUrl(it, "Asset index") },
            sha1 = index.optString("sha1").trim().lowercase().also { requireSha1Value(it, "asset index") },
            size = index.optLong("size", -1L).also { require(it > 0) },
            totalSize = index.optLong("totalSize", -1L).takeIf { it > 0 }
        )

        val clientJson = root.getJSONObject("downloads").getJSONObject("client")
        val client = parseArtifact("client", clientJson, "versions/$id/$id.jar")

        val librariesJson = root.optJSONArray("libraries") ?: JSONArray()
        val libraries = buildList {
            for (i in 0 until librariesJson.length()) {
                val item = librariesJson.getJSONObject(i)
                if (!isAllowed(item.optJSONArray("rules"), platform)) continue
                val coordinate = item.optString("name").trim()
                require(coordinate.isNotEmpty()) { "A library is missing its Maven coordinate." }
                val downloads = item.optJSONObject("downloads")
                val artifact = downloads?.optJSONObject("artifact")?.let {
                    parseArtifact(coordinate, it)
                }
                val classifiers = linkedMapOf<String, MinecraftLibraryArtifact>()
                val classifierJson = downloads?.optJSONObject("classifiers")
                if (classifierJson != null) {
                    val keys = classifierJson.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = classifierJson.getJSONObject(key)
                        classifiers[key] = parseArtifact("$coordinate:$key", value)
                    }
                }
                val natives = linkedMapOf<String, MinecraftLibraryArtifact>()
                val nativeMap = item.optJSONObject("natives")
                if (nativeMap != null) {
                    val keys = nativeMap.keys()
                    while (keys.hasNext()) {
                        val os = keys.next()
                        val classifier = nativeMap.optString(os).replace("${'$'}{arch}", if (platform.architecture.contains("64")) "64" else "32")
                        classifiers[classifier]?.let { natives[os] = it }
                    }
                }
                val extract = item.optJSONObject("extract")
                val excludes = linkedSetOf<String>()
                extract?.optJSONArray("exclude")?.let { array ->
                    for (j in 0 until array.length()) excludes += array.optString(j)
                }
                if (artifact != null || natives.isNotEmpty()) {
                    add(MinecraftLibrary(coordinate, listOfNotNull(artifact), natives, excludes))
                }
            }
        }

        return MinecraftInstallMetadata(
            id = id,
            inheritsFrom = parent,
            mainClass = mainClass,
            assets = root.optString("assets").takeIf { it.isNotBlank() },
            assetIndex = assetIndex,
            client = client,
            libraries = libraries,
            arguments = root.optJSONObject("arguments") ?: JSONObject()
        )
    }

    private fun parseArtifact(name: String, json: JSONObject, fallbackPath: String? = null): MinecraftLibraryArtifact {
        val path = json.optString("path").trim().ifEmpty { fallbackPath.orEmpty() }
        val url = json.optString("url").trim()
        val sha1 = json.optString("sha1").trim().lowercase()
        val size = json.optLong("size", -1L)
        require(path.isNotEmpty() && !path.startsWith("/") && !path.split('/').contains("..")) {
            "Artifact $name has an unsafe relative path."
        }
        requireMojangHttpsUrl(url, "Artifact $name")
        requireSha1Value(sha1, name)
        require(size > 0) { "Artifact $name has an invalid size." }
        return MinecraftLibraryArtifact(name, path, url, sha1, size)
    }

    private fun isAllowed(rules: JSONArray?, platform: MinecraftPlatform): Boolean {
        if (rules == null || rules.length() == 0) return true
        var allowed = false
        for (i in 0 until rules.length()) {
            val rule = rules.getJSONObject(i)
            if (ruleMatches(rule, platform)) {
                allowed = rule.optString("action") == "allow"
            }
        }
        return allowed
    }

    private fun ruleMatches(rule: JSONObject, platform: MinecraftPlatform): Boolean {
        val os = rule.optJSONObject("os")
        if (os != null) {
            val name = os.optString("name")
            if (name.isNotEmpty() && name != platform.osName) return false
            val arch = os.optString("arch")
            if (arch.isNotEmpty() && !Regex(arch).matches(platform.architecture)) return false
            val version = os.optString("version")
            if (version.isNotEmpty() && !Regex(version).containsMatchIn(platform.osVersion)) return false
        }
        val features = rule.optJSONObject("features")
        if (features != null) {
            val keys = features.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (platform.features[key] != features.optBoolean(key)) return false
            }
        }
        return true
    }
}

internal fun requireSha1Value(value: String, label: String) {
    require(value.matches(Regex("[0-9a-f]{40}"))) { "The $label SHA-1 is malformed." }
}
