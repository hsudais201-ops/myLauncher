package dev.mclauncher.versions

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FavoriteTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun pinnedInstancesComeFirstAndStayPinned() {
        val store = InstanceStore(folder.root)
        store.create(Instance("apple", "1.21"))
        store.create(Instance("zebra", "1.21", favorite = true))
        assertEquals(listOf("zebra", "apple"), store.list().map { it.name })
        assertEquals(true, store.list().first().favorite)
    }

    @Test fun savedServersAreKept() {
        val store = InstanceStore(folder.root)
        store.create(Instance("a", "1.21", servers = listOf("one.example", "two.example:25566")))
        assertEquals(listOf("one.example", "two.example:25566"), store.list().single().servers)
    }
}
