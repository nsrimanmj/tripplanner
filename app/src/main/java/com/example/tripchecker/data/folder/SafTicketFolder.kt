package com.example.tripchecker.data.folder

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.example.tripchecker.sync.BackupCodec
import com.example.tripchecker.sync.FolderEntry
import com.example.tripchecker.sync.TicketFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** [TicketFolder] over a Storage Access Framework tree the owner picked with `OpenDocumentTree`. */
class SafTicketFolder(
    context: Context,
    private val treeUri: Uri,
) : TicketFolder {
    private val resolver = context.contentResolver
    private val rootDocId: String = DocumentsContract.getTreeDocumentId(treeUri)
    private val rootUri: Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)

    override val displayName: String by lazy {
        runCatching { query(rootUri, arrayOf(Document.COLUMN_DISPLAY_NAME)).firstOrNull()?.get(0) }
            .getOrNull()
            ?: rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { rootDocId }
    }

    override fun isAccessible(): Boolean {
        val granted = resolver.persistedUriPermissions.any { it.uri == treeUri && it.isReadPermission && it.isWritePermission }
        return granted && runCatching { query(rootUri, arrayOf(Document.COLUMN_DOCUMENT_ID)).isNotEmpty() }.getOrDefault(false)
    }

    override suspend fun listPdfs(): List<FolderEntry> =
        withContext(Dispatchers.IO) { children().filter { it.isPdf }.map { it.entry } }

    override suspend fun sha256(documentId: String): String =
        withContext(Dispatchers.IO) {
            val digest = MessageDigest.getInstance("SHA-256")
            resolver.openInputStream(documentUri(documentId))?.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            } ?: throw IOException("Cannot open document")
            digest.digest().joinToString("") { "%02x".format(it) }
        }

    override fun uriString(documentId: String): String = documentUri(documentId).toString()

    override suspend fun readBackup(): String? =
        withContext(Dispatchers.IO) {
            val doc = children().firstOrNull { it.entry.name == BackupCodec.FILE_NAME } ?: return@withContext null
            resolver.openInputStream(documentUri(doc.entry.documentId))?.use { it.readBytes().decodeToString() }
        }

    override suspend fun writeBackup(json: String) =
        withContext(Dispatchers.IO) {
            val existing = children().firstOrNull { it.entry.name == BackupCodec.FILE_NAME }
            val uri =
                existing?.let { documentUri(it.entry.documentId) }
                    ?: DocumentsContract.createDocument(resolver, rootUri, "application/json", BackupCodec.FILE_NAME)
                    ?: throw IOException("Cannot create backup")
            resolver.openOutputStream(uri, "wt")?.use { it.write(json.encodeToByteArray()) }
                ?: throw IOException("Cannot write backup")
        }

    override suspend fun createPdf(name: String, source: File): FolderEntry =
        withContext(Dispatchers.IO) {
            val uri =
                DocumentsContract.createDocument(resolver, rootUri, "application/pdf", name)
                    ?: throw IOException("Cannot create $name")
            try {
                resolver.openOutputStream(uri, "w")?.use { out -> source.inputStream().use { it.copyTo(out) } }
                    ?: throw IOException("Cannot write $name")
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                throw e
            }
            val docId = DocumentsContract.getDocumentId(uri)
            children().firstOrNull { it.entry.documentId == docId }?.entry
                ?: FolderEntry(docId, name, source.length(), 0L)
        }

    private fun documentUri(documentId: String): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    private class Child(val entry: FolderEntry, val isPdf: Boolean)

    private fun children(): List<Child> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        val columns =
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_SIZE,
                Document.COLUMN_LAST_MODIFIED,
                Document.COLUMN_MIME_TYPE,
            )
        return query(childrenUri, columns).mapNotNull { row ->
            val id = row[0] ?: return@mapNotNull null
            val name = row[1].orEmpty()
            val mime = row[4]
            if (mime == Document.MIME_TYPE_DIR) return@mapNotNull null
            Child(
                entry = FolderEntry(id, name, row[2]?.toLongOrNull() ?: 0L, row[3]?.toLongOrNull() ?: 0L),
                isPdf = mime == "application/pdf" || name.endsWith(".pdf", ignoreCase = true),
            )
        }
    }

    private fun query(uri: Uri, columns: Array<String>): List<List<String?>> {
        val rows = mutableListOf<List<String?>>()
        resolver.query(uri, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                rows += columns.indices.map { i -> if (cursor.isNull(i)) null else cursor.getString(i) }
            }
        }
        return rows
    }
}
