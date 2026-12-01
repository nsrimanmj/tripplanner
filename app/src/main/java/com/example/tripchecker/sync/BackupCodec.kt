package com.example.tripchecker.sync

import com.example.tripchecker.domain.model.BerthStatus
import com.example.tripchecker.domain.model.ExtractionMethod
import com.example.tripchecker.domain.model.Passenger
import com.example.tripchecker.domain.model.Station
import com.example.tripchecker.domain.model.Ticket
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate

/** A ticket restored from the backup, with the raw extracted text kept for later re-parsing. */
data class BackupEntry(
    val ticket: Ticket,
    val rawText: String?,
)

/** Decoded backup contents. */
data class BackupContent(
    val entries: List<BackupEntry>,
    val tombstones: Tombstones,
)

/** Tickets the owner deleted: their ids (never restored) and PDF hashes (never re-imported from the folder). */
data class Tombstones(
    val ids: Set<String> = emptySet(),
    val shas: Set<String> = emptySet(),
) {
    operator fun plus(other: Tombstones) = Tombstones(ids + other.ids, shas + other.shas)
}

/** Converts tickets to and from the `tripchecker-backup.json` format. */
object BackupCodec {
    const val VERSION = 1
    const val FILE_NAME = "tripchecker-backup.json"

    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = false
        }

    fun encode(entries: List<BackupEntry>, tombstones: Tombstones): String =
        json.encodeToString(
            BackupFile.serializer(),
            BackupFile(
                version = VERSION,
                tickets = entries.sortedWith(compareBy({ it.ticket.createdAt }, { it.ticket.id })).map { it.ticket.toBackup(it.rawText) },
                deletedShas = tombstones.shas.sorted(),
                deletedIds = tombstones.ids.sorted(),
            ),
        )

    /** Null when [text] is not a backup this version understands; a corrupt backup must never crash or half-restore. */
    fun decode(text: String): BackupContent? =
        runCatching {
            val file = json.decodeFromString(BackupFile.serializer(), text)
            if (file.version > VERSION) return null
            BackupContent(
                entries = file.tickets.map { BackupEntry(it.toDomain(), it.rawText) },
                tombstones = Tombstones(ids = file.deletedIds.toSet(), shas = file.deletedShas.toSet()),
            )
        }.getOrNull()

    private fun Ticket.toBackup(rawText: String?) =
        BackupTicket(
            id = id,
            pnr = pnr,
            trainNumber = trainNumber,
            trainName = trainName,
            from = from?.toBackup(),
            boarding = boarding?.toBackup(),
            to = to?.toBackup(),
            startDate = startDate?.toString(),
            departureAt = departureAt?.toString(),
            arrivalAt = arrivalAt?.toString(),
            travelClass = travelClass,
            classLabel = classLabel,
            quota = quota,
            quotaLabel = quotaLabel,
            distanceKm = distanceKm,
            bookedAt = bookedAt?.toString(),
            transactionId = transactionId,
            totalFarePaise = totalFarePaise,
            passengers = passengers.map { it.toBackup() },
            pdfSha256 = pdfSha256,
            originalFileName = originalFileName,
            extractionMethod = extractionMethod.name,
            needsReview = needsReview,
            linkGroupId = linkGroupId,
            autoPairDisabled = autoPairDisabled,
            isCancelled = isCancelled,
            notes = notes,
            createdAt = createdAt.toString(),
            updatedAt = updatedAt.toString(),
            rawText = rawText,
        )

    private fun BackupTicket.toDomain() =
        Ticket(
            id = id,
            pnr = pnr,
            trainNumber = trainNumber,
            trainName = trainName,
            from = from?.toDomain(),
            boarding = boarding?.toDomain(),
            to = to?.toDomain(),
            startDate = startDate?.let(LocalDate::parse),
            departureAt = departureAt?.let(Instant::parse),
            arrivalAt = arrivalAt?.let(Instant::parse),
            travelClass = travelClass,
            classLabel = classLabel,
            quota = quota,
            quotaLabel = quotaLabel,
            distanceKm = distanceKm,
            bookedAt = bookedAt?.let(Instant::parse),
            transactionId = transactionId,
            totalFarePaise = totalFarePaise,
            passengers = passengers.map { it.toDomain() },
            pdfFileName = null,
            pdfSha256 = pdfSha256,
            originalFileName = originalFileName,
            extractionMethod =
                runCatching { ExtractionMethod.valueOf(extractionMethod) }.getOrDefault(ExtractionMethod.OCR),
            needsReview = needsReview,
            linkGroupId = linkGroupId,
            autoPairDisabled = autoPairDisabled,
            isCancelled = isCancelled,
            notes = notes,
            createdAt = Instant.parse(createdAt),
            updatedAt = Instant.parse(updatedAt),
        )

    private fun Station.toBackup() = BackupStation(code, name)

    private fun BackupStation.toDomain() = Station(code, name)

    private fun Passenger.toBackup() =
        BackupPassenger(
            id = id,
            serial = serial,
            name = name,
            age = age,
            gender = gender,
            bookingStatusRaw = bookingStatusRaw,
            currentStatusRaw = currentStatusRaw,
            current = current?.let { BackupBerthStatus(it.code, it.coach, it.berthNumber, it.berthType, it.waitlistNumber) },
        )

    private fun BackupPassenger.toDomain() =
        Passenger(
            id = id,
            serial = serial,
            name = name,
            age = age,
            gender = gender,
            bookingStatusRaw = bookingStatusRaw,
            currentStatusRaw = currentStatusRaw,
            current = current?.let { BerthStatus(it.code, it.coach, it.berthNumber, it.berthType, it.waitlistNumber) },
        )
}
