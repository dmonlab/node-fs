package com.dmonlab.nodefs.ui.network

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.data.ArchiveFormat
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.FileOps
import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.RemoteCrumb
import com.dmonlab.nodefs.data.model.RefreshControls
import com.dmonlab.nodefs.data.model.SortOrder
import com.dmonlab.nodefs.data.model.TimestampFormat
import com.dmonlab.nodefs.data.remote.RemoteType
import com.dmonlab.nodefs.data.remote.friendlyRemoteError
import com.dmonlab.nodefs.data.remote.joinRemotePath
import com.dmonlab.nodefs.data.remote.normalizeRemotePath
import com.dmonlab.nodefs.data.remote.remoteType
import com.dmonlab.nodefs.data.remote.startPath
import com.dmonlab.nodefs.data.sortEntries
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
import java.security.MessageDigest
import java.util.Locale

data class RemoteUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val connectionName: String = "",
    val type: RemoteType? = null,
    val crumbs: List<RemoteCrumb> = emptyList(),
    val entries: List<FileEntry> = emptyList(),
    val pinnedKeys: Set<String> = emptySet(),
    val busyPath: String? = null,
    val busyLabel: String? = null,
    val refreshing: Boolean = false,
    val timestampFormat: TimestampFormat = TimestampFormat.DATE_ONLY,
    val refreshControls: RefreshControls = RefreshControls.PULL_ONLY,
    val showHiddenFiles: Boolean = false,
    val searchHistory: List<String> = emptyList(),
    val searchQuery: String = "",
    val searchRecursive: Boolean = true,
    val searchResults: List<FileEntry> = emptyList(),
    val searching: Boolean = false,
) {
    val currentPath: String get() = crumbs.lastOrNull()?.path.orEmpty()
    val canGoUp: Boolean get() = crumbs.size > 1
    val searchActive: Boolean get() = searchQuery.isNotBlank()
    val displayEntries: List<FileEntry>
        get() = when {
            searchActive -> searchResults.filter { showHiddenFiles || !it.name.startsWith(".") }
            showHiddenFiles -> entries
            else -> entries.filterNot { it.name.startsWith(".") }
        }
    val locationLabel: String
        get() = if (type == RemoteType.CLOUD) crumbs.joinToString(" / ") { it.label } else currentPath
}

sealed interface RemoteEvent {
    data class OpenViewer(val path: String, val title: String) : RemoteEvent
    data class OpenArchive(val path: String, val title: String) : RemoteEvent
}

class RemoteBrowserViewModel(
    private val container: AppContainer,
    handle: SavedStateHandle,
) : ViewModel() {
    private val repository = container.remoteRepository
    private val bookmarks = container.bookmarkRepository
    private val connectionId: Long = handle.get<Long>("id") ?: handle.get<String>("id")?.toLongOrNull() ?: -1L
    private val requestedPath: String = handle.get<String>("path").orEmpty()
    private val requestedLabel: String = handle.get<String>("label").orEmpty()
    private val initialOpenFile: String = handle.get<String>("openFile").orEmpty()
    private var autoOpenPending: Boolean = initialOpenFile.isNotBlank()
    private var connection: com.dmonlab.nodefs.data.db.RemoteConnectionEntity? = null
    private var loadJob: Job? = null
    private var searchJob: Job? = null

    private val _state = MutableStateFlow(RemoteUiState())
    val state: StateFlow<RemoteUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<RemoteEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            container.settingsStore.settings.collect { prefs ->
                _state.update {
                    it.copy(
                        timestampFormat = prefs.timestampFormat,
                        refreshControls = prefs.refreshControls,
                        showHiddenFiles = prefs.showHiddenFiles,
                        searchHistory = prefs.searchHistory,
                    )
                }
            }
        }
        viewModelScope.launch {
            bookmarks.bookmarks.collect { items ->
                val keys = items.filter { it.remoteId == connectionId }.mapTo(mutableSetOf()) { it.key }
                _state.update { it.copy(pinnedKeys = keys) }
            }
        }
        viewModelScope.launch {
            val loaded = repository.get(connectionId)
            if (loaded == null) {
                _state.update { it.copy(loading = false, error = "This connection no longer exists. It may have been removed.") }
                return@launch
            }
            connection = loaded
            val type = loaded.remoteType()
            val start = loaded.startPath()
            val baseLabel = if (type == RemoteType.CLOUD) loaded.name else start
            val crumbs = buildList {
                add(RemoteCrumb(baseLabel, start))
                if (requestedPath.isNotBlank() && requestedPath != start) {
                    val label = requestedLabel.ifBlank {
                        if (type == RemoteType.CLOUD) "Folder" else FileFormats.humanName(requestedPath)
                    }
                    add(RemoteCrumb(label, requestedPath))
                }
            }
            _state.update { it.copy(connectionName = loaded.name, type = type, crumbs = crumbs) }
            loadCurrent()
        }
    }

    fun refresh() {
        if (connection == null) return
        _state.update { it.copy(refreshing = true) }
        loadCurrent()
    }

    fun openFolder(entry: FileEntry) {
        if (!entry.isDirectory) return
        clearSearchState()
        _state.update { current ->
            current.copy(
                crumbs = current.crumbs + RemoteCrumb(entry.name, entry.path),
                entries = emptyList(),
                refreshing = false,
                error = null,
            )
        }
        loadCurrent()
    }

    fun navigateUp() {
        val current = _state.value
        if (current.crumbs.size <= 1) return
        clearSearchState()
        _state.update {
            it.copy(
                crumbs = it.crumbs.dropLast(1),
                entries = emptyList(),
                refreshing = false,
                error = null,
            )
        }
        loadCurrent()
    }

    /** Jumps straight back to the connection's start path, dropping nested breadcrumbs. */
    fun goToRoot() {
        val current = _state.value
        if (current.crumbs.size <= 1) return
        clearSearchState()
        _state.update {
            it.copy(
                crumbs = it.crumbs.take(1),
                entries = emptyList(),
                refreshing = false,
                error = null,
            )
        }
        loadCurrent()
    }

    /**
     * Navigates to a typed remote path (absolute, or relative to the current folder). Cloud SAF
     * folders use opaque document URIs, so they stay on breadcrumb navigation.
     */
    fun openPath(rawPath: String): Boolean {
        val loaded = connection ?: return false
        if (loaded.remoteType() == RemoteType.CLOUD) {
            container.messages.show("Cloud folders use breadcrumb navigation, not typed paths.")
            return false
        }
        val input = rawPath.trim()
        if (input.isEmpty()) return false
        val start = loaded.startPath()
        val target = normalizeRemotePath(
            if (input.startsWith("/")) input else joinRemotePath(_state.value.currentPath, input),
        )
        clearSearchState()
        val baseLabel = start
        val crumbs = buildList {
            add(RemoteCrumb(baseLabel, start))
            if (target != start) {
                add(RemoteCrumb(if (target == "/") "/" else FileFormats.humanName(target), target))
            }
        }
        _state.update {
            it.copy(
                crumbs = crumbs,
                entries = emptyList(),
                refreshing = false,
                error = null,
            )
        }
        loadCurrent()
        return true
    }

    private fun loadCurrent() {
        val loaded = connection ?: return
        val path = _state.value.currentPath
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    openBackend(loaded).use { backend -> backend.list(path) }
                }
            }
            result.onSuccess { items ->
                if (_state.value.currentPath != path) return@onSuccess
                val entries = sortEntries(items.map { it.toEntry(loaded.id) }, SortOrder())
                _state.update { it.copy(entries = entries, loading = false, refreshing = false, error = null) }
                if (_state.value.searchActive) scheduleSearch(immediate = true)
                if (autoOpenPending && initialOpenFile.isNotBlank()) {
                    autoOpenPending = false
                    entries.firstOrNull { it.path == initialOpenFile && !it.isDirectory }?.let { preview(it) }
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                if (_state.value.currentPath == path) {
                    _state.update {
                        it.copy(
                            entries = emptyList(),
                            loading = false,
                            refreshing = false,
                            error = friendlyRemoteError(error),
                        )
                    }
                }
                autoOpenPending = false
            }
        }
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
        if (query.isBlank()) {
            searchJob?.cancel()
            _state.update { it.copy(searchResults = emptyList(), searching = false) }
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
        if (query.isNotEmpty()) viewModelScope.launch { runCatching { container.settingsStore.addSearchHistory(query) } }
        scheduleSearch(immediate = true)
    }

    fun clearSearch() {
        submitSearch()
        setSearchQuery("")
    }

    fun clearSearchHistory() {
        viewModelScope.launch { runCatching { container.settingsStore.clearSearchHistory() } }
    }

    private fun clearSearchState() {
        searchJob?.cancel()
        _state.update { it.copy(searchQuery = "", searchResults = emptyList(), searching = false) }
    }

    private fun scheduleSearch(immediate: Boolean) {
        searchJob?.cancel()
        val current = _state.value
        val query = current.searchQuery.trim()
        val loaded = connection
        if (loaded == null || query.isEmpty()) {
            _state.update { it.copy(searchResults = emptyList(), searching = false) }
            return
        }
        val start = current.currentPath
        val recursive = current.searchRecursive
        val includeHidden = current.showHiddenFiles
        searchJob = viewModelScope.launch {
            if (!immediate) delay(250)
            _state.update { it.copy(searching = true) }
            val results = runCatching {
                withContext(Dispatchers.IO) { searchRemote(loaded, start, query, recursive, includeHidden) }
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                container.messages.show("Search failed: ${friendlyRemoteError(error)}")
                emptyList()
            }
            if (_state.value.searchQuery.trim() == query && _state.value.currentPath == start) {
                _state.update { it.copy(searchResults = results, searching = false) }
            }
        }
    }

    private fun searchRemote(
        loaded: com.dmonlab.nodefs.data.db.RemoteConnectionEntity,
        startPath: String,
        query: String,
        recursive: Boolean,
        includeHidden: Boolean,
    ): List<FileEntry> {
        val results = mutableListOf<FileEntry>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(startPath to 0)
        var visitedFolders = 0
        openBackend(loaded).use { backend ->
            while (queue.isNotEmpty() && results.size < MAX_SEARCH_RESULTS && visitedFolders < MAX_SEARCH_FOLDERS) {
                val (directory, depth) = queue.removeFirst()
                visitedFolders++
                val items = runCatching { backend.list(directory) }.getOrElse { error ->
                    if (directory == startPath) throw error
                    emptyList()
                }
                for (item in items) {
                    if (!includeHidden && item.name.startsWith(".")) continue
                    val entry = item.toEntry(loaded.id)
                    if (item.name.contains(query, ignoreCase = true)) results.add(entry)
                    if (recursive && item.isDirectory && depth < MAX_SEARCH_DEPTH) {
                        queue.add(item.path to depth + 1)
                    }
                }
            }
        }
        return results.sortedWith(compareBy<FileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

    fun preview(entry: FileEntry) {
        if (entry.isDirectory) return
        val loaded = connection ?: return
        if (_state.value.busyPath != null) return
        viewModelScope.launch {
            _state.update { it.copy(busyPath = entry.path, busyLabel = "Downloading ${entry.name} for preview…") }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val directory = File(container.app.cacheDir, "remote_previews/${loaded.id}").apply { mkdirs() }
                    val safeName = FileOps.sanitizeFileName(entry.name, isDirectory = false)
                    val target = File(directory, "${sha1Short(entry.path)}_$safeName")
                    openBackend(loaded).use { backend -> backend.download(entry.path, target) }
                    target
                }
            }
            result.onSuccess { file ->
                _state.update { it.copy(busyPath = null, busyLabel = null) }
                if (ArchiveFormat.detect(entry.name) != null) {
                    _events.tryEmit(RemoteEvent.OpenArchive(file.absolutePath, entry.name))
                } else {
                    _events.tryEmit(RemoteEvent.OpenViewer(file.absolutePath, entry.name))
                }
            }.onFailure { error ->
                _state.update { it.copy(busyPath = null, busyLabel = null) }
                container.messages.show("Couldn't download ${entry.name}: ${friendlyRemoteError(error)}")
            }
        }
    }

    fun saveToDownloads(entry: FileEntry) {
        if (entry.isDirectory) {
            container.messages.show("Choose a file to save to Downloads.")
            return
        }
        val loaded = connection ?: return
        if (_state.value.busyPath != null) return
        if (!container.hasFullAccess()) {
            container.messages.show("Grant All files access to save files into Downloads.")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busyPath = entry.path, busyLabel = "Saving ${entry.name} to Downloads…") }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val downloads = container.localRepository.downloadsDirectory()
                    if (!downloads.exists() && !downloads.mkdirs()) throw IOException("The Downloads folder isn't available.")
                    val target = FileOps.uniqueChild(downloads, entry.name, isDirectory = false)
                    try {
                        openBackend(loaded).use { backend -> backend.download(entry.path, target) }
                    } catch (error: Throwable) {
                        target.delete()
                        throw error
                    }
                    container.localRepository.scanMedia(listOf(target.absolutePath))
                    target
                }
            }
            result.onSuccess { target ->
                _state.update { it.copy(busyPath = null, busyLabel = null) }
                container.messages.show("Saved to Downloads/${target.name}")
            }.onFailure { error ->
                _state.update { it.copy(busyPath = null, busyLabel = null) }
                container.messages.show("Couldn't save ${entry.name}: ${friendlyRemoteError(error)}")
            }
        }
    }

    fun togglePin(entry: FileEntry) {
        val loaded = connection ?: return
        val currentFolder = _state.value.currentPath
        viewModelScope.launch {
            runCatching {
                bookmarks.toggle(
                    name = entry.name,
                    path = entry.path,
                    remoteId = loaded.id,
                    parentPath = currentFolder,
                    isDirectory = entry.isDirectory,
                    kind = entry.kind,
                )
            }.onSuccess { pinned ->
                container.messages.show(if (pinned) "Pinned ${entry.name}" else "Unpinned ${entry.name}")
            }.onFailure { container.messages.show(it.message ?: "Could not update pins.") }
        }
    }

    private fun openBackend(loaded: com.dmonlab.nodefs.data.db.RemoteConnectionEntity) =
        repository.openBackend(loaded) { fingerprint -> repository.rememberHostKeyAsync(loaded.id, fingerprint) }

    private fun sha1Short(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        return digest.take(6).joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
    }

    private companion object {
        const val MAX_SEARCH_RESULTS = 200
        const val MAX_SEARCH_FOLDERS = 120
        const val MAX_SEARCH_DEPTH = 8
    }
}
