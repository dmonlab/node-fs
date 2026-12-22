package com.dmonlab.nodefs.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.data.ArchiveFormat
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.FileTemplates
import com.dmonlab.nodefs.data.filterAndSortEntries
import com.dmonlab.nodefs.data.db.RemoteConnectionEntity
import com.dmonlab.nodefs.data.model.Bookmark
import com.dmonlab.nodefs.data.model.BrowsePlace
import com.dmonlab.nodefs.data.model.CategorySummary
import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.FileFilter
import com.dmonlab.nodefs.data.model.FileKind
import com.dmonlab.nodefs.data.model.OperationStatus
import com.dmonlab.nodefs.data.model.OperationType
import com.dmonlab.nodefs.data.model.QuickCategory
import com.dmonlab.nodefs.data.model.RefreshControls
import com.dmonlab.nodefs.data.model.SortDirection
import com.dmonlab.nodefs.data.model.SortField
import com.dmonlab.nodefs.data.model.SortOrder
import com.dmonlab.nodefs.data.model.StorageRoot
import com.dmonlab.nodefs.data.model.TimestampFormat
import com.dmonlab.nodefs.data.model.TrashItem
import com.dmonlab.nodefs.data.model.ViewMode
import com.dmonlab.nodefs.data.remote.isStorageCardSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface BrowseEvent {
    data class OpenViewer(val path: String) : BrowseEvent
    data class OpenArchive(val path: String) : BrowseEvent
    data class OpenEditor(val path: String) : BrowseEvent
}

data class BrowseUiState(
    val stack: List<BrowsePlace> = listOf(BrowsePlace.Home),
    val roots: List<StorageRoot> = emptyList(),
    val storageConnections: List<RemoteConnectionEntity> = emptyList(),
    val entries: List<FileEntry> = emptyList(),
    val visibleEntries: List<FileEntry> = emptyList(),
    val availableFilters: List<FileFilter> = listOf(FileFilter.ALL, FileFilter.UNSORTED),
    val selectedFilter: FileFilter = FileFilter.ALL,
    val bookmarks: List<Bookmark> = emptyList(),
    val pinnedKeys: Set<String> = emptySet(),
    val trashItems: List<TrashItem> = emptyList(),
    val categorySummary: CategorySummary = CategorySummary(),
    val downloadsCount: Int? = null,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val selectedPaths: Set<String> = emptySet(),
    val viewMode: ViewMode = ViewMode.LIST,
    val sortOrder: SortOrder = SortOrder(),
    val timestampFormat: TimestampFormat = TimestampFormat.DATE_ONLY,
    val refreshControls: RefreshControls = RefreshControls.PULL_ONLY,
    val accessGranted: Boolean = false,
    val heroDismissed: Boolean = false,
) {
    val currentPlace: BrowsePlace get() = stack.last()
    val isHome: Boolean get() = currentPlace is BrowsePlace.Home
    val currentDirectoryPath: String? get() = (currentPlace as? BrowsePlace.Directory)?.path
    val currentStorageRoot: StorageRoot?
        get() = currentDirectoryPath?.let { path ->
            roots.firstOrNull { root -> path == root.path || path.startsWith(root.path + File.separator) }
        }
    val canGoUp: Boolean get() = stack.size > 1
    val isSelectionMode: Boolean get() = selectedPaths.isNotEmpty()
    val selectedEntries: List<FileEntry> get() = entries.filter { it.path in selectedPaths }
    val currentTitle: String
        get() = when (val place = currentPlace) {
            BrowsePlace.Home -> "Node FS"
            is BrowsePlace.Directory -> roots.firstOrNull { it.path == place.path }?.label
                ?: File(place.path).name.ifEmpty { place.path }
            is BrowsePlace.Category -> place.category.title
        }
    val currentSubtitle: String?
        get() = when (val place = currentPlace) {
            BrowsePlace.Home -> null
            is BrowsePlace.Directory -> place.path
            is BrowsePlace.Category -> when {
                place.category == QuickCategory.TRASH -> "Kept for 30 days, then permanently removed"
                place.category.isVirtualCollection -> "Collected across your storage"
                else -> null
            }
        }
}

/**
 * State holder for the Browse tab: home overview, local folder navigation, virtual collections
 * (Images, Documents, Audio, Archives), Trash, filters, sorting, selection, pins and staging.
 */
class BrowseViewModel(private val container: AppContainer) : ViewModel() {
    private val local = container.localRepository
    private val queue = container.queueRepository
    private val settings = container.settingsStore
    private val bookmarks = container.bookmarkRepository

    private val _state = MutableStateFlow(
        BrowseUiState(
            roots = local.storageRoots(),
            accessGranted = container.hasFullAccess(),
        ),
    )
    val state: StateFlow<BrowseUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<BrowseEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            bookmarks.bookmarks.collect { items ->
                _state.update { it.copy(bookmarks = items, pinnedKeys = items.mapTo(mutableSetOf()) { bookmark -> bookmark.key }) }
                recomputeVisible()
            }
        }
        viewModelScope.launch {
            settings.settings.collect { prefs ->
                _state.update {
                    it.copy(
                        viewMode = prefs.viewMode,
                        sortOrder = prefs.sortOrder,
                        timestampFormat = prefs.timestampFormat,
                        refreshControls = prefs.refreshControls,
                        heroDismissed = prefs.heroDismissed,
                    )
                }
                recomputeVisible()
            }
        }
        viewModelScope.launch {
            container.remoteRepository.connections.collect { connections ->
                _state.update { it.copy(storageConnections = connections.filter { connection -> connection.isStorageCardSource() }) }
            }
        }
        viewModelScope.launch {
            queue.trashItems.collect { items -> _state.update { it.copy(trashItems = items) } }
        }
        viewModelScope.launch {
            var previous = emptyMap<Long, OperationStatus>()
            queue.operations.collect { operations ->
                val current = operations.associate { it.id to it.status }
                val filesMayHaveChanged = current.any { (id, status) -> status == OperationStatus.DONE && previous[id] != OperationStatus.DONE }
                previous = current
                if (filesMayHaveChanged) {
                    local.invalidateCategoryCache()
                    _state.update { it.copy(roots = local.storageRoots()) }
                    val place = _state.value.currentPlace
                    if (place !is BrowsePlace.Home) launchLoad(place, resetFilter = false, forceCategory = true)
                    loadCategorySummary(force = true)
                }
            }
        }
        loadCategorySummary(force = false)
    }

    // ---- Navigation -------------------------------------------------------------------------

    fun refreshAccess() {
        _state.update { it.copy(accessGranted = container.hasFullAccess(), roots = local.storageRoots()) }
    }

    fun refresh() {
        refreshAccess()
        _state.update { it.copy(refreshing = true) }
        val place = _state.value.currentPlace
        if (place is BrowsePlace.Home) loadCategorySummary(force = true) else launchLoad(place, resetFilter = false, forceCategory = true)
    }

    fun goHome() {
        loadJob?.cancel()
        _state.update {
            it.copy(
                stack = listOf(BrowsePlace.Home),
                entries = emptyList(),
                visibleEntries = emptyList(),
                availableFilters = listOf(FileFilter.ALL, FileFilter.UNSORTED),
                selectedFilter = FileFilter.ALL,
                selectedPaths = emptySet(),
                loading = false,
                refreshing = false,
                error = null,
                accessGranted = container.hasFullAccess(),
                roots = local.storageRoots(),
            )
        }
        loadCategorySummary(force = false)
    }

    fun openDirectory(path: String, title: String? = null) {
        val normalized = File(path).absolutePath
        _state.update { current ->
            current.copy(
                stack = current.stack + BrowsePlace.Directory(normalized),
                entries = emptyList(),
                visibleEntries = emptyList(),
                selectedFilter = FileFilter.ALL,
                selectedPaths = emptySet(),
                refreshing = false,
                error = null,
                accessGranted = container.hasFullAccess(),
            )
        }
        if (title != null) _state.update { it.copy(roots = it.roots) }
        launchLoad(BrowsePlace.Directory(normalized), resetFilter = true, forceCategory = false)
    }

    /**
     * Navigates to an absolute local directory typed by the user. Validates that the path exists
     * and is a folder before replacing the stack with its ancestor chain.
     */
    fun openDirectoryByInput(rawPath: String): Boolean {
        val input = rawPath.trim()
        if (input.isEmpty()) {
            container.messages.show("Enter a folder path.")
            return false
        }
        val normalized = runCatching { File(input).absoluteFile.normalize().path }.getOrDefault(input)
        val target = File(normalized)
        if (!target.exists()) {
            container.messages.show("Folder not found: $normalized")
            return false
        }
        if (!target.isDirectory) {
            container.messages.show("That path is a file, not a folder: $normalized")
            return false
        }
        openDirectoryByPath(normalized)
        return true
    }

    /** Jumps from the current folder to the root of the storage volume that contains it. */
    fun goToStorageRoot() {
        val root = _state.value.currentStorageRoot ?: return
        if (_state.value.currentDirectoryPath == root.path) return
        openDirectoryByPath(root.path)
    }

    /** Opens a folder with its ancestor stack so Up walks back toward the storage root. */
    fun openDirectoryByPath(path: String) {
        val stack = buildStackForPath(path)
        val destination = stack.last()
        _state.update {
            it.copy(
                stack = stack,
                entries = emptyList(),
                visibleEntries = emptyList(),
                selectedFilter = FileFilter.ALL,
                selectedPaths = emptySet(),
                refreshing = false,
                error = null,
                accessGranted = container.hasFullAccess(),
                roots = local.storageRoots(),
            )
        }
        launchLoad(destination, resetFilter = true, forceCategory = false)
    }

    fun openCategory(category: QuickCategory) {
        if (category == QuickCategory.DOWNLOADS) {
            openDirectory(local.downloadsDirectory().absolutePath)
            return
        }
        _state.update { current ->
            current.copy(
                stack = current.stack + BrowsePlace.Category(category),
                entries = emptyList(),
                visibleEntries = emptyList(),
                selectedFilter = FileFilter.ALL,
                selectedPaths = emptySet(),
                refreshing = false,
                error = null,
                accessGranted = container.hasFullAccess(),
            )
        }
        launchLoad(BrowsePlace.Category(category), resetFilter = true, forceCategory = false)
    }

    fun navigateUp() {
        val current = _state.value
        if (current.isSelectionMode) {
            clearSelection()
            return
        }
        if (current.stack.size <= 1) return
        val newStack = current.stack.dropLast(1)
        _state.update {
            it.copy(
                stack = newStack,
                entries = emptyList(),
                visibleEntries = emptyList(),
                selectedFilter = FileFilter.ALL,
                selectedPaths = emptySet(),
                refreshing = false,
                error = null,
            )
        }
        launchLoad(newStack.last(), resetFilter = true, forceCategory = false)
    }

    private fun buildStackForPath(path: String): List<BrowsePlace> {
        val target = runCatching { File(path).canonicalPath }.getOrDefault(File(path).absolutePath)
        val roots = local.storageRoots()
        val root = roots.firstOrNull { target == it.path || target.startsWith(it.path + File.separator) }
            ?: return listOf(BrowsePlace.Home, BrowsePlace.Directory(File(path).absolutePath))
        val relative = target.removePrefix(root.path).trimStart('/')
        if (relative.isEmpty()) return listOf(BrowsePlace.Home, BrowsePlace.Directory(root.path))
        val stack = mutableListOf<BrowsePlace>(BrowsePlace.Home, BrowsePlace.Directory(root.path))
        var current = root.path
        for (part in relative.split('/').filter { it.isNotEmpty() }) {
            current = "$current/$part"
            stack.add(BrowsePlace.Directory(current))
        }
        return stack
    }

    private fun launchLoad(place: BrowsePlace, resetFilter: Boolean, forceCategory: Boolean) {
        loadJob?.cancel()
        if (place is BrowsePlace.Home) {
            _state.update { it.copy(loading = false, refreshing = false, error = null) }
            return
        }
        loadJob = viewModelScope.launch {
            _state.update { current ->
                if (current.currentPlace == place) current.copy(loading = true, error = null, selectedPaths = emptySet()) else current
            }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    when (place) {
                        is BrowsePlace.Directory -> local.listDirectory(place.path)
                        is BrowsePlace.Category -> if (place.category.isVirtualCollection) {
                            local.categoryEntries(place.category, force = forceCategory)
                        } else {
                            emptyList()
                        }
                        BrowsePlace.Home -> emptyList()
                    }
                }
            }
            result.onSuccess { loaded ->
                if (_state.value.currentPlace == place) {
                    _state.update {
                        it.copy(
                            entries = loaded,
                            loading = false,
                            refreshing = false,
                            error = null,
                            selectedPaths = emptySet(),
                            selectedFilter = if (resetFilter) FileFilter.ALL else it.selectedFilter,
                        )
                    }
                    recomputeVisible()
                    if (place is BrowsePlace.Category && place.category == QuickCategory.TRASH) {
                        viewModelScope.launch { runCatching { queue.purgeExpiredTrash() } }
                    }
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                if (_state.value.currentPlace == place) {
                    _state.update {
                        it.copy(
                            entries = emptyList(),
                            visibleEntries = emptyList(),
                            availableFilters = listOf(FileFilter.ALL, FileFilter.UNSORTED),
                            loading = false,
                            refreshing = false,
                            error = friendlyError(error),
                        )
                    }
                }
            }
        }
    }

    // ---- Home overview ----------------------------------------------------------------------

    private fun loadCategorySummary(force: Boolean) {
        viewModelScope.launch {
            val summary = runCatching { withContext(Dispatchers.IO) { local.categorySummary(force) } }.getOrNull()
            val downloadsCount = runCatching { withContext(Dispatchers.IO) { local.listDirectory(local.downloadsDirectory()).size } }.getOrNull() ?: 0
            _state.update { it.copy(categorySummary = summary ?: it.categorySummary, downloadsCount = downloadsCount, refreshing = false) }
        }
    }

    // ---- Filtering, sorting, view mode, selection -------------------------------------------

    private fun recomputeVisible() {
        val current = _state.value
        val filters = FileClassifier.availableFilters(
            entries = current.entries,
            pinnedKeys = current.pinnedKeys,
            alwaysShowUnsorted = current.currentPlace is BrowsePlace.Directory,
        )
        val filter = current.selectedFilter.takeIf { it in filters } ?: FileFilter.ALL
        val visible = filterAndSortEntries(current.entries, filter, current.sortOrder, current.pinnedKeys)
        val existing = current.entries.mapTo(mutableSetOf()) { it.path }
        _state.update {
            it.copy(
                availableFilters = filters,
                selectedFilter = filter,
                visibleEntries = visible,
                selectedPaths = it.selectedPaths.intersect(existing),
            )
        }
    }

    fun setFilter(filter: FileFilter) {
        _state.update { it.copy(selectedFilter = filter) }
        recomputeVisible()
    }

    fun chooseSort(field: SortField) {
        val current = _state.value.sortOrder
        val next = if (current.field == field) {
            current.copy(direction = if (current.direction == SortDirection.ASCENDING) SortDirection.DESCENDING else SortDirection.ASCENDING)
        } else {
            SortOrder(field = field, direction = SortDirection.ASCENDING)
        }
        _state.update { it.copy(sortOrder = next) }
        recomputeVisible()
        viewModelScope.launch { settings.setSortOrder(next) }
    }

    fun setSortOrder(order: SortOrder) {
        _state.update { it.copy(sortOrder = order) }
        recomputeVisible()
        viewModelScope.launch { settings.setSortOrder(order) }
    }

    fun setViewMode(mode: ViewMode) {
        _state.update { it.copy(viewMode = mode) }
        viewModelScope.launch { settings.setViewMode(mode) }
    }

    fun dismissHero() {
        if (!_state.value.accessGranted) return
        _state.update { it.copy(heroDismissed = true) }
        viewModelScope.launch { settings.setHeroDismissed(true) }
    }

    fun toggleSelection(path: String) {
        _state.update { current ->
            val selected = if (path in current.selectedPaths) current.selectedPaths - path else current.selectedPaths + path
            current.copy(selectedPaths = selected)
        }
    }

    fun startSelection(path: String) {
        _state.update { current ->
            if (current.entries.none { it.path == path }) current else current.copy(selectedPaths = current.selectedPaths + path)
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedPaths = emptySet()) }
    }

    fun selectAllVisible() {
        _state.update { it.copy(selectedPaths = it.visibleEntries.mapTo(mutableSetOf()) { entry -> entry.path }) }
    }

    // ---- Opening ----------------------------------------------------------------------------

    fun openEntry(entry: FileEntry) {
        if (entry.isDirectory) {
            openDirectory(entry.path)
        } else if (entry.kind == FileKind.ARCHIVE || ArchiveFormat.detect(entry.name) != null) {
            _events.tryEmit(BrowseEvent.OpenArchive(entry.path))
        } else {
            _events.tryEmit(BrowseEvent.OpenViewer(entry.path))
        }
    }

    fun openEditorFor(entry: FileEntry) {
        if (!entry.isDirectory && FileClassifier.supportsTextEditor(entry.name)) {
            _events.tryEmit(BrowseEvent.OpenEditor(entry.path))
        } else {
            container.messages.show("Only text and code files can be edited here.")
        }
    }

    // ---- Creation ---------------------------------------------------------------------------

    fun createFolder(rawName: String) {
        val directory = (_state.value.currentPlace as? BrowsePlace.Directory)?.path ?: return
        viewModelScope.launch {
            runCatching { local.createDirectory(File(directory), rawName) }
                .onSuccess { folder ->
                    container.messages.show("Created folder ${folder.name}")
                    local.invalidateCategoryCache()
                    launchLoad(_state.value.currentPlace, resetFilter = false, forceCategory = true)
                    loadCategorySummary(force = true)
                }
                .onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    fun createFile(rawName: String, templateId: String) {
        val directory = (_state.value.currentPlace as? BrowsePlace.Directory)?.path ?: return
        val template = FileTemplates.byId(templateId)
        viewModelScope.launch {
            runCatching { local.createFile(File(directory), rawName, template) }
                .onSuccess { file ->
                    container.messages.show("Created ${file.name}")
                    local.invalidateCategoryCache()
                    _state.update { it.copy(selectedFilter = FileFilter.ALL) }
                    launchLoad(_state.value.currentPlace, resetFilter = false, forceCategory = false)
                    _events.tryEmit(BrowseEvent.OpenEditor(file.absolutePath))
                }
                .onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    // ---- Staging operations in the queue ----------------------------------------------------

    fun stageTransfer(type: OperationType, entries: List<FileEntry>, destinationDir: String) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                entries.forEach { entry ->
                    queue.stage(type = type, sources = listOf(entry.path), destinationPath = destinationDir)
                }
            }.onSuccess {
                val verb = when (type) {
                    OperationType.COPY -> "Copy"
                    OperationType.CUT -> "Cut"
                    else -> "Move"
                }
                container.messages.show("Staged ${entries.size} $verb action${if (entries.size == 1) "" else "s"} · review in Queue")
                clearSelection()
            }.onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    fun stageRename(entry: FileEntry, newName: String) {
        viewModelScope.launch {
            runCatching { queue.stage(type = OperationType.RENAME, sources = listOf(entry.path), newName = newName.trim()) }
                .onSuccess {
                    container.messages.show("Staged rename · review in Queue")
                    clearSelection()
                }
                .onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    fun stageDelete(entries: List<FileEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                entries.forEach { entry -> queue.stage(type = OperationType.DELETE, sources = listOf(entry.path)) }
            }.onSuccess {
                container.messages.show("Staged ${entries.size} delete action${if (entries.size == 1) "" else "s"} · run Queue to move to Trash")
                clearSelection()
            }.onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    fun stageCompress(entries: List<FileEntry>, rawArchiveName: String, format: ArchiveFormat, destinationDir: String) {
        if (entries.isEmpty()) return
        val archiveName = ArchiveFormat.withFormatExtension(rawArchiveName, format)
        val target = File(destinationDir, archiveName).absolutePath
        viewModelScope.launch {
            runCatching {
                queue.stage(
                    type = OperationType.COMPRESS,
                    sources = entries.map { it.path },
                    destinationPath = target,
                    archiveFormat = format,
                )
            }.onSuccess {
                container.messages.show("Staged compress to $archiveName · review in Queue")
                clearSelection()
            }.onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    // ---- Pins -------------------------------------------------------------------------------

    fun togglePin(entry: FileEntry) {
        viewModelScope.launch {
            runCatching {
                bookmarks.toggle(
                    name = entry.name,
                    path = entry.path,
                    remoteId = entry.remoteId,
                    parentPath = null,
                    isDirectory = entry.isDirectory,
                    kind = entry.kind,
                )
            }.onSuccess { pinned ->
                container.messages.show(if (pinned) "Pinned ${entry.name}" else "Unpinned ${entry.name}")
            }.onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    fun togglePinCurrentFolder() {
        val place = _state.value.currentPlace as? BrowsePlace.Directory ?: return
        viewModelScope.launch {
            val name = local.storageRoots().firstOrNull { it.path == place.path }?.label ?: File(place.path).name.ifEmpty { place.path }
            runCatching {
                bookmarks.toggle(
                    name = name,
                    path = place.path,
                    remoteId = null,
                    parentPath = null,
                    isDirectory = true,
                    kind = FileKind.FOLDER,
                )
            }.onSuccess { pinned ->
                container.messages.show(if (pinned) "Pinned $name" else "Unpinned $name")
            }.onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    // ---- Trash ------------------------------------------------------------------------------

    fun restoreTrash(item: TrashItem) {
        viewModelScope.launch {
            queue.restoreTrash(item.id)
                .onSuccess {
                    container.messages.show("Restored ${item.name} to ${File(item.originalPath).parent ?: "its original folder"}")
                    local.invalidateCategoryCache()
                    val place = _state.value.currentPlace
                    if (place !is BrowsePlace.Home && place !is BrowsePlace.Category || (place is BrowsePlace.Category && place.category.isVirtualCollection)) {
                        launchLoad(place, resetFilter = false, forceCategory = true)
                    }
                    loadCategorySummary(force = true)
                }
                .onFailure { container.messages.show(it.message ?: "Could not restore the item.") }
        }
    }

    fun deleteTrashItem(item: TrashItem) {
        viewModelScope.launch {
            queue.deleteTrashItem(item.id)
                .onSuccess { container.messages.show("Permanently deleted ${item.name}") }
                .onFailure { container.messages.show(it.message ?: "Could not delete the item.") }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            runCatching { queue.emptyTrash() }
                .onSuccess { count -> container.messages.show(if (count == 0) "Trash is already empty" else "Permanently deleted $count item${if (count == 1) "" else "s"}") }
                .onFailure { container.messages.show(it.message ?: "Could not empty Trash.") }
        }
    }

    private fun friendlyError(error: Throwable): String = when (error) {
        is SecurityException -> "Permission denied. Grant All files access in Settings."
        else -> error.message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
    }
}
