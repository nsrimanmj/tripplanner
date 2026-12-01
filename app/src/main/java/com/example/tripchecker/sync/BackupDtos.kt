package com.example.tripchecker.sync

import kotlinx.serialization.Serializable

/** Root of `tripchecker-backup.json`: every ticket plus the ids and PDF hashes of tickets the owner deleted. */
@Serializable
data class BackupFile(
    val version: Int,
    val tickets: List<BackupTicket>,
    val deletedShas: List<String> = emptyList(),
    val deletedIds: List<String> = emptyList(),
)

/** Serialized ticket; times are ISO-8601 strings so the file stays readable and zone-free. */
@Serializable
data class BackupTicket(
    val id: String,
    val pnr: String? = null,
    val trainNumber: String? = null,
    val trainName: String? = null,
    val from: BackupStation? = null,
    val boarding: BackupStation? = null,
    val to: BackupStation? = null,
    val startDate: String? = null,
    val departureAt: String? = null,
    val arrivalAt: String? = null,
    val travelClass: String? = null,
    val classLabel: String? = null,
    val quota: String? = null,
    val quotaLabel: String? = null,
    val distanceKm: Int? = null,
    val bookedAt: String? = null,
    val transactionId: String? = null,
    val totalFarePaise: Long? = null,
    val passengers: List<BackupPassenger> = emptyList(),
    val pdfSha256: String? = null,
    val originalFileName: String? = null,
    val extractionMethod: String,
    val needsReview: Boolean = false,
    val linkGroupId: String? = null,
    val autoPairDisabled: Boolean = false,
    val isCancelled: Boolean = false,
    val notes: String? = null,
    val createdAt: String,
    val updatedAt: String,
    val rawText: String? = null,
)

/** Serialized station. */
@Serializable
data class BackupStation(
    val code: String,
    val name: String? = null,
)

/** Serialized passenger. */
@Serializable
data class BackupPassenger(
    val id: String,
    val serial: Int,
    val name: String,
    val age: Int? = null,
    val gender: String? = null,
    val bookingStatusRaw: String? = null,
    val currentStatusRaw: String? = null,
    val current: BackupBerthStatus? = null,
)

/** Serialized berth status. */
@Serializable
data class BackupBerthStatus(
    val code: String,
    val coach: String? = null,
    val berthNumber: Int? = null,
    val berthType: String? = null,
    val waitlistNumber: Int? = null,
)
