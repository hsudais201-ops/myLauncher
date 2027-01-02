package dev.mclauncher.app

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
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
    fun readsResponseWhenBulkReadsMakeNoProgress() {
        val input = object : InputStream() {
            private val bytes = "1234".toByteArray()
            private var offset = 0

            override fun read(): Int =
                if (offset >= bytes.size) -1 else bytes[offset++].toInt() and 0xff

            override fun read(buffer: ByteArray, off: Int, len: Int): Int = 0
        }
        assertEquals("1234", readBoundedUtf8(input, 4))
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
    fun acceptsLargeConfiguredLimitWithoutIntegerOverflow() {
        assertEquals("ok", readBoundedUtf8(ByteArrayInputStream("ok".toByteArray()), Int.MAX_VALUE))
    }

    @Test
    fun acceptsEmptyResponseWithZeroByteLimit() {
        assertEquals("", readBoundedUtf8(ByteArrayInputStream(byteArrayOf()), 0))
    }

    @Test
    fun rejectsNonEmptyResponseWithZeroByteLimit() {
        try {
            readBoundedUtf8(ByteArrayInputStream(byteArrayOf(1)), 0)
            throw AssertionError("Expected non-empty response to exceed zero-byte limit")
        } catch (expected: IOException) {
            assertEquals("GitHub release response exceeds 0 bytes", expected.message)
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
