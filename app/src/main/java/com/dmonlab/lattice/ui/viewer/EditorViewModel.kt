package com.dmonlab.lattice.ui.viewer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmonlab.lattice.AppContainer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class EditorUiState(
    val path: String = "",
    val fileName: String = "",
    val text: String = "",
    val originalText: String = "",
    val loading: Boolean = true,
    val loadError: String? = null,
    val saving: Boolean = false,
) {
    val dirty: Boolean get() = !loading && loadError == null && text != originalText
    val lineCount: Int get() = text.count { it == '\n' } + 1
    val charCount: Int get() = text.length
}

sealed interface EditorEvent {
    data class Saved(val fileName: String) : EditorEvent
    data class Message(val text: String) : EditorEvent
}

class EditorViewModel(
    private val container: AppContainer,
    handle: SavedStateHandle,
) : ViewModel() {
    private val local = container.localRepository
    val path: String = handle.get<String>("path").orEmpty()

    private val _state = MutableStateFlow(EditorUiState(path = path, fileName = File(path).name.ifBlank { "Untitled" }))
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<EditorEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            runCatching { local.readText(path) }
                .onSuccess { text ->
                    _state.update { it.copy(text = text, originalText = text, loading = false) }
                }
                .onFailure { error ->
                    _state.update { it.copy(loading = false, loadError = error.message ?: "Couldn't open this file.") }
                    _events.tryEmit(EditorEvent.Message(error.message ?: "Couldn't open this file."))
                }
        }
    }

    fun onTextChange(value: String) {
        _state.update { it.copy(text = value) }
    }

    fun revert() {
        _state.update { it.copy(text = it.originalText) }
    }

    fun save() {
        val current = _state.value
        if (current.loading || current.saving || current.loadError != null) return
        if (!current.dirty) {
            _events.tryEmit(EditorEvent.Message("No changes to save"))
            return
        }
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            runCatching { local.saveText(current.path, current.text) }
                .onSuccess { saved ->
                    _state.update {
                        it.copy(
                            saving = false,
                            originalText = current.text,
                            path = saved.absolutePath,
                        )
                    }
                    _events.tryEmit(EditorEvent.Saved(saved.name))
                }
                .onFailure { error ->
                    _state.update { it.copy(saving = false) }
                    _events.tryEmit(EditorEvent.Message(error.message ?: "Couldn't save the file."))
                }
        }
    }
}
