package com.dmonlab.lattice.ui.network

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.lattice.R
import com.dmonlab.lattice.data.FileClassifier
import com.dmonlab.lattice.data.FileFormats
import com.dmonlab.lattice.data.model.FileEntry
import com.dmonlab.lattice.ui.components.BackIconButton
import com.dmonlab.lattice.ui.components.EmptyState
import com.dmonlab.lattice.ui.components.LatticeIconTile
import com.dmonlab.lattice.ui.components.fileIconRes
import com.dmonlab.lattice.ui.components.kindTint

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteBrowserScreen(
    viewModel: RemoteBrowserViewModel,
    onBack: () -> Unit,
    onOpenViewer: (path: String, title: String) -> Unit,
    onOpenArchive: (path: String, title: String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is RemoteEvent.OpenViewer -> onOpenViewer(event.path, event.title)
                is RemoteEvent.OpenArchive -> onOpenArchive(event.path, event.title)
            }
        }
    }

    val goBack: () -> Unit = {
        if (state.canGoUp) viewModel.navigateUp() else onBack()
    }
    BackHandler(onBack = goBack)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.connectionName.ifBlank { "Remote" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.locationLabel.isNotBlank()) {
                            Text(
                                text = state.locationLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.StartEllipsis,
                            )
                        }
                    }
                },
                navigationIcon = { BackIconButton(onClick = goBack) },
                actions = {
                    IconButton(onClick = viewModel::refresh, enabled = state.busyPath == null) {
                        Icon(painter = painterResource(R.drawable.ic_refresh), contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            if (state.busyPath != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = state.busyLabel ?: "Working…",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                when {
                    state.loading && state.entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }

                    state.error != null -> EmptyState(
                        icon = R.drawable.ic_cloud,
                        title = "Couldn't load this folder",
                        message = state.error.orEmpty(),
                        actionLabel = "Try again",
                        onAction = viewModel::refresh,
                        modifier = Modifier.align(Alignment.Center),
                    )

                    state.entries.isEmpty() -> EmptyState(
                        icon = R.drawable.ic_folder,
                        title = "This remote folder is empty",
                        message = "No files or folders were returned here. Use Refresh to check again.",
                        modifier = Modifier.align(Alignment.Center),
                    )

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 28.dp),
                    ) {
                        items(state.entries, key = { it.key }) { entry ->
                            RemoteRow(
                                entry = entry,
                                pinned = entry.key in state.pinnedKeys,
                                busy = state.busyPath != null,
                                onClick = {
                                    if (state.busyPath == null) {
                                        if (entry.isDirectory) viewModel.openFolder(entry) else viewModel.preview(entry)
                                    }
                                },
                                onSave = { viewModel.saveToDownloads(entry) },
                                onPin = { viewModel.togglePin(entry) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteRow(
    entry: FileEntry,
    pinned: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    onSave: () -> Unit,
    onPin: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LatticeIconTile(
            icon = fileIconRes(entry.kind, entry.name),
            tint = kindTint(entry.kind),
            size = 46.dp,
            iconSize = 25.dp,
            shape = RoundedCornerShape(15.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (pinned) {
                    Spacer(Modifier.width(5.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_bookmark),
                        contentDescription = "Pinned",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = remoteMetadata(entry),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }, enabled = !busy) {
                Icon(
                    painter = painterResource(R.drawable.ic_more_vert),
                    contentDescription = "Actions for ${entry.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text(if (entry.isDirectory) "Open folder" else "Preview") },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(if (entry.isDirectory) R.drawable.ic_folder else R.drawable.ic_open_in_new),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onClick()
                    },
                )
                if (!entry.isDirectory) {
                    DropdownMenuItem(
                        text = { Text("Save to Downloads") },
                        leadingIcon = {
                            Icon(painter = painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.size(20.dp))
                        },
                        onClick = {
                            menuExpanded = false
                            onSave()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(if (pinned) "Unpin" else "Pin") },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(if (pinned) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onPin()
                    },
                )
            }
        }
    }
}

private fun remoteMetadata(entry: FileEntry): String {
    val modified = if (entry.lastModified > 0L) " · ${FileFormats.formatShortDate(entry.lastModified)}" else ""
    return if (entry.isDirectory) {
        "Folder$modified"
    } else {
        "${FileFormats.formatSize(entry.size.coerceAtLeast(0L))} · ${FileClassifier.formatLabel(entry)}$modified"
    }
}
