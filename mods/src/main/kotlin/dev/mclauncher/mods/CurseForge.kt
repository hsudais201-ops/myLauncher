package dev.mclauncher.mods

import dev.mclauncher.download.DownloadTask
import dev.mclauncher.download.Downloader
import dev.mclauncher.download.Http
import dev.mclauncher.download.objects
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import org.json.JSONObject

/** CurseForge needs your own API key from console.curseforge.com. */
class CurseForge(private val downloader: Downloader, private val apiKey: String) {
    private val api = "https://api.curseforge.com/v1"

    private suspend fun get(path: String): JSONObject {
        require(apiKey.isNotBlank()) { "Enter your CurseForge API key in the Settings tab" }
        val response = Http.request("$api/$path", headers = mapOf("x-api-key" to apiKey))
        if (response.code != 200) throw IOException("CurseForge returned HTTP ${response.code}")
        return JSONObject(response.body)
    }

    private fun loaderType(loader: Loader) = when (loader) {
        Loader.FORGE -> 1
        Loader.FABRIC -> 4
        Loader.QUILT -> 5
        Loader.NEOFORGE -> 6
    }

    /** Downloads the exact files a modpack lists. Jars go to mods, zips to resourcepacks. */
    suspend fun installFiles(list: List<CurseFile>, gameDir: File, onStatus: (String) -> Unit) {
        val blocked = mutableListOf<String>()
        list.forEachIndexed { index, item ->
            onStatus("Pack files ${index + 1}/${list.size}")
            val file = get("mods/${item.projectId}/files/${item.fileId}").getJSONObject("data")
            val name = file.getString("fileName")
            if (name.contains('/') || name.contains('\\') || name.startsWith(".")) throw IOException("Bad file name")
            if (file.isNull("downloadUrl")) {
                blocked += name
            } else {
                val folder = if (name.endsWith(".jar")) "mods" else "resourcepacks"
                val sha1 = file.getJSONArray("hashes").objects()
                    .firstOrNull { it.getInt("algo") == 1 }?.getString("value")
                downloader.download(DownloadTask(file.getString("downloadUrl"), File(gameDir, "$folder/$name"), sha1))
            }
        }
        if (blocked.isNotEmpty()) {
            File(gameDir, "missing-mods.txt").writeText(blocked.joinToString("\n"))
        }
    }

    suspend fun search(query: String, minecraft: String, loader: Loader): List<Project> {
        val path = "mods/search?gameId=432&classId=6&pageSize=25&sortField=2&sortOrder=desc" +
            "&gameVersion=${URLEncoder.encode(minecraft, "UTF-8")}&modLoaderType=${loaderType(loader)}" +
            "&searchFilter=${URLEncoder.encode(query, "UTF-8")}"
        return get(path).getJSONArray("data").objects().map {
            Project(it.getInt("id").toString(), it.getString("name"), it.optString("summary"),
                it.optInt("downloadCount"))
        }
    }

    suspend fun searchWorlds(query: String, minecraft: String): List<Project> {
        val path = "mods/search?gameId=432&classId=17&pageSize=25&sortField=2&sortOrder=desc" +
            "&gameVersion=${URLEncoder.encode(minecraft, "UTF-8")}" +
            "&searchFilter=${URLEncoder.encode(query, "UTF-8")}"
        return get(path).getJSONArray("data").objects().map {
            Project(it.getInt("id").toString(), it.getString("name"), it.optString("summary"),
                it.optInt("downloadCount"))
        }
    }

    /** Downloads the newest zip of a world for [minecraft] into [folder]; the caller unpacks it. */
    suspend fun downloadWorld(projectId: String, minecraft: String, folder: File): File {
        val path = "mods/${projectId.toInt()}/files?gameVersion=${URLEncoder.encode(minecraft, "UTF-8")}"
        val file = get(path).getJSONArray("data").objects().maxByOrNull { it.getString("fileDate") }
            ?: throw IOException("No file for Minecraft $minecraft")
        val name = file.getString("fileName")
        if (file.isNull("downloadUrl")) {
            throw IOException("The author blocks third-party downloads: get $name from the website")
        }
        if (name.contains('/') || name.contains('\\') || name.startsWith(".")) throw IOException("Bad file name")
        val sha1 = file.getJSONArray("hashes").objects().firstOrNull { it.getInt("algo") == 1 }?.getString("value")
        val target = File(folder, name)
        downloader.download(DownloadTask(file.getString("downloadUrl"), target, sha1))
        return target
    }

    suspend fun install(modId: String, minecraft: String, loader: Loader, modsDir: File,
                        seen: MutableSet<String> = mutableSetOf()) {
        if (!seen.add(modId)) return
        val path = "mods/${modId.toInt()}/files?gameVersion=${URLEncoder.encode(minecraft, "UTF-8")}" +
            "&modLoaderType=${loaderType(loader)}"
        val file = get(path).getJSONArray("data").objects().maxByOrNull { it.getString("fileDate") }
            ?: throw IOException("No file for $minecraft ${loader.id}")
        if (file.isNull("downloadUrl")) {
            throw IOException("The author blocks third-party downloads: get ${file.getString("fileName")} from the website")
        }
        val name = file.getString("fileName")
        if (name.contains('/') || name.contains('\\') || name.startsWith(".")) throw IOException("Bad file name")
        val sha1 = file.getJSONArray("hashes").objects().firstOrNull { it.getInt("algo") == 1 }?.getString("value")
        downloader.download(DownloadTask(file.getString("downloadUrl"), File(modsDir, name), sha1))
        for (dependency in file.getJSONArray("dependencies").objects()) {
            if (dependency.getInt("relationType") == 3) { // required
                install(dependency.getInt("modId").toString(), minecraft, loader, modsDir, seen)
            }
        }
    }
}
