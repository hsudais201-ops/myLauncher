package dev.mclauncher.mods

import dev.mclauncher.download.objects
import dev.mclauncher.versions.VersionRepository
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import org.json.JSONObject

data class CurseFile(val projectId: Int, val fileId: Int)

/** CurseForge modpack zip: a manifest listing file ids, plus an overrides folder. */
object CursePack {
    private fun manifest(zip: ZipFile): JSONObject {
        val entry = zip.getEntry("manifest.json") ?: throw IOException("Not a CurseForge modpack")
        return JSONObject(zip.getInputStream(entry).bufferedReader().use { it.readText() })
    }

    fun isCursePack(archive: File): Boolean = ZipFile(archive).use { it.getEntry("manifest.json") != null }

    fun read(archive: File): Pack = ZipFile(archive).use { zip ->
        val json = manifest(zip)
        val minecraft = json.getJSONObject("minecraft")
        val ids = minecraft.optJSONArray("modLoaders")?.objects()?.map { it.getString("id") }.orEmpty()
        var loader: Loader? = null
        var loaderVersion = ""
        for (id in ids) {
            val found = Loader.values().firstOrNull { id.startsWith("${it.id}-") }
                ?: throw IOException("Loader $id is not supported yet")
            loader = found
            loaderVersion = id.removePrefix("${found.id}-")
        }
        Pack(json.optString("name", "CurseForge pack"), minecraft.getString("version"), loader, loaderVersion)
    }

    fun files(archive: File): List<CurseFile> = ZipFile(archive).use { zip ->
        manifest(zip).getJSONArray("files").objects()
            .filter { it.optBoolean("required", true) }
            .map { CurseFile(it.getInt("projectID"), it.getInt("fileID")) }
    }

    fun extractOverrides(archive: File, gameDir: File) = ZipFile(archive).use { zip ->
        val prefix = manifest(zip).optString("overrides", "overrides").trimEnd('/') + "/"
        for (entry in zip.entries()) {
            if (entry.isDirectory || !entry.name.startsWith(prefix)) continue
            val target = File(gameDir, VersionRepository.safePath(entry.name.removePrefix(prefix)))
            target.parentFile?.mkdirs()
            zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
        }
    }
}
