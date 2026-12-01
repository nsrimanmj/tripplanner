package com.example.tripchecker.ui.folder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.tripchecker.sync.FolderSync
import com.example.tripchecker.sync.FolderSyncState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Drives the Tickets folder screen; folder grants are taken and released through the two callbacks. */
class TicketsFolderViewModel(
    private val folderSync: FolderSync,
    private val takeAccess: (String) -> Unit,
    private val releaseAccess: (String) -> Unit,
) : ViewModel() {
    val uiState: StateFlow<FolderSyncState> =
        folderSync.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), folderSync.state.value)

    init {
        viewModelScope.launch(Dispatchers.IO) { folderSync.refreshAccess() }
    }

    /** Watches [treeUri] instead of the current folder and scans it. */
    fun onFolderPicked(treeUri: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { takeAccess(treeUri) }
            val old = folderSync.stopWatching()
            if (old != null && old != treeUri) releaseAccess(old)
            folderSync.chooseFolder(treeUri)
        }
    }

    fun scanNow() {
        viewModelScope.launch(Dispatchers.IO) { folderSync.scan() }
    }

    fun stopWatching() {
        viewModelScope.launch(Dispatchers.IO) { folderSync.stopWatching()?.let(releaseAccess) }
    }
}
