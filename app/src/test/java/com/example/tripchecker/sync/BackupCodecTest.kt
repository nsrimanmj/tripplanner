package com.example.tripchecker.sync

import com.example.tripchecker.domain.model.BerthStatus
import com.example.tripchecker.domain.model.ExtractionMethod
import com.example.tripchecker.domain.model.Passenger
import com.example.tripchecker.domain.model.Station
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class BackupCodecTest {
    @Test
    fun `round trip keeps every field except the local pdf file name`() {
        val full =
            syncTicket("a", linkGroupId = "g1", isCancelled = true).copy(
                boarding = Station("LPI", "LINGAMPALLI"),
                from = Station("SNSI", "SAINAGAR SHIRDI"),
                startDate = LocalDate.of(2026, 12, 1),
                arrivalAt = Instant.parse("2026-12-02T04:00:00Z"),
                classLabel = "THIRD AC (3A)",
                quotaLabel = "GENERAL",
                distanceKm = 712,
                bookedAt = Instant.parse("2026-11-20T09:15:30Z"),
                transactionId = "100006",
                totalFarePaise = 177_445,
                passengers =
                    listOf(
                        Passenger("p1", 1, "MADHURI", 29, "F", "CNF/B4/33/LOWER", "CNF/B4/33/LOWER", BerthStatus("CNF", "B4", 33, "LOWER")),
                        Passenger("p2", 2, "RAVI", null, null, "WL/12", "RLWL/5", BerthStatus("RLWL", waitlistNumber = 5)),
                    ),
                originalFileName = "ticket.pdf",
                extractionMethod = ExtractionMethod.OCR,
                needsReview = true,
                autoPairDisabled = true,
                notes = "window seat",
            )
        val manual = syncTicket("m", pnr = null, sha = null).copy(extractionMethod = ExtractionMethod.MANUAL)
        val tombstones = Tombstones(ids = setOf("gone"), shas = setOf("sha-gone"))

        val json = BackupCodec.encode(listOf(BackupEntry(full, "raw text"), BackupEntry(manual, null)), tombstones)
        val decoded = BackupCodec.decode(json)!!

        assertEquals(tombstones, decoded.tombstones)
        assertEquals(listOf(BackupEntry(full.copy(pdfFileName = null), "raw text"), BackupEntry(manual, null)), decoded.entries)
    }

    @Test
    fun `malformed json decodes to null`() {
        assertNull(BackupCodec.decode("{ not json"))
        assertNull(BackupCodec.decode(""))
    }

    @Test
    fun `backup from a newer app version decodes to null`() {
        assertNull(BackupCodec.decode("""{"version": 99, "tickets": []}"""))
    }

    @Test
    fun `unknown fields and unknown extraction methods are tolerated`() {
        val json =
            """
            {"version": 1, "extra": true, "tickets": [{"id": "x", "extractionMethod": "FUTURE", "future": 1,
             "createdAt": "2026-11-01T00:00:00Z", "updatedAt": "2026-11-01T00:00:00Z"}]}
            """.trimIndent()
        val ticket = BackupCodec.decode(json)!!.entries.single().ticket
        assertEquals("x", ticket.id)
        assertEquals(ExtractionMethod.OCR, ticket.extractionMethod)
    }
}
