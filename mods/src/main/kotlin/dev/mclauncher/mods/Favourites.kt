package dev.mclauncher.mods

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Search results the player starred. [kind] keeps each site and content type apart. */
class Favourites(private val file: File) {
    private fun read(): List<JSONObject> = runCatching {
        val array = JSONArray(file.readText())
        (0 until array.length()).map(array::getJSONObject)
    }.getOrDefault(emptyList())

    fun list(kind: String): List<Project> = read().filter { it.optString("kind") == kind }.map {
        Project(it.getString("id"), it.getString("title"), it.optString("description"), 0)
    }

    fun toggle(kind: String, project: Project) {
        val all = read()
        val others = all.filterNot { it.optString("kind") == kind && it.optString("id") == project.id }
        val next = if (others.size < all.size) others else all + JSONObject().put("kind", kind)
            .put("id", project.id).put("title", project.title).put("description", project.description)
        file.writeText(JSONArray(next).toString())
    }
}
