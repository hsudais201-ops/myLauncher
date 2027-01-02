package dev.mclauncher.app

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray

// Keep this launcher's release tags distinct from other projects in the repository.
private const val PREFIX = "flame-launcher-v"
private const val API = "https://api.github.com/repos/hsudais201-ops/myLauncher/releases?per_page=30"
private const val MAX_RELEASE_RESPONSE_BYTES = 1_048_576
const val RELEASES_PAGE = "https://github.com/hsudais201-ops/myLauncher/releases/tag/"

private fun numbers(version: String): List<Int>? =
    version.split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }

/** Read a small API response without allowing an unexpectedly large body into memory. */
internal fun readBoundedUtf8(input: InputStream, maxBytes: Int = MAX_RELEASE_RESPONSE_BYTES): String {
    require(maxBytes >= 0) { "maxBytes must not be negative" }
    val output = ByteArrayOutputStream(minOf(maxBytes, 8192))
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        // Read at most one byte beyond the remaining budget to distinguish an exact-limit
        // response from an oversized one. Avoid Int overflow when maxBytes is Int.MAX_VALUE.
        val remaining = maxBytes - total
        val probeLength = if (remaining >= buffer.size) buffer.size else remaining + 1
        val count = input.read(buffer, 0, probeLength)
        if (count < 0) break
        if (count == 0) {
            val single = input.read()
            if (single < 0) break
            if (total == maxBytes) throw IOException("GitHub release response exceeds $maxBytes bytes")
            output.write(single)
            total++
            continue
        }
        if (count > maxBytes - total) throw IOException("GitHub release response exceeds $maxBytes bytes")
        output.write(buffer, 0, count)
        total += count
    }
    return output.toString(Charsets.UTF_8.name())
}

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
    connection.setRequestProperty("User-Agent", "Flame-Launcher")
    try {
        if (connection.responseCode != 200) throw IOException("GitHub answered HTTP ${connection.responseCode}")
        val body = connection.inputStream.use { readBoundedUtf8(it) }
        val releases = JSONArray(body)
        return (0 until releases.length()).map { releases.getJSONObject(it) }
            .filterNot { it.optBoolean("draft") || it.optBoolean("prerelease") }
            .map { it.getString("tag_name") }
    } finally {
        connection.disconnect()
    }
}
