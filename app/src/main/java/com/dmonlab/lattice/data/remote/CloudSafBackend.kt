package com.dmonlab.lattice.data.remote

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.dmonlab.lattice.data.FileClassifier
import java.io.File
import java.io.IOException

/**
 * Cloud-drive backend built on the Storage Access Framework. The user picks a folder from any
 * installed DocumentsProvider (Google Drive, OneDrive, Dropbox, Nextcloud, local storage, …);
 * Lattice persists the tree permission and browses it through DocumentsContract.
 */
class CloudSafBackend(
    context: Context,
    private val treeUriString: String,
) : RemoteBackend {
    private val resolver: ContentResolver = context.applicationContext.contentResolver
    private val treeUri: Uri = Uri.parse(treeUriString)

    override fun list(path: String): List<RemoteItem> {
        val documentUri = resolveDocumentUri(path)
        val documentId = try {
            DocumentsContract.getDocumentId(documentUri)
        } catch (error: Throwable) {
            throw IOException("This cloud folder link is no longer valid. Edit the connection and choose the folder again.", error)
        }
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(documentUri, documentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val items = mutableListOf<RemoteItem>()
        try {
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    val childId = if (idIndex >= 0) cursor.getString(idIndex) else continue
                    val name = (if (nameIndex >= 0) cursor.getString(nameIndex) else null)?.takeIf { it.isNotBlank() } ?: "Untitled"
                    val mime = if (mimeIndex >= 0) cursor.getString(mimeIndex) else null
                    val isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (!isDirectory && sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex).coerceAtLeast(0L) else 0L
                    val modified = if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) cursor.getLong(modifiedIndex) else 0L
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(documentUri, childId)
                    items.add(
                        RemoteItem(
                            path = childUri.toString(),
                            name = name,
                            isDirectory = isDirectory,
                            size = size,
                            lastModified = modified,
                            kind = FileClassifier.kindFor(name, isDirectory),
                        ),
                    )
                }
            } ?: throw IOException("The cloud provider didn't return this folder. Its permission may have been revoked.")
        } catch (error: SecurityException) {
            throw IOException("Lattice no longer has access to this cloud folder. Edit the connection and choose the folder again.", error)
        }
        return items
    }

    override fun download(path: String, target: File) {
        target.parentFile?.mkdirs()
        val uri = resolveDocumentUri(path)
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("The cloud provider didn't return file data.")
            input.use { source -> target.outputStream().use { output -> source.copyTo(output, DEFAULT_BUFFER_SIZE) } }
        } catch (error: SecurityException) {
            target.delete()
            throw IOException("Lattice no longer has access to this cloud file. Edit the connection and choose the folder again.", error)
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
    }

    /**
     * Cloud entries carry their full tree-document URI as path. The connection root is the raw tree
     * URI, which must first be turned into its root document URI before children can be queried.
     */
    private fun resolveDocumentUri(path: String): Uri {
        if (path == treeUriString) {
            val treeDocumentId = try {
                DocumentsContract.getTreeDocumentId(treeUri)
            } catch (error: Throwable) {
                throw IOException("This cloud folder link is no longer valid. Edit the connection and choose the folder again.", error)
            }
            return DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocumentId)
        }
        return Uri.parse(path)
    }

    override fun close() = Unit
}
