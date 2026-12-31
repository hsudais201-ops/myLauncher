package dev.mclauncher.mods

import dev.mclauncher.download.DownloadTask
import dev.mclauncher.download.Downloader
import dev.mclauncher.download.Http
import dev.mclauncher.download.objects
import dev.mclauncher.download.strings
import dev.mclauncher.versions.GameFiles
import dev.mclauncher.versions.VersionRepository
import java.io.File
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import java.io.OutputStream
import org.json.JSONArray
import org.json.JSONObject

private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

/**
 * Fabric and Quilt ship ready-made version JSONs. Forge and NeoForge ship installer JARs,
 * which have to run on a Java runtime (see [Installers]).
 */
enum class Loader(val id: String, val packKey: String, private val meta: String = "") {
    FABRIC("fabric", "fabric-loader", "https://meta.fabricmc.net/v2/versions/loader"),
    QUILT("quilt", "quilt-loader", "https://meta.quiltmc.org/v3/versions/loader"),
    FORGE("forge", "forge"),
    NEOFORGE("neoforge", "neoforge");

    val needsInstaller: Boolean get() = meta.isEmpty()

    /** The loader's own version inside [versionId], a version of this loader for [minecraft]. */
    fun loaderVersion(versionId: String, minecraft: String): String = when (this) {
        FABRIC, QUILT -> versionId.removePrefix("$packKey-").removeSuffix("-$minecraft")
        FORGE -> versionId.substringAfter("-forge-")
        NEOFORGE -> versionId.removePrefix("neoforge-")
    }

    /** True if [versionId] is a version of this loader. */
    fun matches(versionId: String): Boolean = when (this) {
        FABRIC, QUILT -> versionId.startsWith(packKey)
        FORGE -> versionId.contains("-forge")
        NEOFORGE -> versionId.startsWith("neoforge-")
    }

    /** Loader versions for a Minecraft version, the one to install by default first. */
    suspend fun versions(minecraft: String): List<String> = when (this) {
        FABRIC, QUILT -> JSONArray(Http.get("$meta/${encode(minecraft)}")).objects()
            .map { it.getJSONObject("loader").getString("version") }
        FORGE -> Installers.forgeVersions(Http.get(Installers.FORGE_PROMOTIONS), minecraft)
        NEOFORGE -> Installers.neoForgeVersions(Http.get(Installers.NEOFORGE_VERSIONS), minecraft)
    }

    /** Fabric and Quilt only: writes the version JSON and returns its version id. */
    suspend fun installProfile(files: GameFiles, minecraft: String, loaderVersion: String): String {
        check(!needsInstaller) { "$id is installed by its installer" }
        val json = JSONObject(Http.get("$meta/${encode(minecraft)}/${encode(loaderVersion)}/profile/json"))
        val id = VersionRepository.checkId(json.getString("id"))
        files.versionDir(id).mkdirs()
        files.versionJson(id).writeText(json.toString())
        return id
    }
}

data class Project(val id: String, val title: String, val description: String, val downloads: Int)

/** What Modrinth has besides mods. These are not tied to a mod loader. */
enum class PackKind(val facet: String) { RESOURCE_PACK("resourcepack"), SHADER("shader"), MODPACK("modpack") }

class Modrinth(private val downloader: Downloader) {
    private val api = "https://api.modrinth.com/v2"

    suspend fun search(query: String, minecraft: String, loader: Loader): List<Project> {
        val facets = JSONArray()
            .put(JSONArray().put("project_type:mod"))
            .put(JSONArray().put("versions:$minecraft"))
            .put(JSONArray().put("categories:${loader.id}"))
        return hits(query, facets)
    }

    /** [minecraft] may be null, to list packs for any version. */
    suspend fun searchPacks(query: String, kind: PackKind, minecraft: String?): List<Project> {
        val facets = JSONArray().put(JSONArray().put("project_type:${kind.facet}"))
        if (minecraft != null) facets.put(JSONArray().put("versions:$minecraft"))
        return hits(query, facets)
    }

    private suspend fun hits(query: String, facets: JSONArray): List<Project> {
        val url = "$api/search?limit=25&query=${encode(query)}&facets=${encode(facets.toString())}"
        return JSONObject(Http.get(url)).getJSONArray("hits").objects().map {
            Project(it.getString("project_id"), it.getString("title"), it.getString("description"),
                it.optInt("downloads"))
        }
    }

    /** Downloads the newest matching file of a resource pack, shader or modpack into [folder]. */
    suspend fun downloadPack(projectId: String, minecraft: String?, folder: File): File {
        val filter = minecraft?.let { "?game_versions=${encode("[\"$it\"]")}" }.orEmpty()
        val versions = JSONArray(Http.get("$api/project/${encode(projectId)}/version$filter")).objects()
        val version = versions.firstOrNull { it.optString("version_type") == "release" }
            ?: versions.firstOrNull()
            ?: throw IOException("No file of $projectId for Minecraft ${minecraft ?: "any version"}")
        val files = version.getJSONArray("files").objects()
        val file = files.firstOrNull { it.optBoolean("primary") } ?: files.first()
        val name = file.getString("filename")
        if (name.contains('/') || name.contains('\\') || name.startsWith(".")) throw IOException("Bad file name")
        val target = File(folder, name)
        downloader.download(DownloadTask(file.getString("url"), target,
            file.getJSONObject("hashes").getString("sha1")))
        return target
    }

    /** Installs the newest matching release plus its required dependencies. */
    suspend fun install(projectId: String, minecraft: String, loader: Loader, modsDir: File,
                        seen: MutableSet<String> = mutableSetOf()) {
        if (!seen.add(projectId)) return
        val url = "$api/project/${encode(projectId)}/version" +
            "?loaders=${encode("[\"${loader.id}\"]")}&game_versions=${encode("[\"$minecraft\"]")}"
        val versions = JSONArray(Http.get(url)).objects()
        val version = versions.firstOrNull { it.optString("version_type") == "release" }
            ?: versions.firstOrNull()
            ?: throw IOException("No build of $projectId for $minecraft ${loader.id}")
        val files = version.getJSONArray("files").objects()
        val file = files.firstOrNull { it.optBoolean("primary") } ?: files.first()
        val name = file.getString("filename")
        if (name.contains('/') || name.contains('\\') || name.startsWith(".")) throw IOException("Bad file name")
        downloader.download(DownloadTask(file.getString("url"), File(modsDir, name),
            file.getJSONObject("hashes").getString("sha1")))
        for (dependency in version.getJSONArray("dependencies").objects()) {
            val id = dependency.optString("project_id")
            if (dependency.optString("dependency_type") == "required" && id.isNotEmpty() && id != "null") {
                install(id, minecraft, loader, modsDir, seen)
            }
        }
    }
}

/** Replaces Modrinth mods that have a newer release. Returns how many were updated. */
suspend fun updateMods(downloader: Downloader, modsDir: File, minecraft: String, loader: Loader): Int {
    val installed = modsDir.listFiles().orEmpty().filter { it.name.endsWith(".jar") }.associateBy { file ->
        MessageDigest.getInstance("SHA-1").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    }
    if (installed.isEmpty()) return 0
    val body = JSONObject()
        .put("hashes", JSONArray(installed.keys.toList()))
        .put("algorithm", "sha1")
        .put("loaders", JSONArray().put(loader.id))
        .put("game_versions", JSONArray().put(minecraft))
        .put("version_types", JSONArray().put("release"))
    val response = Http.request("https://api.modrinth.com/v2/version_files/update", body.toString())
    if (response.code != 200) throw IOException("Modrinth returned HTTP ${response.code}")
    val latest = JSONObject(response.body)
    var updated = 0
    for ((hash, old) in installed) {
        val files = latest.optJSONObject(hash)?.getJSONArray("files")?.objects() ?: continue
        // The installed file already belongs to the latest version.
        if (files.any { it.getJSONObject("hashes").getString("sha1") == hash }) continue
        val file = files.firstOrNull { it.optBoolean("primary") } ?: files.firstOrNull() ?: continue
        val name = file.getString("filename")
        if (name.contains('/') || name.contains('\\') || name.startsWith(".")) throw IOException("Bad file name")
        val target = File(modsDir, name)
        downloader.download(DownloadTask(file.getString("url"), target,
            file.getJSONObject("hashes").getString("sha1")))
        if (target != old) old.delete()
        updated++
    }
    return updated
}

data class Pack(val name: String, val minecraft: String, val loader: Loader?, val loaderVersion: String)

/** Modrinth .mrpack import. */
class Mrpack(private val downloader: Downloader) {
    private val hosts = setOf("cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com")

    fun read(archive: File): Pack = ZipFile(archive).use { zip ->
        val index = index(zip)
        val dependencies = index.getJSONObject("dependencies")
        val loader = Loader.values().firstOrNull { dependencies.has(it.packKey) }
        Pack(index.getString("name"), dependencies.getString("minecraft"), loader,
            loader?.let { dependencies.getString(it.packKey) }.orEmpty())
    }

    /**
     * Writes [pack] with the instance's mods, settings and packs inside it. Everything goes into
     * "overrides", so the file is complete by itself; worlds, logs and accounts are left out.
     */
    fun export(gameDir: File, pack: Pack, out: OutputStream) {
        val dependencies = JSONObject().put("minecraft", pack.minecraft)
        pack.loader?.let { dependencies.put(it.packKey, pack.loaderVersion) }
        val index = JSONObject().put("formatVersion", 1).put("game", "minecraft").put("versionId", "1")
            .put("name", pack.name).put("files", JSONArray()).put("dependencies", dependencies)
        ZipOutputStream(out).use { zip ->
            fun add(name: String, write: () -> Unit) {
                zip.putNextEntry(ZipEntry(name))
                write()
                zip.closeEntry()
            }
            add("modrinth.index.json") { zip.write(index.toString(2).toByteArray()) }
            val included = listOf("mods", "config", "resourcepacks", "shaderpacks", "options.txt")
            for (top in included) {
                File(gameDir, top).walkTopDown().filter { it.isFile }.forEach { file ->
                    add("overrides/" + file.relativeTo(gameDir).invariantSeparatorsPath) {
                        file.inputStream().use { it.copyTo(zip) }
                    }
                }
            }
        }
    }

    suspend fun install(archive: File, gameDir: File, onStatus: (String) -> Unit) {
        ZipFile(archive).use { zip ->
            val tasks = index(zip).getJSONArray("files").objects()
                .filter { it.optJSONObject("env")?.optString("client") != "unsupported" }
                .map { entry ->
                    val url = entry.getJSONArray("downloads").strings().firstOrNull { URL(it).host in hosts }
                        ?: throw IOException("Pack uses a download host that is not allowed")
                    DownloadTask(url, inside(gameDir, entry.getString("path")),
                        entry.getJSONObject("hashes").getString("sha1"))
                }
            downloader.downloadAll(tasks) { done, total -> onStatus("Pack files $done/$total") }
            for (prefix in listOf("overrides/", "client-overrides/")) {
                for (entry in zip.entries()) {
                    if (entry.isDirectory || !entry.name.startsWith(prefix)) continue
                    val target = inside(gameDir, entry.name.removePrefix(prefix))
                    target.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                }
            }
        }
    }

    private fun index(zip: ZipFile): JSONObject {
        val entry = zip.getEntry("modrinth.index.json") ?: throw IOException("Not a .mrpack file")
        return JSONObject(zip.getInputStream(entry).bufferedReader().use { it.readText() })
    }

    private fun inside(root: File, path: String) = File(root, VersionRepository.safePath(path))
}
