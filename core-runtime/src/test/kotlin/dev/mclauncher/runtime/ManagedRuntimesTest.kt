package dev.mclauncher.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagedRuntimesTest {
    @Test fun followsTheVersionsNeed() {
        assertEquals(listOf(8, 17, 17, 21, 21, 25, 25), listOf(8, 16, 17, 18, 21, 22, 25).map { managedFor(it)?.major })
        assertNull(managedFor(26))
    }

    @Test fun everyFileIsPinned() {
        managedRuntimes.flatMap { it.parts }.forEach {
            assertTrue(it.url.startsWith("https://"))
            assertTrue(it.sha256.matches(Regex("[0-9a-f]{64}")))
            assertTrue(it.bytes > 1_000_000)
        }
    }
}
