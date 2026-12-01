package com.example.tripchecker.sync

import com.example.tripchecker.data.file.StagedFile
import com.example.tripchecker.data.file.TicketFileOperations
import com.example.tripchecker.data.file.TicketUriStager
import com.example.tripchecker.data.repo.TicketRepository
import com.example.tripchecker.domain.model.ExtractionMethod
import com.example.tripchecker.domain.model.Station
import com.example.tripchecker.domain.model.Ticket
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.io.File
import java.security.MessageDigest
import java.time.Instant

internal fun shaOf(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

internal fun syncTicket(
    id: String,
    pnr: String? = "PNR$id",
    sha: String? = "sha-$id",
    pdf: String? = sha?.let { "$id.pdf" },
    linkGroupId: String? = null,
    isCancelled: Boolean = false,
    departureAt: Instant? = Instant.parse("2026-12-01T13:00:00Z"),
): Ticket =
    Ticket(
        id = id,
        pnr = pnr,
        trainNumber = "17001",
        trainName = "EXP",
        from = Station("SNSI", null),
        boarding = null,
        to = Station("BMT", null),
        startDate = null,
        departureAt = departureAt,
        arrivalAt = null,
        travelClass = "3A",
        classLabel = null,
        quota = "GN",
        quotaLabel = null,
        distanceKm = null,
        bookedAt = null,
        transactionId = null,
        totalFarePaise = null,
        passengers = emptyList(),
        pdfFileName = pdf,
        pdfSha256 = sha,
        originalFileName = null,
        extractionMethod = ExtractionMethod.TEXT_LAYER,
        needsReview = false,
        linkGroupId = linkGroupId,
        autoPairDisabled = false,
        isCancelled = isCancelled,
        notes = null,
        createdAt = Instant.parse("2026-11-01T00:00:00Z"),
        updatedAt = Instant.parse("2026-11-01T00:00:00Z"),
    )

internal class FakeStore : FolderSyncStore {
    var uri: String? = null
    var idx: Map<String, IndexedEntry> = emptyMap()
    var tomb = Tombstones()
    var knownSet = Tombstones()

    override fun treeUri() = uri

    override fun setTreeUri(uri: String?) {
        this.uri = uri
    }

    override fun index() = idx

    override fun setIndex(index: Map<String, IndexedEntry>) {
        idx = index
    }

    override fun tombstones() = tomb

    override fun setTombstones(tombstones: Tombstones) {
        tomb = tombstones
    }

    override fun known() = knownSet

    override fun setKnown(known: Tombstones) {
        knownSet = known
    }
}

/** In-memory folder; documents are keyed by id "doc:<name>". */
internal class FakeFolder(var accessible: Boolean = true) : TicketFolder {
    val files = linkedMapOf<String, ByteArray>()
    var backup: String? = null
    var hashCalls = 0
    var backupWrites = 0

    override val displayName = "IRCTC"

    override fun isAccessible() = accessible

    fun put(name: String, bytes: ByteArray) {
        files[name] = bytes
    }

    override suspend fun listPdfs() =
        files.map { (name, bytes) -> FolderEntry("doc:$name", name, bytes.size.toLong(), bytes.contentHashCode().toLong()) }

    override suspend fun sha256(documentId: String): String {
        hashCalls++
        return shaOf(files.getValue(documentId.removePrefix("doc:")))
    }

    override fun uriString(documentId: String) = "content://folder/$documentId"

    override suspend fun readBackup() = backup

    override suspend fun writeBackup(json: String) {
        backup = json
        backupWrites++
    }

    override suspend fun createPdf(name: String, source: File): FolderEntry {
        val bytes = source.readBytes()
        files[name] = bytes
        return FolderEntry("doc:$name", name, bytes.size.toLong(), bytes.contentHashCode().toLong())
    }

    fun bytesFor(uriString: String) = files.getValue(uriString.removePrefix("content://folder/doc:"))
}

internal class FakeRepo(initial: List<Ticket> = emptyList()) : TicketRepository {
    val tickets = MutableStateFlow(initial.associateBy { it.id })
    val rawTexts = mutableMapOf<String, String?>()

    override fun observeTickets(): Flow<List<Ticket>> = tickets.map { it.values.toList() }

    override fun observeTicket(id: String): Flow<Ticket?> = tickets.map { it[id] }

    override suspend fun findByPnr(pnr: String) = tickets.value.values.firstOrNull { it.pnr == pnr }

    override suspend fun findBySha(sha: String) = tickets.value.values.firstOrNull { it.pdfSha256 == sha }

    override suspend fun getRawText(ticketId: String) = rawTexts[ticketId]

    override suspend fun upsert(ticket: Ticket, rawText: String?) {
        tickets.value = tickets.value + (ticket.id to ticket)
        if (rawText != null) rawTexts[ticket.id] = rawText
    }

    override suspend fun delete(id: String) {
        tickets.value = tickets.value - id
    }

    override suspend fun setCancelled(id: String, value: Boolean) = Unit

    override suspend fun link(ids: List<String>, groupId: String) = Unit

    override suspend fun unlink(ids: List<String>) = Unit

    override suspend fun resetPairing(ids: List<String>) = Unit

    override suspend fun referencedPdfFileNames() = tickets.value.values.mapNotNull { it.pdfFileName }.toSet()
}

/** Stages from [FakeFolder] URIs into a temp dir and "moves" into a tickets dir, like TicketFileStore. */
internal class FakeFiles(private val folder: FakeFolder, val dir: File) : TicketUriStager, TicketFileOperations {
    override suspend fun importFromUri(uriString: String): StagedFile {
        val bytes = folder.bytesFor(uriString)
        val f = File(dir, "staged-${System.nanoTime()}.pdf").apply { writeBytes(bytes) }
        return StagedFile(f, shaOf(bytes), uriString.substringAfterLast(':'), bytes.size.toLong())
    }

    override suspend fun moveStagedToTicket(staged: File, ticketId: String, sha256: String): String {
        val dest = File(dir, "$ticketId.pdf")
        staged.copyTo(dest, overwrite = true)
        staged.delete()
        return dest.name
    }

    override suspend fun delete(fileName: String?) {
        fileName?.let { File(dir, it).delete() }
    }
}
