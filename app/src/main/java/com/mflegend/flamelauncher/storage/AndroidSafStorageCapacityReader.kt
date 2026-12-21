package com.mflegend.flamelauncher.storage

import android.content.ContentResolver
import android.content.Context
import android.os.Build
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android SAF adapter for optional root capacity metadata.
 *
 * SAF provider calls are performed on Dispatchers.IO. Providers may omit
 * available_bytes or reject root queries; the policy layer then returns an
 * explicit unknown result and the install gate remains responsible for
 * requiring user confirmation.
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
        // DocumentsContract.isChildDocument(ContentResolver, Uri, Uri) was added in API 29.
        // On older supported Android versions, only exact root-document matches are trusted.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false

        val rootDocumentUri = DocumentsContract.buildDocumentUri(
            authority,
            rootDocumentId
        )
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
