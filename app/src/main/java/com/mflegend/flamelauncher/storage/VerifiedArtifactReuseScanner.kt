package com.mflegend.flamelauncher.storage

import java.io.InputStream
import kotlinx.coroutines.CancellationException

/**
 * Result of checking existing files for content-addressed reuse.
 *
 * Only [verifiedContentKeys] may be passed to StoragePreflight as reusable.
 * The caller must open streams from the selected SAF tree and invoke this
 * scanner on a background dispatcher. Each opened stream is closed here.
 */
data class VerifiedArtifactReuseScan(
    val verifiedContentKeys: Set<String>,
    val mismatchedContentKeys: Set<String>,
    val unreadableContentKeys: Set<String>,
    val invalidMetadataContentKeys: Set<String>
)

/**
 * Verifies existing candidates against their expected SHA-1 and exact size.
 *
 * Candidate keys must use the manifest adapter's "sha1:<40 hex>" format.
 * Duplicate keys are examined once; conflicting expected sizes fail closed.
 * A missing document (null stream) is simply not reusable and is reported as
 * unreadable. Filenames and document URIs are never treated as proof of reuse.
 */
object VerifiedArtifactReuseScanner {
    fun scan(
        candidates: Collection<InstallArtifact>,
        openStream: (InstallArtifact) -> InputStream?
    ): VerifiedArtifactReuseScan {
        val verified = linkedSetOf<String>()
        val mismatched = linkedSetOf<String>()
        val unreadable = linkedSetOf<String>()
        val invalid = linkedSetOf<String>()

        val grouped = candidates.groupBy { it.contentKey }
        for ((key, entries) in grouped.toSortedMap()) {
            if (entries.map { it.sizeBytes }.distinct().size != 1) {
                invalid += key
                continue
            }

            val hash = key.removePrefix("sha1:")
            if (key == hash || !hash.matches(Regex("[a-fA-F0-9]{40}")) ||
                entries.first().sizeBytes < 0L
            ) {
                invalid += key
                continue
            }

            val stream = try {
                openStream(entries.first())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (stream == null) {
                unreadable += key
                continue
            }

            val result = try {
                stream.use {
                    MinecraftArtifactVerifier.verify(
                        input = it,
                        expectedSha1 = hash,
                        expectedSizeBytes = entries.first().sizeBytes
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                MinecraftArtifactVerifier.Result.Unreadable
            }
            when (result) {
                is MinecraftArtifactVerifier.Result.Verified -> verified += key
                is MinecraftArtifactVerifier.Result.Mismatch -> mismatched += key
                is MinecraftArtifactVerifier.Result.InvalidMetadata -> invalid += key
                MinecraftArtifactVerifier.Result.Unreadable -> unreadable += key
            }
        }

        return VerifiedArtifactReuseScan(
            verifiedContentKeys = verified,
            mismatchedContentKeys = mismatched,
            unreadableContentKeys = unreadable,
            invalidMetadataContentKeys = invalid
        )
    }
}
