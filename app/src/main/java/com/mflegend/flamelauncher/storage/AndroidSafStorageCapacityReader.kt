package com.mflegend.flamelauncher.storage

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads optional free-space metadata from the SAF root that owns the selected tree.
 *
 * A provider that omits capacity or cannot prove the selected tree's root
 * relationship yields an unknown result. Provider calls run on Dispatchers.IO.
 */
class AndroidSafStorageCapacityReader(context: Context) {
    private val reader = SafStorageCapacityReader(
        AndroidSafRootMetadataSource(context.applicationContext.contentResolver)
    )

    suspend fun read(treeUri: String): SafCapacityResult = withContext(Dispatchers.IO) {
        reader.read(treeUri)
    }
}

private class AndroidSafRootMetadataSource(
    private val contentResolver: ContentResolver
) : SafRootMetadataSource {
    override fun queryRoots(authority: String): List<SafRootMetadata> {
        val rootsUri = DocumentsContract.buildRootsUri(authority)
        val projection = arrayOf(
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_AVAILABLE_BYTES,
            DocumentsContract.Root.COLUMN_FLAGS
        )
        val cursor = contentResolver.query(rootsUri, projection, null, null, null)
            ?: return emptyList()

        return cursor.use { rootsCursor ->
            val documentIdColumn = rootsCursor.getColumnIndex(
                DocumentsContract.Root.COLUMN_DOCUMENT_ID
            )
            if (documentIdColumn < 0) return@use emptyList()

            val availableBytesColumn = rootsCursor.getColumnIndex(
                DocumentsContract.Root.COLUMN_AVAILABLE_BYTES
            )
            val flagsColumn = rootsCursor.getColumnIndex(
                DocumentsContract.Root.COLUMN_FLAGS
            )

            buildList {
                while (rootsCursor.moveToNext()) {
                    val documentId = if (rootsCursor.isNull(documentIdColumn)) {
                        null
                    } else {
                        rootsCursor.getString(documentIdColumn)
                    } ?: continue
                    if (documentId.isBlank()) continue

                    val availableBytes = if (
                        availableBytesColumn < 0 || rootsCursor.isNull(availableBytesColumn)
                    ) {
                        null
                    } else {
                        rootsCursor.getLong(availableBytesColumn)
                    }
                    val flags = if (flagsColumn < 0 || rootsCursor.isNull(flagsColumn)) {
                        0
                    } else {
                        rootsCursor.getInt(flagsColumn)
                    }

                    add(
                        SafRootMetadata(
                            documentId = documentId,
                            availableBytes = availableBytes,
                            supportsChildChecks = flags and
                                DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD != 0
                        )
                    )
                }
            }
        }
    }

    override fun isChildDocument(
        treeUri: String,
        authority: String,
        rootDocumentId: String,
        selectedDocumentId: String
    ): Boolean {
        // This overload is available from API 29. Older versions trust exact root matches only.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false

        val rootDocumentUri = DocumentsContract.buildDocumentUri(authority, rootDocumentId)
        val selectedDocumentUri = DocumentsContract.buildDocumentUriUsingTree(
            Uri.parse(treeUri),
            selectedDocumentId
        )
        return DocumentsContract.isChildDocument(
            contentResolver,
            rootDocumentUri,
            selectedDocumentUri
        )
    }
}
