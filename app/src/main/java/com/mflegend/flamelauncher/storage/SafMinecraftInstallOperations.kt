package com.mflegend.flamelauncher.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.OutputStream
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A child document discovered under a user-selected SAF tree. */
data class SafInstallDocument(
    val uri: String,
    val isDirectory: Boolean
)

/** Narrow SAF boundary for installation writes, restricted to a persisted tree grant. */
interface SafInstallDocumentGateway {
    fun rootDocumentUri(): String
    fun findChild(parentUri: String, displayName: String): SafInstallDocument?
    fun createDirectory(parentUri: String, displayName: String): SafInstallDocument
    fun createFile(parentUri: String, mimeType: String, displayName: String): SafInstallDocument
    fun openOutputStream(documentUri: String): OutputStream?
    fun delete(documentUri: String): Boolean
    fun rename(documentUri: String, newDisplayName: String): SafInstallDocument?
}

/** Android DocumentsContract implementation of [SafInstallDocumentGateway]. */
class AndroidSafInstallDocumentGateway(
    private val contentResolver: ContentResolver,
    private val treeUri: Uri
) : SafInstallDocumentGateway {
    init {
        require(treeUri.scheme.equals("content", ignoreCase = true)) {
            "SAF tree URI must use the content scheme"
        }
    }

    override fun rootDocumentUri(): String = DocumentsContract.buildDocumentUriUsingTree(
        treeUri,
        DocumentsContract.getTreeDocumentId(treeUri)
    ).toString()

    override fun findChild(parentUri: String, displayName: String): SafInstallDocument? {
        val parentId = DocumentsContract.getDocumentId(Uri.parse(parentUri))
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        var match: SafInstallDocument? = null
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
                if (cursor.getString(nameColumn) == displayName) {
                    check(match == null) {
                        "SAF provider returned duplicate documents named $displayName"
                    }
                    val id = cursor.getString(idColumn)
                    match = SafInstallDocument(
                        DocumentsContract.buildDocumentUriUsingTree(treeUri, id).toString(),
                        cursor.getString(mimeColumn) == DocumentsContract.Document.MIME_TYPE_DIR
                    )
                }
            }
        } ?: throw IllegalStateException("SAF provider returned no child cursor")
        return match
    }

    override fun createDirectory(parentUri: String, displayName: String): SafInstallDocument =
        create(parentUri, DocumentsContract.Document.MIME_TYPE_DIR, displayName, true)

    override fun createFile(
        parentUri: String,
        mimeType: String,
        displayName: String
    ): SafInstallDocument = create(parentUri, mimeType, displayName, false)

    private fun create(
        parentUri: String,
        mimeType: String,
        displayName: String,
        directory: Boolean
    ): SafInstallDocument {
        val created = DocumentsContract.createDocument(
            contentResolver,
            Uri.parse(parentUri),
            mimeType,
            displayName
        ) ?: throw IllegalStateException("SAF provider refused to create $displayName")
        return SafInstallDocument(created.toString(), directory)
    }

    override fun openOutputStream(documentUri: String): OutputStream? =
        contentResolver.openOutputStream(Uri.parse(documentUri), "w")

    override fun delete(documentUri: String): Boolean =
        DocumentsContract.deleteDocument(contentResolver, Uri.parse(documentUri))

    override fun rename(documentUri: String, newDisplayName: String): SafInstallDocument? {
        val renamed = DocumentsContract.renameDocument(
            contentResolver,
            Uri.parse(documentUri),
            newDisplayName
        ) ?: return null
        return SafInstallDocument(renamed.toString(), false)
    }
}

/**
 * Streams each artifact to a temporary document in its destination directory,
 * verifies it, and promotes it by rename. A failed transfer leaves the previous
 * final document untouched. Providers without rename support fail closed.
 */
class SafMinecraftInstallOperations(
    private val treeUri: String,
    private val gateway: SafInstallDocumentGateway,
    private val downloader: VerifiedMinecraftArtifactDownloader =
        VerifiedMinecraftArtifactDownloader(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : MinecraftInstallOperations {
    private class Workspace(val treeUri: String) : MinecraftInstallWorkspace {
        val temporaryDocuments = linkedSetOf<String>()
    }

    init {
        require(treeUri.startsWith("content://")) { "SAF tree URI must use the content scheme" }
    }

    override suspend fun createWorkspace(): MinecraftInstallWorkspace =
        withContext(ioDispatcher) { Workspace(treeUri) }

    override suspend fun downloadVerifyAndPromote(
        stage: MinecraftInstallStage,
        workspace: MinecraftInstallWorkspace,
        onProgress: (completedBytes: Long, totalBytes: Long) -> Unit
    ) = withContext(ioDispatcher) {
        val owned = workspace as? Workspace
            ?: throw IllegalArgumentException("Workspace was not created by this SAF adapter")
        require(owned.treeUri == treeUri) { "Workspace belongs to a different SAF tree" }

        // Validate the complete stage before the first SAF query, document
        // creation, or network request. Validating only inside the write loop
        // could write earlier artifacts before discovering a later unsafe path.
        val validated = stage.artifacts.map { artifact ->
            val path = artifact.relativePath
                ?: throw IllegalArgumentException("Artifact is missing its Minecraft destination path")
            val downloadUrl = artifact.downloadUrl
                ?: throw IllegalArgumentException("Artifact is missing its HTTPS download URL")
            require(downloadUrl.isNotBlank()) { "Artifact is missing its HTTPS download URL" }
            // Validate the transport before querying or mutating the SAF tree.
            // The downloader repeats this check at the network boundary.
            val parsedUrl = URL(downloadUrl)
            require(
                parsedUrl.protocol.equals("https", ignoreCase = true) &&
                    parsedUrl.host.isNotBlank() &&
                    parsedUrl.userInfo == null
            ) { "Minecraft artifact downloads must use HTTPS without user information" }
            val segments = path.split('/')
            require(segments.isNotEmpty() && segments.all {
                it.isNotBlank() && it != "." && it != ".." && '\\' !in it
            }) { "Artifact path is unsafe" }
            artifact to segments
        }

        for ((artifact, segments) in validated) {
            val path = artifact.relativePath!!
            val url = artifact.downloadUrl!!

            var parentUri = gateway.rootDocumentUri()
            for (directoryName in segments.dropLast(1)) {
                val existing = gateway.findChild(parentUri, directoryName)
                val directory = existing ?: gateway.createDirectory(parentUri, directoryName)
                require(directory.isDirectory) {
                    "A non-directory document blocks Minecraft path $path"
                }
                parentUri = directory.uri
            }

            val finalName = segments.last()
            val temporaryName = "." + finalName + ".flame-" + UUID.randomUUID() + ".part"
            val temporary = gateway.createFile(
                parentUri,
                "application/octet-stream",
                temporaryName
            )
            owned.temporaryDocuments += temporary.uri
            require(!temporary.isDirectory) {
                "SAF provider created a directory instead of a temporary artifact file"
            }

            val output = gateway.openOutputStream(temporary.uri)
                ?: throw IllegalStateException("SAF provider could not open temporary artifact")
            output.use { downloader.download(url, artifact, it, onProgress) }

            val previous = gateway.findChild(parentUri, finalName)
            var backup: SafInstallDocument? = null
            if (previous != null) {
                require(!previous.isDirectory) {
                    "A directory blocks Minecraft artifact destination $path"
                }
                val backupName = "." + finalName + ".flame-backup-" + UUID.randomUUID()
                backup = gateway.rename(previous.uri, backupName)
                    ?: throw IllegalStateException("SAF provider cannot safely replace existing artifact")
                owned.temporaryDocuments += backup.uri
            }

            val promoted = try {
                gateway.rename(temporary.uri, finalName)
                    ?: throw IllegalStateException("SAF provider cannot promote verified artifact")
            } catch (failure: Exception) {
                if (backup != null) {
                    val restored = try {
                        gateway.rename(backup.uri, finalName)
                    } catch (_: Exception) {
                        null
                    }
                    // If rollback is unsupported, preserve the backup rather than
                    // allowing generic workspace cleanup to delete the user's old file.
                    owned.temporaryDocuments.remove(backup.uri)
                    if (restored == null) {
                        // The backup remains in the selected tree for manual recovery.
                    }
                }
                throw failure
            }

            owned.temporaryDocuments.remove(temporary.uri)
            if (backup != null) {
                if (!gateway.delete(backup.uri)) {
                    throw IllegalStateException("Verified artifact promoted but backup cleanup failed")
                }
                owned.temporaryDocuments.remove(backup.uri)
            }
            check(promoted.uri.isNotBlank())
        }
    }

    override suspend fun removeWorkspace(workspace: MinecraftInstallWorkspace): Unit =
        withContext(ioDispatcher) {
            val owned = workspace as? Workspace
                ?: throw IllegalArgumentException("Workspace was not created by this SAF adapter")
            var failure: Exception? = null
            owned.temporaryDocuments.toList().forEach { uri ->
                try {
                    if (!gateway.delete(uri)) {
                        throw IllegalStateException("SAF provider refused to remove temporary document")
                    }
                    owned.temporaryDocuments.remove(uri)
                } catch (error: Exception) {
                    if (failure == null) failure = error
                }
            }
            failure?.let { throw it }
        }
}
