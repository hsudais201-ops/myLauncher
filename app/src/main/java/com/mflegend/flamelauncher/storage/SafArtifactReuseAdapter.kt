package com.mflegend.flamelauncher.storage

import android.content.ContentResolver
import android.net.Uri
import java.io.InputStream

/**
 * A document selected from the user's persisted SAF tree grant and matched to
 * one manifest artifact by the caller's deterministic path/index mapping.
 *
 * [documentUri] is only a locator for opening bytes; it is never evidence that
 * the document is reusable. Reuse is granted only after SHA-1 and size checks.
 */
data class SafArtifactDocument(
    val artifact: InstallArtifact,
    val documentUri: String
)

/**
 * Bridges SAF document locators to the content verifier without depending on
 * Android framework classes, so mapping and failure behavior are JVM-testable.
 *
 * The caller must enumerate documents under the user-selected tree, map exact
 * expected relative artifact paths to document URIs, and invoke this function
 * on Dispatchers.IO. Do not match by display name alone when paths are ambiguous.
 */
object SafArtifactReuseAdapter {
    fun scan(
        documents: Collection<SafArtifactDocument>,
        openDocument: (documentUri: String) -> InputStream?
    ): VerifiedArtifactReuseScan {
        val eligible = documents.filter { it.documentUri.isContentUri() }
        val invalidUriKeys = documents
            .filterNot { it.documentUri.isContentUri() }
            .map { it.artifact.contentKey }
            .toSet()

        // Keep the first deterministic URI per content key; the scanner itself
        // rejects conflicting sizes before invoking this opener. Avoid an O(n²)
        // search when an asset index contains thousands of distinct objects.
        val documentByContentKey = eligible
            .sortedBy { it.documentUri }
            .distinctBy { it.artifact.contentKey }
            .associateBy { it.artifact.contentKey }

        // Include every manifest candidate in metadata consistency checks,
        // even when its locator is invalid. Otherwise a conflicting size on
        // an invalid-URI duplicate could be silently filtered out.
        val scanned = VerifiedArtifactReuseScanner.scan(documents.map { it.artifact }) { artifact ->
            documentByContentKey[artifact.contentKey]?.let { openDocument(it.documentUri) }
        }

        return scanned.copy(
            unreadableContentKeys = scanned.unreadableContentKeys +
                (invalidUriKeys - scanned.verifiedContentKeys)
        )
    }


    /**
     * Maps exact relative paths from a completed SAF tree index to manifest
     * artifacts. Missing paths are retained with an empty locator so the
     * scanner reports them unreadable rather than silently omitting them.
     */
    fun mapExpectedArtifacts(
        expectedArtifactsByRelativePath: Map<String, InstallArtifact>,
        documentUrisByRelativePath: Map<String, String>
    ): List<SafArtifactDocument> = expectedArtifactsByRelativePath
        .toSortedMap()
        .map { (relativePath, artifact) ->
            SafArtifactDocument(
                artifact = artifact,
                documentUri = documentUrisByRelativePath[relativePath].orEmpty()
            )
        }

    /**
     * Android SAF entry point. Call from a background dispatcher; persisted
     * tree permissions must already be held by the application.
     */
    fun scanWithContentResolver(
        documents: Collection<SafArtifactDocument>,
        contentResolver: ContentResolver
    ): VerifiedArtifactReuseScan = scan(documents) { documentUri ->
        contentResolver.openInputStream(Uri.parse(documentUri))
    }

    private fun String.isContentUri(): Boolean =
        startsWith("content://", ignoreCase = true)
}
