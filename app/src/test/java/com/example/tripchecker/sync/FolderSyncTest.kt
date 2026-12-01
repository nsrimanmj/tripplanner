package com.example.tripchecker.sync

import com.example.tripchecker.importer.ImportEnqueueRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class FolderSyncTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val store = FakeStore()
    private val folder = FakeFolder()
    private val enqueued = mutableListOf<ImportEnqueueRequest>()

    private fun sync(repo: FakeRepo): Pair<FolderSync, FakeFiles> {
        val files = FakeFiles(folder, tmp.root)
        val sync =
            FolderSync(
                store = store,
                openFolder = { folder },
                repository = repo,
                stager = files,
                files = files,
                ticketPdf = { File(tmp.root, it) },
                enqueueImports = { enqueued += it },
                clock = Clock.fixed(Instant.parse("2026-12-01T06:00:00Z"), ZoneOffset.UTC),
            )
        return sync to files
    }

    @Test
    fun `no folder set means no scan`() =
        runTest {
            val (sync, _) = sync(FakeRepo())
            assertNull(sync.scan())
            assertEquals(FolderAccess.NOT_SET, sync.state.value.access)
        }

    @Test
    fun `lost access is reported and nothing is touched`() =
        runTest {
            store.uri = "tree"
            folder.accessible = false
            val (sync, _) = sync(FakeRepo())
            assertNull(sync.scan())
            assertEquals(FolderAccess.LOST, sync.state.value.access)
            assertNull(folder.backup)
        }

    @Test
    fun `new pdfs are queued for import without hashing them twice`() =
        runTest {
            store.uri = "tree"
            folder.put("a.pdf", "%PDF-a".toByteArray())
            val (sync, _) = sync(FakeRepo())
            assertEquals(1, sync.scan()!!.queued)
            assertEquals(listOf("content://folder/doc:a.pdf"), enqueued.map { it.uriString })
            assertEquals(0, sync.scan()!!.queued)
            assertEquals(1, folder.hashCalls)
        }

    @Test
    fun `reinstall restores every ticket with its pdf links and edits from the backup`() =
        runTest {
            val bytes = "%PDF-out".toByteArray()
            val out = syncTicket("out", sha = shaOf(bytes), linkGroupId = "g")
            val back = syncTicket("back", sha = "sha-missing", linkGroupId = "g", isCancelled = true)
            folder.put("PNR_out.pdf", bytes)
            folder.backup = BackupCodec.encode(listOf(BackupEntry(out, "raw"), BackupEntry(back, null)), Tombstones())
            val repo = FakeRepo()
            val (sync, files) = sync(repo)

            val summary = sync.chooseFolder("tree")!!

            assertEquals(2, summary.restored)
            assertEquals(0, summary.queued)
            val restored = repo.tickets.value
            assertEquals("out.pdf", restored.getValue("out").pdfFileName)
            assertTrue(File(files.dir, "out.pdf").readBytes().contentEquals(bytes))
            assertEquals("g", restored.getValue("back").linkGroupId)
            assertTrue(restored.getValue("back").isCancelled)
            assertNull(restored.getValue("back").pdfFileName)
            assertEquals("raw", repo.rawTexts["out"])
        }

    @Test
    fun `existing tickets are mirrored into an empty folder and backed up`() =
        runTest {
            store.uri = "tree"
            val pdf = File(tmp.root, "t.pdf").apply { writeBytes("%PDF-t".toByteArray()) }
            val repo = FakeRepo(listOf(syncTicket("t", pnr = "4512345678", sha = shaOf(pdf.readBytes()), pdf = "t.pdf")))
            val (sync, _) = sync(repo)

            assertEquals(1, sync.scan()!!.mirrored)

            assertTrue(folder.files.keys.single().startsWith("PNR_4512345678"))
            assertEquals(listOf("t"), BackupCodec.decode(folder.backup!!)!!.entries.map { it.ticket.id })
            assertEquals(0, sync.scan()!!.mirrored)
        }

    @Test
    fun `backup is not written before the first scan has read it`() =
        runTest {
            store.uri = "tree"
            folder.backup = BackupCodec.encode(listOf(BackupEntry(syncTicket("keep", sha = null), null)), Tombstones())
            val repo = FakeRepo()
            val (sync, _) = sync(repo)

            sync.onTicketsChanged(emptyList())

            assertEquals(0, folder.backupWrites)
            assertEquals(listOf("keep"), BackupCodec.decode(folder.backup!!)!!.entries.map { it.ticket.id })
        }

    @Test
    fun `unreadable backup is never overwritten`() =
        runTest {
            store.uri = "tree"
            folder.backup = """{"version": 99, "tickets": []}"""
            val repo = FakeRepo(listOf(syncTicket("t", sha = null)))
            val (sync, _) = sync(repo)

            assertNotNull(sync.scan())
            sync.onTicketsChanged(repo.observeTickets().first())

            assertEquals(0, folder.backupWrites)
        }

    @Test
    fun `deleted ticket is tombstoned so its pdf in the folder is not imported again`() =
        runTest {
            store.uri = "tree"
            val bytes = "%PDF-d".toByteArray()
            folder.put("d.pdf", bytes)
            val ticket = syncTicket("d", sha = shaOf(bytes), pdf = null)
            val repo = FakeRepo(listOf(ticket))
            val (sync, _) = sync(repo)
            sync.onTicketsChanged(listOf(ticket))
            sync.scan()

            repo.delete("d")
            sync.onTicketsChanged(emptyList())

            assertEquals(0, sync.scan()!!.queued)
            val written = BackupCodec.decode(folder.backup!!)!!
            assertTrue(written.entries.isEmpty())
            assertEquals(Tombstones(ids = setOf("d"), shas = setOf(shaOf(bytes))), written.tombstones)
        }

    @Test
    fun `stop watching clears the folder and leaves its files`() =
        runTest {
            store.uri = "tree"
            folder.put("a.pdf", "%PDF-a".toByteArray())
            val (sync, _) = sync(FakeRepo())
            sync.scan()

            assertEquals("tree", sync.stopWatching())

            assertNull(store.uri)
            assertFalse(folder.files.isEmpty())
            assertEquals(FolderAccess.NOT_SET, sync.state.value.access)
        }
}
