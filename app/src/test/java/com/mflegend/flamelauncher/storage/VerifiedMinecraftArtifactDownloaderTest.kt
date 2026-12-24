package com.mflegend.flamelauncher.storage

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VerifiedMinecraftArtifactDownloaderTest {
    private class FakeConnection(
        url: URL,
        private val bytes: ByteArray,
        private val status: Int = HTTP_OK,
        private val declaredLength: Long = bytes.size.toLong(),
        private val stream: InputStream = ByteArrayInputStream(bytes)
    ) : HttpURLConnection(url) {
        var disconnected = false

        override fun connect() = Unit
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getContentLengthLong() = declaredLength
        override fun getInputStream() = stream
    }

    private fun artifact(bytes: ByteArray) = InstallArtifact(
        "sha1:" + MessageDigest.getInstance("SHA-1").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) },
        bytes.size.toLong()
    )

    @Test
    fun streamsExactBytesAndReportsProgressAfterEachChunk(): Unit = runBlocking {
        val bytes = "Minecraft artifact bytes".toByteArray()
        val connection = FakeConnection(URL("https://libraries.minecraft.net/test.jar"), bytes)
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<Pair<Long, Long>>()
        val downloader = VerifiedMinecraftArtifactDownloader(
            connectionFactory = { connection }
        )

        val count = downloader.download(
            "https://libraries.minecraft.net/test.jar",
            artifact(bytes),
            output
        ) { done, total -> progress += done to total }

        assertEquals(bytes.size.toLong(), count)
        assertTrue(bytes.contentEquals(output.toByteArray()))
        assertEquals(bytes.size.toLong(), progress.last().first)
        assertEquals(bytes.size.toLong(), progress.last().second)
        assertTrue(connection.disconnected)
    }

    @Test
    fun zeroLengthBulkReadsFallBackToSingleByteReads(): Unit = runBlocking {
        val bytes = "zero-read-safe artifact".toByteArray()
        val stream = object : InputStream() {
            private var index = 0
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
            override fun read(): Int =
                if (index >= bytes.size) -1 else bytes[index++].toInt() and 0xff
        }
        val connection = FakeConnection(
            URL("https://libraries.minecraft.net/zero-read.jar"),
            bytes,
            stream = stream
        )
        val output = ByteArrayOutputStream()
        val count = VerifiedMinecraftArtifactDownloader(
            connectionFactory = { connection }
        ).download(
            "https://libraries.minecraft.net/zero-read.jar",
            artifact(bytes),
            output
        )

        assertEquals(bytes.size.toLong(), count)
        assertTrue(bytes.contentEquals(output.toByteArray()))
        assertTrue(connection.disconnected)
    }

    @Test(expected = IOException::class)
    fun rejectsHashMismatch(): Unit = runBlocking {
        val expected = artifact("expected".toByteArray())
        val connection = FakeConnection(URL("https://example.com/file"), "tampered".toByteArray())
        VerifiedMinecraftArtifactDownloader({ connection }).download(
            "https://example.com/file", expected, ByteArrayOutputStream()
        )
    }

    @Test(expected = IOException::class)
    fun rejectsShortResponse(): Unit = runBlocking {
        val expected = artifact("longer expected bytes".toByteArray())
        val connection = FakeConnection(
            URL("https://example.com/file"),
            "short".toByteArray(),
            declaredLength = expected.sizeBytes
        )
        VerifiedMinecraftArtifactDownloader({ connection }).download(
            "https://example.com/file", expected, ByteArrayOutputStream()
        )
    }

    @Test(expected = IOException::class)
    fun rejectsResponseLargerThanManifest(): Unit = runBlocking {
        val expected = artifact("tiny".toByteArray())
        val connection = FakeConnection(
            URL("https://example.com/file"),
            "too much data".toByteArray(),
            declaredLength = -1L
        )
        VerifiedMinecraftArtifactDownloader({ connection }).download(
            "https://example.com/file", expected, ByteArrayOutputStream()
        )
    }

    @Test(expected = IOException::class)
    fun rejectsNonSuccessfulHttpResponse(): Unit = runBlocking {
        val bytes = "file".toByteArray()
        val connection = FakeConnection(URL("https://example.com/file"), bytes, status = 404)
        VerifiedMinecraftArtifactDownloader({ connection }).download(
            "https://example.com/file", artifact(bytes), ByteArrayOutputStream()
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonHttpsDownloadUrlBeforeConnecting(): Unit = runBlocking {
        val bytes = "file".toByteArray()
        VerifiedMinecraftArtifactDownloader().download(
            "http://example.com/file", artifact(bytes), ByteArrayOutputStream()
        )
    }

    @Test(expected = IOException::class)
    fun rejectsIncorrectDeclaredContentLength(): Unit = runBlocking {
        val bytes = "file".toByteArray()
        val connection = FakeConnection(
            URL("https://example.com/file"), bytes, declaredLength = bytes.size.toLong() + 1
        )
        VerifiedMinecraftArtifactDownloader({ connection }).download(
            "https://example.com/file", artifact(bytes), ByteArrayOutputStream()
        )
    }

    @Test
    fun acceptsEmptyArtifactAndDisconnectsConnection(): Unit = runBlocking {
        val bytes = byteArrayOf()
        val connection = FakeConnection(
            URL("https://libraries.minecraft.net/empty.jar"),
            bytes
        )
        val output = ByteArrayOutputStream()
        val count = VerifiedMinecraftArtifactDownloader(
            connectionFactory = { connection }
        ).download(
            "https://libraries.minecraft.net/empty.jar",
            artifact(bytes),
            output
        )

        assertEquals(0L, count)
        assertEquals(0, output.size())
        assertTrue(connection.disconnected)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidExpectedHashBeforeOpeningConnection(): Unit = runBlocking {
        var connectionOpened = false
        val downloader = VerifiedMinecraftArtifactDownloader(
            connectionFactory = {
                connectionOpened = true
                throw AssertionError("Connection must not be opened for invalid metadata")
            }
        )

        try {
            downloader.download(
                "https://libraries.minecraft.net/invalid.jar",
                InstallArtifact("sha1:not-a-sha1", 0L),
                ByteArrayOutputStream()
            )
        } finally {
            assertFalse(connectionOpened)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsHttpsAuthorityWithEmptyPort(): Unit {
        parseHttpsArtifactUrl("https://example.com:/artifact.jar")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsHttpsPortZero(): Unit {
        parseHttpsArtifactUrl("https://example.com:0/artifact.jar")
    }

    @Test
    fun acceptsHttpsWithoutExplicitPortAndWithMaximumTcpPort(): Unit {
        assertEquals(
            -1,
            parseHttpsArtifactUrl("https://example.com/artifact.jar").port
        )
        assertEquals(
            65535,
            parseHttpsArtifactUrl("https://example.com:65535/artifact.jar").port
        )
    }

    @Test
    fun cancellationDuringProgressDisconnectsConnection(): Unit = runBlocking {
        val bytes = "cancel after first verified chunk".toByteArray()
        val connection = FakeConnection(
            URL("https://libraries.minecraft.net/cancel.jar"),
            bytes
        )
        lateinit var downloadJob: Job
        downloadJob = launch {
            VerifiedMinecraftArtifactDownloader(
                connectionFactory = { connection }
            ).download(
                "https://libraries.minecraft.net/cancel.jar",
                artifact(bytes),
                ByteArrayOutputStream()
            ) { _, _ ->
                downloadJob.cancel()
            }
        }

        downloadJob.join()

        assertTrue(downloadJob.isCancelled)
        assertTrue(connection.disconnected)
    }
}
