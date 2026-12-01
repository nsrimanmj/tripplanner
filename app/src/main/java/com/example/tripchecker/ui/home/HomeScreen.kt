package com.example.tripchecker.ui.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.tripchecker.R
import com.example.tripchecker.data.file.TicketFileStore
import com.example.tripchecker.ui.common.PdfOpenFeedback
import com.example.tripchecker.ui.common.rememberBoostedLazyListState
import com.example.tripchecker.ui.common.TicketActions
import android.content.res.Resources
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalResources
import com.example.tripchecker.ui.folder.rememberFolderPicker
import com.example.tripchecker.ui.home.components.FolderAccessLostRow
import com.example.tripchecker.ui.home.components.AddTicketFab
import com.example.tripchecker.ui.home.components.AddTicketMenu
import com.example.tripchecker.ui.home.components.HomeEmptyState
import com.example.tripchecker.ui.home.components.HomeTopBar
import com.example.tripchecker.ui.theme.Dimens
import kotlinx.coroutines.launch

/** Stateful Home screen: collects [HomeViewModel] state and wires PDF open/share plumbing. */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    fileStore: TicketFileStore,
    onOpenTrip: (String) -> Unit,
    onEditTicket: (String) -> Unit,
    onPdfsSelected: (List<Uri>) -> Unit,
    onAddManual: () -> Unit,
    onLinkReturn: (String) -> Unit = {},
    onOpenFolder: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            snackbar.showSnackbar(folderMessage(resources, event))
        }
    }
    val pdfMessages =
        PdfOpenFeedback.Messages(
            noPdfApp = stringResource(R.string.no_pdf_app),
            sharePdf = stringResource(R.string.share_pdf),
            pdfMissing = stringResource(R.string.pdf_missing),
        )
    HomeContent(
        state = state,
        snackbarHostState = snackbar,
        onOpenTrip = onOpenTrip,
        onEditTicket = onEditTicket,
        onPdfsSelected = onPdfsSelected,
        onAddManual = onAddManual,
        onGoToTicket = {
            PdfOpenFeedback.openByFileName(
                scope = scope,
                snackbar = snackbar,
                context = context,
                fileStore = fileStore,
                pdfFileName = state.nextJourney?.pdfFileName,
                messages = pdfMessages,
            )
        },
        onShareTicket = {
            if (!TicketActions.sharePdfByFileName(context, fileStore, state.nextJourney?.pdfFileName)) {
                scope.launch { snackbar.showSnackbar(pdfMessages.pdfMissing) }
            }
        },
        onLinkReturn = onLinkReturn,
        onOpenFolder = onOpenFolder,
        onRefresh = viewModel::refresh,
        onFolderPicked = { viewModel.onFolderPicked(it.toString()) },
    )
}

private fun folderMessage(resources: Resources, event: HomeFolderEvent): String =
    when (event) {
        HomeFolderEvent.NothingNew -> resources.getString(R.string.folder_nothing_new)
        is HomeFolderEvent.Scanned -> {
            val s = event.summary
            if (s.restored > 0) {
                resources.getQuantityString(R.plurals.folder_restored, s.restored, s.restored)
            } else {
                resources.getQuantityString(R.plurals.folder_queued, s.queued, s.queued)
            }
        }
    }

/** Stateless Home content: large app bar, journey list or empty state, and the Add-ticket FAB menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeContent(
    state: HomeUiState,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onOpenTrip: (String) -> Unit,
    onEditTicket: (String) -> Unit,
    onPdfsSelected: (List<Uri>) -> Unit,
    onAddManual: () -> Unit,
    onGoToTicket: () -> Unit = {},
    onShareTicket: () -> Unit = {},
    onLinkReturn: (String) -> Unit = {},
    onOpenFolder: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onFolderPicked: (Uri) -> Unit = {},
) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val pickFolder = rememberFolderPicker(onFolderPicked)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = rememberBoostedLazyListState()
    val pdfLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) onPdfsSelected(uris)
        }
    val launchPicker = { pdfLauncher.launch(arrayOf("application/pdf")) }
    val actions =
        HomeActions(
            onOpenTrip = onOpenTrip,
            onEditTicket = onEditTicket,
            onGoToTicket = onGoToTicket,
            onShareTicket = onShareTicket,
            onLinkReturn = onLinkReturn,
        )
    val showFab = !state.isEmpty
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.surface,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = { HomeTopBar(scrollBehavior, onOpenFolder = onOpenFolder) },
            floatingActionButton = {
                if (showFab && !menuOpen) {
                    AddTicketFab(
                        expanded = !(listState.canScrollBackward && listState.isScrollInProgress),
                        onClick = { menuOpen = true },
                    )
                }
            },
        ) { padding ->
            if (state.isEmpty) {
                HomeEmptyState(
                    onImport = launchPicker,
                    onAddManually = onAddManual,
                    onRestoreFromFolder = pickFolder,
                    modifier = Modifier.padding(padding),
                )
            } else {
                val list: @Composable () -> Unit = {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = Dimens.screenGutter, end = Dimens.screenGutter, bottom = 96.dp),
                    ) {
                        if (state.folder.accessLost) {
                            item(key = "folder-lost", contentType = "folder-lost") {
                                FolderAccessLostRow(onClick = pickFolder, modifier = Modifier.padding(top = 12.dp))
                            }
                        }
                        homeSections(state, actions)
                    }
                }
                if (state.folder.watching) {
                    PullToRefreshBox(
                        isRefreshing = state.folder.refreshing,
                        onRefresh = onRefresh,
                        modifier = Modifier.fillMaxSize().padding(padding),
                    ) { list() }
                } else {
                    Box(Modifier.fillMaxSize().padding(padding)) { list() }
                }
            }
        }
        AddTicketMenu(
            visible = menuOpen && showFab,
            onDismiss = { menuOpen = false },
            onImportPdfs = {
                menuOpen = false
                launchPicker()
            },
            onAddManually = {
                menuOpen = false
                onAddManual()
            },
        )
    }
}
