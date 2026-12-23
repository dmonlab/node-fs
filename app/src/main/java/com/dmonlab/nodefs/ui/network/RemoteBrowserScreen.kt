package com.dmonlab.nodefs.ui.network

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.RefreshControls
import com.dmonlab.nodefs.data.model.TimestampFormat
import com.dmonlab.nodefs.data.remote.RemoteType
import com.dmonlab.nodefs.ui.components.BackIconButton
import com.dmonlab.nodefs.ui.components.EmptyState
import com.dmonlab.nodefs.ui.components.NodeFsActionTray
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.NodeFsLoadingIndicator
import com.dmonlab.nodefs.ui.components.NodeFsPullToRefreshBox
import com.dmonlab.nodefs.ui.components.NodeFsSearchBar
import com.dmonlab.nodefs.ui.components.NodeFsTray
import com.dmonlab.nodefs.ui.components.TrayActionItem
import com.dmonlab.nodefs.ui.components.fileIconRes
import com.dmonlab.nodefs.ui.components.kindTint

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
    var backProgress by remember { mutableFloatStateOf(0f) }
    val layoutDirection = LocalLayoutDirection.current
    val backDirection = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
    // Progress-aware back for remote subfolders; NavHost handles the connection root.
    PredictiveBackHandler(enabled = state.canGoUp) { progress ->
        try {
            progress.collect { event -> backProgress = event.progress.coerceIn(0f, 1f) }
            viewModel.navigateUp()
        } finally {
            backProgress = 0f
        }
    }
    var editingPath by remember { mutableStateOf(false) }
    var pathInput by remember { mutableStateOf("") }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var moreExpanded by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val canEditPath = state.type != RemoteType.CLOUD
    val openPathEditor: () -> Unit = {
        pathInput = state.currentPath
        editingPath = true
    }
    val titleModifier = if (canEditPath) Modifier.clickable(onClick = openPathEditor) else Modifier

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = backProgress * size.width * backDirection
                val scale = 1f - 0.1f * backProgress
                scaleX = scale
                scaleY = scale
                alpha = 1f - 0.25f * backProgress
            },
    ) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            if (state.locationLabel.isNotBlank()) {
                TopAppBar(
                    title = {
                        Text(
                            text = state.connectionName.ifBlank { stringResource(R.string.tag_remote) },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = titleModifier,
                        )
                    },
                    subtitle = {
                        Text(
                            text = state.locationLabel,
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis,
                            modifier = titleModifier,
                        )
                    },
                    navigationIcon = { BackIconButton(onClick = goBack) },
                    actions = {
                        IconButton(onClick = { showSearch = true }) {
                            Icon(painter = painterResource(R.drawable.ic_search), contentDescription = "Search")
                        }
                        IconButton(onClick = { moreExpanded = true }) {
                            Icon(painter = painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.action_more_actions))
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            text = state.connectionName.ifBlank { stringResource(R.string.tag_remote) },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = titleModifier,
                        )
                    },
                    navigationIcon = { BackIconButton(onClick = goBack) },
                    actions = {
                        IconButton(onClick = { showSearch = true }) {
                            Icon(painter = painterResource(R.drawable.ic_search), contentDescription = "Search")
                        }
                        IconButton(onClick = { moreExpanded = true }) {
                            Icon(painter = painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.action_more_actions))
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection),
                    top = padding.calculateTopPadding(),
                ),
        ) {
            if (state.busyPath != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = MaterialTheme.shapes.large,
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
                        .clip(CircleShape),
                )
            }
            if (showSearch || state.searchActive) {
                NodeFsSearchBar(
                    query = state.searchQuery,
                    onQueryChange = viewModel::setSearchQuery,
                    onSearch = viewModel::submitSearch,
                    onClose = {
                        showSearch = false
                        viewModel.clearSearch()
                    },
                    recursive = state.searchRecursive,
                    onRecursiveChange = viewModel::setSearchRecursive,
                    searching = state.searching,
                    history = state.searchHistory,
                    onHistoryClick = { term ->
                        viewModel.setSearchQuery(term)
                        viewModel.submitSearch()
                    },
                    onClearHistory = viewModel::clearSearchHistory,
                    placeholder = "Search ${state.connectionName.ifBlank { "remote" }}",
                )
            }
            NodeFsPullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = viewModel::refresh,
                enabled = state.refreshControls != RefreshControls.BUTTON_ONLY,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    when {
                        state.loading && state.entries.isEmpty() -> NodeFsLoadingIndicator()

                        state.error != null -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = padding.calculateBottomPadding()),
                            contentAlignment = Alignment.Center,
                        ) {
                            EmptyState(
                                icon = R.drawable.ic_cloud,
                                title = stringResource(R.string.tag_could_not_load_folder),
                                message = state.error.orEmpty(),
                                actionLabel = stringResource(R.string.action_try_again),
                                onAction = viewModel::refresh,
                            )
                        }

                        state.searchActive && state.displayEntries.isEmpty() && !state.searching -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = padding.calculateBottomPadding()),
                            contentAlignment = Alignment.Center,
                        ) {
                            EmptyState(
                                icon = R.drawable.ic_search,
                                title = "No matches on ${state.connectionName.ifBlank { "this connection" }}",
                                message = "Try another name, include subfolders, or show hidden files in Settings.",
                                actionLabel = "Clear search",
                                onAction = viewModel::clearSearch,
                            )
                        }

                        state.entries.isEmpty() -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = padding.calculateBottomPadding()),
                            contentAlignment = Alignment.Center,
                        ) {
                            EmptyState(
                                icon = R.drawable.ic_folder,
                                title = stringResource(R.string.tag_empty_remote_folder),
                                message = stringResource(R.string.tag_no_files_folders),
                            )
                        }

                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 4.dp,
                                bottom = 28.dp + padding.calculateBottomPadding(),
                            ),
                        ) {
                            items(state.displayEntries, key = { it.key }) { entry ->
                                RemoteRow(
                                    entry = entry,
                                    pinned = entry.key in state.pinnedKeys,
                                    busy = state.busyPath != null,
                                    timestampFormat = state.timestampFormat,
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
    }

    if (moreExpanded) {
        NodeFsActionTray(
            title = stringResource(R.string.action_more_actions),
            subtitle = state.connectionName.ifBlank { stringResource(R.string.tag_remote) },
            onDismissRequest = { moreExpanded = false },
        ) {
            TrayActionItem(
                label = stringResource(R.string.action_up_one_level),
                icon = R.drawable.ic_arrow_upward,
                enabled = state.canGoUp,
                onClick = {
                    moreExpanded = false
                    viewModel.navigateUp()
                },
            )
            TrayActionItem(
                label = stringResource(R.string.action_connection_root),
                icon = R.drawable.ic_home,
                enabled = state.canGoUp,
                onClick = {
                    moreExpanded = false
                    viewModel.goToRoot()
                },
            )
            if (canEditPath) {
                TrayActionItem(
                    label = stringResource(R.string.action_edit_directory),
                    icon = R.drawable.ic_edit,
                    onClick = {
                        moreExpanded = false
                        openPathEditor()
                    },
                )
            }
            if (state.refreshControls != RefreshControls.PULL_ONLY) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                TrayActionItem(
                    label = stringResource(R.string.action_refresh),
                    icon = R.drawable.ic_refresh,
                    enabled = state.busyPath == null,
                    onClick = {
                        moreExpanded = false
                        viewModel.refresh()
                    },
                )
            }
        }
    }

    if (editingPath && canEditPath) {
        NodeFsTray(
            title = stringResource(R.string.dialog_edit_directory_title),
            subtitle = stringResource(R.string.dialog_edit_remote_directory_subtitle),
            onDismissRequest = { editingPath = false },
            actions = {
                TextButton(onClick = { editingPath = false }) { Text(stringResource(R.string.action_cancel)) }
                Button(onClick = {
                    if (viewModel.openPath(pathInput)) editingPath = false
                }) { Text(stringResource(R.string.action_go)) }
            },
        ) {
            OutlinedTextField(
                value = pathInput,
                onValueChange = { pathInput = it },
                label = { Text(stringResource(R.string.field_remote_path)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RemoteRow(
    entry: FileEntry,
    pinned: Boolean,
    busy: Boolean,
    timestampFormat: TimestampFormat,
    onClick: () -> Unit,
    onSave: () -> Unit,
    onPin: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NodeFsIconTile(
            icon = fileIconRes(entry.kind, entry.name),
            tint = kindTint(entry.kind),
            size = 46.dp,
            iconSize = 25.dp,
            shape = MaterialTheme.shapes.large,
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
                text = remoteMetadata(entry, timestampFormat),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = { menuExpanded = true }, enabled = !busy) {
            Icon(
                painter = painterResource(R.drawable.ic_more_vert),
                contentDescription = stringResource(R.string.cd_actions_for, entry.name),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (menuExpanded) {
        NodeFsActionTray(
            title = entry.name,
            subtitle = remoteMetadata(entry, timestampFormat),
            onDismissRequest = { menuExpanded = false },
        ) {
            TrayActionItem(
                label = stringResource(if (entry.isDirectory) R.string.action_open_folder else R.string.action_open),
                icon = if (entry.isDirectory) R.drawable.ic_folder else R.drawable.ic_open_in_new,
                onClick = {
                    menuExpanded = false
                    onClick()
                },
            )
            if (!entry.isDirectory) {
                TrayActionItem(
                    label = "Save to Downloads",
                    icon = R.drawable.ic_download,
                    onClick = {
                        menuExpanded = false
                        onSave()
                    },
                )
            }
            TrayActionItem(
                label = stringResource(if (pinned) R.string.action_unpin else R.string.action_pin),
                icon = if (pinned) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border,
                onClick = {
                    menuExpanded = false
                    onPin()
                },
            )
        }
    }
}

@Composable
private fun remoteMetadata(entry: FileEntry, timestampFormat: TimestampFormat): String {
    val timestamp = if (entry.lastModified > 0L) FileFormats.formatTimestamp(entry.lastModified, timestampFormat) else null
    return if (entry.isDirectory) {
        timestamp?.let { stringResource(R.string.tag_folder_modified, it) } ?: stringResource(R.string.tag_folder)
    } else {
        listOfNotNull(FileFormats.formatSize(entry.size.coerceAtLeast(0L)), timestamp).joinToString(" · ")
    }
}
