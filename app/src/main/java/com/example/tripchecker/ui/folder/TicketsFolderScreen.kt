package com.example.tripchecker.ui.folder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.tripchecker.R
import com.example.tripchecker.ui.common.rememberBoostedScrollState
import com.example.tripchecker.sync.FolderAccess
import com.example.tripchecker.sync.FolderSyncState
import com.example.tripchecker.sync.ScanSummary
import com.example.tripchecker.ui.common.Formatters
import com.example.tripchecker.ui.theme.Dimens
import com.example.tripchecker.ui.theme.TripShapes
import com.example.tripchecker.ui.theme.TripcheckerTheme
import java.time.Instant

/** Stateful Tickets folder screen. */
@Composable
fun TicketsFolderScreen(
    viewModel: TicketsFolderViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pickFolder = rememberFolderPicker { viewModel.onFolderPicked(it.toString()) }
    TicketsFolderContent(
        state = state,
        onBack = onBack,
        onChooseFolder = pickFolder,
        onScanNow = viewModel::scanNow,
        onStopWatching = viewModel::stopWatching,
    )
}

/** Stateless Tickets folder content: what the folder is for, which one is watched, and its actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TicketsFolderContent(
    state: FolderSyncState,
    onBack: () -> Unit,
    onChooseFolder: () -> Unit,
    onScanNow: () -> Unit,
    onStopWatching: () -> Unit,
) {
    var confirmStop by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.folder_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberBoostedScrollState())
                    .padding(horizontal = Dimens.headerGutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.folder_explainer), style = MaterialTheme.typography.bodyLarge)
            FolderCard(state)
            val isSet = state.access != FolderAccess.NOT_SET
            Button(
                onClick = onChooseFolder,
                modifier = Modifier.fillMaxWidth().height(Dimens.buttonHeight),
                shape = CircleShape,
            ) {
                Text(stringResource(if (isSet) R.string.folder_change else R.string.folder_choose))
            }
            if (state.access == FolderAccess.OK) {
                FilledTonalButton(
                    onClick = onScanNow,
                    enabled = !state.scanning,
                    modifier = Modifier.fillMaxWidth().height(Dimens.buttonHeight),
                    shape = CircleShape,
                ) {
                    Text(stringResource(R.string.folder_scan_now))
                }
            }
            if (isSet) {
                TextButton(onClick = { confirmStop = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(stringResource(R.string.folder_stop))
                }
            }
            Text(
                stringResource(R.string.folder_download_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text(stringResource(R.string.folder_stop_confirm_title)) },
            text = { Text(stringResource(R.string.folder_stop_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmStop = false
                    onStopWatching()
                }) { Text(stringResource(R.string.folder_stop)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmStop = false }) { Text(stringResource(R.string.folder_cancel)) }
            },
        )
    }
}

@Composable
private fun FolderCard(state: FolderSyncState) {
    val colors = MaterialTheme.colorScheme
    val lost = state.access == FolderAccess.LOST
    Surface(
        shape = TripShapes.tileShape,
        color = if (lost) colors.errorContainer else colors.surfaceContainer,
        contentColor = if (lost) colors.onErrorContainer else colors.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(Dimens.cardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                painterResource(if (lost) R.drawable.ic_error else R.drawable.ic_description),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    state.folderName ?: stringResource(R.string.folder_not_set),
                    style = MaterialTheme.typography.titleMedium,
                )
                val detail =
                    when {
                        lost -> stringResource(R.string.folder_access_lost)
                        state.scanning -> stringResource(R.string.folder_scanning)
                        state.lastScan != null -> lastScanText(state.lastScan)
                        else -> null
                    }
                detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (lost) colors.onErrorContainer else colors.onSurfaceVariant,
                    )
                }
            }
            if (state.scanning) {
                Spacer(Modifier.width(4.dp))
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
}

@Composable
private fun lastScanText(scan: ScanSummary): String {
    val parts =
        buildList {
            add(stringResource(R.string.folder_last_scan, Formatters.formatTime(scan.at)))
            if (scan.queued > 0) add(pluralStringResource(R.plurals.folder_summary_queued, scan.queued, scan.queued))
            if (scan.restored > 0) add(pluralStringResource(R.plurals.folder_summary_restored, scan.restored, scan.restored))
            if (scan.mirrored > 0) add(pluralStringResource(R.plurals.folder_summary_mirrored, scan.mirrored, scan.mirrored))
            if (scan.failed > 0) add(pluralStringResource(R.plurals.folder_summary_failed, scan.failed, scan.failed))
        }
    return parts.joinToString(" · ")
}

private val previewScan = ScanSummary(Instant.parse("2026-12-01T05:12:00Z"), restored = 0, queued = 2, mirrored = 1, failed = 0)

@Composable
private fun FolderPreview(dark: Boolean, state: FolderSyncState) {
    TripcheckerTheme(darkTheme = dark) {
        TicketsFolderContent(state, onBack = {}, onChooseFolder = {}, onScanNow = {}, onStopWatching = {})
    }
}

@Preview(name = "Folder set light", widthDp = 390, heightDp = 760)
@Composable
private fun TicketsFolderSetPreview() =
    FolderPreview(false, FolderSyncState(folderName = "IRCTC", access = FolderAccess.OK, lastScan = previewScan))

@Preview(name = "Folder set dark", widthDp = 390, heightDp = 760)
@Composable
private fun TicketsFolderSetDarkPreview() =
    FolderPreview(true, FolderSyncState(folderName = "IRCTC", access = FolderAccess.OK, scanning = true))

@Preview(name = "Folder not set", widthDp = 390, heightDp = 760)
@Composable
private fun TicketsFolderNotSetPreview() = FolderPreview(false, FolderSyncState())

@Preview(name = "Folder lost dark", widthDp = 390, heightDp = 760)
@Composable
private fun TicketsFolderLostPreview() =
    FolderPreview(true, FolderSyncState(folderName = "IRCTC", access = FolderAccess.LOST))
