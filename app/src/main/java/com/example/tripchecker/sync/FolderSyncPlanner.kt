package com.example.tripchecker.sync

import com.example.tripchecker.domain.model.Ticket
import java.time.LocalDate
import java.time.ZoneId

/** A backup ticket to put back into the DB, with the folder PDF that holds its file (if any). */
data class RestoreItem(
    val entry: BackupEntry,
    val documentId: String?,
)

/** A DB ticket that has lost its PDF file, and the folder PDF with the same hash. */
data class RelinkItem(
    val ticket: Ticket,
    val documentId: String,
)

/** What one scan should do. */
data class SyncPlan(
    val restore: List<RestoreItem>,
    val relink: List<RelinkItem>,
    val import: List<FolderEntry>,
    val mirror: List<Ticket>,
)

/** Pure decisions for the watched-folder sync; performs no I/O. */
object FolderSyncPlanner {
    private val IST: ZoneId = ZoneId.of("Asia/Kolkata")
    private val UNSAFE_NAME_CHARS = Regex("""[\\/:*?"<>|]""")

    /** Entries whose cached hash is missing or stale (size or modification time changed). */
    fun entriesNeedingHash(entries: List<FolderEntry>, index: Map<String, IndexedEntry>): List<FolderEntry> =
        entries.filter { entry ->
            val cached = index[entry.documentId]
            cached == null || cached.size != entry.size || cached.lastModified != entry.lastModified
        }

    /**
     * Plans a scan. [index] should hold a hash for every entry in [entries] (unhashable entries are skipped).
     * [pendingShas] are folder PDFs already queued for import in this process, so a quick second scan doesn't
     * queue them twice.
     */
    fun plan(
        entries: List<FolderEntry>,
        index: Map<String, IndexedEntry>,
        dbTickets: List<Ticket>,
        backup: BackupContent?,
        tombstones: Tombstones,
        pendingShas: Set<String> = emptySet(),
    ): SyncPlan {
        val shaByDocId = entries.mapNotNull { e -> index[e.documentId]?.let { e.documentId to it.sha256 } }.toMap()
        val docIdBySha = shaByDocId.entries.associate { (docId, sha) -> sha to docId }
        val dbIds = dbTickets.map { it.id }.toSet()
        val dbPnrs = dbTickets.mapNotNull { it.pnr }.toSet()
        val dbShas = dbTickets.mapNotNull { it.pdfSha256 }.toSet()
        val dead = tombstones + (backup?.tombstones ?: Tombstones())

        val restore =
            backup?.entries.orEmpty()
                .filter { (ticket, _) ->
                    ticket.id !in dbIds &&
                        ticket.id !in dead.ids &&
                        (ticket.pnr == null || ticket.pnr !in dbPnrs) &&
                        (ticket.pdfSha256 == null || (ticket.pdfSha256 !in dbShas && ticket.pdfSha256 !in dead.shas))
                }
                .map { RestoreItem(it, it.ticket.pdfSha256?.let(docIdBySha::get)) }
        val restoredShas = restore.mapNotNull { it.entry.ticket.pdfSha256 }.toSet()

        val relink =
            dbTickets
                .filter { it.pdfFileName == null && it.pdfSha256 != null }
                .mapNotNull { t -> docIdBySha[t.pdfSha256]?.let { RelinkItem(t, it) } }

        val import =
            entries
                .filter { entry ->
                    val sha = shaByDocId[entry.documentId] ?: return@filter false
                    sha !in dbShas && sha !in dead.shas && sha !in restoredShas && sha !in pendingShas
                }
                .sortedBy { it.name }
                .distinctBy { shaByDocId.getValue(it.documentId) }

        val mirror = dbTickets.filter { it.pdfFileName != null && it.pdfSha256 != null && it.pdfSha256 !in docIdBySha }

        return SyncPlan(restore = restore, relink = relink, import = import, mirror = mirror)
    }

    /**
     * Ticket ids and PDF hashes that left the DB since the last check (deleted, or a PDF replaced by a newer one)
     * join the tombstones; anything back in the DB (e.g. the same PDF shared in again) leaves them.
     */
    fun updateTombstones(previousKnown: Tombstones, current: Tombstones, tombstones: Tombstones): Tombstones =
        Tombstones(
            ids = (tombstones.ids + (previousKnown.ids - current.ids)) - current.ids,
            shas = (tombstones.shas + (previousKnown.shas - current.shas)) - current.shas,
        )

    /** The ids and PDF hashes of [tickets], for [updateTombstones]. */
    fun knownOf(tickets: List<Ticket>): Tombstones =
        Tombstones(ids = tickets.map { it.id }.toSet(), shas = tickets.mapNotNull { it.pdfSha256 }.toSet())

    /** Keeps only index rows for documents still in the folder. */
    fun prune(index: Map<String, IndexedEntry>, entries: List<FolderEntry>): Map<String, IndexedEntry> {
        val ids = entries.map { it.documentId }.toSet()
        return index.filterKeys { it in ids }
    }

    /** File name for a PDF copied into the folder: "PNR_4512345678_2026-12-01.pdf", else the original name. */
    fun mirrorName(ticket: Ticket, taken: Set<String>): String {
        val date: LocalDate? = ticket.startDate ?: ticket.departureAt?.atZone(IST)?.toLocalDate()
        val base =
            when {
                !ticket.pnr.isNullOrBlank() -> listOfNotNull("PNR_${ticket.pnr}", date?.toString()).joinToString("_")
                !ticket.originalFileName.isNullOrBlank() ->
                    ticket.originalFileName.removeSuffix(".pdf").removeSuffix(".PDF")
                else -> "ticket_${ticket.id.take(8)}"
            }.replace(UNSAFE_NAME_CHARS, "_")
        var name = "$base.pdf"
        var n = 2
        while (taken.any { it.equals(name, ignoreCase = true) }) {
            name = "$base ($n).pdf"
            n++
        }
        return name
    }
}
