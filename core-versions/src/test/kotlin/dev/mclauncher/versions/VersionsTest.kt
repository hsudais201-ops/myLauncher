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

    @Test fun joinsAServerTheWayTheVersionExpects() {
        write("old-s", """{"id":"old-s","mainClass":"m","minecraftArguments":"","libraries":[]}""")
        write("new-s", """{"id":"new-s","mainClass":"m","libraries":[],"arguments":{"jvm":[],"game":[
            {"rules":[{"action":"allow","features":{"is_quick_play_multiplayer":true}}],
             "value":["--quickPlayMultiplayer","x"]}]}}""")
        val files = GameFiles(root)
        fun args(id: String, server: String) = runBlocking {
            LaunchArguments.build(VersionRepository(files, Downloader()).resolve(id), files,
                Instance("x", id, server = server), File(root, "game"),
                Session("Steve", "uuid", "t", "msa")).gameArgs
        }
        assertEquals(listOf("--server", "play.example.org", "--port", "25565"), args("old-s", "play.example.org"))
        assertEquals(listOf("--quickPlayMultiplayer", "10.0.0.2:25570"), args("new-s", " 10.0.0.2:25570 "))
        assertEquals(emptyList<String>(), args("new-s", "--demo"))
    }

    @Test fun addsTheInstancesGameArgumentsLast() {
        write("plain", """{"id":"plain","mainClass":"m","minecraftArguments":"--a","libraries":[]}""")
        val files = GameFiles(root)
        val version = runBlocking { VersionRepository(files, Downloader()).resolve("plain") }
        val command = LaunchArguments.build(version, files, Instance("x", "plain", gameArgs = " --demo  --width 800 "),
            File(root, "game"), Session("Steve", "uuid", "t", "legacy"))
        assertEquals(listOf("--a", "--demo", "--width", "800"), command.gameArgs)
    }

    @Test fun swapsLwjgl2AsWell() {
        fun lib(name: String, path: String) =
            """{"name":"$name","downloads":{"artifact":{"path":"$path","url":"u","sha1":""}}}"""
        write("twelve", """{"id":"twelve","mainClass":"m","minecraftArguments":"","libraries":[
            ${lib("org.lwjgl.lwjgl:lwjgl:2.9.4", "org/lwjgl/lwjgl/lwjgl/2.9.4/lwjgl-2.9.4.jar")},
            ${lib("org.lwjgl.lwjgl:lwjgl_util:2.9.4", "org/lwjgl/lwjgl/lwjgl_util/2.9.4/lwjgl_util-2.9.4.jar")},
            ${lib("a:x:1", "a/x/1/x-1.jar")}]}""")
        val files = GameFiles(root)
        val version = runBlocking { VersionRepository(files, Downloader()).resolve("twelve") }
        assertTrue(version.usesLwjgl2 && version.isPlayable)
        val command = LaunchArguments.build(version, files, Instance("x", "twelve"), File(root, "game"),
            Session("Steve", "uuid", "t", "legacy"), File(root, "ours.jar"))
        assertEquals(listOf("ours.jar", "x-1.jar", "twelve.jar"),
            command.splitClasspath().first.split(':').map { File(it).name })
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

    @Test fun replacesTheXmlLogLayoutAndPassesTheConfig() = runBlocking {
        val xml = "<Console><LegacyXMLLayout /></Console>"
        val sha1 = java.security.MessageDigest.getInstance("SHA-1").digest(xml.toByteArray())
            .joinToString("") { "%02x".format(it) }
        File(root, "assets/log_configs/client.xml").apply { parentFile!!.mkdirs(); writeText(xml) }
        write("logged", """{"id":"logged","mainClass":"m","libraries":[],"logging":{"client":{
            "argument":"-Dlog4j.configurationFile=${'$'}{path}","type":"log4j2-xml",
            "file":{"id":"client.xml","url":"https://unused.invalid/c","sha1":"$sha1"}}}}""")
        val files = GameFiles(root)
        val repository = VersionRepository(files, Downloader())
        val version = repository.resolve("logged")
        repository.ensureLogConfig(version)
        val written = files.logConfig("client.xml").readText()
        assertTrue(written.contains("%msg{nolookups}") && !written.contains("LegacyXMLLayout"))
        val command = LaunchArguments.build(version, files, Instance("i", "logged"), File(root, "game"),
            Session("p", "u", "t", "msa"))
        assertEquals("-Dlog4j.configurationFile=${files.logConfig("client.xml").absolutePath}",
            command.jvmArgs.last())

        write("loader", """{"id":"loader","inheritsFrom":"logged","libraries":[],"logging":{}}""")
        assertTrue(repository.resolve("loader").json.getJSONObject("logging").has("client"))
    }

    @Test fun joinsTwoWordOptionsForJni() {
        val jvm = listOf("-Xmx1g", "-p", "a.jar:b.jar", "--add-modules", "ALL-MODULE-PATH",
            "--add-opens", "java.base/java.lang=x", "--add-opens=java.base/java.io=x", "-cp", "c.jar")
        val (classpath, args) = LaunchCommand(jvm, "Main", emptyList()).splitClasspath()
        assertEquals("c.jar", classpath)
        assertEquals(listOf("-Xmx1g", "--module-path=a.jar:b.jar", "--add-modules=ALL-MODULE-PATH",
            "--add-opens=java.base/java.lang=x", "--add-opens=java.base/java.io=x"), args)
    }

    @Test fun picksTheRendererAndRefusesWhatItCannotRun() {
        fun version(id: String, java: Int, vararg modules: String) = runBlocking {
            val libraries = modules.mapIndexed { i, module ->
                """{"name":"a:l$i:1","downloads":{"artifact":
                    {"path":"org/lwjgl/$module/3.3.1/$module-3.3.1.jar","url":"u","sha1":""}}}"""
            }.joinToString()
            write(id, """{"id":"$id","mainClass":"m","javaVersion":{"majorVersion":$java},
                "libraries":[$libraries]}""")
            VersionRepository(GameFiles(root), Downloader()).resolve(id)
        }
        val old = version("v8", 8, "lwjgl")
        val newer = version("v17", 17, "lwjgl", "lwjgl-stb")
        assertTrue(old.isPlayable && newer.isPlayable)
        assertEquals("libgl4es.so", old.glLibrary)
        assertEquals("libmobileglues.so", newer.glLibrary)
        assertEquals("libmobileglues.so", old.glLibrary(Renderer.MOBILEGLUES))
        assertEquals("libmobileglues.so", newer.glLibrary(Renderer.GL4ES))
        assertEquals("libltw.so", newer.glLibrary(Renderer.LTW))
        assertEquals("libgl4es.so", old.glLibrary(Renderer.LTW))
        assertEquals(Renderer.AUTO, Renderer.of("unknown"))
        assertTrue(version("freetype", 21, "lwjgl", "lwjgl-freetype").isPlayable)
        assertTrue(version("sdl", 25, "lwjgl", "lwjgl-sdl").isPlayable)
        assertFalse(version("newmodule", 25, "lwjgl", "lwjgl-openxr").isPlayable)
        assertTrue(version("java25", 25, "lwjgl").isPlayable)
        assertFalse(version("java26", 26, "lwjgl").isPlayable)
        val vulkan = version("vulkan", 25, "lwjgl", "lwjgl-vulkan", "lwjgl-shaderc", "lwjgl-spvc", "lwjgl-vma")
        assertTrue(vulkan.isPlayable)

        val game = File(root, "game")
        newer.preferOpenGl(game)
        assertFalse(File(game, "options.txt").exists())
        vulkan.preferOpenGl(game)
        File(game, "options.txt").writeText("fov:0.5\npreferredGraphicsBackend:\"vulkan\"\n")
        vulkan.preferOpenGl(game)
        assertEquals("fov:0.5\npreferredGraphicsBackend:\"opengl\"\n", File(game, "options.txt").readText())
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

    @Test fun renamingKeepsTheOtherEdits() {
        val root = java.nio.file.Files.createTempDirectory("instances").toFile()
        try {
            val store = InstanceStore(root)
            store.create(Instance("Old", "1.20.1"))
            store.update("Old", Instance("New", "1.20.1", ramMb = 2048, renderer = Renderer.MOBILEGLUES))
            assertEquals(listOf(Instance("New", "1.20.1", ramMb = 2048, renderer = Renderer.MOBILEGLUES)), store.list())
        } finally {
            root.deleteRecursively()
        }
    }
}
