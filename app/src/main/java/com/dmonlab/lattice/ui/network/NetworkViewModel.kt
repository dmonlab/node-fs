package com.dmonlab.lattice.ui.network

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmonlab.lattice.AppContainer
import com.dmonlab.lattice.data.db.RemoteConnectionEntity
import com.dmonlab.lattice.data.remote.ConnectionDraft
import com.dmonlab.lattice.data.remote.friendlyRemoteError
import com.dmonlab.lattice.data.remote.validateConnectionDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class TestUiState(
    val testing: Boolean = false,
    val success: Boolean? = null,
    val message: String? = null,
)

sealed interface NetworkEvent {
    data object Saved : NetworkEvent
    data object Deleted : NetworkEvent
}

class NetworkViewModel(private val container: AppContainer) : ViewModel() {
    private val repository = container.remoteRepository

    val connections: StateFlow<List<RemoteConnectionEntity>> = repository.connections.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    private val _testState = MutableStateFlow(TestUiState())
    val testState: StateFlow<TestUiState> = _testState.asStateFlow()

    private val _events = MutableSharedFlow<NetworkEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private var testJob: Job? = null

    fun clearTest() {
        testJob?.cancel()
        testJob = null
        _testState.value = TestUiState()
    }

    fun testConnection(draft: ConnectionDraft) {
        testJob?.cancel()
        val validation = validateConnectionDraft(draft)
        if (validation != null) {
            _testState.value = TestUiState(testing = false, success = false, message = validation)
            return
        }
        _testState.value = TestUiState(testing = true, success = null, message = null)
        testJob = viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.test(draft) } }
                .onSuccess { count ->
                    _testState.value = TestUiState(
                        testing = false,
                        success = true,
                        message = "Connected — found $count item${if (count == 1) "" else "s"} at the start folder.",
                    )
                }
                .onFailure { error ->
                    _testState.value = TestUiState(testing = false, success = false, message = friendlyRemoteError(error))
                }
        }
    }

    fun saveConnection(draft: ConnectionDraft) {
        val validation = validateConnectionDraft(draft)
        if (validation != null) {
            container.messages.show(validation)
            return
        }
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.save(draft) } }
                .onSuccess {
                    container.messages.show(if (draft.id == null) "Connection saved" else "Connection updated")
                    _events.tryEmit(NetworkEvent.Saved)
                }
                .onFailure { container.messages.show(it.message ?: "Could not save the connection.") }
        }
    }

    fun deleteConnection(connection: RemoteConnectionEntity) {
        viewModelScope.launch {
            runCatching { repository.delete(connection.id) }
                .onSuccess {
                    container.messages.show("Removed ${connection.name}")
                    _events.tryEmit(NetworkEvent.Deleted)
                }
                .onFailure { container.messages.show(it.message ?: "Could not remove the connection.") }
        }
    }
}
