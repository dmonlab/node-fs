package com.dmonlab.nodefs.ui.viewer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.data.LineEnding
import com.dmonlab.nodefs.data.TextEditing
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
    val lineEnding: LineEnding = LineEnding.LF,
    val originalLineEnding: LineEnding = LineEnding.LF,
    val wrapLines: Boolean = true,
    val findQuery: String = "",
    val replaceQuery: String = "",
    val matchCase: Boolean = false,
    val matches: List<TextEditing.Match> = emptyList(),
    val matchIndex: Int = 0,
) {
    val dirty: Boolean
        get() = !loading && loadError == null && (text != originalText || lineEnding != originalLineEnding)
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
                .onSuccess { raw ->
                    val normalized = TextEditing.normalizeLineEndings(raw)
                    val ending = TextEditing.detectLineEnding(raw)
                    _state.update {
                        it.copy(
                            text = normalized,
                            originalText = normalized,
                            lineEnding = ending,
                            originalLineEnding = ending,
                            loading = false,
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { it.copy(loading = false, loadError = error.message ?: "Couldn't open this file.") }
                    _events.tryEmit(EditorEvent.Message(error.message ?: "Couldn't open this file."))
                }
        }
    }

    fun onTextChange(value: String) {
        _state.update { withMatches(it.copy(text = value)) }
    }

    fun revert() {
        _state.update { withMatches(it.copy(text = it.originalText, lineEnding = it.originalLineEnding)) }
    }

    fun setLineEnding(ending: LineEnding) {
        _state.update { it.copy(lineEnding = ending) }
    }

    fun toggleWrapLines() {
        _state.update { it.copy(wrapLines = !it.wrapLines) }
    }

    fun onFindQueryChange(value: String) {
        _state.update { withMatches(it.copy(findQuery = value, matchIndex = 0)) }
    }

    fun onReplaceQueryChange(value: String) {
        _state.update { it.copy(replaceQuery = value) }
    }

    fun toggleMatchCase() {
        _state.update { withMatches(it.copy(matchCase = !it.matchCase, matchIndex = 0)) }
    }

    fun nextMatch() {
        _state.update { current ->
            if (current.matches.isEmpty()) current
            else current.copy(matchIndex = (current.matchIndex + 1) % current.matches.size)
        }
    }

    fun previousMatch() {
        _state.update { current ->
            if (current.matches.isEmpty()) current
            else current.copy(matchIndex = (current.matchIndex - 1 + current.matches.size) % current.matches.size)
        }
    }

    fun replaceCurrent() {
        val current = _state.value
        val match = current.matches.getOrNull(current.matchIndex) ?: return
        val updated = TextEditing.replaceRange(current.text, match, current.replaceQuery)
        _state.update { withMatches(it.copy(text = updated)) }
    }

    fun replaceAll() {
        val current = _state.value
        if (current.findQuery.isEmpty()) return
        val (updated, count) = TextEditing.replaceAll(
            text = current.text,
            query = current.findQuery,
            replacement = current.replaceQuery,
            matchCase = current.matchCase,
        )
        if (count == 0) {
            _events.tryEmit(EditorEvent.Message("No matches to replace"))
            return
        }
        _state.update { withMatches(it.copy(text = updated, matchIndex = 0)) }
        _events.tryEmit(EditorEvent.Message("Replaced $count occurrence${if (count == 1) "" else "s"}"))
    }

    fun clearFind() {
        _state.update { withMatches(it.copy(findQuery = "", matchIndex = 0)) }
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
            runCatching { local.saveText(current.path, TextEditing.applyLineEnding(current.text, current.lineEnding)) }
                .onSuccess { saved ->
                    _state.update {
                        it.copy(
                            saving = false,
                            originalText = current.text,
                            originalLineEnding = current.lineEnding,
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

    private fun withMatches(state: EditorUiState): EditorUiState {
        val matches = TextEditing.findMatches(state.text, state.findQuery, state.matchCase)
        val index = if (matches.isEmpty()) 0 else state.matchIndex.coerceIn(0, matches.lastIndex)
        return state.copy(matches = matches, matchIndex = index)
    }
}
