package com.dmonlab.nodefs.ui.pins

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.model.Bookmark
import com.dmonlab.nodefs.ui.components.CenteredMaxWidthBox
import com.dmonlab.nodefs.ui.components.EmptyState
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.fileIconRes
import com.dmonlab.nodefs.ui.components.kindTint
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PinsScreen(
    viewModel: PinsViewModel,
    onOpenBookmark: (Bookmark) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    var category by remember { mutableStateOf("All") }
    val categories = listOf("All", "Folders", "Files", "Remote")
    val visibleBookmarks = state.bookmarks.filter { bookmark ->
        when (category) {
            "Folders" -> bookmark.remoteId == null && bookmark.isDirectory
            "Files" -> bookmark.remoteId == null && !bookmark.isDirectory
            "Remote" -> bookmark.remoteId != null
            else -> true
        }
    }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.title_pinned)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings),
                            contentDescription = stringResource(R.string.cd_settings),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        CenteredMaxWidthBox(modifier = Modifier.padding(padding)) {
            if (state.bookmarks.isEmpty()) {
                EmptyState(
                    icon = R.drawable.ic_bookmark_border,
                    title = "Nothing pinned yet",
                    message = "Pin folders, individual files, remote folders or mounts with the Pin action to keep them one tap away.",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 56.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "pin-categories") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            categories.forEach { option ->
                                val count = when (option) {
                                    "Folders" -> state.bookmarks.count { it.remoteId == null && it.isDirectory }
                                    "Files" -> state.bookmarks.count { it.remoteId == null && !it.isDirectory }
                                    "Remote" -> state.bookmarks.count { it.remoteId != null }
                                    else -> state.bookmarks.size
                                }
                                FilterChip(
                                    selected = category == option,
                                    onClick = { category = option },
                                    label = { Text("$option ($count)") },
                                )
                            }
                        }
                    }
                    if (visibleBookmarks.isEmpty()) {
                        item(key = "pin-filter-empty") {
                            Text(
                                text = "No pins in this category yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
                            )
                        }
                    }
                    items(visibleBookmarks, key = { it.id }) { bookmark ->
                        PinnedCard(
                            bookmark = bookmark,
                            subtitle = pinnedSubtitle(bookmark, state.rootLabels),
                            onClick = { onOpenBookmark(bookmark) },
                            onUnpin = { viewModel.unpin(bookmark) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun pinnedSubtitle(bookmark: Bookmark, rootLabels: Map<String, String>): String {
    if (bookmark.remoteId != null) {
        val connection = rootLabels["remote:${bookmark.remoteId}"] ?: stringResource(R.string.tag_remote)
        val type = if (bookmark.isDirectory) stringResource(R.string.tag_folder) else stringResource(R.string.tag_file)
        return "$connection · $type"
    }
    if (bookmark.isDirectory) {
        val rootLabel = rootLabels[bookmark.path]
        val label = if (rootLabel != null) {
            rootLabel
        } else {
            stringResource(R.string.tag_folder_parent, File(bookmark.path).parent ?: bookmark.path)
        }
        return label
    }
    return bookmark.path
}

@Composable
private fun PinnedCard(
    bookmark: Bookmark,
    subtitle: String,
    onClick: () -> Unit,
    onUnpin: () -> Unit,
) {
    val remote = bookmark.remoteId != null
    val icon = when {
        remote -> R.drawable.ic_cloud
        else -> fileIconRes(bookmark.kind, bookmark.name)
    }
    val tint = if (remote) MaterialTheme.colorScheme.primary else kindTint(bookmark.kind)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NodeFsIconTile(
                icon = icon,
                tint = tint,
                size = 48.dp,
                iconSize = 26.dp,
                shape = MaterialTheme.shapes.large,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = bookmark.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (remote) {
                    Text(
                        text = "Network / cloud",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(onClick = onUnpin) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = "Unpin ${bookmark.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
