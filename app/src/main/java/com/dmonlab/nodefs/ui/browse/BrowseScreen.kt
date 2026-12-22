package com.dmonlab.nodefs.ui.browse

import android.Manifest
import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.ArchiveFormat
import com.dmonlab.nodefs.data.FileCipher
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.LocalFileRepository
import com.dmonlab.nodefs.data.StorageAccess
import com.dmonlab.nodefs.data.db.RemoteConnectionEntity
import com.dmonlab.nodefs.data.model.Bookmark
import com.dmonlab.nodefs.data.model.BrowsePlace
import com.dmonlab.nodefs.data.model.BrowseTab
import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.FileFilter
import com.dmonlab.nodefs.data.model.FileKind
import com.dmonlab.nodefs.data.model.OperationType
import com.dmonlab.nodefs.data.model.QuickCategory
import com.dmonlab.nodefs.data.model.RecentLocation
import com.dmonlab.nodefs.data.model.RefreshControls
import com.dmonlab.nodefs.data.model.SortDirection
import com.dmonlab.nodefs.data.model.SortField
import com.dmonlab.nodefs.data.model.TimestampFormat
import com.dmonlab.nodefs.data.model.TrashItem
import com.dmonlab.nodefs.data.model.ViewMode
import com.dmonlab.nodefs.ui.components.BackIconButton
import com.dmonlab.nodefs.ui.components.EmptyState
import com.dmonlab.nodefs.ui.components.NodeFsActionTray
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.NodeFsSearchBar
import com.dmonlab.nodefs.ui.components.NodeFsTray
import com.dmonlab.nodefs.ui.components.PropertiesSheet
import com.dmonlab.nodefs.ui.components.TrayActionItem
import com.dmonlab.nodefs.ui.components.categoryIconRes
import com.dmonlab.nodefs.ui.components.fileIconRes
import com.dmonlab.nodefs.ui.components.kindTint
import java.io.File

private data class FolderPickerRequest(
    val purpose: OperationType,
    val entries: List<FileEntry>,
)

private data class CompressRequest(
    val entries: List<FileEntry>,
    val destinationDir: String,
)

private data class CipherRequest(
    val entries: List<FileEntry>,
    val decrypt: Boolean,
)

private data class FileActionHandlers(
    val onOpen: (FileEntry) -> Unit,
    val onEdit: (FileEntry) -> Unit,
    val onPin: (FileEntry) -> Unit,
    val onProperties: (FileEntry) -> Unit,
    val onTransfer: (OperationType, List<FileEntry>) -> Unit,
    val onDuplicate: (FileEntry) -> Unit,
    val onRename: (FileEntry) -> Unit,
    val onDelete: (List<FileEntry>) -> Unit,
    val onCompress: (List<FileEntry>) -> Unit,
    val onEncrypt: (List<FileEntry>) -> Unit,
    val onDecrypt: (List<FileEntry>) -> Unit,
)

@Composable
fun BrowseScreen(
    viewModel: BrowseViewModel,
    container: AppContainer,
    onOpenArchive: (String) -> Unit,
    onOpenViewer: (path: String, readOnly: Boolean) -> Unit,
    onOpenEditor: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPinned: () -> Unit,
    onOpenBookmark: (Bookmark) -> Unit,
    onOpenRemote: (RemoteConnectionEntity) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshAccess()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refreshAccess()
    }
    val requestAccess: () -> Unit = {
        if (StorageAccess.needsRuntimePermission()) {
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            val intent = StorageAccess.settingsIntent(context)
            val launched = intent != null && runCatching { context.startActivity(intent) }.isSuccess
            if (!launched) {
                StorageAccess.fallbackSettingsIntent()?.let { fallback -> runCatching { context.startActivity(fallback) } }
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is BrowseEvent.OpenViewer -> onOpenViewer(event.path, false)
                is BrowseEvent.OpenArchive -> onOpenArchive(event.path)
                is BrowseEvent.OpenEditor -> onOpenEditor(event.path)
            }
        }
    }

    var backProgress by remember { mutableFloatStateOf(0f) }
    val layoutDirection = LocalLayoutDirection.current
    val backDirection = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
    // Progress-aware back for the in-screen folder stack; NavHost stays in charge at Home.
    PredictiveBackHandler(enabled = state.canGoUp || state.isSelectionMode) { progress ->
        try {
            progress.collect { event -> backProgress = event.progress.coerceIn(0f, 1f) }
            viewModel.navigateUp()
        } finally {
            backProgress = 0f
        }
    }

    var propertiesEntry by remember { mutableStateOf<FileEntry?>(null) }
    var renameEntry by remember { mutableStateOf<FileEntry?>(null) }
    var compressRequest by remember { mutableStateOf<CompressRequest?>(null) }
    var cipherRequest by remember { mutableStateOf<CipherRequest?>(null) }
    var pickerRequest by remember { mutableStateOf<FolderPickerRequest?>(null) }
    var pendingDelete by remember { mutableStateOf<List<FileEntry>?>(null) }
    var pendingTrashDelete by remember { mutableStateOf<TrashItem?>(null) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }
    var showNewSheet by remember { mutableStateOf(false) }
    var showCreateFolder by remember { mutableStateOf(false) }
    var showCreateFile by remember { mutableStateOf(false) }

    val handlers = FileActionHandlers(
        onOpen = viewModel::openEntry,
        onEdit = viewModel::openEditorFor,
        onPin = viewModel::togglePin,
        onProperties = { propertiesEntry = it },
        onTransfer = { purpose, entries -> pickerRequest = FolderPickerRequest(purpose, entries) },
        onDuplicate = viewModel::stageDuplicate,
        onRename = { renameEntry = it },
        onDelete = { entries -> pendingDelete = entries },
        onCompress = { entries ->
            val destination = state.currentDirectoryPath ?: container.localRepository.downloadsDirectory().absolutePath
            compressRequest = CompressRequest(entries, destination)
        },
        onEncrypt = { entries -> cipherRequest = CipherRequest(entries, decrypt = false) },
        onDecrypt = { entries -> cipherRequest = CipherRequest(entries, decrypt = true) },
    )

    val startDirectory = state.currentDirectoryPath
        ?: state.roots.firstOrNull { it.isPrimary }?.path
        ?: state.roots.firstOrNull()?.path
        ?: "/"

    Column(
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
        if (state.tabs.size > 1) {
            BrowseTabs(
                state = state,
                onSelect = viewModel::selectTab,
                onNewTab = viewModel::newTab,
                onCloseTab = viewModel::closeTab,
            )
        }
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when (val place = state.currentPlace) {
                BrowsePlace.Home -> HomeContent(
                    state = state,
                    onOpenRoot = { root -> viewModel.openDirectory(root.path) },
                    onOpenCategory = viewModel::openCategory,
                    onOpenSettings = onOpenSettings,
                    isRefreshing = state.refreshing,
                    onRefresh = viewModel::refresh,
                    onRequestAccess = requestAccess,
                    onOpenPinned = onOpenPinned,
                    onOpenBookmark = onOpenBookmark,
                    onOpenRemote = onOpenRemote,
                    onDismissHero = viewModel::dismissHero,
                    onNewTab = viewModel::newTab,
                    onOpenRecent = viewModel::openRecent,
                    onClearRecent = viewModel::clearRecentLocations,
                )

                is BrowsePlace.Category -> {
                    if (place.category == QuickCategory.TRASH) {
                        TrashContent(
                            state = state,
                            isRefreshing = state.refreshing,
                            onRefresh = viewModel::refresh,
                            onBack = viewModel::navigateUp,
                            onRestore = viewModel::restoreTrash,
                            onDeleteForever = { pendingTrashDelete = it },
                            onEmptyTrash = { confirmEmptyTrash = true },
                            onPreview = { onOpenViewer(it.trashPath, true) },
                        )
                    } else {
                        BrowserContent(
                            state = state,
                            viewModel = viewModel,
                            handlers = handlers,
                            onShowNewSheet = { showNewSheet = true },
                            localRepository = container.localRepository,
                        )
                    }
                }

                is BrowsePlace.Directory -> BrowserContent(
                    state = state,
                    viewModel = viewModel,
                    handlers = handlers,
                    onShowNewSheet = { showNewSheet = true },
                    localRepository = container.localRepository,
                )
            }
        }
    }

    propertiesEntry?.let { entry ->
        PropertiesSheet(
            entry = entry,
            localRepository = container.localRepository,
            timestampFormat = state.timestampFormat,
            onDismiss = { propertiesEntry = null },
            onMessage = container.messages::show,
        )
    }

    renameEntry?.let { entry ->
        TextInputDialog(
            title = "Rename ${entry.name}",
            label = "New name",
            initialValue = entry.name,
            confirmLabel = "Stage rename",
            helper = "The rename runs when you commit the queue.",
            validate = { name ->
                when {
                    name.isBlank() -> "Name can't be empty."
                    name == "." || name == ".." -> "That name isn't allowed."
                    name.contains('/') || name.contains('\\') -> "Names can't contain slashes."
                    else -> null
                }
            },
            onConfirm = { name ->
                viewModel.stageRename(entry, name)
                renameEntry = null
            },
            onDismiss = { renameEntry = null },
        )
    }

    compressRequest?.let { request ->
        CompressDialog(
            entries = request.entries,
            destinationDir = request.destinationDir,
            onConfirm = { archiveName, format, password ->
                viewModel.stageCompress(request.entries, archiveName, format, request.destinationDir, password)
                compressRequest = null
            },
            onDismiss = { compressRequest = null },
        )
    }

    cipherRequest?.let { request ->
        val summary = if (request.entries.size == 1) request.entries.first().name else "${request.entries.size} files"
        PasswordInputDialog(
            title = if (request.decrypt) "Decrypt files" else "Encrypt files",
            subtitle = if (request.decrypt) {
                "$summary will be decrypted next to the encrypted file."
            } else {
                "$summary will be encrypted with AES-256-GCM. Original files stay in place."
            },
            confirmLabel = if (request.decrypt) "Decrypt" else "Encrypt",
            requireConfirmation = !request.decrypt,
            onConfirm = { password ->
                if (request.decrypt) viewModel.decryptEntries(request.entries, password)
                else viewModel.encryptEntries(request.entries, password)
                cipherRequest = null
            },
            onDismiss = { cipherRequest = null },
        )
    }

    pickerRequest?.let { request ->
        val (title, confirm) = when (request.purpose) {
            OperationType.COPY -> "Copy to…" to "Copy here"
            OperationType.CUT -> "Cut to…" to "Cut here"
            else -> "Move to…" to "Move here"
        }
        FolderPickerSheet(
            title = title,
            confirmLabel = confirm,
            startPath = startDirectory,
            localRepository = container.localRepository,
            onConfirm = { destination ->
                viewModel.stageTransfer(request.purpose, request.entries, destination)
                pickerRequest = null
            },
            onDismiss = { pickerRequest = null },
        )
    }

    pendingDelete?.let { entries ->
        ConfirmDialog(
            title = "Move to Trash?",
            message = "Stage ${entries.size} delete action${if (entries.size == 1) "" else "s"}? Nothing is removed yet — run the queue to move ${if (entries.size == 1) "the item" else "the items"} to Trash, where you can restore ${if (entries.size == 1) "it" else "them"} for 30 days.",
            confirmLabel = "Stage delete",
            destructive = true,
            onConfirm = {
                viewModel.stageDelete(entries)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }

    pendingTrashDelete?.let { item ->
        ConfirmDialog(
            title = "Delete forever?",
            message = "Permanently delete ${item.name}? This can't be undone.",
            confirmLabel = "Delete forever",
            destructive = true,
            onConfirm = {
                viewModel.deleteTrashItem(item)
                pendingTrashDelete = null
            },
            onDismiss = { pendingTrashDelete = null },
        )
    }

    if (confirmEmptyTrash) {
        ConfirmDialog(
            title = "Empty Trash?",
            message = "Permanently delete all ${state.trashItems.size} item${if (state.trashItems.size == 1) "" else "s"} in Trash? This can't be undone.",
            confirmLabel = "Empty Trash",
            destructive = true,
            onConfirm = {
                viewModel.emptyTrash()
                confirmEmptyTrash = false
            },
            onDismiss = { confirmEmptyTrash = false },
        )
    }

    if (showCreateFolder) {
        TextInputDialog(
            title = "New folder",
            label = "Folder name",
            initialValue = "New folder",
            confirmLabel = "Create",
            helper = "Created in ${state.currentTitle}.",
            validate = { name ->
                when {
                    name.isBlank() -> "Name can't be empty."
                    name == "." || name == ".." -> "That name isn't allowed."
                    name.contains('/') || name.contains('\\') -> "Names can't contain slashes."
                    else -> null
                }
            },
            onConfirm = { name ->
                viewModel.createFolder(name)
                showCreateFolder = false
            },
            onDismiss = { showCreateFolder = false },
        )
    }

    if (showCreateFile) {
        NewFileDialog(
            onConfirm = { name, templateId ->
                viewModel.createFile(name, templateId)
                showCreateFile = false
            },
            onDismiss = { showCreateFile = false },
        )
    }

    if (showNewSheet) {
        NodeFsTray(
            title = "Create new",
            subtitle = "Created in ${state.currentTitle}.",
            onDismissRequest = { showNewSheet = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NewOptionCard(
                    icon = R.drawable.ic_create_new_folder,
                    title = "New folder",
                    subtitle = "An empty folder in this location",
                    onClick = {
                        showNewSheet = false
                        showCreateFolder = true
                    },
                )
                NewOptionCard(
                    icon = R.drawable.ic_note_add,
                    title = "New file",
                    subtitle = "Blank file, Markdown note, source code or template",
                    onClick = {
                        showNewSheet = false
                        showCreateFile = true
                    },
                )
            }
        }
    }
}

@Composable
private fun NewOptionCard(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NodeFsIconTile(icon = icon, tint = MaterialTheme.colorScheme.primary, size = 48.dp, iconSize = 26.dp, shape = RoundedCornerShape(16.dp))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BrowseTabs(
    state: BrowseUiState,
    onSelect: (Long) -> Unit,
    onNewTab: () -> Unit,
    onCloseTab: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.tabs.forEach { tab ->
            val active = tab.id == state.activeTabId
            FilterChip(
                selected = active,
                onClick = { onSelect(tab.id) },
                label = {
                    Text(
                        text = tabTitle(tab, state),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = if (active) {
                    { Icon(painter = painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else {
                    null
                },
                trailingIcon = if (state.tabs.size > 1) {
                    {
                        IconButton(onClick = { onCloseTab(tab.id) }, modifier = Modifier.size(22.dp)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = "Close tab",
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                } else {
                    null
                },
            )
        }
        IconButton(onClick = onNewTab, modifier = Modifier.size(36.dp)) {
            Icon(painter = painterResource(R.drawable.ic_add), contentDescription = "New tab")
        }
    }
}

private fun tabTitle(tab: BrowseTab, state: BrowseUiState): String {
    return when (val place = tab.stack.lastOrNull() ?: BrowsePlace.Home) {
        BrowsePlace.Home -> "Home"
        is BrowsePlace.Directory -> state.roots.firstOrNull { it.path == place.path }?.label
            ?: File(place.path).name.ifEmpty { place.path }
        is BrowsePlace.Category -> place.category.title
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserContent(
    state: BrowseUiState,
    viewModel: BrowseViewModel,
    handlers: FileActionHandlers,
    onShowNewSheet: () -> Unit,
    localRepository: LocalFileRepository,
) {
    val canCreate = state.currentPlace is BrowsePlace.Directory
    var showSearch by rememberSaveable { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val dualPane = configuration.screenWidthDp >= 720 && state.currentPlace is BrowsePlace.Directory && !state.isSelectionMode
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            if (state.isSelectionMode) {
                SelectionTopBar(
                    count = state.selectedPaths.size,
                    onClose = viewModel::clearSelection,
                    onSelectAll = viewModel::selectAllVisible,
                    onInvert = viewModel::invertSelection,
                )
            } else {
                BrowserTopBar(
                    state = state,
                    viewModel = viewModel,
                    onNewFolder = { onShowNewSheet() },
                    onNewFile = { onShowNewSheet() },
                    onSearch = { showSearch = true },
                )
            }
        },
        floatingActionButton = {
            if (canCreate && !state.isSelectionMode) {
                ExtendedFloatingActionButton(
                    onClick = onShowNewSheet,
                    icon = { Icon(painter = painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text("New") },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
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
                    placeholder = "Search ${state.currentTitle}",
                )
            } else {
                FilterChipRow(state = state, onFilter = viewModel::setFilter)
            }
            if (state.loading || state.searching) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(3.dp)
                        .clip(CircleShape),
                )
            }
            if (dualPane) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    BrowserListPane(
                        state = state,
                        viewModel = viewModel,
                        handlers = handlers,
                        modifier = Modifier.weight(1f),
                    )
                    VerticalDivider(modifier = Modifier.fillMaxHeight())
                    DualPaneBrowser(
                        initialPath = state.currentDirectoryPath.orEmpty(),
                        localRepository = localRepository,
                        showHiddenFiles = state.showHiddenFiles,
                        onOpenFile = { entry -> handlers.onOpen(entry) },
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                BrowserListPane(
                    state = state,
                    viewModel = viewModel,
                    handlers = handlers,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
            if (state.isSelectionMode) {
                SelectionActionBar(
                    state = state,
                    selected = state.selectedEntries,
                    handlers = handlers,
                )
            }
        }
    }
}

@Composable
private fun BrowserListPane(
    state: BrowseUiState,
    viewModel: BrowseViewModel,
    handlers: FileActionHandlers,
    modifier: Modifier = Modifier,
) {
    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = viewModel::refresh,
        enabled = state.refreshControls != RefreshControls.BUTTON_ONLY,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                state.loading && state.entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

                state.error != null && state.entries.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = R.drawable.ic_lock,
                        title = "Can't open this",
                        message = state.error.orEmpty(),
                        actionLabel = stringResource(R.string.action_try_again),
                        onAction = viewModel::refresh,
                    )
                }

                state.searchActive && state.visibleEntries.isEmpty() && !state.searching -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = R.drawable.ic_search,
                        title = "No matches in ${state.currentTitle}",
                        message = "Try another name, include subfolders, or show hidden files.",
                        actionLabel = "Clear search",
                        onAction = viewModel::clearSearch,
                    )
                }

                state.entries.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = emptyIconFor(state.currentPlace),
                        title = emptyTitleFor(state.currentPlace),
                        message = emptyMessageFor(state.currentPlace),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                state.visibleEntries.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = R.drawable.ic_sort,
                        title = "No ${state.selectedFilter.label.lowercase()} here",
                        message = "Nothing in ${state.currentTitle} matches this filter.",
                        actionLabel = "Show all",
                        onAction = { viewModel.setFilter(FileFilter.ALL) },
                    )
                }

                state.viewMode == ViewMode.GRID -> FileGridView(
                    state = state,
                    viewModel = viewModel,
                    handlers = handlers,
                    modifier = Modifier.fillMaxSize(),
                )

                else -> FileListView(
                    state = state,
                    viewModel = viewModel,
                    handlers = handlers,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private fun emptyIconFor(place: BrowsePlace): Int = when (place) {
    is BrowsePlace.Category -> categoryIconRes(place.category)
    else -> R.drawable.ic_folder
}

private fun emptyTitleFor(place: BrowsePlace): String = when (place) {
    is BrowsePlace.Category -> when (place.category) {
        QuickCategory.IMAGES -> "No images yet"
        QuickCategory.DOCUMENTS -> "No documents yet"
        QuickCategory.AUDIO -> "No audio found"
        QuickCategory.ARCHIVES -> "No archives yet"
        QuickCategory.DOWNLOADS -> "Downloads is empty"
        QuickCategory.TRASH -> "Trash is empty"
    }
    else -> "This folder is empty"
}

private fun emptyMessageFor(place: BrowsePlace): String = when (place) {
    is BrowsePlace.Category -> when (place.category) {
        QuickCategory.IMAGES -> "Photos, screenshots and illustrations found on your storage will show up here."
        QuickCategory.DOCUMENTS -> "PDFs, office files, ebooks and other documents found on your storage will show up here."
        QuickCategory.AUDIO -> "Music, recordings and other audio files found on your storage will show up here."
        QuickCategory.ARCHIVES -> "ZIP, TAR, TAR.GZ and 7z archives found on your storage will show up here."
        QuickCategory.DOWNLOADS -> "Files you download will appear in this folder."
        QuickCategory.TRASH -> "Deleted files and folders can be restored from here for 30 days."
    }
    else -> "Create a folder or file with New, or copy items here from another folder."
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserTopBar(
    state: BrowseUiState,
    viewModel: BrowseViewModel,
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onSearch: () -> Unit,
) {
    var sortExpanded by remember { mutableStateOf(false) }
    var moreExpanded by remember { mutableStateOf(false) }
    var editingPath by remember { mutableStateOf(false) }
    var pathInput by remember { mutableStateOf("") }
    val currentFolderPinned = state.currentDirectoryPath?.let { "local:$it" in state.pinnedKeys } == true
    val currentDirectory = state.currentDirectoryPath
    val storageRoot = state.currentStorageRoot
    val openPathEditor: () -> Unit = {
        pathInput = currentDirectory.orEmpty()
        editingPath = true
    }
    TopAppBar(
        title = {
            Column(
                modifier = if (currentDirectory != null) {
                    Modifier.clickable(onClick = openPathEditor)
                } else {
                    Modifier
                },
            ) {
                Text(
                    text = state.currentTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                state.currentSubtitle?.let { subtitle ->
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        navigationIcon = { BackIconButton(onClick = viewModel::navigateUp) },
        actions = {
            IconButton(onClick = viewModel::navigateUp, enabled = state.canGoUp) {
                Icon(painter = painterResource(R.drawable.ic_arrow_upward), contentDescription = stringResource(R.string.action_up_one_level))
            }
            IconButton(onClick = onSearch, enabled = state.currentDirectoryPath != null) {
                Icon(painter = painterResource(R.drawable.ic_search), contentDescription = "Search")
            }
            IconButton(onClick = { sortExpanded = true }) {
                Icon(painter = painterResource(R.drawable.ic_sort), contentDescription = "Sort")
            }
            IconButton(onClick = { moreExpanded = true }) {
                Icon(painter = painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.action_more_actions))
            }
        },
    )

    if (sortExpanded) {
        SortMenu(
            expanded = true,
            sortOrder = state.sortOrder.let { order -> order.field to order.direction },
            onDismiss = { sortExpanded = false },
            onSelect = { field ->
                viewModel.chooseSort(field)
                sortExpanded = false
            },
        )
    }
    if (moreExpanded) {
        NodeFsActionTray(
            title = stringResource(R.string.action_more_actions),
            subtitle = state.currentTitle,
            onDismissRequest = { moreExpanded = false },
        ) {
            TrayActionItem(
                label = stringResource(R.string.action_new_folder),
                icon = R.drawable.ic_create_new_folder,
                onClick = {
                    moreExpanded = false
                    onNewFolder()
                },
            )
            TrayActionItem(
                label = stringResource(R.string.action_new_file),
                icon = R.drawable.ic_note_add,
                onClick = {
                    moreExpanded = false
                    onNewFile()
                },
            )
            TrayActionItem(
                label = stringResource(R.string.action_select_all),
                icon = R.drawable.ic_check,
                enabled = state.visibleEntries.isNotEmpty(),
                onClick = {
                    moreExpanded = false
                    viewModel.selectAllVisible()
                },
            )
            TrayActionItem(
                label = if (state.viewMode == ViewMode.LIST) "Switch to grid view" else "Switch to list view",
                icon = if (state.viewMode == ViewMode.LIST) R.drawable.ic_grid else R.drawable.ic_list,
                onClick = {
                    moreExpanded = false
                    viewModel.setViewMode(if (state.viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST)
                },
            )
            TrayActionItem(
                label = if (state.showHiddenFiles) "Hide hidden files" else "Show hidden files",
                icon = R.drawable.ic_folder,
                onClick = {
                    moreExpanded = false
                    viewModel.setShowHiddenFiles(!state.showHiddenFiles)
                },
            )
            TrayActionItem(
                label = "New tab",
                icon = R.drawable.ic_add,
                onClick = {
                    moreExpanded = false
                    viewModel.newTab()
                },
            )
            if (state.currentPlace is BrowsePlace.Directory) {
                TrayActionItem(
                    label = if (currentFolderPinned) "Unpin this folder" else "Pin this folder",
                    icon = if (currentFolderPinned) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border,
                    onClick = {
                        moreExpanded = false
                        viewModel.togglePinCurrentFolder()
                    },
                )
                TrayActionItem(
                    label = stringResource(R.string.action_edit_directory),
                    icon = R.drawable.ic_edit,
                    onClick = {
                        moreExpanded = false
                        openPathEditor()
                    },
                )
                TrayActionItem(
                    label = stringResource(R.string.action_go_storage_root),
                    icon = R.drawable.ic_home,
                    enabled = storageRoot != null && storageRoot.path != currentDirectory,
                    onClick = {
                        moreExpanded = false
                        viewModel.goToStorageRoot()
                    },
                )
            }
            TrayActionItem(
                label = stringResource(R.string.action_go_home),
                icon = R.drawable.ic_folder,
                onClick = {
                    moreExpanded = false
                    viewModel.goHome()
                },
            )
            if (state.refreshControls != RefreshControls.PULL_ONLY) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                TrayActionItem(
                    label = stringResource(R.string.action_refresh),
                    icon = R.drawable.ic_refresh,
                    onClick = {
                        moreExpanded = false
                        viewModel.refresh()
                    },
                )
            }
        }
    }
    if (editingPath) {
        NodeFsTray(
            title = stringResource(R.string.dialog_edit_directory_title),
            subtitle = stringResource(R.string.dialog_edit_directory_subtitle),
            onDismissRequest = { editingPath = false },
            actions = {
                TextButton(onClick = { editingPath = false }) { Text(stringResource(R.string.action_cancel)) }
                Button(onClick = {
                    if (viewModel.openDirectoryByInput(pathInput)) editingPath = false
                }) { Text(stringResource(R.string.action_go)) }
            },
        ) {
            OutlinedTextField(
                value = pathInput,
                onValueChange = { pathInput = it },
                label = { Text(stringResource(R.string.field_folder_path)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SortMenu(
    expanded: Boolean,
    sortOrder: Pair<SortField, SortDirection>,
    onDismiss: () -> Unit,
    onSelect: (SortField) -> Unit,
) {
    if (!expanded) return
    val ascending = sortOrder.second == SortDirection.ASCENDING
    NodeFsActionTray(
        title = "Sort by",
        subtitle = "Tap the current field again to reverse the direction.",
        onDismissRequest = onDismiss,
    ) {
        SortField.entries.forEach { field ->
            val selected = sortOrder.first == field
            TrayActionItem(
                label = field.label,
                subtitle = if (selected) {
                    if (ascending) stringResource(R.string.action_ascending) else stringResource(R.string.action_descending)
                } else {
                    null
                },
                icon = if (selected) R.drawable.ic_arrow_upward else null,
                iconRotation = if (selected && !ascending) 180f else 0f,
                selected = selected,
                onClick = { onSelect(field) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(count: Int, onClose: () -> Unit, onSelectAll: () -> Unit, onInvert: () -> Unit) {
    TopAppBar(
        title = { Text("$count selected") },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(painter = painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.cd_clear_selection))
            }
        },
        actions = {
            TextButton(onClick = onInvert) { Text("Invert") }
            TextButton(onClick = onSelectAll) { Text(stringResource(R.string.action_select_all)) }
        },
    )
}

@Composable
private fun FilterChipRow(state: BrowseUiState, onFilter: (FileFilter) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(state.availableFilters, key = { it.name }) { filter ->
            FilterChip(
                selected = state.selectedFilter == filter,
                onClick = { onFilter(filter) },
                label = { Text(filter.label) },
                leadingIcon = if (state.selectedFilter == filter) {
                    { Icon(painter = painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp)) }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun FileListView(
    state: BrowseUiState,
    viewModel: BrowseViewModel,
    handlers: FileActionHandlers,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(state.visibleEntries, key = { it.key }) { entry ->
            val selected = entry.path in state.selectedPaths
            FileRow(
                entry = entry,
                selected = selected,
                selectionMode = state.isSelectionMode,
                pinned = entry.key in state.pinnedKeys,
                timestampFormat = state.timestampFormat,
                handlers = handlers,
                onClick = {
                    if (state.isSelectionMode) viewModel.toggleSelection(entry.path) else viewModel.openEntry(entry)
                },
                onLongClick = {
                    if (state.isSelectionMode) viewModel.toggleSelection(entry.path) else viewModel.startSelection(entry.path)
                },
                onToggle = { viewModel.toggleSelection(entry.path) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    entry: FileEntry,
    selected: Boolean,
    selectionMode: Boolean,
    pinned: Boolean,
    timestampFormat: TimestampFormat,
    handlers: FileActionHandlers,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggle: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NodeFsIconTile(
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
                    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (pinned) {
                    Spacer(Modifier.width(5.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_bookmark),
                        contentDescription = "Pinned",
                        tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = listMetadata(entry, timestampFormat),
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selectionMode) {
            Checkbox(checked = selected, onCheckedChange = { onToggle() })
        } else {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert),
                        contentDescription = stringResource(R.string.cd_actions_for, entry.name),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FileActionsMenu(
                    expanded = menuExpanded,
                    onDismiss = { menuExpanded = false },
                    entry = entry,
                    pinned = pinned,
                    handlers = handlers,
                )
            }
        }
    }
}

@Composable
private fun listMetadata(entry: FileEntry, timestampFormat: TimestampFormat): String {
    val timestamp = FileFormats.formatTimestamp(entry.lastModified, timestampFormat)
    return if (entry.isDirectory) {
        stringResource(R.string.tag_folder_modified, timestamp)
    } else {
        stringResource(R.string.tag_size_modified, FileFormats.formatSize(entry.size), timestamp)
    }
}

@Composable
private fun FileGridView(
    state: BrowseUiState,
    viewModel: BrowseViewModel,
    handlers: FileActionHandlers,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 148.dp),
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 110.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(state.visibleEntries, key = { it.key }) { entry ->
            val selected = entry.path in state.selectedPaths
            FileGridCard(
                entry = entry,
                selected = selected,
                selectionMode = state.isSelectionMode,
                pinned = entry.key in state.pinnedKeys,
                handlers = handlers,
                onClick = {
                    if (state.isSelectionMode) viewModel.toggleSelection(entry.path) else viewModel.openEntry(entry)
                },
                onLongClick = {
                    if (state.isSelectionMode) viewModel.toggleSelection(entry.path) else viewModel.startSelection(entry.path)
                },
                onToggle = { viewModel.toggleSelection(entry.path) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridCard(
    entry: FileEntry,
    selected: Boolean,
    selectionMode: Boolean,
    pinned: Boolean,
    handlers: FileActionHandlers,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggle: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow,
        tonalElevation = if (selected) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(116.dp)
                    .background(scheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (entry.kind == FileKind.IMAGE) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context).data(File(entry.path)).crossfade(true).build(),
                        contentDescription = entry.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        loading = {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                NodeFsIconTile(
                                    icon = R.drawable.ic_image,
                                    tint = kindTint(FileKind.IMAGE),
                                    size = 48.dp,
                                    iconSize = 26.dp,
                                    shape = RoundedCornerShape(16.dp),
                                )
                            }
                        },
                        error = {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                NodeFsIconTile(
                                    icon = fileIconRes(entry.kind, entry.name),
                                    tint = kindTint(entry.kind),
                                    size = 48.dp,
                                    iconSize = 26.dp,
                                    shape = RoundedCornerShape(16.dp),
                                )
                            }
                        },
                    )
                } else {
                    NodeFsIconTile(
                        icon = fileIconRes(entry.kind, entry.name),
                        tint = kindTint(entry.kind),
                        size = 54.dp,
                        iconSize = 29.dp,
                        shape = RoundedCornerShape(18.dp),
                        contentDescription = FileClassifier.formatLabel(entry),
                    )
                }

                if (pinned) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .background(scheme.surfaceContainerLowest.copy(alpha = 0.88f), CircleShape)
                            .padding(5.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_bookmark),
                            contentDescription = "Pinned",
                            tint = scheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }

                if (selectionMode) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onToggle() },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp),
                    ) {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier
                                .size(34.dp)
                                .background(scheme.surfaceContainerLowest.copy(alpha = 0.88f), CircleShape),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_more_vert),
                                contentDescription = stringResource(R.string.cd_actions_for, entry.name),
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        FileActionsMenu(
                            expanded = menuExpanded,
                            onDismiss = { menuExpanded = false },
                            entry = entry,
                            pinned = pinned,
                            handlers = handlers,
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (entry.isDirectory) stringResource(R.string.tag_folder) else FileFormats.formatSize(entry.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) scheme.onSecondaryContainer.copy(alpha = 0.8f) else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FileActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    entry: FileEntry,
    pinned: Boolean,
    handlers: FileActionHandlers,
) {
    if (!expanded) return
    NodeFsActionTray(
        title = entry.name,
        subtitle = if (entry.isDirectory) stringResource(R.string.tag_folder) else FileFormats.formatSize(entry.size),
        onDismissRequest = onDismiss,
    ) {
        TrayActionItem(
            label = stringResource(if (entry.isDirectory) R.string.action_open_folder else R.string.action_open),
            icon = if (entry.isDirectory) R.drawable.ic_folder else R.drawable.ic_file,
            onClick = {
                onDismiss()
                handlers.onOpen(entry)
            },
        )
        if (!entry.isDirectory && FileClassifier.supportsTextEditor(entry.name)) {
            TrayActionItem(
                label = "Edit text",
                icon = R.drawable.ic_edit,
                onClick = {
                    onDismiss()
                    handlers.onEdit(entry)
                },
            )
        }
        TrayActionItem(
            label = stringResource(if (pinned) R.string.action_unpin else R.string.action_pin),
            icon = if (pinned) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border,
            onClick = {
                onDismiss()
                handlers.onPin(entry)
            },
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        TrayActionItem(
            label = stringResource(R.string.action_copy_to),
            icon = R.drawable.ic_copy,
            onClick = {
                onDismiss()
                handlers.onTransfer(OperationType.COPY, listOf(entry))
            },
        )
        TrayActionItem(
            label = stringResource(R.string.action_cut_to),
            icon = R.drawable.ic_cut,
            onClick = {
                onDismiss()
                handlers.onTransfer(OperationType.CUT, listOf(entry))
            },
        )
        TrayActionItem(
            label = stringResource(R.string.action_move_to),
            icon = R.drawable.ic_move,
            onClick = {
                onDismiss()
                handlers.onTransfer(OperationType.MOVE, listOf(entry))
            },
        )
        TrayActionItem(
            label = "Duplicate",
            icon = R.drawable.ic_copy,
            onClick = {
                onDismiss()
                handlers.onDuplicate(entry)
            },
        )
        TrayActionItem(
            label = stringResource(R.string.action_rename) + "…",
            icon = R.drawable.ic_edit,
            onClick = {
                onDismiss()
                handlers.onRename(entry)
            },
        )
        TrayActionItem(
            label = stringResource(R.string.action_compress) + "…",
            icon = R.drawable.ic_archive,
            onClick = {
                onDismiss()
                handlers.onCompress(listOf(entry))
            },
        )
        if (!entry.isDirectory) {
            if (FileCipher.isEncryptedName(entry.name)) {
                TrayActionItem(
                    label = "Decrypt…",
                    icon = R.drawable.ic_lock,
                    onClick = {
                        onDismiss()
                        handlers.onDecrypt(listOf(entry))
                    },
                )
            } else {
                TrayActionItem(
                    label = "Encrypt…",
                    icon = R.drawable.ic_lock,
                    onClick = {
                        onDismiss()
                        handlers.onEncrypt(listOf(entry))
                    },
                )
            }
        }
        TrayActionItem(
            label = stringResource(R.string.action_delete) + "…",
            icon = R.drawable.ic_delete,
            destructive = true,
            onClick = {
                onDismiss()
                handlers.onDelete(listOf(entry))
            },
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        TrayActionItem(
            label = stringResource(R.string.action_properties),
            icon = R.drawable.ic_info,
            onClick = {
                onDismiss()
                handlers.onProperties(entry)
            },
        )
    }
}

@Composable
private fun SelectionActionBar(
    state: BrowseUiState,
    selected: List<FileEntry>,
    handlers: FileActionHandlers,
) {
    val single = selected.singleOrNull()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectionAction(R.drawable.ic_copy, "Copy") { handlers.onTransfer(OperationType.COPY, selected) }
            SelectionAction(R.drawable.ic_cut, "Cut") { handlers.onTransfer(OperationType.CUT, selected) }
            SelectionAction(R.drawable.ic_move, "Move") { handlers.onTransfer(OperationType.MOVE, selected) }
            if (single != null) {
                SelectionAction(R.drawable.ic_copy, "Duplicate") { handlers.onDuplicate(single) }
                SelectionAction(R.drawable.ic_edit, "Rename") { handlers.onRename(single) }
            }
            SelectionAction(R.drawable.ic_delete, "Delete") { handlers.onDelete(selected) }
            SelectionAction(R.drawable.ic_archive, "Compress") { handlers.onCompress(selected) }
            val files = selected.filter { !it.isDirectory }
            if (files.isNotEmpty()) {
                val allEncrypted = files.size == selected.size && files.all { FileCipher.isEncryptedName(it.name) }
                SelectionAction(R.drawable.ic_lock, if (allEncrypted) "Decrypt" else "Encrypt") {
                    if (allEncrypted) handlers.onDecrypt(files) else handlers.onEncrypt(files)
                }
            }
            if (single != null) {
                val isPinned = single.key in state.pinnedKeys
                SelectionAction(
                    icon = if (isPinned) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border,
                    label = if (isPinned) "Unpin" else "Pin",
                ) { handlers.onPin(single) }
                SelectionAction(R.drawable.ic_info, "Properties") { handlers.onProperties(single) }
            }
        }
    }
}

@Composable
private fun SelectionAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Icon(painter = painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrashContent(
    state: BrowseUiState,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onRestore: (TrashItem) -> Unit,
    onDeleteForever: (TrashItem) -> Unit,
    onEmptyTrash: () -> Unit,
    onPreview: (TrashItem) -> Unit,
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Trash")
                        Text(
                            text = "Kept for 30 days, then permanently removed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = { BackIconButton(onClick = onBack) },
                actions = {
                    if (state.trashItems.isNotEmpty()) {
                        TextButton(onClick = onEmptyTrash) { Text("Empty") }
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            enabled = state.refreshControls != RefreshControls.BUTTON_ONLY,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            if (state.trashItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = R.drawable.ic_delete,
                        title = "Trash is empty",
                        message = "Deleted files and folders appear here and can be restored for 30 days. Use Delete on any item, then run the queue to move it here.",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.trashItems, key = { it.id }) { item ->
                        TrashCard(
                            item = item,
                            timestampFormat = state.timestampFormat,
                            onRestore = { onRestore(item) },
                            onDeleteForever = { onDeleteForever(item) },
                            onPreview = { onPreview(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashCard(
    item: TrashItem,
    timestampFormat: TimestampFormat,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    onPreview: () -> Unit,
) {
    val kind = FileClassifier.kindFor(item.name, item.isDirectory)
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NodeFsIconTile(
                    icon = fileIconRes(kind, item.name),
                    tint = kindTint(kind),
                    size = 46.dp,
                    iconSize = 25.dp,
                    shape = RoundedCornerShape(15.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = "From ${File(item.originalPath).parent ?: "original folder"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${FileFormats.formatSize(item.sizeBytes)} · Deleted ${FileFormats.formatTimestamp(item.deletedAt, timestampFormat)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!item.isDirectory) {
                    IconButton(onClick = onPreview) {
                        Icon(
                            painter = painterResource(R.drawable.ic_open_in_new),
                            contentDescription = stringResource(R.string.cd_preview_file, item.name),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onRestore) {
                    Icon(painter = painterResource(R.drawable.ic_restore), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Restore")
                }
                FilledTonalButton(onClick = onDeleteForever) {
                    Icon(painter = painterResource(R.drawable.ic_delete), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete forever")
                }
            }
        }
    }
}
