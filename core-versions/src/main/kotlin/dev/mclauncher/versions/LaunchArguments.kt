package dev.mclauncher.versions

import dev.mclauncher.download.strings
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class Session(val playerName: String, val uuid: String, val accessToken: String, val userType: String)

data class LaunchCommand(val jvmArgs: List<String>, val mainClass: String, val gameArgs: List<String>) {
    /** JNI cannot take "-cp", so the class path has to be handed over separately. */
    fun splitClasspath(): Pair<String, List<String>> {
        val at = jvmArgs.indexOfLast { it == "-cp" || it == "-classpath" }
        require(at >= 0 && at + 1 < jvmArgs.size) { "The launch command has no class path" }
        return jvmArgs[at + 1] to joinPairs(jvmArgs.filterIndexed { index, _ -> index != at && index != at + 1 })
    }

    /**
     * The java program accepts "--add-opens value", but a JVM started through JNI needs
     * "--add-opens=value". Forge and NeoForge use the two-word form.
     */
    private fun joinPairs(args: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < args.size) {
            val option = if (args[i] == "-p") "--module-path" else args[i]
            if (option in pairedOptions && i + 1 < args.size) {
                out += "$option=${args[i + 1]}"
                i += 2
            } else {
                out += args[i++]
            }
        }
        return out
    }

    /** For display and logs: never shows the access token. */
    fun redacted(token: String): String =
        (jvmArgs + mainClass + gameArgs).joinToString("\n") { if (token.length > 1) it.replace(token, "***") else it }
}

/** A host name or IPv4 address, with an optional port. */
val serverAddress = Regex("[A-Za-z0-9_][A-Za-z0-9._-]*(:[0-9]{1,5})?")

private val pairedOptions = setOf(
    "--module-path", "--upgrade-module-path", "--add-modules", "--limit-modules", "--add-opens",
    "--add-exports", "--add-reads", "--patch-module", "--enable-native-access",
)

private val lwjgl3 = Regex("^org/lwjgl/lwjgl(-[a-z0-9]+)?/3\\.")

// LWJGL 2's jars, of Minecraft 1.12.2 and older.
private val lwjgl2 = Regex("^org/lwjgl/lwjgl/(lwjgl|lwjgl_util|lwjgl-platform)/2\\.")

/** Versions that need the launcher's LWJGL 2 jar rather than the LWJGL 3 one. */
val ResolvedVersion.usesLwjgl2: Boolean
    get() = libraries.any { lwjgl2.containsMatchIn(it.path) }

// The LWJGL modules the launcher has Android builds of. A newer Minecraft that asks for another one
// is refused here, rather than crashing while it starts.
private val builtModules = setOf(
    "egl", "freetype", "glfw", "jemalloc", "openal", "opengl", "opengles",
    "sdl", "shaderc", "spvc", "stb", "tinyfd", "vma", "vulkan",
)
private val lwjglModule = Regex("^org/lwjgl/lwjgl-([a-z0-9]+)/")

/**
 * What the launcher can start today: versions that need no more than Java 25 and only the LWJGL
 * modules it builds, or LWJGL 2.
 */
val ResolvedVersion.isPlayable: Boolean
    get() = javaMajor <= 25 && (usesLwjgl2 || libraries.any { lwjgl3.containsMatchIn(it.path) }) &&
        libraries.all { lib -> lwjglModule.find(lib.path)?.let { it.groupValues[1] in builtModules } ?: true }

/**
 * Minecraft 26.2 and newer can draw with Vulkan, which the launcher does not offer.
 * For those versions this sets the game's own graphics option in [gameDir] to OpenGL, leaving
 * every other option as it was.
 */
fun ResolvedVersion.preferOpenGl(gameDir: File) {
    if (libraries.none { it.path.startsWith("org/lwjgl/lwjgl-vulkan/") }) return
    val options = File(gameDir, "options.txt")
    val kept = if (options.isFile) {
        options.readLines().filterNot { it.startsWith("preferredGraphicsBackend:") }
    } else {
        emptyList()
    }
    gameDir.mkdirs()
    options.writeText((kept + "preferredGraphicsBackend:\"opengl\"").joinToString("\n", postfix = "\n"))
}

/**
 * The library that gives the game desktop OpenGL. Java 8 versions use OpenGL 2.1 and older, which
 * GL4ES translates. Newer ones need OpenGL 3.2, which MobileGlues translates.
 */
val ResolvedVersion.glLibrary: String
    get() = glLibrary(Renderer.AUTO)

/**
 * GL4ES stops at OpenGL 2.1, so choosing it has no effect on versions that need more. LTW has only
 * the OpenGL 3.2 core profile, so choosing it has no effect on the older ones.
 */
fun ResolvedVersion.glLibrary(renderer: Renderer): String = when {
    javaMajor <= 8 && renderer != Renderer.MOBILEGLUES -> "libgl4es.so"
    javaMajor > 8 && renderer == Renderer.LTW -> "libltw.so"
    else -> "libmobileglues.so"
}

object LaunchArguments {
    fun build(
        version: ResolvedVersion,
        files: GameFiles,
        instance: Instance,
        gameDir: File,
        session: Session,
        lwjglJar: File? = null,
    ): LaunchCommand {
        // [lwjglJar] matches the launcher's Android natives, so it replaces the game's LWJGL.
        val libraries = version.libraries
            .filterNot { lwjglJar != null && (lwjgl3.containsMatchIn(it.path) || lwjgl2.containsMatchIn(it.path)) }
            .map { File(files.libraries, it.path) }
        val classpath = (listOfNotNull(lwjglJar) + libraries + files.clientJar(version.jarId))
            .joinToString(":") { it.absolutePath }
        val indexId = version.json.optJSONObject("assetIndex")?.optString("id") ?: "legacy"
        val natives = File(files.versionDir(version.id), "natives").absolutePath
        val values = mapOf(
            "auth_player_name" to session.playerName,
            "auth_uuid" to session.uuid,
            "auth_access_token" to session.accessToken,
            "auth_session" to session.accessToken,
            "user_type" to session.userType,
            "user_properties" to "{}",
            "version_name" to version.id,
            "version_type" to version.json.optString("type", "release"),
            "game_directory" to gameDir.absolutePath,
            "assets_root" to files.assets.absolutePath,
            "game_assets" to File(files.assets, "virtual/$indexId").absolutePath,
            "assets_index_name" to indexId,
            "natives_directory" to natives,
            "library_directory" to files.libraries.absolutePath,
            "classpath" to classpath,
            "classpath_separator" to ":",
            "launcher_name" to "mclauncher",
            "launcher_version" to "0.2",
            "clientid" to "",
            "auth_xuid" to "",
        )
        fun fill(text: String) = values.entries.fold(text) { acc, (key, value) -> acc.replace("\${$key}", value) }

        val jvm = mutableListOf("-Xmx${instance.ramMb}m", "-Dlog4j2.formatMsgNoLookups=true")
        jvm += instance.jvmArgs.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val fromVersion = expand(version.jvmArguments).map(::fill)
        jvm += if (fromVersion.isEmpty()) {
            listOf("-Djava.library.path=$natives", "-cp", classpath)
        } else {
            fromVersion
        }

        // See VersionRepository.ensureLogConfig. Last, so that nothing above overrides it.
        version.json.optJSONObject("logging")?.optJSONObject("client")?.let {
            val config = files.logConfig(it.getJSONObject("file").getString("id"))
            jvm += it.getString("argument").replace("\${path}", config.absolutePath)
        }

        val legacy = version.json.optString("minecraftArguments")
        val game = if (legacy.isNotEmpty()) {
            legacy.split(' ').filter { it.isNotEmpty() }.map(::fill)
        } else {
            expand(version.gameArguments).map(::fill)
        }
        return LaunchCommand(jvm, version.json.getString("mainClass"), game + join(version, instance.server) +
            instance.gameArgs.split(Regex("\\s+")).filter { it.isNotEmpty() })
    }

    /** 1.20 and newer name it "quick play"; older versions take the host and port apart. */
    private fun join(version: ResolvedVersion, server: String): List<String> {
        val address = server.trim()
        if (address.isEmpty() || !serverAddress.matches(address)) return emptyList()
        if ("quickPlayMultiplayer" in version.gameArguments.toString()) {
            return listOf("--quickPlayMultiplayer", address)
        }
        val port = address.substringAfter(':', "25565")
        return listOf("--server", address.substringBefore(':'), "--port", port)
    }

    private fun expand(arguments: JSONArray): List<String> {
        val out = mutableListOf<String>()
        for (i in 0 until arguments.length()) {
            val item = arguments.get(i)
            if (item is String) {
                out += item
            } else if (item is JSONObject && Rules.allowed(item.optJSONArray("rules"))) {
                val value = item.get("value")
                if (value is JSONArray) out += value.strings() else out += value.toString()
            }
        }
        return out
    }
}
