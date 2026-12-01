package com.example.tripchecker.di

import android.content.Context
import androidx.room.Room
import com.example.tripchecker.data.db.AppDatabase
import com.example.tripchecker.data.file.TicketFileStore
import com.example.tripchecker.data.repo.OfflineTicketRepository
import com.example.tripchecker.data.repo.TicketRepository
import com.example.tripchecker.domain.ObserveJourneysUseCase
import com.example.tripchecker.extraction.CompositeTextExtractor
import com.example.tripchecker.extraction.OcrTextExtractor
import com.example.tripchecker.extraction.PdfBoxTextExtractor
import com.example.tripchecker.extraction.parser.IrctcErsParser
import com.example.tripchecker.importer.ImportManager
import com.example.tripchecker.importer.TicketImporter
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import com.example.tripchecker.importer.ImportEnqueueRequest
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import android.util.Log
import android.content.Intent
import com.example.tripchecker.data.folder.PrefsFolderSyncStore
import com.example.tripchecker.data.folder.SafTicketFolder
import com.example.tripchecker.sync.FolderSync
import kotlinx.coroutines.FlowPreview
import androidx.core.net.toUri
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.time.Clock

/** Manual dependency container for the app. */
class AppContainer(
    appContext: Context,
) {
    private val context = appContext.applicationContext

    val clock: Clock = Clock.systemDefaultZone()

    val ticketParser: IrctcErsParser = IrctcErsParser()

    private val database: AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "tripchecker.db").build()

    val ticketFileStore: TicketFileStore = TicketFileStore(context)

    val ticketRepository: TicketRepository =
        OfflineTicketRepository(
            dao = database.ticketDao(),
            fileStore = ticketFileStore,
            clock = clock,
        )

    val observeJourneysUseCase: ObserveJourneysUseCase =
        ObserveJourneysUseCase(ticketRepository, clock)

    private val textExtractor by lazy {
        CompositeTextExtractor(PdfBoxTextExtractor(), OcrTextExtractor())
    }

    val ticketImporter: TicketImporter by lazy {
        TicketImporter(
            repository = ticketRepository,
            fileStore = ticketFileStore,
            extractor = textExtractor,
            parsers = listOf(ticketParser),
            clock = clock,
        )
    }

    private val _openImportEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val openImportEvents: SharedFlow<Unit> = _openImportEvents.asSharedFlow()

    val appScope: CoroutineScope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.Default +
                CoroutineExceptionHandler { _, throwable ->
                    Log.e("TripChecker", "Unhandled coroutine error", throwable)
                },
        )

    val importManager: ImportManager by lazy {
        ImportManager(
            fileStore = ticketFileStore,
            importer = ticketImporter,
            scope = appScope,
        )
    }

    val folderSync: FolderSync by lazy {
        FolderSync(
            store = PrefsFolderSyncStore(context),
            openFolder = { SafTicketFolder(context, it.toUri()) },
            repository = ticketRepository,
            stager = ticketFileStore,
            files = ticketFileStore,
            ticketPdf = ticketFileStore::fileFor,
            enqueueImports = { importManager.enqueue(it) },
            clock = clock,
        )
    }

    /** Checks the watched folder once, then keeps its backup in step with every DB change. Call off the main thread. */
    @OptIn(FlowPreview::class)
    suspend fun startFolderSync() {
        lastFolderScanAt = clock.millis()
        folderSync.scan()
        ticketRepository.observeTickets()
            .debounce(FOLDER_BACKUP_DEBOUNCE_MS)
            .collect { folderSync.onTicketsChanged(it) }
    }

    /** Starts at process start so the first onStart leaves the scan to [startFolderSync], which runs after cleanup. */
    @Volatile
    private var lastFolderScanAt = clock.millis()

    /** Scans the watched folder when the app comes to the foreground, at most once per [FOLDER_SCAN_THROTTLE_MS]. */
    fun onAppForeground() {
        val now = clock.millis()
        if (now - lastFolderScanAt < FOLDER_SCAN_THROTTLE_MS) return
        lastFolderScanAt = now
        appScope.launch(Dispatchers.IO) { folderSync.scan() }
    }

    /** Keeps read/write access to a folder picked with `OpenDocumentTree` across restarts. */
    fun takeFolderAccess(treeUri: String) {
        context.contentResolver.takePersistableUriPermission(
            treeUri.toUri(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }

    /** Releases a folder grant that is no longer watched. */
    fun releaseFolderAccess(treeUri: String) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                treeUri.toUri(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    val viewModelFactory: ViewModelProvider.Factory = createViewModelFactory(this)

    private companion object {
        const val FOLDER_BACKUP_DEBOUNCE_MS = 2_000L
        const val FOLDER_SCAN_THROTTLE_MS = 60_000L
    }

    fun enqueueImports(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val capped = uris.take(50)
        importManager.enqueue(
            capped.map { uri ->
                ImportEnqueueRequest(
                    uriString = uri.toString(),
                    displayName = uri.lastPathSegment ?: "ticket.pdf",
                )
            },
        )
        _openImportEvents.tryEmit(Unit)
    }
}
