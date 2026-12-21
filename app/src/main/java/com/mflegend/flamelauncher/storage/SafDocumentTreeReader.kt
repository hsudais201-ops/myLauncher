package com.mflegend.flamelauncher.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Enumerates a user-selected SAF tree and returns exact relative-path to URI
 * mappings suitable for [SafArtifactReuseAdapter]. The caller must already
 * hold a persisted read grant and call this from a background dispatcher.
 *
 * Provider/query failures are propagated; callers must treat them as an
 * incomplete scan and must not reuse any partial result.
 */
object SafDocumentTreeReader {
    fun index(
        contentResolver: ContentResolver,
        treeUri: Uri
    ): Map<String, String> {
        require(treeUri.scheme.equals("content", ignoreCase = true)) {
            "SAF tree URI must use the content scheme"
        }
        val rootDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        val indexed = indexSafDocumentTree(rootDocumentId) { parentDocumentId ->
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                parentDocumentId
            )
            val entries = mutableListOf<SafTreeEntry>()
            contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID
                )
                val nameColumn = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                )
                val mimeColumn = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )
                while (cursor.moveToNext()) {
                    entries += SafTreeEntry(
                        documentId = cursor.getString(idColumn),
                        displayName = cursor.getString(nameColumn).orEmpty(),
                        isDirectory = cursor.getString(mimeColumn) ==
                            DocumentsContract.Document.MIME_TYPE_DIR
                    )
                }
            } ?: throw IllegalStateException(
                "SAF provider returned no cursor while enumerating a directory"
            )
            entries
        }

        // A collision or unsafe path means the mapping is ambiguous. Do not
        // expose the remaining partial index as a complete reusable-file map.
        check(indexed.rejectedRelativePaths.isEmpty()) {
            "SAF tree contains unsafe or ambiguous document paths"
        }
        return indexed.filesByRelativePath.mapValues { (_, documentId) ->
            DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId).toString()
        }
    }
    /**
     * Enumerates a complete SAF tree, maps expected manifest paths exactly,
     * and verifies candidate bytes before returning reusable content keys.
     *
     * Missing expected paths are reported as unreadable by the adapter. Any
     * provider/query or ambiguous-tree failure aborts the scan; callers must
     * not continue with a partial reusable set.
     */
    fun scanReusableArtifacts(
        contentResolver: ContentResolver,
        treeUri: Uri,
        expectedArtifactsByRelativePath: Map<String, InstallArtifact>
    ): VerifiedArtifactReuseScan {
        val documentUris = index(contentResolver, treeUri)
        val documents = SafArtifactReuseAdapter.mapExpectedArtifacts(
            expectedArtifactsByRelativePath,
            documentUris
        )
        return SafArtifactReuseAdapter.scanWithContentResolver(
            documents,
            contentResolver
        )
    }

}
