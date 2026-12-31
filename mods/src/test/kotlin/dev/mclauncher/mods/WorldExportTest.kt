package dev.mclauncher.mods

import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorldExportTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun anExportedWorldCanBeImportedAgain() {
        val first = folder.newFolder("first")
        val world = File(first, "saves/My world").apply { File(this, "region").mkdirs() }
        File(world, "level.dat").writeText("level")
        File(world, "region/r.0.0.mca").writeText("blocks")
        File(world, "session.lock").writeText("lock")

        val zip = ByteArrayOutputStream()
        ContentStore(first).exportWorld(world, zip)
        val second = folder.newFolder("second")
        ContentStore(second).import(ContentType.WORLDS, "My world.zip", zip.toByteArray().inputStream(),
            folder.newFolder("scratch"))

        val copy = File(second, "saves/My world")
        assertEquals("level", File(copy, "level.dat").readText())
        assertEquals("blocks", File(copy, "region/r.0.0.mca").readText())
        assertFalse(File(copy, "session.lock").exists())
    }
}
