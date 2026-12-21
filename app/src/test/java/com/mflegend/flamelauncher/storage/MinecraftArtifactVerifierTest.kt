package com.mflegend.flamelauncher.storage

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Test

class MinecraftArtifactVerifierTest {
    private fun sha1(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Test
    fun acceptsExactSizeAndMatchingSha1() {
        val bytes = "Flame Launcher artifact".toByteArray()
        assertEquals(
            MinecraftArtifactVerifier.Result.Verified(sha1(bytes), bytes.size.toLong()),
            MinecraftArtifactVerifier.verify(
                ByteArrayInputStream(bytes),
                sha1(bytes).uppercase(),
                bytes.size.toLong()
            )
        )
    }

    @Test
    fun rejectsTruncatedContentBySize() {
        val bytes = "short".toByteArray()
        assertEquals(
            MinecraftArtifactVerifier.Result.Mismatch(
                MinecraftArtifactVerifier.Reason.SIZE_MISMATCH
            ),
            MinecraftArtifactVerifier.verify(
                ByteArrayInputStream(bytes),
                sha1("shorter".toByteArray()),
                bytes.size.toLong() + 2L
            )
        )
    }

    @Test
    fun rejectsOversizedContentWithoutReadingPastExpectedLength() {
        val bytes = "too many bytes".toByteArray()
        assertEquals(
            MinecraftArtifactVerifier.Result.Mismatch(
                MinecraftArtifactVerifier.Reason.SIZE_MISMATCH
            ),
            MinecraftArtifactVerifier.verify(
                ByteArrayInputStream(bytes),
                sha1(bytes),
                2L
            )
        )
    }

    @Test
    fun rejectsSameSizeContentWithWrongHash() {
        val actual = "actual".toByteArray()
        val expected = "expect".toByteArray()
        assertEquals(actual.size, expected.size)
        assertEquals(
            MinecraftArtifactVerifier.Result.Mismatch(
                MinecraftArtifactVerifier.Reason.SHA1_MISMATCH
            ),
            MinecraftArtifactVerifier.verify(
                ByteArrayInputStream(actual),
                sha1(expected),
                expected.size.toLong()
            )
        )
    }

    @Test
    fun rejectsInvalidMetadataBeforeReading() {
        var reads = 0
        val stream = object : InputStream() {
            override fun read(): Int {
                reads++
                return -1
            }
        }

        assertEquals(
            MinecraftArtifactVerifier.Result.InvalidMetadata(
                MinecraftArtifactVerifier.Reason.INVALID_SHA1
            ),
            MinecraftArtifactVerifier.verify(stream, "bad", 0L)
        )
        assertEquals(0, reads)
        assertEquals(
            MinecraftArtifactVerifier.Result.InvalidMetadata(
                MinecraftArtifactVerifier.Reason.INVALID_SIZE
            ),
            MinecraftArtifactVerifier.verify(stream, "a".repeat(40), -1L)
        )
        assertEquals(0, reads)
    }

    @Test
    fun reportsProviderReadFailureAsUnreadable() {
        val stream = object : InputStream() {
            override fun read(): Int = throw IOException("provider unavailable")
        }
        assertEquals(
            MinecraftArtifactVerifier.Result.Unreadable,
            MinecraftArtifactVerifier.verify(stream, "a".repeat(40), 1L)
        )
    }

    @Test
    fun handlesZeroLengthBulkReadsWithoutSpinning() {
        val bytes = "fallback".toByteArray()
        val stream = object : InputStream() {
            private val delegate = ByteArrayInputStream(bytes)

            override fun read(): Int = delegate.read()

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
        }

        assertEquals(
            MinecraftArtifactVerifier.Result.Verified(sha1(bytes), bytes.size.toLong()),
            MinecraftArtifactVerifier.verify(stream, sha1(bytes), bytes.size.toLong())
        )
    }
}
