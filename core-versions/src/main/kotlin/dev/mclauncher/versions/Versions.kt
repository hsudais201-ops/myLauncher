package dev.mclauncher.versions

import dev.mclauncher.download.DownloadTask
import dev.mclauncher.download.Downloader
import dev.mclauncher.download.Http
import dev.mclauncher.download.objects
import dev.mclauncher.download.strings
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

data class RemoteVersion(val id: String, val type: String, val url: String, val sha1: String)

/** Shared game files. Libraries and assets are shared; saves and mods live per instance. */
class GameFiles(val root: File) {
    val libraries = File(root, "libraries")
    val assets = File(root, "assets")
    fun versionDir(id: String) = File(root, "versions/$id")
    fun versionJson(id: String) = File(versionDir(id), "$id.json")
    fun clientJar(id: String) = File(versionDir(id), "$id.jar")
}

object Rules {
    /** Evaluated as Linux arm64 with all optional features off. */
    fun allowed(rules: JSONArray?): Boolean {
        if (rules == null) return true
        var result = false
        for (rule in rules.objects()) {
            val os = rule.optJSONObject("os")
            val features = rule.optJSONObject("features")
            val osMatches = os == null ||
                (os.optString("name", "linux") == "linux" && os.optString("arch", "arm64") == "arm64")
            val featuresMatch = features == null ||
                features.keys().asSequence().all { !features.getBoolean(it) }
            if (osMatches && featuresMatch) result = rule.getString("action") == "allow"
        }
        return result
    }
}

data class Library(val path: String, val url: String, val sha1: String?)

/** A version JSON with its inheritsFrom chain already merged. */
class ResolvedVersion(
    val id: String,
    val jarId: String,
    val json: JSONObject,
    val libraries: List<Library>,
    val jvmArguments: JSONArray,
    val gameArguments: JSONArray,
) {
    val javaMajor: Int get() = json.optJSONObject("javaVersion")?.optInt("majorVersion", 8) ?: 8
}

class VersionRepository(val files: GameFiles, private val downloader: Downloader) {

    suspend fun remoteVersions(): List<RemoteVersion> =
        JSONObject(Http.get(MANIFEST)).getJSONArray("versions").objects().map {
            RemoteVersion(it.getString("id"), it.getString("type"), it.getString("url"), it.getString("sha1"))
        }

    private suspend fun ensureJson(id: String): JSONObject {
        checkId(id)
        val file = files.versionJson(id)
        if (!file.isFile) {
            val remote = remoteVersions().firstOrNull { it.id == id } ?: throw IOException("Unknown version $id")
            downloader.download(DownloadTask(remote.url, file, remote.sha1))
        }
        return JSONObject(file.readText())
    }

    suspend fun resolve(id: String, depth: Int = 0): ResolvedVersion {
        if (depth > 4) throw IOException("inheritsFrom chain too deep")
        val json = ensureJson(id)
        val parentId = json.optString("inheritsFrom")
        val parent = if (parentId.isEmpty()) null else resolve(parentId, depth + 1)
        val merged = JSONObject()
        for (source in listOfNotNull(parent?.json, json)) {
            source.keys().forEach { merged.put(it, source.get(it)) }
        }
        val own = json.optJSONArray("libraries")?.objects().orEmpty().mapNotNull(::parseLibrary)
        // Child libraries win over the parent's copy of the same artifact.
        val libraries = (own + parent?.libraries.orEmpty()).distinctBy { artifactKey(it.path) }
        fun arguments(kind: String): JSONArray {
            val out = JSONArray()
            parent?.let { p ->
                val inherited = if (kind == "jvm") p.jvmArguments else p.gameArguments
                for (i in 0 until inherited.length()) out.put(inherited.get(i))
            }
            val mine = json.optJSONObject("arguments")?.optJSONArray(kind)
            if (mine != null) {
                for (i in 0 until mine.length()) out.put(mine.get(i))
            }
            return out
        }
        return ResolvedVersion(id, parent?.jarId ?: id, merged, libraries, arguments("jvm"), arguments("game"))
    }

    private fun artifactKey(path: String): String {
        val parts = path.split('/')
        if (parts.size < 3) return path
        val artifact = parts.dropLast(2).joinToString("/")
        val version = parts[parts.size - 2]
        val classifier = parts.last().substringAfter("-$version", "")
        return artifact + classifier
    }

    private fun parseLibrary(lib: JSONObject): Library? {
        val name = lib.getString("name")
        // Desktop natives are useless on Android: they get replaced by our own builds.
        if (!Rules.allowed(lib.optJSONArray("rules")) || name.contains(":natives-")) return null
        val downloads = lib.optJSONObject("downloads")
        if (downloads != null) {
            val artifact = downloads.optJSONObject("artifact") ?: return null
            val url = artifact.optString("url")
            // An empty url means a loader installer creates the file: keep it on the classpath.
            return Library(safePath(artifact.getString("path")), url, artifact.optString("sha1").ifEmpty { null })
        }
        val parts = name.split(':')
        if (parts.size < 3) return null
        val suffix = if (parts.size > 3) "-${parts[3]}" else ""
        val path = "${parts[0].replace('.', '/')}/${parts[1]}/${parts[2]}/${parts[1]}-${parts[2]}$suffix.jar"
        val base = lib.optString("url").ifEmpty { "https://libraries.minecraft.net/" }.trimEnd('/')
        return Library(safePath(path), "$base/$path", lib.optString("sha1").ifEmpty { null })
    }

    /** Downloads everything a version needs. Safe to re-run: it repairs missing or damaged files. */
    suspend fun install(id: String, onStatus: (String) -> Unit): ResolvedVersion {
        onStatus("Reading version $id")
        val version = resolve(id)
        val (remote, local) = version.libraries.partition { it.url.isNotEmpty() }
        val missing = local.firstOrNull { !File(files.libraries, it.path).isFile }
        if (missing != null) throw IOException("Missing installer file: ${missing.path}")
        val tasks = remote.map { DownloadTask(it.url, File(files.libraries, it.path), it.sha1) }.toMutableList()
        version.json.optJSONObject("downloads")?.optJSONObject("client")?.let {
            tasks += DownloadTask(it.getString("url"), files.clientJar(version.jarId), it.getString("sha1"))
        }
        downloader.downloadAll(tasks) { done, total -> onStatus("Libraries $done/$total") }

        val index = version.json.optJSONObject("assetIndex") ?: return version
        val indexId = checkId(index.getString("id"))
        val indexFile = File(files.assets, "indexes/$indexId.json")
        downloader.download(DownloadTask(index.getString("url"), indexFile, index.getString("sha1")))
        val parsed = JSONObject(indexFile.readText())
        val objects = parsed.getJSONObject("objects")
        val names = objects.keys().asSequence().toList()
        val hashes = names.associateWith { name ->
            objects.getJSONObject(name).getString("hash").also {
                if (!it.matches(Regex("[0-9a-f]{40}"))) throw IOException("Bad asset hash")
            }
        }
        val assetTasks = hashes.values.map { hash ->
            val rel = "${hash.take(2)}/$hash"
            DownloadTask("https://resources.download.minecraft.net/$rel", File(files.assets, "objects/$rel"), hash)
        }
        downloader.downloadAll(assetTasks) { done, total -> onStatus("Assets $done/$total") }

        // Old versions read assets by name, not by hash.
        if (parsed.optBoolean("virtual") || parsed.optBoolean("map_to_resources")) {
            for ((name, hash) in hashes) {
                val target = File(files.assets, "virtual/$indexId/${safePath(name)}")
                if (!target.isFile) {
                    File(files.assets, "objects/${hash.take(2)}/$hash").copyTo(target, overwrite = true)
                }
            }
        }
        return version
    }

    fun installedIds(): List<String> = File(files.root, "versions").listFiles().orEmpty()
        .filter { File(it, "${it.name}.json").isFile }.map { it.name }.sorted()

    companion object {
        private const val MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

        fun checkId(id: String): String {
            require(id.matches(Regex("[A-Za-z0-9 ._+()-]+")) && !id.startsWith(".")) { "Bad id: $id" }
            return id
        }

        fun safePath(path: String): String {
            require(!path.startsWith("/") && path.split('/', '\\').none { it == ".." }) { "Unsafe path: $path" }
            return path
        }
    }
}
