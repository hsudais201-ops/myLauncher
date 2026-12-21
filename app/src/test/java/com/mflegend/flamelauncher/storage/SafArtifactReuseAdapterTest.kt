package com.mflegend.flamelauncher.storage

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafArtifactReuseAdapterTest {
    private fun artifact(bytes: ByteArray): InstallArtifact {
        val hash = MessageDigest.getInstance("SHA-1").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        return InstallArtifact("sha1:$hash", bytes.size.toLong())
    }

    @Test
    fun verifiesBytesOpenedFromMappedContentUri() {
        val bytes = "SAF stored artifact".toByteArray()
        val expected = artifact(bytes)
        val uri = "content://provider/tree/root/document/root%3Aclient.jar"
        val opened = mutableListOf<String>()

        val result = SafArtifactReuseAdapter.scan(
            listOf(SafArtifactDocument(expected, uri))
        ) { documentUri ->
            opened += documentUri
            ByteArrayInputStream(bytes)
        }

        assertEquals(listOf(uri), opened)
        assertEquals(setOf(expected.contentKey), result.verifiedContentKeys)
        assertTrue(result.unreadableContentKeys.isEmpty())
    }

    @Test
    fun invalidOrMissingDocumentUriCannotBecomeReusable() {
        val bytes = "artifact".toByteArray()
        val expected = artifact(bytes)
        var opened = false

        val result = SafArtifactReuseAdapter.scan(
            listOf(SafArtifactDocument(expected, "file:///storage/emulated/0/client.jar"))
        ) {
            opened = true
            ByteArrayInputStream(bytes)
        }

        assertTrue(!opened)
        assertTrue(result.verifiedContentKeys.isEmpty())
        assertEquals(setOf(expected.contentKey), result.unreadableContentKeys)
    }

    @Test
    fun conflictingSizeOnInvalidUriStillInvalidatesContentKey() {
        val bytes = "valid content".toByteArray()
        val expected = artifact(bytes)
        val conflicting = InstallArtifact(expected.contentKey, expected.sizeBytes + 1L)
        val result = SafArtifactReuseAdapter.scan(
            listOf(
                SafArtifactDocument(expected, "content://provider/document/valid"),
                SafArtifactDocument(conflicting, "file:///not-a-saf-uri")
            )
        ) { ByteArrayInputStream(bytes) }

        assertTrue(result.verifiedContentKeys.isEmpty())
        assertEquals(setOf(expected.contentKey), result.invalidMetadataContentKeys)
    }

    @Test
    fun providerOpenFailureIsNotReusable() {
        val bytes = "provider error".toByteArray()
        val expected = artifact(bytes)
        val result = SafArtifactReuseAdapter.scan(
            listOf(SafArtifactDocument(expected, "content://provider/document/42"))
        ) {
            throw SecurityException("persisted grant was revoked")
        }

        assertTrue(result.verifiedContentKeys.isEmpty())
        assertEquals(setOf(expected.contentKey), result.unreadableContentKeys)
    }
    @Test
    fun mapsExpectedRelativePathsExactlyAndKeepsMissingFilesUnreadable() {
        val presentBytes = "present".toByteArray()
        val present = artifact(presentBytes)
        val missing = artifact("missing".toByteArray())
        val mapped = SafArtifactReuseAdapter.mapExpectedArtifacts(
            mapOf(
                "versions/1.20.1/1.20.1.jar" to missing,
                "libraries/example/library.jar" to present
            ),
            mapOf(
                "libraries/example/library.jar" to
                    "content://provider/document/library"
            )
        )

        assertEquals(
            listOf(
                "content://provider/document/library",
                ""
            ),
            mapped.map { it.documentUri }
        )

        val result = SafArtifactReuseAdapter.scan(mapped) { uri ->
            if (uri.endsWith("/library")) ByteArrayInputStream(presentBytes) else null
        }
        assertEquals(setOf(present.contentKey), result.verifiedContentKeys)
        assertEquals(setOf(missing.contentKey), result.unreadableContentKeys)
    }

    @Test
    fun doesNotMatchSimilarButDifferentRelativePaths() {
        val bytes = "right file".toByteArray()
        val expected = artifact(bytes)
        val mapped = SafArtifactReuseAdapter.mapExpectedArtifacts(
            mapOf("versions/release/client.jar" to expected),
            mapOf("versions/other/client.jar" to "content://provider/document/wrong")
        )

        val result = SafArtifactReuseAdapter.scan(mapped) {
            ByteArrayInputStream(bytes)
        }

        assertTrue(result.verifiedContentKeys.isEmpty())
        assertEquals(setOf(expected.contentKey), result.unreadableContentKeys)
    }

}
