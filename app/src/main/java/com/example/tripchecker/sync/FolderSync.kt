package com.example.tripchecker.sync

import com.example.tripchecker.data.file.TicketFileOperations
import com.example.tripchecker.data.file.TicketUriStager
import com.example.tripchecker.data.repo.TicketRepository
import com.example.tripchecker.domain.model.Ticket
import com.example.tripchecker.importer.ImportEnqueueRequest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.Clock
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException

/** Whether a watched folder is set and still readable. */
enum class FolderAccess { NOT_SET, OK, LOST }

/** Result of one folder scan. */
data class ScanSummary(
    val at: Instant,
    val restored: Int,
    val queued: Int,
    val mirrored: Int,
    val failed: Int,
)

/** Observable folder-sync state for the UI. */
data class FolderSyncState(
    val folderName: String? = null,
    val access: FolderAccess = FolderAccess.NOT_SET,
    val scanning: Boolean = false,
    val lastScan: ScanSummary? = null,
)

/**
 * Keeps the owner's watched folder and the DB in step: restores tickets from the folder's backup, imports new PDFs,
 * copies PDFs imported elsewhere into the folder, and rewrites the backup after every DB change.
 * Pure Kotlin; Android pieces come in through [TicketFolder] and [FolderSyncStore].
 */
class FolderSync(
    private val store: FolderSyncStore,
    private val openFolder: (treeUri: String) -> TicketFolder,
    private val repository: TicketRepository,
    private val stager: TicketUriStager,
    private val files: TicketFileOperations,
    private val ticketPdf: (fileName: String) -> File,
    private val enqueueImports: (List<ImportEnqueueRequest>) -> Unit,
    private val clock: Clock,
) {
    private val mutex = Mutex()
    private val pendingShas = mutableSetOf<String>()

    /** The backup is only written after a scan in this process has read (and restored from) the existing one. */
    @Volatile
    private var backupWritable = false

    private val _state = MutableStateFlow(FolderSyncState())
    val state: StateFlow<FolderSyncState> = _state.asStateFlow()

    private val _scanFinished = MutableSharedFlow<ScanSummary>(extraBufferCapacity = 1)

    /** Emits after every completed scan, for one-off UI messages. */
    val scanFinished: SharedFlow<ScanSummary> = _scanFinished.asSharedFlow()

    /** Refreshes [state] from the stored folder without scanning. */
    fun refreshAccess() {
        val folder = store.treeUri()?.let(openFolder)
        _state.update {
            it.copy(
                folderName = folder?.displayName,
                access =
                    when {
                        folder == null -> FolderAccess.NOT_SET
                        folder.isAccessible() -> FolderAccess.OK
                        else -> FolderAccess.LOST
                    },
            )
        }
    }

    /** Starts watching [treeUri] (a new folder starts with a fresh scan index) and scans it. */
    suspend fun chooseFolder(treeUri: String): ScanSummary? {
        mutex.withLock {
            if (store.treeUri() != treeUri) {
                store.setTreeUri(treeUri)
                store.setIndex(emptyMap())
                backupWritable = false
            }
        }
        return scan()
    }

    /** Stops watching; files in the folder are left untouched. Returns the old tree URI so its grant can be released. */
    suspend fun stopWatching(): String? =
        mutex.withLock {
            val old = store.treeUri()
            store.setTreeUri(null)
            store.setIndex(emptyMap())
            backupWritable = false
            _state.value = FolderSyncState()
            old
        }

    /** Restores, re-links, imports and mirrors. Null when no readable folder is set. */
    suspend fun scan(): ScanSummary? =
        mutex.withLock {
            val folder = store.treeUri()?.let(openFolder)
            if (folder == null || !folder.isAccessible()) {
                refreshAccess()
                return@withLock null
            }
            _state.update { it.copy(folderName = folder.displayName, access = FolderAccess.OK, scanning = true) }
            try {
                val summary = scanLocked(folder)
                _state.update { it.copy(scanning = false, lastScan = summary) }
                _scanFinished.tryEmit(summary)
                summary
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(scanning = false) }
                refreshAccess()
                null
            }
        }

    /** Call with every (debounced) DB change: tracks deletions and keeps the folder's backup and PDFs current. */
    suspend fun onTicketsChanged(tickets: List<Ticket>) {
        mutex.withLock {
            val current = FolderSyncPlanner.knownOf(tickets)
            val tombstones = FolderSyncPlanner.updateTombstones(store.known(), current, store.tombstones())
            store.setKnown(current)
            store.setTombstones(tombstones)
            if (!backupWritable) return
            val folder = store.treeUri()?.let(openFolder)?.takeIf { it.isAccessible() } ?: return
            runCatching {
                mirror(folder, tickets, store.index())
                writeBackup(folder, tickets)
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    private suspend fun scanLocked(folder: TicketFolder): ScanSummary {
        var failed = 0
        val entries = folder.listPdfs()
        val index = FolderSyncPlanner.prune(store.index(), entries).toMutableMap()
        for (entry in FolderSyncPlanner.entriesNeedingHash(entries, index)) {
            try {
                index[entry.documentId] = IndexedEntry(entry.size, entry.lastModified, folder.sha256(entry.documentId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                index.remove(entry.documentId)
                failed++
            }
        }
        store.setIndex(index)

        val rawBackup = folder.readBackup()
        val backup = rawBackup?.let(BackupCodec::decode)
        backup?.let { store.setTombstones(store.tombstones() + it.tombstones) }

        val db = repository.observeTickets().first()
        val plan = FolderSyncPlanner.plan(entries, index, db, backup, store.tombstones(), pendingShas)

        var restored = 0
        for (item in plan.restore) {
            val ok = runStep { restore(folder, item) }
            if (ok) restored++ else failed++
        }
        for (item in plan.relink) {
            if (!runStep { relink(folder, item) }) failed++
        }
        if (plan.import.isNotEmpty()) {
            pendingShas += plan.import.map { index.getValue(it.documentId).sha256 }
            enqueueImports(plan.import.map { ImportEnqueueRequest(folder.uriString(it.documentId), it.name) })
        }

        val after = repository.observeTickets().first()
        val mirrored = mirror(folder, after, index)
        // A backup that exists but can't be read (corrupt, or from a newer app) is never overwritten.
        backupWritable = rawBackup == null || backup != null
        if (backupWritable) writeBackup(folder, after)

        return ScanSummary(clock.instant(), restored, plan.import.size, mirrored, failed)
    }

    private suspend fun restore(folder: TicketFolder, item: RestoreItem) {
        val ticket = item.entry.ticket
        val withPdf =
            if (item.documentId != null) {
                ticket.copy(pdfFileName = storePdf(folder, item.documentId, ticket.id))
            } else {
                ticket
            }
        try {
            repository.upsert(withPdf, rawText = item.entry.rawText)
        } catch (e: Exception) {
            withPdf.pdfFileName?.let { files.delete(it) }
            throw e
        }
    }

    private suspend fun relink(folder: TicketFolder, item: RelinkItem) {
        val name = storePdf(folder, item.documentId, item.ticket.id)
        try {
            repository.upsert(item.ticket.copy(pdfFileName = name))
        } catch (e: Exception) {
            files.delete(name)
            throw e
        }
    }

    /** Copies a folder PDF into app storage for [ticketId] and returns the stored file name. */
    private suspend fun storePdf(folder: TicketFolder, documentId: String, ticketId: String): String {
        val staged = stager.importFromUri(folder.uriString(documentId))
        return try {
            files.moveStagedToTicket(staged.file, ticketId, staged.sha256)
        } catch (e: Exception) {
            staged.file.delete()
            throw e
        }
    }

    /** Copies PDFs of tickets that aren't in the folder yet; returns how many were copied. */
    private suspend fun mirror(folder: TicketFolder, tickets: List<Ticket>, index: Map<String, IndexedEntry>): Int {
        val folderShas = index.values.map { it.sha256 }.toSet()
        val todo = tickets.filter { it.pdfFileName != null && it.pdfSha256 != null && it.pdfSha256 !in folderShas }
        if (todo.isEmpty()) return 0
        val entries = folder.listPdfs()
        val taken = entries.map { it.name }.toMutableSet()
        val updated = index.toMutableMap()
        var copied = 0
        for (ticket in todo) {
            val source = ticketPdf(ticket.pdfFileName!!)
            if (!source.isFile) continue
            val name = FolderSyncPlanner.mirrorName(ticket, taken)
            val ok =
                runStep {
                    val created = folder.createPdf(name, source)
                    updated[created.documentId] = IndexedEntry(created.size, created.lastModified, ticket.pdfSha256!!)
                }
            if (ok) {
                taken += name
                copied++
            }
        }
        store.setIndex(updated)
        return copied
    }

    private suspend fun writeBackup(folder: TicketFolder, tickets: List<Ticket>) {
        val entries = tickets.map { BackupEntry(it, repository.getRawText(it.id)) }
        folder.writeBackup(BackupCodec.encode(entries, store.tombstones()))
    }

    private inline fun runStep(block: () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
}
