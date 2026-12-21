package com.mflegend.flamelauncher.storage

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
 * Android framework classes, so the mapping and failure behavior are JVM-testable.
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
        val invalidUris = documents
            .filter { it.documentUri.isBlank() || !it.documentUri.startsWith("content://", ignoreCase = true) }
            .map { it.artifact.contentKey }
            .toSet()

        val eligible = documents.filter {
            it.documentUri.isNotBlank() && it.documentUri.startsWith("content://", ignoreCase = true)
        }

        val scanned = VerifiedArtifactReuseScanner.scan(eligible.map { it.artifact }) { artifact ->
            val document = eligible.firstOrNull { it.artifact.contentKey == artifact.contentKey }
                ?: return@scan null
            openDocument(document.documentUri)
        }

        return scanned.copy(
            unreadableContentKeys = scanned.unreadableContentKeys + invalidUris
        )
    }
}
