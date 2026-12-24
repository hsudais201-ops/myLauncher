package dev.mclauncher.mods

import dev.mclauncher.download.DownloadTask
import dev.mclauncher.download.Downloader
import dev.mclauncher.download.Http
import dev.mclauncher.versions.GameFiles
import dev.mclauncher.versions.VersionRepository
import java.io.File
import java.io.IOException
import java.util.jar.JarFile
import org.json.JSONObject

data class InstallerInfo(val mainClass: String, val versionId: String, val minecraft: String)

/** Downloads and inspects the official Forge and NeoForge installers. */
object Installers {
    const val FORGE_PROMOTIONS =
        "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json"
    const val NEOFORGE_VERSIONS =
        "https://maven.neoforged.net/api/maven/versions/releases/net/neoforged/neoforge"

    fun forgeVersions(promotions: String, minecraft: String): List<String> {
        val promos = JSONObject(promotions).getJSONObject("promos")
        return listOf("recommended", "latest")
            .mapNotNull { promos.optString("$minecraft-$it").ifEmpty { null } }
            .distinct()
    }

    /**
     * NeoForge 21.1.77 targets Minecraft 1.21.1. From the year-based releases on,
     * 26.1.0.5 targets 26.1 and 26.1.2.130 targets 26.1.2.
     */
    fun neoForgeMinecraft(version: String): String? {
        if ('+' in version) return null // built against a Minecraft snapshot
        val parts = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
        if (parts.size < 3) return null
        val (major, minor, patch) = parts
        return when {
            major >= 26 -> if (patch == 0) "$major.$minor" else "$major.$minor.$patch"
            minor == 0 -> "1.$major"
            else -> "1.$major.$minor"
        }
    }

    /** Stable builds newest first. Betas only if there is nothing else. */
    fun neoForgeVersions(response: String, minecraft: String): List<String> {
        val all = JSONObject(response).getJSONArray("versions")
        val matching = (0 until all.length()).map { all.getString(it) }
            .filter { neoForgeMinecraft(it) == minecraft }
        val numeric = Comparator<String> { a, b ->
            val x = a.substringBefore('-').split('.').map { it.toInt() }
            val y = b.substringBefore('-').split('.').map { it.toInt() }
            (0 until maxOf(x.size, y.size))
                .map { x.getOrElse(it) { 0 }.compareTo(y.getOrElse(it) { 0 }) }
                .firstOrNull { it != 0 } ?: 0
        }
        val stable = matching.filter { '-' !in it }
        return stable.ifEmpty { matching }.sortedWith(numeric.reversed())
    }

    fun url(loader: Loader, minecraft: String, version: String): String {
        require(version.matches(Regex("[A-Za-z0-9._-]+"))) { "Bad loader version: $version" }
        VersionRepository.checkId(minecraft)
        return when (loader) {
            Loader.FORGE -> "https://maven.minecraftforge.net/net/minecraftforge/forge/" +
                "$minecraft-$version/forge-$minecraft-$version-installer.jar"
            Loader.NEOFORGE -> "https://maven.neoforged.net/releases/net/neoforged/neoforge/" +
                "$version/neoforge-$version-installer.jar"
            else -> throw IllegalArgumentException("${loader.id} has no installer")
        }
    }

    /** Checked against the SHA-1 that the Maven repository publishes next to the file. */
    suspend fun download(downloader: Downloader, loader: Loader, minecraft: String, version: String, to: File) {
        val url = url(loader, minecraft, version)
        val sha1 = Http.get("$url.sha1").trim().lowercase()
        if (!sha1.matches(Regex("[0-9a-f]{40}"))) throw IOException("No checksum for $url")
        downloader.download(DownloadTask(url, to, sha1))
    }

    fun read(jar: File): InstallerInfo = JarFile(jar).use { zip ->
        fun json(name: String): JSONObject {
            val entry = zip.getEntry(name)
                ?: throw IOException("This installer is too old to run without its window")
            return JSONObject(zip.getInputStream(entry).bufferedReader().use { it.readText() })
        }
        val mainClass = zip.manifest?.mainAttributes?.getValue("Main-Class")
            ?: throw IOException("The installer has no Main-Class")
        InstallerInfo(
            mainClass,
            VersionRepository.checkId(json("version.json").getString("id")),
            json("install_profile.json").getString("minecraft"),
        )
    }

    /** Both installers refuse a folder that no launcher has used. */
    fun prepare(files: GameFiles) {
        files.root.mkdirs()
        val profiles = File(files.root, "launcher_profiles.json")
        if (!profiles.isFile) profiles.writeText("""{"profiles":{}}""")
    }
}
