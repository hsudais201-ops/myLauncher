package com.mflegend.flamelauncher.storage

import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * Verifies a stored Minecraft artifact against the size and SHA-1 published by
 * Mojang. The caller owns [input] and is responsible for closing it.
 *
 * This helper is transport-independent: an SAF adapter should open the document
 * stream and invoke it on Dispatchers.IO. It never trusts a filename or URI as
 * proof that an artifact is reusable.
 */
object MinecraftArtifactVerifier {
    sealed interface Result {
        data class Verified(val sha1: String, val sizeBytes: Long) : Result
        data class InvalidMetadata(val reason: Reason) : Result
        data class Mismatch(val reason: Reason) : Result
        data object Unreadable : Result
    }

    enum class Reason {
        INVALID_SHA1,
        INVALID_SIZE,
        SIZE_MISMATCH,
        SHA1_MISMATCH
    }

    /**
     * Reads [input] to EOF, counting bytes and computing SHA-1 in one pass.
     * Returns early when the stream exceeds the expected size. I/O failures are
     * reported as Unreadable; metadata errors never cause the stream to be read.
     *
     * A defensive single-byte fallback handles non-conforming streams that
     * return zero from a non-empty bulk read, avoiding a busy loop.
     */
    fun verify(
        input: InputStream,
        expectedSha1: String,
        expectedSizeBytes: Long
    ): Result {
        if (!expectedSha1.matches(Regex("[a-fA-F0-9]{40}"))) {
            return Result.InvalidMetadata(Reason.INVALID_SHA1)
        }
        if (expectedSizeBytes < 0L) {
            return Result.InvalidMetadata(Reason.INVALID_SIZE)
        }

        val digest = MessageDigest.getInstance("SHA-1")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var totalBytes = 0L

        return try {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break

                if (read == 0) {
                    val singleByte = input.read()
                    if (singleByte < 0) break
                    if (totalBytes >= expectedSizeBytes) {
                        return Result.Mismatch(Reason.SIZE_MISMATCH)
                    }
                    totalBytes++
                    digest.update(singleByte.toByte())
                    continue
                }

                if (read.toLong() > expectedSizeBytes - totalBytes) {
                    return Result.Mismatch(Reason.SIZE_MISMATCH)
                }

                totalBytes += read.toLong()
                digest.update(buffer, 0, read)
            }

            if (totalBytes != expectedSizeBytes) {
                Result.Mismatch(Reason.SIZE_MISMATCH)
            } else {
                val actualSha1 = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha1.equals(expectedSha1, ignoreCase = true)) {
                    Result.Mismatch(Reason.SHA1_MISMATCH)
                } else {
                    Result.Verified(actualSha1, totalBytes)
                }
            }
        } catch (_: IOException) {
            Result.Unreadable
        }
    }
}
