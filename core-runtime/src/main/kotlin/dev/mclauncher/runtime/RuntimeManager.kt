package dev.mclauncher.runtime

import android.os.Build
import android.system.Os
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream

data class JavaRuntime(val name: String, val home: File, val majorVersion: Int, val arch: String)

/**
 * The chosen runtime if set, otherwise the best match. Java 8 versions need exactly 8;
 * newer ones take the lowest runtime that is new enough.
 */
fun pickRuntime(runtimes: List<JavaRuntime>, required: Int, chosen: String): JavaRuntime? =
    runtimes.firstOrNull { it.name == chosen }
        ?: runtimes.filter { if (required <= 8) it.majorVersion == 8 else it.majorVersion >= required }
            .minByOrNull { it.majorVersion }

/**
 * Replaces every `x.jar.pack` under [home] with `x.jar`, using the unpack200 program [unpacker].
 * Java 8 runtimes ship some of their jars packed like this.
 */
internal fun unpackPacks(home: File, unpacker: File?, onStatus: (String) -> Unit) {
    val packs = home.walk().filter { it.isFile && it.name.endsWith(".pack") }.toList()
    if (packs.isEmpty()) return
    if (unpacker == null || !unpacker.isFile) {
        throw IOException("This runtime has packed jars and this build has no unpack200")
    }
    packs.forEachIndexed { index, pack ->
        onStatus("Unpacking ${index + 1}/${packs.size}")
        val jar = File(pack.path.removeSuffix(".pack"))
        val process = ProcessBuilder(unpacker.path, "--log-file=-", pack.path, jar.path)
            .redirectErrorStream(true)
            .start()
        // Read before waiting, so a full pipe cannot stall the program.
        val output = process.inputStream.bufferedReader().use { it.readText() }
        if (process.waitFor() != 0 || !jar.isFile) {
            throw IOException("Cannot unpack ${pack.name}: ${output.trim().takeLast(200)}")
        }
        pack.delete()
    }
}

/** Installs and lists Java runtimes under [root]. Runtimes must be Android (bionic) builds. */
class RuntimeManager(private val root: File, private val cacheDir: File, private val unpacker: File? = null) {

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
            require(url.startsWith("https://")) { "Only https URLs are allowed" }
            require(sha256.trim().matches(Regex("[0-9a-fA-F]{64}"))) { "SHA-256 must be 64 hex characters" }
            val temp = fetch(url, sha256.trim(), onStatus)
            try {
                install(name, listOf({ temp.inputStream() }), onStatus)
            } finally {
                temp.delete()
            }
        }

    /** Downloads and installs one of the launcher's own runtimes. */
    suspend fun download(runtime: ManagedRuntime, onStatus: (String) -> Unit): JavaRuntime =
        withContext(Dispatchers.IO) {
            val files = mutableListOf<File>()
            try {
                runtime.parts.forEach { files += fetch(it.url, it.sha256, onStatus) }
                install(runtime.name, files.map { file -> { file.inputStream() } }, onStatus)
            } finally {
                files.forEach { it.delete() }
            }
        }

    /** A temporary file with the verified content of [url]. The caller deletes it. */
    private suspend fun fetch(url: String, sha256: String, onStatus: (String) -> Unit): File {
        val temp = File.createTempFile("jre", ".tar.xz", cacheDir)
        var verified = false
        try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
                connection.inputStream.use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        var reported = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            total += n
                            if (total - reported >= 1 shl 20) {
                                reported = total
                                onStatus("Java: ${total shr 20} MB")
                            }
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(sha256, ignoreCase = true)) throw IOException("SHA-256 mismatch, got $actual")
            verified = true
            return temp
        } finally {
            if (!verified) temp.delete()
        }
    }

    /**
     * Extracts one or more .tar.xz archives into a single runtime (some builds are
     * split into a "universal" and a per-architecture archive).
     */
    suspend fun install(name: String, archives: List<() -> InputStream>, onStatus: (String) -> Unit): JavaRuntime =
        withContext(Dispatchers.IO) {
            require(name.matches(Regex("[A-Za-z0-9_-]+"))) { "Name: letters, digits, - and _ only" }
            require(archives.isNotEmpty()) { "No archive selected" }
            val staging = File(root, ".staging-$name")
            staging.deleteRecursively()
            if (!staging.mkdirs()) throw IOException("Cannot create $staging")
            try {
                archives.forEachIndexed { index, source ->
                    onStatus("Extracting archive ${index + 1}/${archives.size}")
                    source().use { extract(it, staging) }
                }
                // Accept archives that wrap everything in one top-level folder.
                val home = findHome(staging) ?: throw IOException("No 'release' file: not a Java runtime")
                unpackPacks(home, unpacker, onStatus)
                val info = inspect(home)
                val target = File(root, name)
                target.deleteRecursively()
                if (!home.renameTo(target)) throw IOException("Cannot move runtime into place")
                info.copy(name = name, home = target)
            } finally {
                staging.deleteRecursively()
            }
        }

    private fun findHome(staging: File): File? {
        if (File(staging, "release").isFile) return staging
        return staging.listFiles().orEmpty().singleOrNull { File(it, "release").isFile }
    }

    private suspend fun extract(input: InputStream, destination: File) {
        val base = destination.canonicalPath + File.separator
        fun inside(file: File): Boolean = (file.canonicalPath + File.separator).startsWith(base)

        TarArchiveInputStream(XZCompressorInputStream(input.buffered())).use { tar ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = tar.nextEntry ?: break
                val target = File(destination, entry.name)
                if (!inside(target)) throw IOException("Unsafe path in archive: ${entry.name}")
                val parent = target.parentFile!!
                when {
                    entry.isDirectory -> target.mkdirs()
                    entry.isSymbolicLink -> {
                        if (entry.linkName.startsWith("/") || !inside(File(parent, entry.linkName))) {
                            throw IOException("Unsafe link in archive: ${entry.name}")
                        }
                        parent.mkdirs()
                        target.delete()
                        Os.symlink(entry.linkName, target.path)
                    }
                    entry.isLink -> {
                        val source = File(destination, entry.linkName)
                        if (!inside(source)) throw IOException("Unsafe link in archive: ${entry.name}")
                        parent.mkdirs()
                        source.copyTo(target, overwrite = true)
                    }
                    entry.isFile -> {
                        parent.mkdirs()
                        target.outputStream().use { tar.copyTo(it) }
                    }
                }
            }
        }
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
