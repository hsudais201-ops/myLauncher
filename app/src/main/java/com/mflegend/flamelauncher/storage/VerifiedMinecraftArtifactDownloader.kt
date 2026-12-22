package com.mflegend.flamelauncher.storage

import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Streams one HTTPS Minecraft artifact into a caller-owned temporary document.
 *
 * The caller is responsible for deleting the partial destination if this method
 * throws. The destination is flushed but not closed, so its owner controls SAF
 * document lifetime and promotion.
 */
class VerifiedMinecraftArtifactDownloader(
    private val connectionFactory: (URL) -> HttpURLConnection = { url ->
        url.openConnection() as HttpURLConnection
    },
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 30_000
) {
    suspend fun download(
        url: String,
        expected: InstallArtifact,
        destination: OutputStream,
        onProgress: (completedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Long {
        require(url.isNotBlank()) { "Download URL must not be blank" }
        require(expected.contentKey.matches(Regex("sha1:[a-fA-F0-9]{40}"))) {
            "Expected artifact must contain a valid SHA-1 content key"
        }
        require(expected.sizeBytes >= 0L) { "Expected artifact size cannot be negative" }

        val parsed = URL(url)
        require(parsed.protocol.equals("https", ignoreCase = true) &&
            !parsed.host.isNullOrBlank() && parsed.userInfo == null) {
            "Minecraft artifact downloads must use HTTPS without user information"
        }

        val connection = connectionFactory(parsed)
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMillis
            connection.readTimeout = readTimeoutMillis
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept-Encoding", "identity")

            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                throw java.io.IOException("Artifact server returned HTTP $status")
            }
            val contentLength = connection.contentLengthLong
            if (contentLength >= 0L && contentLength != expected.sizeBytes) {
                throw java.io.IOException("Artifact Content-Length does not match manifest size")
            }

            val digest = MessageDigest.getInstance("SHA-1")
            var received = 0L
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            connection.inputStream.use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    var count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) {
                        // InputStream implementations should not return zero for a
                        // non-empty buffer, but provider/network wrappers sometimes
                        // do. Fall back to a single-byte read to guarantee progress.
                        val singleByte = input.read()
                        if (singleByte < 0) break
                        buffer[0] = singleByte.toByte()
                        count = 1
                    }
                    if (received > expected.sizeBytes - count.toLong()) {
                        throw java.io.IOException("Artifact exceeds manifest size")
                    }
                    destination.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    received += count
                    onProgress(received, expected.sizeBytes)
                }
            }
            if (received != expected.sizeBytes) {
                throw java.io.IOException("Artifact size does not match manifest")
            }
            val actualHash = digest.digest().joinToString("") { byte ->
                "%02x".format(byte.toInt() and 0xff)
            }
            val expectedHash = expected.contentKey.substringAfter(':').lowercase()
            if (actualHash != expectedHash) {
                throw java.io.IOException("Artifact SHA-1 does not match manifest")
            }
            destination.flush()
            return received
        } finally {
            connection.disconnect()
        }
    }
}
