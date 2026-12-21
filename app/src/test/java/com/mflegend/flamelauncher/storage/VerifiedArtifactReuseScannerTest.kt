package com.mflegend.flamelauncher.storage

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VerifiedArtifactReuseScannerTest {
    private fun sha1(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-1").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun artifact(bytes: ByteArray) =
        InstallArtifact("sha1:${sha1(bytes)}", bytes.size.toLong())

    @Test
    fun onlyVerifiedBytesBecomeReusable() {
        val good = "verified".toByteArray()
        val bad = "tampered".toByteArray()
        val expected = artifact(good)
        val tampered = InstallArtifact(expected.contentKey, bad.size.toLong())
        val result = VerifiedArtifactReuseScanner.scan(listOf(expected, tampered)) {
            ByteArrayInputStream(good)
        }
        // Conflicting sizes for one content key are invalid, never reusable.
        assertTrue(result.verifiedContentKeys.isEmpty())
        assertEquals(setOf(expected.contentKey), result.invalidMetadataContentKeys)
    }

    @Test
    fun matchingFileIsReusableAndStreamIsClosed() {
        val bytes = "reusable".toByteArray()
        val candidate = artifact(bytes)
        var closed = false
        val stream = object : ByteArrayInputStream(bytes) {
            override fun close() { closed = true; super.close() }
        }
        val result = VerifiedArtifactReuseScanner.scan(listOf(candidate)) { stream }
        assertEquals(setOf(candidate.contentKey), result.verifiedContentKeys)
        assertTrue(closed)
    }

    @Test
    fun hashMismatchIsNotReusable() {
        val expected = "expected".toByteArray()
        val actual = "tampered!".toByteArray()
        val candidate = artifact(expected)
        val result = VerifiedArtifactReuseScanner.scan(listOf(candidate)) {
            ByteArrayInputStream(actual)
        }
        assertEquals(setOf(candidate.contentKey), result.mismatchedContentKeys)
        assertTrue(result.verifiedContentKeys.isEmpty())
    }

    @Test
    fun missingOrUnreadableDocumentIsNotReusable() {
        val candidate = artifact("file".toByteArray())
        val missing = VerifiedArtifactReuseScanner.scan(listOf(candidate)) { null }
        assertEquals(setOf(candidate.contentKey), missing.unreadableContentKeys)

        val throwing = VerifiedArtifactReuseScanner.scan(listOf(candidate)) {
            throw SecurityException("permission revoked")
        }
        assertEquals(setOf(candidate.contentKey), throwing.unreadableContentKeys)
    }

    @Test
    fun malformedKeyAndNegativeSizeFailClosed() {
        val malformed = InstallArtifact("sha1:not-a-hash", 1L)
        val negative = InstallArtifact("sha1:" + "a".repeat(40), -1L)
        val result = VerifiedArtifactReuseScanner.scan(listOf(malformed, negative)) {
            error("invalid metadata must not open a stream")
        }
        assertEquals(setOf(malformed.contentKey, negative.contentKey), result.invalidMetadataContentKeys)
    }

    @Test
    fun duplicateIdenticalContentIsOpenedOnlyOnce() {
        val bytes = "shared".toByteArray()
        val candidate = artifact(bytes)
        var opens = 0
        val result = VerifiedArtifactReuseScanner.scan(listOf(candidate, candidate)) {
            opens++
            ByteArrayInputStream(bytes)
        }
        assertEquals(1, opens)
        assertEquals(setOf(candidate.contentKey), result.verifiedContentKeys)
    }
}
    @Test
    fun closeFailureIsNotMarkedReusable() {
        val bytes = "close failure".toByteArray()
        val candidate = artifact(bytes)
        val stream = object : ByteArrayInputStream(bytes) {
            override fun close() { throw java.io.IOException("close failed") }
        }
        val result = VerifiedArtifactReuseScanner.scan(listOf(candidate)) { stream }
        assertEquals(setOf(candidate.contentKey), result.unreadableContentKeys)
        assertTrue(result.verifiedContentKeys.isEmpty())
    }
\n}