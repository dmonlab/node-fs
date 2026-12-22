package com.dmonlab.nodefs.ui.archive

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.data.ArchiveEntryInfo
import com.dmonlab.nodefs.data.ArchiveListing
import com.dmonlab.nodefs.data.ArchivePasswordRequiredException
import com.dmonlab.nodefs.data.ApkInspector
import com.dmonlab.nodefs.data.FileOps
import com.dmonlab.nodefs.data.model.ApkInfo
import com.dmonlab.nodefs.data.model.OperationType
import com.dmonlab.nodefs.data.model.TimestampFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale

data class ArchiveUiState(
    val path: String = "",
    val displayName: String = "",
    val loading: Boolean = true,
    val error: String? = null,
    val listing: ArchiveListing? = null,
    val previewingPath: String? = null,
    val apkInfo: ApkInfo? = null,
    val editing: Boolean = false,
    val passwordPrompt: Boolean = false,
    val passwordError: String? = null,
    val timestampFormat: TimestampFormat = TimestampFormat.DATE_ONLY,
)

sealed interface ArchiveEvent {
    data class OpenPreview(val path: String, val title: String) : ArchiveEvent
}

class ArchiveBrowserViewModel(
    private val container: AppContainer,
    handle: SavedStateHandle,
) : ViewModel() {
    val path: String = handle.get<String>("path").orEmpty()
    private val titleArg: String = handle.get<String>("title").orEmpty()
    private var archivePassword: String? = null

    private val _state = MutableStateFlow(
        ArchiveUiState(
            path = path,
            displayName = titleArg.ifBlank { File(path).name },
        ),
    )
    val state: StateFlow<ArchiveUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<ArchiveEvent>(extraBufferCapacity = 4)
    val events = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            container.settingsStore.settings.collect { prefs ->
                _state.update { it.copy(timestampFormat = prefs.timestampFormat) }
            }
        }
        load()
    }

    fun load() {
        loadArchive(archivePassword, fromPrompt = false)
    }

    fun submitPassword(password: String) {
        if (password.isEmpty()) return
        loadArchive(password, fromPrompt = true)
    }

    fun dismissPasswordPrompt() {
        _state.update {
            it.copy(
                passwordPrompt = false,
                error = "This archive is password-protected. Tap Try again to enter its password.",
            )
        }
    }

    private fun loadArchive(password: String?, fromPrompt: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, passwordError = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val archive = File(path)
                    val listing = container.archiveManager.listing(archive, password)
                    val apk = if (path.lowercase().endsWith(".apk")) ApkInspector.inspect(container.app, path) else null
                    listing to apk
                }
            }.onSuccess { (listing, apk) ->
                archivePassword = password
                _state.update {
                    it.copy(
                        loading = false,
                        listing = listing,
                        apkInfo = apk,
                        error = null,
                        passwordPrompt = false,
                        passwordError = null,
                    )
                }
            }.onFailure { error ->
                if (fromPrompt) archivePassword = null
                _state.update {
                    when {
                        error is ArchivePasswordRequiredException -> it.copy(
                            loading = false,
                            listing = null,
                            error = null,
                            passwordPrompt = true,
                            passwordError = null,
                        )
                        fromPrompt -> it.copy(
                            loading = false,
                            listing = null,
                            error = null,
                            passwordPrompt = true,
                            passwordError = "Wrong password, or this archive can't be opened.",
                        )
                        else -> it.copy(
                            loading = false,
                            listing = null,
                            error = error.message ?: "This archive couldn't be opened.",
                            passwordPrompt = false,
                        )
                    }
                }
            }
        }
    }

    fun preview(entry: ArchiveEntryInfo) {
        if (_state.value.previewingPath != null) return
        if (entry.size > MAX_PREVIEW_BYTES) {
            container.messages.show("This entry is too large to preview (${entry.size / (1024 * 1024)} MB). Extract it instead.")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(previewingPath = entry.path) }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val archive = File(path)
                    val directory = File(container.app.cacheDir, "archive_previews/${sha1(path).take(12)}").apply { mkdirs() }
                    val name = entry.path.substringAfterLast('/').ifBlank { "entry" }
                    val safeName = FileOps.sanitizeFileName(name, isDirectory = false)
                    val target = File(directory, "${sha1(entry.path).take(8)}_$safeName")
                    container.archiveManager.extractEntry(archive, entry.path, target, archivePassword)
                    target
                }
            }
            result.onSuccess { file ->
                _state.update { it.copy(previewingPath = null) }
                _events.tryEmit(ArchiveEvent.OpenPreview(file.absolutePath, entry.path.substringAfterLast('/').ifBlank { entry.path }))
            }.onFailure { error ->
                if (error is ArchivePasswordRequiredException) {
                    _state.update { it.copy(previewingPath = null, passwordPrompt = true, passwordError = null) }
                } else {
                    _state.update { it.copy(previewingPath = null) }
                }
                container.messages.show("Couldn't preview ${entry.path.substringAfterLast('/')}: ${error.message ?: "unknown error"}")
            }
        }
    }

    fun stageExtract(destinationDir: String) {
        viewModelScope.launch {
            runCatching {
                container.queueRepository.stage(
                    type = OperationType.EXTRACT,
                    sources = listOf(path),
                    destinationPath = destinationDir,
                    archivePassword = archivePassword,
                )
            }.onSuccess {
                container.messages.show("Staged extraction to ${File(destinationDir).name.ifBlank { destinationDir }} · run Queue to extract")
            }.onFailure { error ->
                container.messages.show(error.message ?: "Could not stage the extraction.")
            }
        }
    }

    fun onMessage(message: String) {
        container.messages.show(message)
    }

    fun addOrReplaceZipEntry(source: File, entryName: String) {
        if (_state.value.editing) return
        viewModelScope.launch {
            _state.update { it.copy(editing = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    container.archiveManager.addOrReplaceZipEntry(File(path), source, entryName)
                }
            }.onSuccess {
                container.messages.show("Saved $entryName to the archive")
                _state.update { it.copy(editing = false) }
                load()
            }.onFailure { error ->
                _state.update { it.copy(editing = false) }
                container.messages.show(error.message ?: "Couldn't update the archive.")
            }
        }
    }

    fun deleteZipEntry(entry: ArchiveEntryInfo) {
        if (_state.value.editing) return
        viewModelScope.launch {
            _state.update { it.copy(editing = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    container.archiveManager.deleteZipEntry(File(path), entry.path)
                }
            }.onSuccess {
                container.messages.show("Removed ${entry.path} from the archive")
                _state.update { it.copy(editing = false) }
                load()
            }.onFailure { error ->
                _state.update { it.copy(editing = false) }
                container.messages.show(error.message ?: "Couldn't remove that entry.")
            }
        }
    }

    fun renameZipEntry(entry: ArchiveEntryInfo, newPath: String) {
        if (_state.value.editing) return
        val cleaned = newPath.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(editing = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    container.archiveManager.renameZipEntry(File(path), entry.path, cleaned)
                }
            }.onSuccess {
                container.messages.show("Renamed archive entry to $cleaned")
                _state.update { it.copy(editing = false) }
                load()
            }.onFailure { error ->
                _state.update { it.copy(editing = false) }
                container.messages.show(error.message ?: "Couldn't rename that entry.")
            }
        }
    }

    private fun sha1(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
    }

    companion object {
        private const val MAX_PREVIEW_BYTES = 60L * 1024L * 1024L
    }
}
