package dev.mclauncher.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdatesTest {
    @Test
    fun picksTheHighestNewerReleaseByNumber() {
        val tags = listOf("mclauncher-v0.9.0", "mclauncher-v0.10.0", "mclauncher-v0.2.0")
        assertEquals("mclauncher-v0.10.0", newerRelease(tags, "0.2.0"))
    }

    @Test
    fun ignoresOtherProjectsAndOlderOrMalformedTags() {
        val tags = listOf("v9.9.9", "flame-v9.0.0", "mclauncher-v0.1.0", "mclauncher-v0.2.0", "mclauncher-vnext")
        assertNull(newerRelease(tags, "0.2.0"))
    }
}
