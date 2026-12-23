package com.dmonlab.nodefs.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.data.ArchiveFormat
import com.dmonlab.nodefs.data.FileCipher
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.FileOps
import com.dmonlab.nodefs.data.FileTemplates
import com.dmonlab.nodefs.data.filterAndSortEntries
import com.dmonlab.nodefs.data.searchEntries
import com.dmonlab.nodefs.data.db.RemoteConnectionEntity
import com.dmonlab.nodefs.data.model.Bookmark
import com.dmonlab.nodefs.data.model.BrowsePlace
import com.dmonlab.nodefs.data.model.BrowseTab
import com.dmonlab.nodefs.data.model.CategorySummary
import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.FileFilter
import com.dmonlab.nodefs.data.model.FileKind
import com.dmonlab.nodefs.data.model.OperationStatus
import com.dmonlab.nodefs.data.model.OperationType
import com.dmonlab.nodefs.data.model.QuickCategory
import com.dmonlab.nodefs.data.model.RecentLocation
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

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
    val showHiddenFiles: Boolean = false,
    val recentLocations: List<RecentLocation> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val tabs: List<BrowseTab> = listOf(BrowseTab(1L, listOf(BrowsePlace.Home))),
    val activeTabId: Long = 1L,
    val searchQuery: String = "",
    val searchRecursive: Boolean = true,
    val searchResults: List<FileEntry> = emptyList(),
    val searching: Boolean = false,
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
    val selectedEntries: List<FileEntry>
        get() = (entries + searchResults).distinctBy { it.path }.filter { it.path in selectedPaths }
    val searchActive: Boolean get() = searchQuery.isNotBlank()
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
    private var searchJob: Job? = null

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
                        showHiddenFiles = prefs.showHiddenFiles,
                        recentLocations = prefs.recentLocations,
                        searchHistory = prefs.searchHistory,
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
        if (place is BrowsePlace.Home) {
            loadCategorySummary(force = true)
            if (_state.value.searchActive) scheduleSearch(immediate = true)
        } else {
            launchLoad(place, resetFilter = false, forceCategory = true)
        }
    }

    fun goHome() {
        loadJob?.cancel()
        clearSearchState()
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
        syncActiveTab()
        loadCategorySummary(force = false)
    }

    fun openDirectory(path: String, title: String? = null) {
        val normalized = File(path).absolutePath
        clearSearchState()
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
        syncActiveTab()
        if (title != null) _state.update { it.copy(roots = it.roots) }
        val label = title ?: local.storageRoots().firstOrNull { it.path == normalized }?.label
            ?: File(normalized).name.ifEmpty { normalized }
        recordRecent(RecentLocation("directory", normalized, label))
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
        clearSearchState()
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
        syncActiveTab()
        val normalized = File(path).absolutePath
        val label = local.storageRoots().firstOrNull { it.path == normalized }?.label
            ?: File(normalized).name.ifEmpty { normalized }
        recordRecent(RecentLocation("directory", normalized, label))
        launchLoad(destination, resetFilter = true, forceCategory = false)
    }

    fun openCategory(category: QuickCategory) {
        if (category == QuickCategory.DOWNLOADS) {
            openDirectory(local.downloadsDirectory().absolutePath)
            return
        }
        clearSearchState()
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
        syncActiveTab()
        recordRecent(RecentLocation("category", category.name, category.title))
        launchLoad(BrowsePlace.Category(category), resetFilter = true, forceCategory = false)
    }

    fun navigateUp() {
        val current = _state.value
        if (current.isSelectionMode) {
            clearSelection()
            return
        }
        if (current.stack.size <= 1) return
        clearSearchState()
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
        syncActiveTab()
        launchLoad(newStack.last(), resetFilter = true, forceCategory = false)
    }

    // ---- Tabs and recents -------------------------------------------------------------------

    private fun syncActiveTab() {
        val stack = _state.value.stack
        _state.update { current ->
            current.copy(
                tabs = current.tabs.map { tab ->
                    if (tab.id == current.activeTabId) tab.copy(stack = stack) else tab
                },
            )
        }
    }

    fun newTab() {
        val current = _state.value
        val nextId = (current.tabs.maxOfOrNull { it.id } ?: 0L) + 1L
        val tab = BrowseTab(nextId, listOf(BrowsePlace.Home))
        clearSearchState()
        _state.update {
            it.copy(
                tabs = it.tabs + tab,
                activeTabId = nextId,
                stack = listOf(BrowsePlace.Home),
                entries = emptyList(),
                visibleEntries = emptyList(),
                availableFilters = listOf(FileFilter.ALL, FileFilter.UNSORTED),
                selectedFilter = FileFilter.ALL,
                selectedPaths = emptySet(),
                loading = false,
                refreshing = false,
                error = null,
            )
        }
        loadCategorySummary(force = false)
    }

    fun selectTab(id: Long) {
        val current = _state.value
        if (id == current.activeTabId) return
        val target = current.tabs.firstOrNull { it.id == id } ?: return
        clearSearchState()
        _state.update {
            it.copy(
                tabs = it.tabs.map { tab ->
                    if (tab.id == current.activeTabId) tab.copy(stack = current.stack) else tab
                },
                activeTabId = id,
                stack = target.stack,
                entries = emptyList(),
                visibleEntries = emptyList(),
                availableFilters = listOf(FileFilter.ALL, FileFilter.UNSORTED),
                selectedFilter = FileFilter.ALL,
                selectedPaths = emptySet(),
                loading = false,
                refreshing = false,
                error = null,
            )
        }
        val place = target.stack.lastOrNull() ?: BrowsePlace.Home
        if (place == BrowsePlace.Home) loadCategorySummary(force = false) else launchLoad(place, resetFilter = true, forceCategory = false)
    }

    fun closeTab(id: Long) {
        val current = _state.value
        if (current.tabs.size <= 1) return
        val remaining = current.tabs.filterNot { it.id == id }
        if (id != current.activeTabId) {
            _state.update { it.copy(tabs = remaining) }
            return
        }
        val next = remaining.last()
        clearSearchState()
        _state.update {
            it.copy(
                tabs = remaining,
                activeTabId = next.id,
                stack = next.stack,
                entries = emptyList(),
                visibleEntries = emptyList(),
                availableFilters = listOf(FileFilter.ALL, FileFilter.UNSORTED),
                selectedFilter = FileFilter.ALL,
                selectedPaths = emptySet(),
                loading = false,
                refreshing = false,
                error = null,
            )
        }
        val place = next.stack.lastOrNull() ?: BrowsePlace.Home
        if (place == BrowsePlace.Home) loadCategorySummary(force = false) else launchLoad(place, resetFilter = true, forceCategory = false)
    }

    fun openRecent(location: RecentLocation) {
        if (location.kind == "category") {
            QuickCategory.fromName(location.value)?.let(::openCategory)
        } else {
            openDirectoryByPath(location.value)
        }
    }

    fun clearRecentLocations() {
        viewModelScope.launch { runCatching { settings.clearRecent() } }
    }

    private fun recordRecent(location: RecentLocation) {
        viewModelScope.launch { runCatching { settings.recordRecent(location) } }
    }

    // ---- Hidden files and search ------------------------------------------------------------

    fun setShowHiddenFiles(enabled: Boolean) {
        _state.update { it.copy(showHiddenFiles = enabled) }
        recomputeVisible()
        viewModelScope.launch { runCatching { settings.setShowHiddenFiles(enabled) } }
        if (_state.value.searchActive) scheduleSearch(immediate = true)
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
        if (query.isBlank()) {
            searchJob?.cancel()
            _state.update { it.copy(searchResults = emptyList(), searching = false) }
            recomputeVisible()
        } else {
            scheduleSearch(immediate = false)
        }
    }

    fun setSearchRecursive(recursive: Boolean) {
        _state.update { it.copy(searchRecursive = recursive) }
        if (_state.value.searchActive) scheduleSearch(immediate = true)
    }

    fun submitSearch() {
        val query = _state.value.searchQuery.trim()
        if (query.isNotEmpty()) viewModelScope.launch { runCatching { settings.addSearchHistory(query) } }
        scheduleSearch(immediate = true)
    }

    fun clearSearch() {
        submitSearch()
        setSearchQuery("")
    }

    fun clearSearchHistory() {
        viewModelScope.launch { runCatching { settings.clearSearchHistory() } }
    }

    private fun clearSearchState() {
        searchJob?.cancel()
        _state.update { it.copy(searchQuery = "", searchResults = emptyList(), searching = false) }
    }

    private fun scheduleSearch(immediate: Boolean) {
        searchJob?.cancel()
        val current = _state.value
        val root = current.currentDirectoryPath
        val query = current.searchQuery.trim()
        if (root == null || query.isEmpty()) {
            _state.update { it.copy(searchResults = emptyList(), searching = false) }
            recomputeVisible()
            return
        }
        val recursive = current.searchRecursive
        val includeHidden = current.showHiddenFiles
        searchJob = viewModelScope.launch {
            if (!immediate) delay(250)
            _state.update { it.copy(searching = true) }
            val results = runCatching {
                withContext(Dispatchers.IO) { searchEntries(File(root), query, recursive, includeHidden) }
            }.getOrDefault(emptyList())
            if (_state.value.searchQuery.trim() == query && _state.value.currentDirectoryPath == root) {
                _state.update { it.copy(searchResults = results, searching = false) }
                recomputeVisible()
            }
        }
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
                    if (_state.value.searchActive) scheduleSearch(immediate = true)
                    if (place is BrowsePlace.Category && place.category == QuickCategory.TRASH) {
                        viewModelScope.launch(Dispatchers.IO) { runCatching { queue.purgeExpiredTrash() } }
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
        val searchActive = current.searchActive
        val source = if (searchActive) current.searchResults else current.entries
        val base = if (current.showHiddenFiles) source else source.filterNot { it.name.startsWith(".") }
        val filters = FileClassifier.availableFilters(
            entries = base,
            pinnedKeys = current.pinnedKeys,
            alwaysShowUnsorted = current.currentPlace is BrowsePlace.Directory && !searchActive,
        )
        val filter = current.selectedFilter.takeIf { it in filters } ?: FileFilter.ALL
        val visible = filterAndSortEntries(base, filter, current.sortOrder, current.pinnedKeys)
        val existing = (current.entries + current.searchResults).mapTo(mutableSetOf()) { it.path }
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
            if ((current.entries + current.searchResults).none { it.path == path }) current else current.copy(selectedPaths = current.selectedPaths + path)
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedPaths = emptySet()) }
    }

    fun selectAllVisible() {
        _state.update { it.copy(selectedPaths = it.visibleEntries.mapTo(mutableSetOf()) { entry -> entry.path }) }
    }

    fun invertSelection() {
        _state.update { current ->
            val next = current.selectedPaths.toMutableSet()
            current.visibleEntries.forEach { entry ->
                if (!next.remove(entry.path)) next.add(entry.path)
            }
            current.copy(selectedPaths = next)
        }
    }

    // ---- Opening ----------------------------------------------------------------------------

    fun openEntry(entry: FileEntry) {
        if (entry.isDirectory) {
            openDirectory(entry.path)
        } else if (entry.kind == FileKind.ARCHIVE || entry.kind == FileKind.APK || ArchiveFormat.detect(entry.name) != null) {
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
            runCatching { withContext(Dispatchers.IO) { local.createDirectory(File(directory), rawName) } }
                .onSuccess { folder ->
                    container.messages.show("Created folder ${folder.name}")
                    local.invalidateCategoryCache()
                    launchLoad(_state.value.currentPlace, resetFilter = false, forceCategory = true)
                    loadCategorySummary(force = true)
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    container.messages.show(friendlyError(it))
                }
        }
    }

    fun createFile(rawName: String, templateId: String) {
        val directory = (_state.value.currentPlace as? BrowsePlace.Directory)?.path ?: return
        val template = FileTemplates.byId(templateId)
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { local.createFile(File(directory), rawName, template) } }
                .onSuccess { file ->
                    container.messages.show("Created ${file.name}")
                    local.invalidateCategoryCache()
                    _state.update { it.copy(selectedFilter = FileFilter.ALL) }
                    launchLoad(_state.value.currentPlace, resetFilter = false, forceCategory = false)
                    _events.tryEmit(BrowseEvent.OpenEditor(file.absolutePath))
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    container.messages.show(friendlyError(it))
                }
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

    fun stageDuplicate(entry: FileEntry) {
        viewModelScope.launch {
            runCatching { queue.stage(type = OperationType.DUPLICATE, sources = listOf(entry.path)) }
                .onSuccess {
                    container.messages.show("Staged duplicate of ${entry.name} · review in Queue")
                    clearSelection()
                }
                .onFailure { container.messages.show(friendlyError(it)) }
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

    fun stageCompress(
        entries: List<FileEntry>,
        rawArchiveName: String,
        format: ArchiveFormat,
        destinationDir: String,
        password: String = "",
    ) {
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
                    archivePassword = password.takeIf { format == ArchiveFormat.SEVEN_Z && it.isNotEmpty() },
                )
            }.onSuccess {
                container.messages.show("Staged compress to $archiveName · review in Queue")
                clearSelection()
            }.onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    // ---- Direct encryption ------------------------------------------------------------------

    fun encryptEntries(entries: List<FileEntry>, password: String) {
        val files = entries.filter { !it.isDirectory }
        if (files.isEmpty()) {
            container.messages.show("Only files can be encrypted.")
            return
        }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    files.map { entry ->
                        val source = File(entry.path)
                        if (!source.isFile) throw IOException("${entry.name} no longer exists.")
                        if (FileCipher.isEncrypted(source)) throw IOException("${source.name} is already encrypted.")
                        val parent = source.parentFile ?: throw IOException("Can't encrypt ${source.name} here.")
                        val target = FileOps.uniqueDestination(parent, FileCipher.encryptedName(source.name), isDirectory = false)
                        FileCipher.encrypt(source, target, password.toCharArray())
                        target
                    }
                }
            }.onSuccess { targets ->
                local.scanMedia(targets.map { it.absolutePath })
                container.messages.show(
                    if (targets.size == 1) "Encrypted to ${targets[0].name}" else "Encrypted ${targets.size} files to .${FileCipher.EXTENSION} copies",
                )
                refreshAfterDirectChange()
                clearSelection()
            }.onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    fun decryptEntries(entries: List<FileEntry>, password: String) {
        val files = entries.filter { !it.isDirectory }
        if (files.isEmpty()) {
            container.messages.show("Only encrypted files can be decrypted.")
            return
        }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    files.map { entry ->
                        val source = File(entry.path)
                        if (!source.isFile) throw IOException("${entry.name} no longer exists.")
                        if (!FileCipher.isEncrypted(source)) throw IOException("${source.name} isn't a Node FS encrypted file.")
                        val parent = source.parentFile ?: throw IOException("Can't decrypt ${source.name} here.")
                        val target = FileOps.uniqueDestination(parent, FileCipher.decryptedName(source.name), isDirectory = false)
                        FileCipher.decrypt(source, target, password.toCharArray())
                        target
                    }
                }
            }.onSuccess { targets ->
                local.scanMedia(targets.map { it.absolutePath })
                container.messages.show(
                    if (targets.size == 1) "Decrypted to ${targets[0].name}" else "Decrypted ${targets.size} files",
                )
                refreshAfterDirectChange()
                clearSelection()
            }.onFailure { container.messages.show(friendlyError(it)) }
        }
    }

    private fun refreshAfterDirectChange() {
        val place = _state.value.currentPlace
        if (place is BrowsePlace.Home) loadCategorySummary(force = true)
        else launchLoad(place, resetFilter = false, forceCategory = true)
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
            withContext(Dispatchers.IO) { queue.restoreTrash(item.id) }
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
            withContext(Dispatchers.IO) { queue.deleteTrashItem(item.id) }
                .onSuccess { container.messages.show("Permanently deleted ${item.name}") }
                .onFailure { container.messages.show(it.message ?: "Could not delete the item.") }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { queue.emptyTrash() } }
                .onSuccess { count -> container.messages.show(if (count == 0) "Trash is already empty" else "Permanently deleted $count item${if (count == 1) "" else "s"}") }
                .onFailure {
                    if (it is CancellationException) throw it
                    container.messages.show(it.message ?: "Could not empty Trash.")
                }
        }
    }

    private fun friendlyError(error: Throwable): String = when (error) {
        is SecurityException -> "Permission denied. Grant All files access in Settings."
        else -> error.message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
    }
}
