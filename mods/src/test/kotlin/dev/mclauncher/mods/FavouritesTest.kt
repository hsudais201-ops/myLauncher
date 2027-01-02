package dev.mclauncher.mods

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FavouritesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun aStarIsKeptPerKindAndCanBeTakenBack() {
        val file = File(folder.root, "favourites.json")
        val project = Project("abc", "A mod", "Does things", 5)
        Favourites(file).toggle("mods", project)
        assertEquals(listOf("abc"), Favourites(file).list("mods").map { it.id })
        assertEquals(emptyList<Project>(), Favourites(file).list("shaders"))
        Favourites(file).toggle("mods", project)
        assertEquals(emptyList<Project>(), Favourites(file).list("mods"))
    }
}
