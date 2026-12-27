package dev.mclauncher.mods

import dev.mclauncher.versions.GameFiles
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.jar.JarOutputStream
import java.util.zip.ZipEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OptiFineTest {
    /** A class file holding only `static final String` fields. */
    private fun classWith(vararg fields: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        out.writeInt(0xCAFEBABE.toInt())
        out.writeInt(52)
        // 1 is "ConstantValue", 2 a long (two slots), then name, text, string for each field.
        out.writeShort(4 + fields.size * 3)
        out.writeByte(1)
        out.writeUTF("ConstantValue")
        out.writeByte(5)
        out.writeLong(7)
        fields.forEachIndexed { i, (name, value) ->
            val at = 4 + i * 3
            out.writeByte(1)
            out.writeUTF(name)
            out.writeByte(1)
            out.writeUTF(value)
            out.writeByte(8)
            out.writeShort(at + 1)
        }
        repeat(3) { out.writeShort(0) } // access, this, super
        out.writeShort(0) // interfaces
        out.writeShort(fields.size)
        for (i in fields.indices) {
            val at = 4 + i * 3
            out.writeShort(0x19)
            out.writeShort(at)
            out.writeShort(at)
            out.writeShort(1)
            out.writeShort(1)
            out.writeInt(2)
            out.writeShort(at + 2)
        }
        return bytes.toByteArray()
    }

    private fun jar(dir: File, vararg entries: Pair<String, ByteArray>) = File(dir, "of.jar").also { file ->
        JarOutputStream(file.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    private val config = classWith("MC_VERSION" to "1.20.1", "OF_EDITION" to "HD_U", "OF_RELEASE" to "I6")

    @Test fun readsTheJarAndWritesTheVersion() {
        val dir = Files.createTempDirectory("optifine").toFile()
        try {
            val file = jar(dir, "net/optifine/Config.class" to config, "optifine/Patcher.class" to ByteArray(0),
                "launchwrapper-of.txt" to "2.3\n".toByteArray(), "launchwrapper-of-2.3.jar" to "w".toByteArray())
            val info = OptiFine.read(file)
            assertEquals(OptiFineInfo("1.20.1", "HD_U_I6", "2.3"), info)
            val files = GameFiles(File(dir, "game"))
            OptiFine.install(files, file, info)
            assertEquals("w", File(files.libraries, "optifine/launchwrapper-of/2.3/launchwrapper-of-2.3.jar").readText())
            assertEquals("1.20.1", org.json.JSONObject(files.versionJson(info.versionId).readText())
                .getString("inheritsFrom"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun rejectsOtherJars() {
        val dir = Files.createTempDirectory("optifine").toFile()
        try {
            assertThrows(IOException::class.java) { OptiFine.read(jar(dir, "a.class" to ByteArray(0))) }
        } finally {
            dir.deleteRecursively()
        }
    }
}
