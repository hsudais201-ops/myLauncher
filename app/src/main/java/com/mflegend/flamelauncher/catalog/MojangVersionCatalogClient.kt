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
                val parsedUrl = URL(metadataUrl)
                require(parsedUrl.protocol == "https" && parsedUrl.host.endsWith(".mojang.com")) {
                    "Version $id contains an untrusted metadata URL."
                }
                require(time.isNotEmpty() && releaseTime.isNotEmpty()) {
                    "Version $id is missing timestamp metadata."
                }
                add(MojangVersion(id, type, metadataUrl, time, releaseTime))
            }
        }
    }
}

/** Fetches Mojang's public Java Edition version manifest off the main thread. */
internal class MojangVersionCatalogClient {
    suspend fun fetchVersions(): List<MojangVersion> = withContext(Dispatchers.IO) {
        val connection = (URL(MANIFEST_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "FlameLauncher/0.1.0 (Android)")
        }
        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                throw IOException("Mojang version catalog returned HTTP $status.")
            }
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_MANIFEST_BYTES) {
                        throw IOException("Mojang version manifest exceeded the 8 MiB safety limit.")
                    }
                    output.write(buffer, 0, count)
                }
            }
            MojangVersionManifestParser.parse(output.toString(Charsets.UTF_8.name()))
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
        const val MAX_MANIFEST_BYTES = 8 * 1024 * 1024
    }
}
