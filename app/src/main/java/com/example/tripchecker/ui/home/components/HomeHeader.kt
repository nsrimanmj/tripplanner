package com.example.tripchecker.ui.home.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.example.tripchecker.R
import com.example.tripchecker.ui.theme.Dimens

/**
 * Large collapsing app bar titled "Trip Checker" (headlineLarge, easing to titleLarge when collapsed), with a
 * More-options menu holding "Tickets folder". Search stays absent until M7.1.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeTopBar(
    scrollBehavior: TopAppBarScrollBehavior,
    modifier: Modifier = Modifier,
    onOpenFolder: () -> Unit = {},
) {
    val typography = MaterialTheme.typography
    val collapsedScale = typography.titleLarge.fontSize.value / typography.headlineLarge.fontSize.value
    var menuOpen by remember { mutableStateOf(false) }
    LargeTopAppBar(
        title = {
            // Scale the drawn layer instead of lerping the TextStyle: the collapse fraction is read in the draw
            // phase, so scrolling neither recomposes the bar nor re-measures the text on every frame.
            Text(
                stringResource(R.string.app_name),
                style = typography.headlineLarge,
                maxLines = 1,
                modifier =
                    Modifier.graphicsLayer {
                        val scale = 1f + (collapsedScale - 1f) * scrollBehavior.state.collapsedFraction
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    },
            )
        },
        actions = {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.folder_more_options))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.folder_title)) },
                        onClick = {
                            menuOpen = false
                            onOpenFolder()
                        },
                    )
                }
            }
        },
        modifier = modifier,
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
        scrollBehavior = scrollBehavior,
    )
}

/** Header subtitle under the app bar title, e.g. "Sat, 1 Aug · 2 trips ahead". */
@Composable
fun HomeSubtitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier.padding(horizontal = Dimens.headerGutter - Dimens.screenGutter),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
