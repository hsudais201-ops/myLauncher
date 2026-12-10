package com.mflegend.flamelauncher.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal data class MojangVersion(
    val id: String,
    val type: String,
    val url: String,
    val time: String,
    val releaseTime: String
)

internal data class MojangVersionDetails(
    val id: String,
    val mainClass: String,
    val assetIndexId: String,
    val assetIndexUrl: String,
    val assetIndexSha1: String,
    val assetIndexSize: Long,
    val clientJarUrl: String,
    val clientJarSha1: String,
    val clientJarSize: Long
)

internal object MojangVersionManifestParser {
    fun parse(json: String): List<MojangVersion> {
        val versions = JSONObject(json).getJSONArray("versions")
        return buildList {
            for (index in 0 until versions.length()) {
                val item = versions.getJSONObject(index)
                val id = item.optString("id").trim()
                val type = item.optString("type").trim()
                val metadataUrl = item.optString("url").trim()
                val time = item.optString("time").trim()
                val releaseTime = item.optString("releaseTime").trim()
                require(id.isNotEmpty()) { "Version entry is missing its id." }
                require(type in setOf("release", "snapshot", "old_beta", "old_alpha")) {
                    "Version $id has an unsupported type."
                }
                requireMojangHttpsUrl(metadataUrl, "Version $id metadata")
                require(time.isNotEmpty() && releaseTime.isNotEmpty()) {
                    "Version $id is missing timestamp metadata."
                }
                add(MojangVersion(id, type, metadataUrl, time, releaseTime))
            }
        }
    }
}

internal object MojangVersionDetailsParser {
    fun parse(json: String, expectedVersionId: String): MojangVersionDetails {
        val root = JSONObject(json)
        val id = root.optString("id").trim()
        require(id == expectedVersionId) {
            "The downloaded metadata identifies $id, not $expectedVersionId."
        }
        val mainClass = root.optString("mainClass").trim()
        require(mainClass.isNotEmpty()) { "Version $id is missing its main class." }

        val assetIndex = root.getJSONObject("assetIndex")
        val assetIndexId = assetIndex.optString("id").trim()
        val assetIndexUrl = assetIndex.optString("url").trim()
        val assetIndexSha1 = assetIndex.optString("sha1").trim().lowercase()
        val assetIndexSize = assetIndex.optLong("size", -1L)
        require(assetIndexId.isNotEmpty()) { "Version $id is missing its asset-index id." }
        requireMojangHttpsUrl(assetIndexUrl, "Version $id asset index")
        requireSha1(assetIndexSha1, "asset index")
        require(assetIndexSize > 0) { "Version $id has an invalid asset-index size." }

        val client = root.getJSONObject("downloads").getJSONObject("client")
        val clientUrl = client.optString("url").trim()
        val clientSha1 = client.optString("sha1").trim().lowercase()
        val clientSize = client.optLong("size", -1L)
        requireMojangHttpsUrl(clientUrl, "Version $id client JAR")
        requireSha1(clientSha1, "client JAR")
        require(clientSize > 0) { "Version $id has an invalid client JAR size." }

        return MojangVersionDetails(
            id = id,
            mainClass = mainClass,
            assetIndexId = assetIndexId,
            assetIndexUrl = assetIndexUrl,
            assetIndexSha1 = assetIndexSha1,
            assetIndexSize = assetIndexSize,
            clientJarUrl = clientUrl,
            clientJarSha1 = clientSha1,
            clientJarSize = clientSize
        )
    }
}

internal fun requireSha1(value: String, label: String) {
    require(value.matches(Regex("[0-9a-f]{40}"))) { "The $label SHA-1 is malformed." }
}

internal fun requireMojangHttpsUrl(value: String, label: String) {
    val parsed = URL(value)
    val host = parsed.host.lowercase()
    require(parsed.protocol == "https" && parsed.userInfo == null && parsed.port in listOf(-1, 443) &&
        (host == "mojang.com" || host.endsWith(".mojang.com") || host == "libraries.minecraft.net")) {
        "$label contains an untrusted URL."
    }
}

/** Fetches Mojang's public Java Edition metadata off the main thread. */
internal class MojangVersionCatalogClient {
    suspend fun fetchVersions(): List<MojangVersion> =
        MojangVersionManifestParser.parse(fetchJson(MANIFEST_URL))

    suspend fun fetchVersionDetails(version: MojangVersion): MojangVersionDetails =
        MojangVersionDetailsParser.parse(fetchJson(version.url), version.id)

    private suspend fun fetchJson(url: String): String = withContext(Dispatchers.IO) {
        requireMojangHttpsUrl(url, "Mojang metadata")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "FlameLauncher/0.1.0 (Android)")
        }
        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                throw IOException("Mojang metadata returned HTTP $status.")
            }
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_METADATA_BYTES) {
                        throw IOException("Mojang metadata exceeded the 8 MiB safety limit.")
                    }
                    output.write(buffer, 0, count)
                }
            }
            output.toString(Charsets.UTF_8.name())
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
        const val MAX_METADATA_BYTES = 8 * 1024 * 1024
    }
}
