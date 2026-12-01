package com.example.tripchecker.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.tripchecker.data.repo.TicketRepository
import com.example.tripchecker.domain.grouping.TripGrouper
import com.example.tripchecker.domain.journeyNowTicker
import com.example.tripchecker.sync.FolderAccess
import com.example.tripchecker.sync.FolderSync
import com.example.tripchecker.sync.ScanSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock

/** One-off Home message about a folder scan. */
sealed interface HomeFolderEvent {
    /** A scan restored or queued tickets. */
    data class Scanned(val summary: ScanSummary) : HomeFolderEvent

    /** A pull-to-refresh found nothing new. */
    data object NothingNew : HomeFolderEvent
}

/**
 * Drives the home screen: groups tickets and maps them to [HomeUiState], re-evaluating "now" every minute,
 * and runs watched-folder scans for pull-to-refresh and the empty-state restore.
 */
class HomeViewModel(
    private val repository: TicketRepository,
    private val clock: Clock,
    private val folderSync: FolderSync,
    private val takeFolderAccess: (String) -> Unit,
) : ViewModel() {
    private val ticker = journeyNowTicker(clock)
    private val _events = Channel<HomeFolderEvent>(Channel.BUFFERED)
    val events: Flow<HomeFolderEvent> = _events.receiveAsFlow()

    val uiState: StateFlow<HomeUiState> =
        combine(repository.observeTickets(), ticker, folderSync.state) { tickets, now, folder ->
            val groups = TripGrouper.group(tickets, now)
            HomeUiMapper.map(groups, tickets, now).copy(
                folder =
                    HomeFolderUi(
                        watching = folder.access == FolderAccess.OK,
                        accessLost = folder.access == FolderAccess.LOST,
                        refreshing = folder.scanning,
                    ),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        viewModelScope.launch {
            folderSync.scanFinished.collect { summary ->
                if (summary.restored > 0 || summary.queued > 0) _events.send(HomeFolderEvent.Scanned(summary))
            }
        }
        viewModelScope.launch(Dispatchers.IO) { folderSync.refreshAccess() }
    }

    /** Pull-to-refresh: re-checks the watched folder. */
    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val summary = folderSync.scan()
            if (summary != null && summary.restored == 0 && summary.queued == 0) _events.send(HomeFolderEvent.NothingNew)
        }
    }

    /** A folder picked from the empty state or the access-lost row: watch it and restore from it. */
    fun onFolderPicked(treeUri: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { takeFolderAccess(treeUri) }
            folderSync.chooseFolder(treeUri)
        }
    }
}
