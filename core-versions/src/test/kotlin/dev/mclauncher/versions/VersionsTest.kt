package dev.mclauncher.versions

import dev.mclauncher.download.Downloader
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    private val root = Files.createTempDirectory("mcl").toFile()

    private fun allowed(rules: String) = Rules.allowed(JSONArray(rules))

    @Test fun rules() {
        assertTrue(allowed("""[{"action":"allow","os":{"name":"linux"}}]"""))
        assertFalse(allowed("""[{"action":"allow","os":{"name":"osx"}}]"""))
        assertFalse(allowed("""[{"action":"allow","os":{"arch":"x86"}}]"""))
        assertFalse(allowed("""[{"action":"allow"},{"action":"disallow","os":{"name":"linux"}}]"""))
        assertFalse(allowed("""[{"action":"allow","features":{"is_demo_user":true}}]"""))
    }

    private fun write(id: String, json: String) {
        val file = GameFiles(root).versionJson(id)
        file.parentFile!!.mkdirs()
        file.writeText(json)
    }

    @Test fun childVersionInheritsAndOverrides() {
        write("base", """{"id":"base","mainClass":"a.Main","javaVersion":{"majorVersion":21},
            "arguments":{"game":["--username","${'$'}{auth_player_name}","--token","${'$'}{auth_access_token}",
            {"rules":[{"action":"allow","features":{"is_demo_user":true}}],"value":"--demo"}],
            "jvm":["-cp","${'$'}{classpath}"]},
            "libraries":[{"name":"g:lib:1.0"},{"name":"g:lwjgl:3:natives-linux"}]}""")
        write("child", """{"id":"child","inheritsFrom":"base","mainClass":"b.Loader",
            "libraries":[{"name":"g:lib:2.0","url":"https://example.org/maven/"}]}""")
        val files = GameFiles(root)
        val version = runBlocking { VersionRepository(files, Downloader()).resolve("child") }

        assertEquals("base", version.jarId)
        assertEquals(21, version.javaMajor)
        assertEquals(listOf("g/lib/2.0/lib-2.0.jar"), version.libraries.map { it.path })

        val command = LaunchArguments.build(version, files, Instance("x", "child", ramMb = 2048),
            File(root, "game"), Session("Steve", "uuid", "secret-token", "msa"))
        assertEquals("b.Loader", command.mainClass)
        assertEquals(listOf("--username", "Steve", "--token", "secret-token"), command.gameArgs)
        assertTrue("-Xmx2048m" in command.jvmArgs)
        assertTrue(command.jvmArgs.last().endsWith("base.jar"))
        assertFalse("secret-token" in command.redacted("secret-token"))
    }

    @Test fun swapsTheGamesLwjglForOurs() {
        fun lib(path: String) = """{"name":"a:b:1","downloads":{"artifact":{"path":"$path","url":"u","sha1":""}}}"""
        write("old", """{"id":"old","mainClass":"m","minecraftArguments":"","libraries":[
            ${lib("org/lwjgl/lwjgl/3.2.2/lwjgl-3.2.2.jar")},
            ${lib("org/lwjgl/lwjgl-glfw/3.2.2/lwjgl-glfw-3.2.2.jar").replace("a:b:1", "a:c:1")},
            ${lib("com/example/x/1/x-1.jar").replace("a:b:1", "a:d:1")}]}""")
        val files = GameFiles(root)
        val version = runBlocking { VersionRepository(files, Downloader()).resolve("old") }
        assertTrue(version.isPlayable)

        val command = LaunchArguments.build(version, files, Instance("x", "old"), File(root, "game"),
            Session("Steve", "uuid", "t", "legacy"), File(root, "ours.jar"))
        val (classpath, rest) = command.splitClasspath()
        assertEquals(listOf("ours.jar", "x-1.jar", "old.jar"), classpath.split(':').map { File(it).name })
        assertFalse("-cp" in rest || classpath in rest)
    }

    @Test fun keepsInstallerGeneratedLibraries() {
        write("forge", """{"id":"forge","mainClass":"m","libraries":[{"name":"g:patched:1",
            "downloads":{"artifact":{"path":"g/patched/1/patched-1.jar","url":"","sha1":""}}}]}""")
        val repository = VersionRepository(GameFiles(root), Downloader())
        val version = runBlocking { repository.resolve("forge") }
        assertEquals(listOf("g/patched/1/patched-1.jar"), version.libraries.map { it.path })
        assertThrows(java.io.IOException::class.java) { runBlocking { repository.install("forge") {} } }
    }

    @Test fun rejectsPathEscapes() {
        assertThrows(IllegalArgumentException::class.java) { VersionRepository.safePath("a/../../b") }
        assertThrows(IllegalArgumentException::class.java) { VersionRepository.checkId("../x") }
        assertThrows(IllegalArgumentException::class.java) { InstanceStore(root).dir("..") }
    }

    @Test fun instancesRoundTrip() {
        val store = InstanceStore(File(root, "instances"))
        store.create(Instance("One", "1.21", 1500, "-Dx=1", "jre-21"))
        store.duplicate("One", "Two")
        store.rename("Two", "Three")
        assertEquals(listOf("One", "Three"), store.list().map { it.name })
        assertEquals("jre-21", store.list()[1].runtime)
    }
}
