package dev.mclauncher.app

import java.io.ByteArrayInputStream
import java.io.IOException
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

    @Test
    fun readsResponseAtExactByteLimit() {
        assertEquals("1234", readBoundedUtf8(ByteArrayInputStream("1234".toByteArray()), 4))
    }

    @Test
    fun rejectsResponseLargerThanByteLimit() {
        try {
            readBoundedUtf8(ByteArrayInputStream("12345".toByteArray()), 4)
            throw AssertionError("Expected oversized response to be rejected")
        } catch (expected: IOException) {
            assertEquals("GitHub release response exceeds 4 bytes", expected.message)
        }
    }

    @Test
    fun rejectsNegativeByteLimit() {
        try {
            readBoundedUtf8(ByteArrayInputStream(byteArrayOf()), -1)
            throw AssertionError("Expected negative limit to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertEquals("maxBytes must not be negative", expected.message)
        }
    }
}
