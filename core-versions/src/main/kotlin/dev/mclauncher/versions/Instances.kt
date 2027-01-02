package dev.mclauncher.versions

import dev.mclauncher.download.replaceWith
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/** The library that translates the game's desktop OpenGL. [id] is what is saved. */
enum class Renderer(val id: String) {
    AUTO(""), GL4ES("gl4es"), MOBILEGLUES("mobileglues"), LTW("ltw"),
    /** A library the player imported. */
    CUSTOM("custom");

    companion object {
        fun of(id: String) = values().firstOrNull { it.id == id } ?: AUTO
    }
}

/** An isolated game directory bound to one version, with its own settings. */
data class Instance(
    val name: String,
    val versionId: String,
    val ramMb: Int = 1024,
    val jvmArgs: String = "",
    val runtime: String = "", // empty: pick automatically
    val renderer: Renderer = Renderer.AUTO,
    val server: String = "", // host or host:port to join as the game starts
    val favorite: Boolean = false, // listed first
    val servers: List<String> = emptyList(), // saved addresses; [server] is the one joined
    val gameArgs: String = "", // added after the game's own arguments
)

class InstanceStore(private val root: File) {
    fun dir(name: String) = File(root, checkName(name))
    fun gameDir(name: String) = File(dir(name), "game")

    fun list(): List<Instance> = root.listFiles().orEmpty().mapNotNull { folder ->
        runCatching {
            val json = JSONObject(File(folder, "instance.json").readText())
            Instance(folder.name, json.getString("version"), json.optInt("ram", 1024), json.optString("jvmArgs"),
                json.optString("runtime"), Renderer.of(json.optString("renderer")), json.optString("server"),
                json.optBoolean("favorite"), savedServers(json),
                json.optString("gameArgs"))
        }.getOrNull()
    }.sortedWith(compareBy<Instance> { !it.favorite }.thenBy { it.name.lowercase() })

    private fun savedServers(json: JSONObject): List<String> {
        val array = json.optJSONArray("servers") ?: return emptyList()
        return (0 until array.length()).map { array.getString(it) }
    }

    fun create(instance: Instance) {
        if (dir(instance.name).exists()) throw IOException("\"${instance.name}\" already exists")
        save(instance)
    }

    fun save(instance: Instance) {
        gameDir(instance.name).mkdirs()
        val json = JSONObject()
            .put("version", instance.versionId)
            .put("ram", instance.ramMb)
            .put("jvmArgs", instance.jvmArgs)
            .put("runtime", instance.runtime)
            .put("renderer", instance.renderer.id)
            .put("server", instance.server)
            .put("favorite", instance.favorite)
            .put("servers", JSONArray(instance.servers))
            .put("gameArgs", instance.gameArgs)
        File(dir(instance.name), "instance.json").replaceWith(json.toString().toByteArray())
    }

    /** Saves edited settings, renaming first if [edited] has a new name. */
    fun update(from: String, edited: Instance) {
        if (edited.name != from) rename(from, edited.name)
        save(edited)
    }

    fun delete(name: String) {
        dir(name).deleteRecursively()
    }

    fun rename(from: String, to: String) {
        if (dir(to).exists() || !dir(from).renameTo(dir(to))) throw IOException("Cannot rename to \"$to\"")
    }

    fun duplicate(from: String, to: String) {
        if (dir(to).exists()) throw IOException("\"$to\" already exists")
        if (!dir(from).copyRecursively(dir(to))) throw IOException("Copy failed")
    }

    private fun checkName(name: String): String {
        require(name.matches(Regex("[A-Za-z0-9 ._()-]{1,48}")) && !name.startsWith(".")) {
            "Name: up to 48 letters, digits, spaces, . _ - ( )"
        }
        return name
    }
}
