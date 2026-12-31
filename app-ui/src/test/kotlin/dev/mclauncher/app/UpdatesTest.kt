package dev.mclauncher.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdatesTest {
    @Test
    fun picksTheHighestNewerReleaseByNumber() {
        val tags = listOf(
            "flame-launcher-v0.9.0",
            "flame-launcher-v0.10.0",
            "flame-launcher-v0.2.0"
        )
        assertEquals("flame-launcher-v0.10.0", newerRelease(tags, "0.2.0"))
    }

    @Test
    fun ignoresOtherProjectsAndOlderOrMalformedTags() {
        val tags = listOf(
            "v9.9.9",
            "flame-v9.0.0",
            "mclauncher-v9.9.9",
            "flame-launcher-v0.1.0",
            "flame-launcher-v0.2.0",
            "flame-launcher-vnext"
        )
        assertNull(newerRelease(tags, "0.2.0"))
    }

    @Test
    fun ignoresFlameLauncherReleasesThatAreNotNewer() {
        val tags = listOf("flame-launcher-v0.2.0", "flame-launcher-v0.1.9")
        assertNull(newerRelease(tags, "0.2.0"))
    }
}
