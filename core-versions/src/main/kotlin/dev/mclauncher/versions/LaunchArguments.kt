package dev.mclauncher.versions

import dev.mclauncher.download.strings
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class Session(val playerName: String, val uuid: String, val accessToken: String, val userType: String)

data class LaunchCommand(val jvmArgs: List<String>, val mainClass: String, val gameArgs: List<String>) {
    /** For display and logs: never shows the access token. */
    fun redacted(token: String): String =
        (jvmArgs + mainClass + gameArgs).joinToString("\n") { if (token.length > 1) it.replace(token, "***") else it }
}

object LaunchArguments {
    fun build(
        version: ResolvedVersion,
        files: GameFiles,
        instance: Instance,
        gameDir: File,
        session: Session,
    ): LaunchCommand {
        val classpath = (version.libraries.map { File(files.libraries, it.path) } + files.clientJar(version.jarId))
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

        val legacy = version.json.optString("minecraftArguments")
        val game = if (legacy.isNotEmpty()) {
            legacy.split(' ').filter { it.isNotEmpty() }.map(::fill)
        } else {
            expand(version.gameArguments).map(::fill)
        }
        return LaunchCommand(jvm, version.json.getString("mainClass"), game)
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
