package dev.mclauncher.mods

import dev.mclauncher.versions.GameFiles
import dev.mclauncher.versions.VersionRepository
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.jar.JarFile
import org.json.JSONArray
import org.json.JSONObject

/** What an OptiFine jar says about itself. [edition] is for example HD_U_I6. */
data class OptiFineInfo(val minecraft: String, val edition: String, val wrapper: String?) {
    val versionId get() = "$minecraft-OptiFine_$edition"
    private val artifact get() = "${minecraft}_$edition"

    /** Where the patched classes go, under the libraries folder. */
    val libraryPath get() = "optifine/OptiFine/$artifact/OptiFine-$artifact.jar"

    fun versionJson(): JSONObject {
        fun library(name: String, path: String, url: String = "") = JSONObject().put("name", name)
            .put("downloads", JSONObject().put("artifact", JSONObject().put("path", path).put("url", url)))
        // Jars without their own wrapper use Mojang's.
        val launcher = if (wrapper != null) {
            library("optifine:launchwrapper-of:$wrapper", wrapperPath!!)
        } else {
            val path = "net/minecraft/launchwrapper/1.12/launchwrapper-1.12.jar"
            library("net.minecraft:launchwrapper:1.12", path, "https://libraries.minecraft.net/$path")
        }
        return JSONObject()
            .put("id", versionId)
            .put("inheritsFrom", minecraft)
            .put("type", "release")
            .put("mainClass", "net.minecraft.launchwrapper.Launch")
            .put("arguments", JSONObject().put("game",
                JSONArray().put("--tweakClass").put("optifine.OptiFineTweaker")))
            .put("libraries", JSONArray().put(launcher).put(library("optifine:OptiFine:$artifact", libraryPath)))
    }

    val wrapperPath get() = wrapper?.let { "optifine/launchwrapper-of/$it/launchwrapper-of-$it.jar" }
}

/**
 * OptiFine may not be redistributed, so the player supplies its jar. Its own patcher class,
 * `optifine.Patcher <game jar> <OptiFine jar> <output>`, then produces the classes to load.
 */
object OptiFine {
    const val PATCHER = "optifine.Patcher"
    private val safe = Regex("[A-Za-z0-9._-]+")

    fun read(jar: File): OptiFineInfo = JarFile(jar).use { zip ->
        val config = listOf("net/optifine/Config.class", "Config.class", "notch/net/optifine/Config.class")
            .firstNotNullOfOrNull { zip.getEntry(it) }
        if (config == null || zip.getEntry("optifine/Patcher.class") == null) {
            throw IOException("This is not an OptiFine jar")
        }
        val constants = zip.getInputStream(config).use { stringConstants(it) }
        fun value(name: String) = constants[name]?.takeIf { it.matches(safe) }
            ?: throw IOException("Cannot read $name from the OptiFine jar")
        val wrapper = zip.getEntry("launchwrapper-of.txt")?.let { entry ->
            zip.getInputStream(entry).bufferedReader().use { it.readText().trim() }
        }
        if (wrapper != null && !wrapper.matches(safe)) throw IOException("Bad launch wrapper version")
        OptiFineInfo(value("MC_VERSION"), "${value("OF_EDITION")}_${value("OF_RELEASE")}", wrapper)
    }

    /** Copies out the launch wrapper and writes the version file. */
    fun install(files: GameFiles, jar: File, info: OptiFineInfo) {
        val id = VersionRepository.checkId(info.versionId)
        info.wrapperPath?.let { path ->
            JarFile(jar).use { zip ->
                val name = "launchwrapper-of-${info.wrapper}.jar"
                val entry = zip.getEntry(name) ?: throw IOException("The OptiFine jar has no $name")
                val target = File(files.libraries, path)
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            }
        }
        val json = files.versionJson(id)
        json.parentFile?.mkdirs()
        json.writeText(info.versionJson().toString())
    }

    /** The `static final String` fields of a class file, by name. */
    private fun stringConstants(input: InputStream): Map<String, String> {
        val data = DataInputStream(input.buffered())
        if (data.readInt() != 0xCAFEBABE.toInt()) throw IOException("Not a class file")
        data.readInt() // version
        val count = data.readUnsignedShort()
        val text = HashMap<Int, String>()
        val strings = HashMap<Int, Int>()
        var index = 1
        while (index < count) {
            when (val tag = data.readUnsignedByte()) {
                1 -> text[index] = data.readUTF()
                8 -> strings[index] = data.readUnsignedShort()
                7, 16, 19, 20 -> data.readUnsignedShort()
                15 -> data.readFully(ByteArray(3))
                3, 4, 9, 10, 11, 12, 17, 18 -> data.readInt()
                5, 6 -> {
                    data.readLong()
                    index++ // long and double take two slots
                }
                else -> throw IOException("Unknown class file entry $tag")
            }
            index++
        }
        data.readFully(ByteArray(6)) // access flags, this class, super class
        data.readFully(ByteArray(data.readUnsignedShort() * 2)) // interfaces
        val result = HashMap<String, String>()
        repeat(data.readUnsignedShort()) {
            data.readUnsignedShort() // access flags
            val name = text[data.readUnsignedShort()]
            data.readUnsignedShort() // type
            repeat(data.readUnsignedShort()) {
                val attribute = text[data.readUnsignedShort()]
                val body = ByteArray(data.readInt())
                data.readFully(body)
                if (name != null && attribute == "ConstantValue" && body.size == 2) {
                    val constant = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
                    strings[constant]?.let { at -> text[at]?.let { result[name] = it } }
                }
            }
        }
        return result
    }
}
