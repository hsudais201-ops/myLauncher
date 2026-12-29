package dev.mclauncher.runtime

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarConstants
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RuntimeArchiveLimitsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun archive(vararg files: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        TarArchiveOutputStream(XZCompressorOutputStream(bytes)).use { tar ->
            files.forEach { (name, contents) ->
                val entry = TarArchiveEntry(name)
                entry.size = contents.size.toLong()
                tar.putArchiveEntry(entry)
                tar.write(contents)
                tar.closeArchiveEntry()
            }
            tar.finish()
        }
        return bytes.toByteArray()
    }

    private fun linkArchive(name: String, linkName: String, linkFlag: Byte): ByteArray {
        val bytes = ByteArrayOutputStream()
        TarArchiveOutputStream(XZCompressorOutputStream(bytes)).use { tar ->
            val entry = TarArchiveEntry(name, linkFlag)
            entry.linkName = linkName
            tar.putArchiveEntry(entry)
            tar.closeArchiveEntry()
            tar.finish()
        }
        return bytes.toByteArray()
    }

    private fun extract(bytes: ByteArray, destination: File, limits: RuntimeArchiveLimits) =
        runBlocking {
            extractRuntimeArchive(ByteArrayInputStream(bytes), destination, limits)
        }

    @Test
    fun extractsWithinConfiguredLimits() {
        val destination = folder.newFolder("runtime")
        extract(
            archive("bin/java" to "launcher".toByteArray(), "release" to "JAVA_VERSION=\"21\"".toByteArray()),
            destination,
            RuntimeArchiveLimits(maxEntries = 2, maxEntryBytes = 32, maxTotalBytes = 64)
        )
        assertEquals("launcher", File(destination, "bin/java").readText())
    }

    @Test
    fun rejectsTooManyEntries() {
        val destination = folder.newFolder("too-many")
        val bytes = archive("one" to byteArrayOf(1), "two" to byteArrayOf(2))
        assertThrows(IOException::class.java) {
            extract(bytes, destination, RuntimeArchiveLimits(maxEntries = 1, maxEntryBytes = 8, maxTotalBytes = 16))
        }
        assertEquals(false, File(destination, "two").exists())
    }

    @Test
    fun rejectsAnOversizedSingleFileBeforeWritingIt() {
        val destination = folder.newFolder("large-file")
        val bytes = archive("large" to ByteArray(9) { 1 })
        assertThrows(IOException::class.java) {
            extract(bytes, destination, RuntimeArchiveLimits(maxEntries = 4, maxEntryBytes = 8, maxTotalBytes = 16))
        }
        assertEquals(false, File(destination, "large").exists())
    }

    @Test
    fun rejectsTotalExpandedSizeAcrossEntries() {
        val destination = folder.newFolder("total")
        val bytes = archive("one" to ByteArray(3), "two" to ByteArray(3))
        assertThrows(IOException::class.java) {
            extract(bytes, destination, RuntimeArchiveLimits(maxEntries = 4, maxEntryBytes = 4, maxTotalBytes = 5))
        }
    }

    @Test
    fun rejectsTraversalOutsideStagingDirectory() {
        val destination = folder.newFolder("safe")
        val bytes = archive("../escaped" to byteArrayOf(1))
        assertThrows(IOException::class.java) {
            extract(bytes, destination, RuntimeArchiveLimits(maxEntries = 4, maxEntryBytes = 8, maxTotalBytes = 16))
        }
        assertEquals(false, File(folder.root, "escaped").exists())
    }

    @Test
    fun rejectsAbsoluteSymbolicLinkBeforeCreatingIt() {
        val destination = folder.newFolder("absolute-symlink")
        val bytes = linkArchive("escape", "/tmp/flame-runtime-escape", TarConstants.LF_SYMLINK)
        assertThrows(IOException::class.java) {
            extract(bytes, destination, RuntimeArchiveLimits(maxEntries = 4, maxEntryBytes = 8, maxTotalBytes = 16))
        }
        assertEquals(false, File(destination, "escape").exists())
    }

    @Test
    fun rejectsHardLinkOutsideStagingDirectory() {
        val destination = folder.newFolder("outside-hardlink")
        val bytes = linkArchive("escape", "../flame-runtime-escape", TarConstants.LF_LINK)
        assertThrows(IOException::class.java) {
            extract(bytes, destination, RuntimeArchiveLimits(maxEntries = 4, maxEntryBytes = 8, maxTotalBytes = 16))
        }
        assertEquals(false, File(folder.root, "flame-runtime-escape").exists())
    }


    @Test
    fun rejectsArchiveFileWrittenThroughPreexistingSymlinkOutsideStaging() {
        val destination = folder.newFolder("symlink-pivot")
        val outside = folder.newFolder("symlink-outside")
        java.nio.file.Files.createSymbolicLink(
            File(destination, "pivot").toPath(),
            outside.toPath()
        )
        val bytes = archive("pivot/escaped" to byteArrayOf(1, 2, 3))

        assertThrows(IOException::class.java) {
            extract(bytes, destination, RuntimeArchiveLimits(maxEntries = 4, maxEntryBytes = 8, maxTotalBytes = 16))
        }
        assertEquals(false, File(outside, "escaped").exists())
    }

    @Test
    fun rejectsRelativeSymbolicLinkThatEscapesStagingDirectory() {
        val destination = folder.newFolder("relative-symlink")
        val bytes = linkArchive("escape", "../../outside", TarConstants.LF_SYMLINK)

        assertThrows(IOException::class.java) {
            extract(bytes, destination, RuntimeArchiveLimits(maxEntries = 4, maxEntryBytes = 8, maxTotalBytes = 16))
        }
        assertEquals(false, File(destination, "escape").exists())
        assertEquals(false, File(folder.root, "outside").exists())
    }

    @Test
    fun enforcesTotalLimitAcrossSplitArchives() {
        val destination = folder.newFolder("split")
        val limits = RuntimeArchiveLimits(maxEntries = 4, maxEntryBytes = 4, maxTotalBytes = 5)
        val budget = RuntimeArchiveBudget()
        runBlocking {
            extractRuntimeArchive(ByteArrayInputStream(archive("first" to ByteArray(3))), destination, limits, budget)
        }
        assertThrows(IOException::class.java) {
            runBlocking {
                extractRuntimeArchive(ByteArrayInputStream(archive("second" to ByteArray(3))), destination, limits, budget)
            }
        }
    }

    @Test
    fun enforcesEntryCountAcrossSplitArchives() {
        val destination = folder.newFolder("split-entry-count")
        val limits = RuntimeArchiveLimits(maxEntries = 1, maxEntryBytes = 8, maxTotalBytes = 16)
        val budget = RuntimeArchiveBudget()
        runBlocking {
            extractRuntimeArchive(ByteArrayInputStream(archive("first" to byteArrayOf(1))), destination, limits, budget)
        }

        assertThrows(IOException::class.java) {
            runBlocking {
                extractRuntimeArchive(ByteArrayInputStream(archive("second" to byteArrayOf(2))), destination, limits, budget)
            }
        }
        assertEquals(false, File(destination, "second").exists())
    }

    @Test
    fun rejectsCompressedArchiveOverLimit() {
        val destination = folder.newFolder("compressed-limit")
        val bytes = archive("file" to byteArrayOf(1))
        assertThrows(IOException::class.java) {
            extract(
                bytes,
                destination,
                RuntimeArchiveLimits(maxEntries = 4, maxEntryBytes = 8, maxTotalBytes = 16, maxCompressedBytes = 1)
            )
        }
    }

    @Test
    fun acceptsCompressedArchiveExactlyAtLimit() {
        val destination = folder.newFolder("compressed-exact-limit")
        val bytes = archive("file" to byteArrayOf(1, 2, 3))
        extract(
            bytes,
            destination,
            RuntimeArchiveLimits(
                maxEntries = 1,
                maxEntryBytes = 8,
                maxTotalBytes = 16,
                maxCompressedBytes = bytes.size.toLong()
            )
        )
        assertEquals(listOf<Byte>(1, 2, 3), File(destination, "file").readBytes().toList())
    }

    @Test
    fun replacesPreviousRuntimeOnlyAfterStagedDirectoryIsReady() {
        val root = folder.newFolder("replace")
        val target = File(root, "jre-21").apply {
            mkdirs()
            File(this, "marker").writeText("old")
        }
        val staged = File(root, ".staging-jre-21").apply {
            mkdirs()
            File(this, "marker").writeText("new")
        }

        replaceRuntimeDirectory(staged, target, onStatus = {})

        assertEquals("new", File(target, "marker").readText())
        assertEquals(listOf("jre-21"), root.listFiles().orEmpty().map { it.name })
    }


    @Test
    fun restoresPreviousRuntimeWhenPromotionOfStagedRuntimeFails() {
        val root = folder.newFolder("rollback")
        val target = File(root, "jre-21").apply {
            mkdirs()
            File(this, "marker").writeText("old")
        }
        val staged = File(root, ".staging-jre-21").apply {
            mkdirs()
            File(this, "marker").writeText("new")
        }
        var calls = 0

        assertThrows(IOException::class.java) {
            replaceRuntimeDirectory(staged, target, {}, rename = { from, to ->
                calls++
                when (calls) {
                    2 -> false // Simulate failure promoting staging after the old runtime was backed up.
                    else -> from.renameTo(to)
                }
            })
        }

        assertEquals("old", File(target, "marker").readText())
        assertEquals("new", File(staged, "marker").readText())
        assertEquals(listOf(".staging-jre-21", "jre-21"), root.listFiles().orEmpty().map { it.name }.sorted())
    }

    @Test
    fun doesNotTouchPreviousRuntimeWhenStagedDirectoryIsMissing() {
        val root = folder.newFolder("missing-stage")
        val target = File(root, "jre-21").apply {
            mkdirs()
            File(this, "marker").writeText("old")
        }

        assertThrows(IOException::class.java) {
            replaceRuntimeDirectory(File(root, "missing"), target, onStatus = {})
        }
        assertEquals("old", File(target, "marker").readText())
    }

    @Test
    fun validatesLimitConfiguration() {
        assertThrows(IllegalArgumentException::class.java) { RuntimeArchiveLimits(maxEntries = 0) }
        assertThrows(IllegalArgumentException::class.java) {
            RuntimeArchiveLimits(maxEntryBytes = 10, maxTotalBytes = 9)
        }
        assertThrows(IllegalArgumentException::class.java) { RuntimeArchiveLimits(maxXzMemoryKiB = 0) }
        assertThrows(IllegalArgumentException::class.java) { RuntimeArchiveLimits(maxCompressedBytes = 0) }
    }

    @Test
    fun archiveExtractionReadMakesProgressWhenBulkReadReturnsZero() {
        val bytes = byteArrayOf(4, 8, 15, 16, 23, 42)
        val input = object : java.io.InputStream() {
            private var index = 0
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
            override fun read(): Int = if (index < bytes.size) bytes[index++].toInt() and 0xff else -1
        }
        val buffer = ByteArray(64)
        val output = ByteArrayOutputStream()
        while (true) {
            val count = readArchiveProgress(input, buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
        }
        assertEquals(bytes.toList(), output.toByteArray().toList())
    }

    @Test
    fun downloadCopyMakesProgressWhenBulkReadReturnsZero() {
        val bytes = "android-runtime".toByteArray()
        val input = object : java.io.InputStream() {
            private var index = 0
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
            override fun read(): Int = if (index < bytes.size) bytes[index++].toInt() and 0xff else -1
        }
        val output = ByteArrayOutputStream()
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val copied = runBlocking {
            copyRuntimeArchive(input, output, digest, maxBytes = 64)
        }
        assertEquals(bytes.size.toLong(), copied)
        assertEquals(bytes.toList(), output.toByteArray().toList())
        assertEquals(
            java.security.MessageDigest.getInstance("SHA-256").digest(bytes).toList(),
            digest.digest().toList()
        )
    }

    @Test
    fun downloadCopyRejectsBytesBeyondCompressedLimit() {
        val input = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        val output = ByteArrayOutputStream()
        assertThrows(IOException::class.java) {
            runBlocking {
                copyRuntimeArchive(input, output, java.security.MessageDigest.getInstance("SHA-256"), maxBytes = 2)
            }
        }
        assertEquals(emptyList<Byte>(), output.toByteArray().toList())
    }
}
