package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafDocumentTreeIndexerTest {
    @Test
    fun recursivelyIndexesNestedFilesWithStableRelativePaths() {
        val tree = mapOf(
            "root" to listOf(
                SafTreeEntry("assets", "assets", true),
                SafTreeEntry("client", "client.jar", false)
            ),
            "assets" to listOf(
                SafTreeEntry("objects", "objects", true)
            ),
            "objects" to listOf(
                SafTreeEntry("hash", "ab/hash", false),
                SafTreeEntry("sound", "sound.ogg", false)
            )
        )
        val result = indexSafDocumentTree("root") { tree[it].orEmpty() }

        assertEquals(
            mapOf("assets/objects/sound.ogg" to "sound", "client.jar" to "client"),
            result.filesByRelativePath
        )
        assertTrue("unsafe slash-containing names must be rejected", result.rejectedRelativePaths.contains("assets/objects/ab/hash"))
        assertEquals(5, result.visitedDocumentCount)
    }

    @Test
    fun rejectsUnsafeNamesAndDoesNotTraverseThem() {
        val tree = mapOf(
            "root" to listOf(
                SafTreeEntry("bad", "../escape", true),
                SafTreeEntry("ok", "versions", true)
            ),
            "ok" to listOf(SafTreeEntry("jar", "client.jar", false))
        )
        val result = indexSafDocumentTree("root") { tree[it].orEmpty() }

        assertEquals(mapOf("versions/client.jar" to "jar"), result.filesByRelativePath)
        assertTrue("../escape" in result.rejectedRelativePaths)
        assertFalse(result.filesByRelativePath.keys.any { it.contains("..") })
    }

    @Test
    fun pathCollisionRemovesAmbiguousEntryAndRejectsPath() {
        val tree = mapOf(
            "root" to listOf(
                SafTreeEntry("one", "same.jar", false),
                SafTreeEntry("two", "same.jar", false)
            )
        )
        val result = indexSafDocumentTree("root") { tree[it].orEmpty() }

        assertTrue(result.filesByRelativePath.isEmpty())
        assertEquals(setOf("same.jar"), result.rejectedRelativePaths)
    }

    @Test
    fun fileAndDirectoryWithSamePathAreRejectedAndDirectoryIsNotTraversed() {
        val tree = mapOf(
            "root" to listOf(
                SafTreeEntry("directory", "shared", true),
                SafTreeEntry("file", "shared", false)
            ),
            "directory" to listOf(SafTreeEntry("child", "nested.jar", false))
        )
        val result = indexSafDocumentTree("root") { tree[it].orEmpty() }

        assertTrue(result.filesByRelativePath.isEmpty())
        assertEquals(setOf("shared"), result.rejectedRelativePaths)
        assertEquals(2, result.visitedDocumentCount)
    }

    @Test
    fun fileThenDirectoryCollisionAlsoRemovesFile() {
        val tree = mapOf(
            "root" to listOf(
                SafTreeEntry("a-file", "shared", false),
                SafTreeEntry("z-directory", "shared", true)
            ),
            "z-directory" to listOf(SafTreeEntry("child", "nested.jar", false))
        )
        val result = indexSafDocumentTree("root") { tree[it].orEmpty() }

        assertTrue(result.filesByRelativePath.isEmpty())
        assertEquals(setOf("shared"), result.rejectedRelativePaths)
        // The colliding directory is deliberately not traversed.
        assertEquals(2, result.visitedDocumentCount)
    }

    @Test
    fun repeatedDocumentIdsAreNotTraversedTwice() {
        val tree = mapOf(
            "root" to listOf(
                SafTreeEntry("folder", "folder", true),
                SafTreeEntry("folder", "alias", true)
            ),
            "folder" to listOf(SafTreeEntry("file", "item.jar", false))
        )
        val result = indexSafDocumentTree("root") { tree[it].orEmpty() }

        // Entries are sorted by display name before traversal, so "alias" is
        // the deterministic first path for this repeated document ID.
        assertEquals(mapOf("alias/item.jar" to "file"), result.filesByRelativePath)
        assertTrue("folder" in result.rejectedRelativePaths)
        assertEquals(3, result.visitedDocumentCount)
    }
}
