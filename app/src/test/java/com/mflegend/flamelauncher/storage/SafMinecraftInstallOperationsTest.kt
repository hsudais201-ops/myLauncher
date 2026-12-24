package com.mflegend.flamelauncher.storage

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafMinecraftInstallOperationsTest {
    private data class Node(
        var name: String,
        val parent: String?,
        val directory: Boolean,
        var bytes: ByteArray = byteArrayOf()
    )

    private class FakeGateway : SafInstallDocumentGateway {
        private val nodes = linkedMapOf(
            "root" to Node("root", null, true)
        )
        private var nextId = 0
        var failRename = false
        var failRenameOnCall: Int? = null
        var createFileAsDirectory = false
        private var renameCalls = 0

        override fun rootDocumentUri() = "root"

        override fun findChild(parentUri: String, displayName: String): SafInstallDocument? {
            val entry = nodes.entries.firstOrNull {
                it.value.parent == parentUri && it.value.name == displayName
            } ?: return null
            return SafInstallDocument(entry.key, entry.value.directory)
        }

        override fun createDirectory(parentUri: String, displayName: String): SafInstallDocument =
            create(parentUri, displayName, true)

        override fun createFile(
            parentUri: String,
            mimeType: String,
            displayName: String
        ): SafInstallDocument = create(parentUri, displayName, createFileAsDirectory)

        private fun create(parentUri: String, name: String, directory: Boolean): SafInstallDocument {
            require(nodes[parentUri]?.directory == true)
            val id = "doc-" + (++nextId)
            nodes[id] = Node(name, parentUri, directory)
            return SafInstallDocument(id, directory)
        }

        override fun openOutputStream(documentUri: String): OutputStream? {
            val node = nodes[documentUri] ?: return null
            return object : ByteArrayOutputStream() {
                override fun close() {
                    node.bytes = toByteArray()
                    super.close()
                }
            }
        }

        override fun delete(documentUri: String): Boolean = nodes.remove(documentUri) != null

        override fun rename(documentUri: String, newDisplayName: String): SafInstallDocument? {
            renameCalls++
            if (failRename || renameCalls == failRenameOnCall) return null
            val node = nodes[documentUri] ?: return null
            if (nodes.values.any { it.parent == node.parent && it.name == newDisplayName }) return null
            node.name = newDisplayName
            return SafInstallDocument(documentUri, node.directory)
        }

        fun bytesAt(path: String): ByteArray? {
            var parent = "root"
            val parts = path.split('/')
            for (directory in parts.dropLast(1)) {
                parent = nodes.entries.firstOrNull {
                    it.value.parent == parent && it.value.name == directory && it.value.directory
                }?.key ?: return null
            }
            return nodes.entries.firstOrNull {
                it.value.parent == parent && it.value.name == parts.last() && !it.value.directory
            }?.value?.bytes
        }

        fun names(): Set<String> = nodes.values.map { it.name }.toSet()
    }

    private fun sha1(bytes: ByteArray) = MessageDigest.getInstance("SHA-1")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun connection(bytes: ByteArray): HttpURLConnection = object : HttpURLConnection(
        URL("https://example.com/artifact")
    ) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = HTTP_OK
        override fun getContentLengthLong() = bytes.size.toLong()
        override fun getInputStream() = bytes.inputStream()
    }

    private fun artifact(path: String, bytes: ByteArray) = InstallArtifact(
        contentKey = "sha1:" + sha1(bytes),
        sizeBytes = bytes.size.toLong(),
        relativePath = path,
        downloadUrl = "https://example.com/artifact"
    )

    @Test
    fun downloadsVerifiesAndPromotesArtifactToExactNestedPath() = runBlocking {
        val bytes = "verified client jar".toByteArray()
        val gateway = FakeGateway()
        val downloader = VerifiedMinecraftArtifactDownloader(
            connectionFactory = { connection(bytes) }
        )
        val operations = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            downloader
        )
        val workspace = operations.createWorkspace()
        var progressed = false

        operations.downloadVerifyAndPromote(
            MinecraftInstallStage("client", listOf(artifact("versions/1.21.4/1.21.4.jar", bytes))),
            workspace
        ) { done, total ->
            progressed = done == bytes.size.toLong() && total == bytes.size.toLong()
        }

        assertTrue(progressed)
        assertTrue(bytes.contentEquals(gateway.bytesAt("versions/1.21.4/1.21.4.jar")))
        operations.removeWorkspace(workspace)
        assertFalse(gateway.names().any { it.endsWith(".part") })
    }

    @Test
    fun failedVerificationDoesNotReplaceExistingFinalArtifact() = runBlocking {
        val original = "existing verified install".toByteArray()
        val tampered = "tampered response".toByteArray()
        val gateway = FakeGateway()
        val operations = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            VerifiedMinecraftArtifactDownloader(connectionFactory = { connection(tampered) })
        )
        val workspace = operations.createWorkspace()
        // Seed the destination through a one-off verified install.
        val seed = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            VerifiedMinecraftArtifactDownloader(connectionFactory = { connection(original) })
        )
        seed.downloadVerifyAndPromote(
            MinecraftInstallStage("seed", listOf(artifact("versions/1.21.4/client.jar", original))),
            seed.createWorkspace()
        ) { _, _ -> }

        try {
            operations.downloadVerifyAndPromote(
                MinecraftInstallStage("client", listOf(artifact("versions/1.21.4/client.jar", original))),
                workspace
            ) { _, _ -> }
            throw AssertionError("Expected SHA-1 mismatch")
        } catch (_: java.io.IOException) {
            // Expected: only the temporary document was written.
        }

        assertTrue(original.contentEquals(gateway.bytesAt("versions/1.21.4/client.jar")))
        operations.removeWorkspace(workspace)
    }

    @Test
    fun verifiedReplacementPromotesNewArtifactAndRemovesBackup() = runBlocking {
        val original = "old artifact".toByteArray()
        val replacement = "new verified artifact".toByteArray()
        val gateway = FakeGateway()
        val seed = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            VerifiedMinecraftArtifactDownloader(connectionFactory = { connection(original) })
        )
        seed.downloadVerifyAndPromote(
            MinecraftInstallStage("seed", listOf(artifact("versions/1.21.4/client.jar", original))),
            seed.createWorkspace()
        ) { _, _ -> }

        val operations = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            VerifiedMinecraftArtifactDownloader(connectionFactory = { connection(replacement) })
        )
        val workspace = operations.createWorkspace()
        operations.downloadVerifyAndPromote(
            MinecraftInstallStage("client", listOf(artifact("versions/1.21.4/client.jar", replacement))),
            workspace
        ) { _, _ -> }

        assertTrue(replacement.contentEquals(gateway.bytesAt("versions/1.21.4/client.jar")))
        assertFalse(gateway.names().any { it.contains(".flame-backup-") })
        operations.removeWorkspace(workspace)
    }

    @Test
    fun failedPromotionRollsBackPreviousArtifact() = runBlocking {
        val original = "old artifact stays".toByteArray()
        val replacement = "new verified artifact".toByteArray()
        val gateway = FakeGateway()
        val seed = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            VerifiedMinecraftArtifactDownloader(connectionFactory = { connection(original) })
        )
        seed.downloadVerifyAndPromote(
            MinecraftInstallStage("seed", listOf(artifact("versions/1.21.4/client.jar", original))),
            seed.createWorkspace()
        ) { _, _ -> }

        gateway.failRenameOnCall = 2
        val operations = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            VerifiedMinecraftArtifactDownloader(connectionFactory = { connection(replacement) })
        )
        val workspace = operations.createWorkspace()
        try {
            operations.downloadVerifyAndPromote(
                MinecraftInstallStage("client", listOf(artifact("versions/1.21.4/client.jar", replacement))),
                workspace
            ) { _, _ -> }
            throw AssertionError("Expected promotion failure")
        } catch (_: IllegalStateException) {
            // Expected: backup is renamed back to the final path.
        }

        assertTrue(original.contentEquals(gateway.bytesAt("versions/1.21.4/client.jar")))
        operations.removeWorkspace(workspace)
    }

    @Test
    fun missingPathOrUrlIsRejectedBeforeCreatingTemporaryFile() = runBlocking {
        val gateway = FakeGateway()
        val operations = SafMinecraftInstallOperations("content://provider/tree/root", gateway)
        val workspace = operations.createWorkspace()
        try {
            operations.downloadVerifyAndPromote(
                MinecraftInstallStage("bad", listOf(InstallArtifact("sha1:" + "a".repeat(40), 1L))),
                workspace
            ) { _, _ -> }
            throw AssertionError("Expected missing destination metadata")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
        assertNull(gateway.bytesAt("missing"))
        assertFalse(gateway.names().any { it.endsWith(".part") })
    }
    @Test
    fun providerReturningDirectoryForTemporaryArtifactIsRejected() = runBlocking {
        val bytes = "artifact bytes".toByteArray()
        val gateway = FakeGateway().apply { createFileAsDirectory = true }
        val operations = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            VerifiedMinecraftArtifactDownloader(connectionFactory = { connection(bytes) })
        )
        val workspace = operations.createWorkspace()

        try {
            operations.downloadVerifyAndPromote(
                MinecraftInstallStage(
                    "client",
                    listOf(artifact("versions/1.21.4/client.jar", bytes))
                ),
                workspace
            ) { _, _ -> }
            throw AssertionError("Expected provider type mismatch to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: a directory must never be opened as a temporary artifact.
        }

        assertFalse(gateway.bytesAt("versions/1.21.4/client.jar") != null)
        operations.removeWorkspace(workspace)
        assertFalse(gateway.names().any { it.endsWith(".part") })
    }


    @Test
    fun validatesEveryStagePathBeforeWritingEarlierSafeArtifacts() = runBlocking {
        val bytes = "artifact".toByteArray()
        val gateway = FakeGateway()
        var connectionOpened = false
        val downloader = VerifiedMinecraftArtifactDownloader(
            connectionFactory = {
                connectionOpened = true
                connection(bytes)
            }
        )
        val operations = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            downloader
        )
        val workspace = operations.createWorkspace()

        try {
            operations.downloadVerifyAndPromote(
                MinecraftInstallStage(
                    "mixed-paths",
                    listOf(
                        artifact("versions/1.21.4/client.jar", bytes),
                        artifact("../outside.jar", bytes)
                    )
                ),
                workspace
            ) { _, _ -> }
            throw AssertionError("Expected unsafe later path to reject the whole stage")
        } catch (_: IllegalArgumentException) {
            // Expected: validate all paths before touching SAF or the network.
        }

        assertEquals(setOf("root"), gateway.names())
        assertFalse(connectionOpened)
        operations.removeWorkspace(workspace)
    }

    @Test
    fun rejectsParentTraversalBeforeCreatingAnySafDocument() = runBlocking {
        val bytes = "artifact".toByteArray()
        val gateway = FakeGateway()
        var connectionOpened = false
        val downloader = VerifiedMinecraftArtifactDownloader(
            connectionFactory = {
                connectionOpened = true
                throw AssertionError("Unsafe path must be rejected before network access")
            }
        )
        val operations = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            downloader
        )
        val workspace = operations.createWorkspace()

        try {
            operations.downloadVerifyAndPromote(
                MinecraftInstallStage(
                    "unsafe",
                    listOf(artifact("../outside.jar", bytes))
                ),
                workspace
            ) { _, _ -> }
            throw AssertionError("Expected parent traversal to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: path validation must precede directory or file creation.
        }

        assertEquals(setOf("root"), gateway.names())
        assertFalse(connectionOpened)
        operations.removeWorkspace(workspace)
    }


    @Test
    fun rejectsUnsafeDownloadUrlsBeforeSafOrNetworkSideEffects() = runBlocking {
        val bytes = "artifact".toByteArray()
        val invalidUrls = listOf(
            "http://example.com/artifact",
            "https://user@example.com/artifact",
            "https:///missing-host/artifact",
            "https://example.com:65536/artifact",
            "https://example.com/has a space",
            "not a valid URL"
        )

        for (invalidUrl in invalidUrls) {
            val gateway = FakeGateway()
            var connectionOpened = false
            val operations = SafMinecraftInstallOperations(
                "content://provider/tree/root",
                gateway,
                VerifiedMinecraftArtifactDownloader(
                    connectionFactory = {
                        connectionOpened = true
                        connection(bytes)
                    }
                )
            )
            val workspace = operations.createWorkspace()
            val invalidArtifact = artifact("versions/1.21.4/client.jar", bytes)
                .copy(downloadUrl = invalidUrl)

            var rejected = false
            try {
                operations.downloadVerifyAndPromote(
                    MinecraftInstallStage("invalid-url", listOf(invalidArtifact)),
                    workspace
                ) { _, _ -> }
            } catch (_: Exception) {
                rejected = true
            }

            assertTrue("Expected URL to be rejected: $invalidUrl", rejected)
            assertFalse("Network must not open for $invalidUrl", connectionOpened)
            assertEquals("SAF tree must remain untouched for $invalidUrl", setOf("root"), gateway.names())
        }
    }


    @Test
    fun validatesAllDownloadUrlsBeforeWritingEarlierSafeArtifacts() = runBlocking {
        val bytes = "artifact".toByteArray()
        val gateway = FakeGateway()
        var connectionOpened = false
        val operations = SafMinecraftInstallOperations(
            "content://provider/tree/root",
            gateway,
            VerifiedMinecraftArtifactDownloader(
                connectionFactory = {
                    connectionOpened = true
                    connection(bytes)
                }
            )
        )
        val workspace = operations.createWorkspace()
        val safe = artifact("versions/1.21.4/client.jar", bytes)
        val unsafe = artifact("libraries/example/library.jar", bytes)
            .copy(downloadUrl = "http://example.com/library")

        var rejected = false
        try {
            operations.downloadVerifyAndPromote(
                MinecraftInstallStage("mixed-urls", listOf(safe, unsafe)),
                workspace
            ) { _, _ -> }
        } catch (_: Exception) {
            rejected = true
        }

        assertTrue(rejected)
        assertFalse(connectionOpened)
        assertEquals(setOf("root"), gateway.names())
    }

}
