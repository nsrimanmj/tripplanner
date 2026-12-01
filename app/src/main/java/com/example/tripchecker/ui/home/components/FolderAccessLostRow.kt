package com.example.tripchecker.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.tripchecker.R
import com.example.tripchecker.ui.home.HomePreviewSurface
import com.example.tripchecker.ui.theme.Dimens
import com.example.tripchecker.ui.theme.TripShapes

/** Error-toned row shown when the watched tickets folder can't be read; tapping it re-opens the folder picker. */
@Composable
fun FolderAccessLostRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = TripShapes.tileShape,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(Dimens.cardPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_error), contentDescription = null, modifier = Modifier.size(22.dp))
            Text(stringResource(R.string.folder_home_access_lost), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Preview(name = "Folder lost light", widthDp = 390)
@Composable
private fun FolderAccessLostRowPreview() = HomePreviewSurface(dark = false) { FolderAccessLostRow({}) }

@Preview(name = "Folder lost dark", widthDp = 390)
@Composable
private fun FolderAccessLostRowDarkPreview() = HomePreviewSurface(dark = true) { FolderAccessLostRow({}) }
