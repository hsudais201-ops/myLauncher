package dev.mclauncher.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }

data class Response(val code: Int, val body: String)

object Http {
    private const val AGENT = "mclauncher/0.2 (github.com/hsudais201-ops/myLauncher)"

    fun open(url: String): HttpURLConnection {
        if (!url.startsWith("https://")) throw IOException("Refusing non-HTTPS URL: $url")
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", AGENT)
        }
    }

    /** Returns error responses too, so callers can read the error body. */
    suspend fun request(
        url: String,
        body: String? = null,
        contentType: String = "application/json",
        bearer: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): Response = withContext(Dispatchers.IO) {
        val c = open(url)
        try {
            c.setRequestProperty("Accept", "application/json")
            headers.forEach { (name, value) -> c.setRequestProperty(name, value) }
            if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", contentType)
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code < 400) c.inputStream else c.errorStream
            Response(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            c.disconnect()
        }
    }

    suspend fun get(url: String): String {
        val response = request(url)
        if (response.code != 200) throw IOException("HTTP ${response.code} from $url")
        return response.body
    }
}

/** BMCLAPI is a community mirror. Files from it are still SHA-1 checked when a hash is known. */
enum class Mirror {
    OFFICIAL, BMCLAPI;

    fun candidates(url: String): List<String> {
        if (this == OFFICIAL) return listOf(url)
        val base = "https://bmclapi2.bangbang93.com"
        val rewrites = mapOf(
            "https://piston-meta.mojang.com" to base,
            "https://piston-data.mojang.com" to base,
            "https://launchermeta.mojang.com" to base,
            "https://libraries.minecraft.net" to "$base/maven",
            "https://resources.download.minecraft.net" to "$base/assets",
        )
        val hit = rewrites.entries.firstOrNull { url.startsWith(it.key + "/") } ?: return listOf(url)
        return listOf(hit.value + url.removePrefix(hit.key), url)
    }
}

data class DownloadTask(val url: String, val file: File, val sha1: String? = null)

class Downloader(private val mirror: () -> Mirror = { Mirror.OFFICIAL }) {

    suspend fun downloadAll(tasks: List<DownloadTask>, onProgress: (Int, Int) -> Unit = { _, _ -> }) =
        coroutineScope {
            val unique = tasks.distinctBy { it.file.absolutePath }
            val permits = Semaphore(8)
            val done = AtomicInteger()
            unique.map { task ->
                async {
                    permits.withPermit { download(task) }
                    onProgress(done.incrementAndGet(), unique.size)
                }
            }.awaitAll()
            Unit
        }

    /** Skips files that are already good, resumes partial ones, retries three times. */
    suspend fun download(task: DownloadTask) = withContext(Dispatchers.IO) {
        if (task.file.isFile && (task.sha1 == null || sha1(task.file) == task.sha1)) return@withContext
        task.file.parentFile?.mkdirs()
        val part = File(task.file.path + ".part")
        if (task.sha1 == null) part.delete() // cannot verify a resumed file
        var failure: IOException? = null
        repeat(3) {
            for (url in mirror().candidates(task.url)) {
                try {
                    fetch(url, part)
                    if (task.sha1 != null && sha1(part) != task.sha1) {
                        part.delete()
                        throw IOException("SHA-1 mismatch for $url")
                    }
                    task.file.delete()
                    if (!part.renameTo(task.file)) throw IOException("Cannot write ${task.file}")
                    return@withContext
                } catch (e: IOException) {
                    failure = e
                }
            }
        }
        throw IOException("Download failed: ${task.url}: ${failure?.message}")
    }

    private suspend fun fetch(url: String, part: File) {
        val have = if (part.isFile) part.length() else 0L
        val c = Http.open(url)
        try {
            if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
            val code = c.responseCode
            if (code == 416) part.delete()
            if (code != 200 && code != 206) throw IOException("HTTP $code")
            c.inputStream.use { input ->
                FileOutputStream(part, code == 206).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }

    private fun sha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
