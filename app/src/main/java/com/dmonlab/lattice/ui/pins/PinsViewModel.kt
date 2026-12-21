package com.dmonlab.lattice.ui.pins

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmonlab.lattice.AppContainer
import com.dmonlab.lattice.data.model.Bookmark
import com.dmonlab.lattice.data.model.StorageRoot
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PinsUiState(
    val bookmarks: List<Bookmark> = emptyList(),
    val rootLabels: Map<String, String> = emptyMap(),
)

class PinsViewModel(private val container: AppContainer) : ViewModel() {
    private val roots: List<StorageRoot> = container.localRepository.storageRoots()

    val state: StateFlow<PinsUiState> = combine(
        container.bookmarkRepository.bookmarks,
        container.remoteRepository.connections,
    ) { bookmarks, connections ->
        val rootLabels = buildMap {
            roots.forEach { put(it.path, it.label) }
            connections.forEach { put("remote:${it.id}", it.name) }
        }
        PinsUiState(bookmarks = bookmarks, rootLabels = rootLabels)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PinsUiState())

    fun unpin(bookmark: Bookmark) {
        viewModelScope.launch {
            container.bookmarkRepository.remove(bookmark.id)
            container.messages.show("Unpinned ${bookmark.name}")
        }
    }
}
