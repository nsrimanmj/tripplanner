package com.example.tripchecker.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class FolderSyncPlannerTest {
    private fun entry(name: String, size: Long = 100, mtime: Long = 1) = FolderEntry("doc:$name", name, size, mtime)

    private fun indexOf(vararg pairs: Pair<FolderEntry, String>) =
        pairs.associate { (e, sha) -> e.documentId to IndexedEntry(e.size, e.lastModified, sha) }

    private fun backup(vararg tickets: com.example.tripchecker.domain.model.Ticket, tombstones: Tombstones = Tombstones()) =
        BackupContent(tickets.map { BackupEntry(it, null) }, tombstones)

    @Test
    fun `only new or changed entries need hashing`() {
        val same = entry("a.pdf")
        val resized = entry("b.pdf", size = 200)
        val touched = entry("c.pdf", mtime = 9)
        val fresh = entry("d.pdf")
        val index = indexOf(same to "s1", entry("b.pdf") to "s2", entry("c.pdf") to "s3")
        assertEquals(listOf(resized, touched, fresh), FolderSyncPlanner.entriesNeedingHash(listOf(same, resized, touched, fresh), index))
    }

    @Test
    fun `new pdf is imported and known or tombstoned or pending ones are not`() {
        val new = entry("new.pdf")
        val known = entry("known.pdf")
        val dead = entry("dead.pdf")
        val pending = entry("pending.pdf")
        val plan =
            FolderSyncPlanner.plan(
                entries = listOf(new, known, dead, pending),
                index = indexOf(new to "s-new", known to "sha-k", dead to "s-dead", pending to "s-pend"),
                dbTickets = listOf(syncTicket("k")),
                backup = null,
                tombstones = Tombstones(shas = setOf("s-dead")),
                pendingShas = setOf("s-pend"),
            )
        assertEquals(listOf(new), plan.import)
        assertTrue(plan.restore.isEmpty())
    }

    @Test
    fun `two copies of the same pdf are imported once`() {
        val a = entry("a.pdf")
        val copy = entry("a (1).pdf")
        val plan = FolderSyncPlanner.plan(listOf(a, copy), indexOf(a to "s", copy to "s"), emptyList(), null, Tombstones())
        assertEquals(1, plan.import.size)
    }

    @Test
    fun `ticket pdf missing from the folder is mirrored but manual tickets are not`() {
        val inFolder = entry("k.pdf")
        val plan =
            FolderSyncPlanner.plan(
                entries = listOf(inFolder),
                index = indexOf(inFolder to "sha-k"),
                dbTickets = listOf(syncTicket("k"), syncTicket("shared"), syncTicket("manual", sha = null)),
                backup = null,
                tombstones = Tombstones(),
            )
        assertEquals(listOf("shared"), plan.mirror.map { it.id })
    }

    @Test
    fun `empty db restores every backup ticket matching pdfs by hash`() {
        val pdf = entry("PNR_1.pdf")
        val withPdf = syncTicket("a", sha = "sha-a")
        val pdfGone = syncTicket("b", sha = "sha-b")
        val manual = syncTicket("m", pnr = null, sha = null)
        val plan =
            FolderSyncPlanner.plan(listOf(pdf), indexOf(pdf to "sha-a"), emptyList(), backup(withPdf, pdfGone, manual), Tombstones())
        assertEquals(listOf("a" to "doc:PNR_1.pdf", "b" to null, "m" to null), plan.restore.map { it.entry.ticket.id to it.documentId })
        assertTrue("restored pdf must not also be imported", plan.import.isEmpty())
    }

    @Test
    fun `tickets already in the db or deleted are not restored`() {
        val plan =
            FolderSyncPlanner.plan(
                entries = emptyList(),
                index = emptyMap(),
                dbTickets = listOf(syncTicket("same-id"), syncTicket("other", pnr = "P2")),
                backup =
                    backup(
                        syncTicket("same-id"),
                        syncTicket("new-id-same-pnr", pnr = "P2", sha = "x"),
                        syncTicket("deleted-id", sha = null),
                        syncTicket("deleted-pdf", sha = "sha-dead"),
                        syncTicket("keep"),
                        tombstones = Tombstones(ids = setOf("deleted-id")),
                    ),
                tombstones = Tombstones(shas = setOf("sha-dead")),
            )
        assertEquals(listOf("keep"), plan.restore.map { it.entry.ticket.id })
    }

    @Test
    fun `ticket without a stored pdf is relinked to the folder copy`() {
        val pdf = entry("a.pdf")
        val plan =
            FolderSyncPlanner.plan(listOf(pdf), indexOf(pdf to "sha-a"), listOf(syncTicket("a", pdf = null)), null, Tombstones())
        assertEquals(listOf("a" to "doc:a.pdf"), plan.relink.map { it.ticket.id to it.documentId })
        assertTrue(plan.import.isEmpty())
        assertTrue(plan.mirror.isEmpty())
    }

    @Test
    fun `deleted and replaced tickets become tombstones and come back to life when re-imported`() {
        val before = Tombstones(ids = setOf("a", "b"), shas = setOf("sha-a", "sha-b-old"))
        val now = Tombstones(ids = setOf("b"), shas = setOf("sha-b-new"))
        val tombs = FolderSyncPlanner.updateTombstones(before, now, Tombstones(shas = setOf("sha-b-new")))
        assertEquals(Tombstones(ids = setOf("a"), shas = setOf("sha-a", "sha-b-old")), tombs)
    }

    @Test
    fun `prune drops index rows for files no longer in the folder`() {
        val kept = entry("a.pdf")
        val index = indexOf(kept to "s1", entry("gone.pdf") to "s2")
        assertEquals(setOf("doc:a.pdf"), FolderSyncPlanner.prune(index, listOf(kept)).keys)
    }

    @Test
    fun `mirror name uses pnr and journey date and avoids clashes`() {
        val t = syncTicket("abc", pnr = "4512345678").copy(startDate = LocalDate.of(2026, 12, 1))
        assertEquals("PNR_4512345678_2026-12-01.pdf", FolderSyncPlanner.mirrorName(t, emptySet()))
        assertEquals("PNR_4512345678_2026-12-01 (2).pdf", FolderSyncPlanner.mirrorName(t, setOf("pnr_4512345678_2026-12-01.pdf")))
    }

    @Test
    fun `mirror name falls back to ist departure date then original name then id`() {
        val late = syncTicket("x", pnr = "1").copy(departureAt = Instant.parse("2026-12-01T20:00:00Z"))
        assertEquals("PNR_1_2026-12-02.pdf", FolderSyncPlanner.mirrorName(late, emptySet()))
        val named = syncTicket("x", pnr = null).copy(originalFileName = "my:ticket.pdf")
        assertEquals("my_ticket.pdf", FolderSyncPlanner.mirrorName(named, emptySet()))
        assertEquals("ticket_abcdefgh.pdf", FolderSyncPlanner.mirrorName(syncTicket("abcdefghijk", pnr = null), emptySet()))
    }

    @Test
    fun `no backup means nothing to restore`() {
        assertNull(FolderSyncPlanner.plan(emptyList(), emptyMap(), emptyList(), null, Tombstones()).restore.firstOrNull())
    }
}
