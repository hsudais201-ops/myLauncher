package dev.mclauncher.runtime

import android.os.Build
import android.system.Os
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream

data class JavaRuntime(val name: String, val home: File, val majorVersion: Int, val arch: String)

/** Resource limits for imported or downloaded Java runtime archives. */
data class RuntimeArchiveLimits(
    val maxEntries: Int = 100_000,
    val maxEntryBytes: Long = 2L * 1024 * 1024 * 1024,
    val maxTotalBytes: Long = 8L * 1024 * 1024 * 1024,
    val maxCompressedBytes: Long = 2L * 1024 * 1024 * 1024,
    val maxXzMemoryKiB: Int = 256 * 1024
) {
    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxEntryBytes > 0) { "maxEntryBytes must be positive" }
        require(maxTotalBytes > 0) { "maxTotalBytes must be positive" }
        require(maxCompressedBytes > 0) { "maxCompressedBytes must be positive" }
        require(maxXzMemoryKiB > 0) { "maxXzMemoryKiB must be positive" }
        require(maxEntryBytes <= maxTotalBytes) { "maxEntryBytes cannot exceed maxTotalBytes" }
    }
}

/** Counts compressed input and rejects an archive once its encoded-size budget is exceeded. */
private class CompressedLimitInputStream(input: InputStream, private val limit: Long) : FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int {
        if (count == limit) {
            val extra = super.read()
            if (extra < 0) return -1
            throw IOException("Runtime archive exceeds $limit compressed bytes")
        }
        val value = super.read()
        if (value >= 0) count++
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (count == limit) return read().let { if (it < 0) -1 else throw IOException("Runtime archive exceeds $limit compressed bytes") }
        val allowed = minOf(length.toLong(), limit - count).toInt()
        val read = super.read(buffer, offset, allowed)
        if (read > 0) {
            count += read
            return read
        }
        if (read < 0) return -1
        // Some providers legally make no progress on a bulk read. Fall back to one byte.
        val value = super.read()
        if (value < 0) return -1
        buffer[offset] = value.toByte()
        count++
        return 1
    }
}

/** Copies an executable runtime archive with a hard byte cap and makes progress on zero-length reads. */
internal suspend fun copyRuntimeArchive(
    input: InputStream,
    output: java.io.OutputStream,
    digest: MessageDigest,
    maxBytes: Long,
    onProgress: (Long) -> Unit = {}
): Long {
    require(maxBytes > 0L) { "maxBytes must be positive" }
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    var reported = 0L
    while (true) {
        coroutineContext.ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0) {
            val value = input.read()
            if (value < 0) break
            if (total == maxBytes) throw IOException("Runtime archive exceeds $maxBytes compressed bytes")
            output.write(value)
            digest.update(value.toByte())
            total++
        } else {
            val amount = count.toLong()
            if (amount > maxBytes - total) throw IOException("Runtime archive exceeds $maxBytes compressed bytes")
            output.write(buffer, 0, count)
            digest.update(buffer, 0, count)
            total += amount
        }
        if (total - reported >= 1L shl 20) {
            reported = total
            onProgress(total)
        }
    }
    return total
}

/**
 * Reads at least one byte when data is available, even if a non-conforming provider
 * returns zero from a non-empty bulk read.
 */
internal fun readArchiveProgress(input: InputStream, buffer: ByteArray): Int {
    require(buffer.isNotEmpty()) { "Read buffer must not be empty" }
    val count = input.read(buffer)
    if (count != 0) return count
    val value = input.read()
    if (value < 0) return -1
    buffer[0] = value.toByte()
    return 1
}

/** Shared across split archives so limits apply to the whole runtime installation. */
internal class RuntimeArchiveBudget {
    var entries: Int = 0
    var expandedBytes: Long = 0L
}

/** Extract one XZ-compressed TAR while bounding expansion and rejecting paths escaping staging. */
internal suspend fun extractRuntimeArchive(
    input: InputStream,
    destination: File,
    limits: RuntimeArchiveLimits = RuntimeArchiveLimits(),
    budget: RuntimeArchiveBudget = RuntimeArchiveBudget()
) {
    val base = destination.canonicalPath + File.separator
    fun inside(file: File): Boolean = (file.canonicalPath + File.separator).startsWith(base)
    TarArchiveInputStream(XZCompressorInputStream(CompressedLimitInputStream(input.buffered(), limits.maxCompressedBytes), true, limits.maxXzMemoryKiB)).use { tar ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            coroutineContext.ensureActive()
            val entry = tar.nextEntry ?: break
            budget.entries++
            if (budget.entries > limits.maxEntries) {
                throw IOException("Runtime archive exceeds ${limits.maxEntries} entries")
            }
            val target = File(destination, entry.name)
            if (!inside(target)) throw IOException("Unsafe path in archive: ${entry.name}")
            val parent = target.parentFile ?: throw IOException("Invalid archive path: ${entry.name}")
            if (!entry.isFile && entry.size != 0L) {
                throw IOException("Non-file archive entry contains data: ${entry.name}")
            }
            when {
                entry.isDirectory -> {
                    if (!target.isDirectory && !target.mkdirs()) throw IOException("Cannot create directory: ${entry.name}")
                }
                entry.isSymbolicLink -> {
                    if (entry.linkName.startsWith("/") || !inside(File(parent, entry.linkName))) {
                        throw IOException("Unsafe link in archive: ${entry.name}")
                    }
                    if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create directory: ${parent.path}")
                    target.delete()
                    Os.symlink(entry.linkName, target.path)
                }
                entry.isLink -> {
                    val source = File(destination, entry.linkName)
                    if (!inside(source)) throw IOException("Unsafe link in archive: ${entry.name}")
                    if (!source.isFile) throw IOException("Hard-link target is not a regular file: ${entry.linkName}")
                    val linkBytes = source.length()
                    if (linkBytes > limits.maxEntryBytes || linkBytes > limits.maxTotalBytes - budget.expandedBytes) {
                        throw IOException("Runtime archive hard link exceeds extraction limits: ${entry.name}")
                    }
                    if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create directory: ${parent.path}")
                    source.copyTo(target, overwrite = true)
                    budget.expandedBytes += linkBytes
                }
                entry.isFile -> {
                    if (entry.size < 0L || entry.size > limits.maxEntryBytes) {
                        throw IOException("Runtime archive entry is too large: ${entry.name} (${entry.size} bytes)")
                    }
                    if (entry.size > limits.maxTotalBytes - budget.expandedBytes) {
                        throw IOException("Runtime archive exceeds ${limits.maxTotalBytes} extracted bytes")
                    }
                    if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create directory: ${parent.path}")
                    var entryBytes = 0L
                    target.outputStream().use { output ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = readArchiveProgress(tar, buffer)
                            if (count < 0) break
                            val amount = count.toLong()
                            if (amount > limits.maxEntryBytes - entryBytes ||
                                amount > limits.maxTotalBytes - budget.expandedBytes
                            ) {
                                throw IOException("Runtime archive exceeded extraction limits while reading: ${entry.name}")
                            }
                            output.write(buffer, 0, count)
                            entryBytes += amount
                            budget.expandedBytes += amount
                        }
                    }
                    if (entryBytes != entry.size) throw IOException("Truncated runtime archive entry: ${entry.name}")
                }
                else -> throw IOException("Unsupported runtime archive entry type: ${entry.name}")
            }
        }
    }
}

/**
 * The chosen runtime if set, otherwise the best match. Java 8 versions need exactly 8;
 * newer ones take the lowest runtime that is new enough.
 */
fun pickRuntime(runtimes: List<JavaRuntime>, required: Int, chosen: String): JavaRuntime? =
    runtimes.firstOrNull { it.name == chosen }
        ?: runtimes.filter { if (required <= 8) it.majorVersion == 8 else it.majorVersion >= required }
            .minByOrNull { it.majorVersion }

/** Replaces every x.jar.pack under home with x.jar, using the unpack200 program. */
internal fun unpackPacks(home: File, unpacker: File?, onStatus: (String) -> Unit) {
    val packs = home.walk().filter { it.isFile && it.name.endsWith(".pack") }.toList()
    if (packs.isEmpty()) return
    if (unpacker == null || !unpacker.isFile) throw IOException("This runtime has packed jars and this build has no unpack200")
    packs.forEachIndexed { index, pack ->
        onStatus("Unpacking ${index + 1}/${packs.size}")
        val jar = File(pack.path.removeSuffix(".pack"))
        val process = ProcessBuilder(unpacker.path, "--log-file=-", pack.path, jar.path)
            .redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        if (process.waitFor() != 0 || !jar.isFile) {
            throw IOException("Cannot unpack ${pack.name}: ${output.trim().takeLast(200)}")
        }
        pack.delete()
    }
}

/**
 * Replaces an installed runtime without deleting the previous one until the staged
 * replacement has successfully moved into place. Both directories live under the
 * same app-private root, so rename provides the commit point.
 */
internal fun replaceRuntimeDirectory(
    stagedHome: File,
    target: File,
    onStatus: (String) -> Unit,
    rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) }
) {
    if (!stagedHome.isDirectory) throw IOException("Staged runtime directory is missing: $stagedHome")
    val parent = target.parentFile ?: throw IOException("Runtime target has no parent: $target")
    if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create runtime root: $parent")

    var backup = File(parent, ".${target.name}.backup-${System.nanoTime()}")
    while (backup.exists()) backup = File(parent, ".${target.name}.backup-${System.nanoTime()}")
    val hadPrevious = target.exists()
    if (hadPrevious && !rename(target, backup)) {
        throw IOException("Cannot move previous runtime out of the way: $target")
    }

    try {
        if (!rename(stagedHome, target)) throw IOException("Cannot move staged runtime into place: $target")
    } catch (failure: Throwable) {
        if (hadPrevious && !rename(backup, target)) {
            failure.addSuppressed(IOException("Could not restore previous runtime from $backup"))
        }
        throw failure
    }

    if (hadPrevious && !backup.deleteRecursively()) {
        runCatching { onStatus("New runtime installed; old runtime backup remains at ${backup.name}") }
    }
}

/** Parse an executable runtime download URL without accepting ambiguous HTTPS authorities. */
internal fun parseRuntimeDownloadUrl(value: String): URL {
    val uri = try {
        URI(value)
    } catch (failure: java.net.URISyntaxException) {
        throw IllegalArgumentException("Runtime URL is malformed", failure)
    }
    require(uri.scheme.equals("https", ignoreCase = true)) { "Only https URLs are allowed" }
    require(!uri.host.isNullOrBlank()) { "Runtime URL must include a valid host" }
    require(uri.rawUserInfo == null) { "Runtime URL must not contain user information" }
    require(uri.port == -1 || uri.port in 1..65535) { "Runtime URL has an invalid port" }
    require(uri.rawFragment == null) { "Runtime URL must not contain a fragment" }
    return uri.toURL()
}

/** Installs and lists Java runtimes under root. Runtimes must be Android (bionic) builds. */
class RuntimeManager(
    private val root: File,
    private val cacheDir: File,
    private val unpacker: File? = null,
    private val archiveLimits: RuntimeArchiveLimits = RuntimeArchiveLimits()
) {
    fun list(): List<JavaRuntime> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { runCatching { inspect(it) }.getOrNull() }
        .sortedBy { it.majorVersion }

    suspend fun delete(runtime: JavaRuntime) {
        withContext(Dispatchers.IO) { runtime.home.deleteRecursively() }
    }

    /** HTTPS only, and the SHA-256 is mandatory: these files are executed. */
    suspend fun download(name: String, url: String, sha256: String, onStatus: (String) -> Unit) =
        withContext(Dispatchers.IO) {
            val downloadUrl = parseRuntimeDownloadUrl(url)
            require(sha256.trim().matches(Regex("[0-9a-fA-F]{64}"))) { "SHA-256 must be 64 hex characters" }
            val temp = File.createTempFile("jre", ".tar.xz", cacheDir)
            try {
                val connection = downloadUrl.openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                val digest = MessageDigest.getInstance("SHA-256")
                try {
                    if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
                    connection.inputStream.use { input ->
                        temp.outputStream().use { output ->
                            copyRuntimeArchive(input, output, digest, archiveLimits.maxCompressedBytes) { total ->
                                onStatus("Downloaded ${total shr 20} MB")
                            }
                        }
                    }
                } finally { connection.disconnect() }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(sha256.trim(), ignoreCase = true)) throw IOException("SHA-256 mismatch, got $actual")
                install(name, listOf({ temp.inputStream() }), onStatus)
            } finally { temp.delete() }
        }

    /** Extract one or more .tar.xz archives into a single runtime. */
    suspend fun install(name: String, archives: List<() -> InputStream>, onStatus: (String) -> Unit): JavaRuntime =
        withContext(Dispatchers.IO) {
            require(name.matches(Regex("[A-Za-z0-9_-]+"))) { "Name: letters, digits, - and _ only" }
            require(archives.isNotEmpty()) { "No archive selected" }
            val staging = File(root, ".staging-$name")
            staging.deleteRecursively()
            if (!staging.mkdirs()) throw IOException("Cannot create $staging")
            try {
                val extractionBudget = RuntimeArchiveBudget()
                archives.forEachIndexed { index, source ->
                    onStatus("Extracting archive ${index + 1}/${archives.size}")
                    source().use { extractRuntimeArchive(it, staging, archiveLimits, extractionBudget) }
                }
                val home = findHome(staging) ?: throw IOException("No 'release' file: not a Java runtime")
                unpackPacks(home, unpacker, onStatus)
                val info = inspect(home)
                val target = File(root, name)
                replaceRuntimeDirectory(home, target, onStatus)
                info.copy(name = name, home = target)
            } finally { staging.deleteRecursively() }
        }

    private fun findHome(staging: File): File? {
        if (File(staging, "release").isFile) return staging
        return staging.listFiles().orEmpty().singleOrNull { File(it, "release").isFile }
    }

    private fun inspect(home: File): JavaRuntime {
        val properties = File(home, "release").readLines().mapNotNull { line ->
            val split = line.indexOf('=')
            if (split < 0) null else line.substring(0, split) to line.substring(split + 1).trim('"')
        }.toMap()
        val version = properties["JAVA_VERSION"] ?: throw IOException("JAVA_VERSION missing")
        val parts = version.split('.', '_', '-', '+')
        val major = (if (parts[0] == "1") parts[1] else parts[0]).toInt()
        val arch = properties["OS_ARCH"] ?: throw IOException("OS_ARCH missing")
        val deviceIsArm64 = "arm64-v8a" in Build.SUPPORTED_ABIS
        if (!deviceIsArm64 || arch !in setOf("aarch64", "arm64")) {
            throw IOException("Runtime arch $arch does not match this arm64 build")
        }
        val hasJvm = listOf("lib", "lib/aarch64", "jre/lib/aarch64")
            .any { File(home, "$it/server/libjvm.so").isFile }
        if (!hasJvm) throw IOException("libjvm.so not found")
        return JavaRuntime(home.name, home, major, arch)
    }
}
