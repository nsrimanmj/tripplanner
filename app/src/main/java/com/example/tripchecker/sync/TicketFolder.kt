package com.example.tripchecker.sync

import java.io.File

/** One PDF in the watched folder. */
data class FolderEntry(
    val documentId: String,
    val name: String,
    val size: Long,
    val lastModified: Long,
)

/** Cached SHA-256 of a folder PDF, valid while its size and modification time are unchanged. */
@kotlinx.serialization.Serializable
data class IndexedEntry(
    val size: Long,
    val lastModified: Long,
    val sha256: String,
)

/** The owner's watched tickets folder; the Android implementation goes through the Storage Access Framework. */
interface TicketFolder {
    /** Folder name for display, e.g. "IRCTC". */
    val displayName: String

    /** False once the persisted access grant is gone (folder deleted, or permission revoked). */
    fun isAccessible(): Boolean

    /** Top-level PDFs only. */
    suspend fun listPdfs(): List<FolderEntry>

    suspend fun sha256(documentId: String): String

    /** A content URI string that the import pipeline can read. */
    fun uriString(documentId: String): String

    suspend fun readBackup(): String?

    suspend fun writeBackup(json: String)

    /** Copies [source] into the folder as [name] and returns the new entry. */
    suspend fun createPdf(name: String, source: File): FolderEntry
}

/** Persistent folder-sync state (SharedPreferences on Android). */
interface FolderSyncStore {
    fun treeUri(): String?

    fun setTreeUri(uri: String?)

    fun index(): Map<String, IndexedEntry>

    fun setIndex(index: Map<String, IndexedEntry>)

    fun tombstones(): Tombstones

    fun setTombstones(tombstones: Tombstones)

    /** Ticket ids and PDF hashes present in the DB at the last check; used to detect deletions. */
    fun known(): Tombstones

    fun setKnown(known: Tombstones)
}
