package dev.mclauncher.app

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray

// The repository also holds another project, so this launcher's releases have their own prefix.
private const val PREFIX = "mclauncher-v"
private const val API = "https://api.github.com/repos/hsudais201-ops/myLauncher/releases?per_page=30"
const val RELEASES_PAGE = "https://github.com/hsudais201-ops/myLauncher/releases/tag/"

private fun numbers(version: String): List<Int>? =
    version.split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }

/** The tag of the highest release in [tags] that is newer than version [current], or null. */
fun newerRelease(tags: List<String>, current: String): String? {
    val order = Comparator<List<Int>> { a, b ->
        a.indices.firstNotNullOfOrNull { i -> a[i].compareTo(b[i]).takeIf { it != 0 } } ?: 0
    }
    val installed = numbers(current) ?: return null
    return tags.filter { it.startsWith(PREFIX) }
        .mapNotNull { tag -> numbers(tag.removePrefix(PREFIX))?.let { tag to it } }
        .filter { order.compare(it.second, installed) > 0 }
        .maxWithOrNull { a, b -> order.compare(a.second, b.second) }?.first
}

/** Asks GitHub for the published releases. Nothing about the player or the device is sent. */
fun releaseTags(): List<String> {
    val connection = URL(API).openConnection() as HttpURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 15_000
    connection.setRequestProperty("Accept", "application/vnd.github+json")
    connection.setRequestProperty("User-Agent", "mclauncher")
    try {
        if (connection.responseCode != 200) throw IOException("GitHub answered HTTP ${connection.responseCode}")
        val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        return (0 until releases.length()).map { releases.getJSONObject(it) }
            .filterNot { it.optBoolean("draft") || it.optBoolean("prerelease") }
            .map { it.getString("tag_name") }
    } finally {
        connection.disconnect()
    }
}
