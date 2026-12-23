package com.dmonlab.nodefs.ui.queue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.data.model.ConflictPolicy
import com.dmonlab.nodefs.data.model.PendingOperation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class QueueUiState(
    val operations: List<PendingOperation> = emptyList(),
    val running: Boolean = false,
    val pauseRequested: Boolean = false,
) {
    val pendingCount: Int get() = operations.count { it.status == com.dmonlab.nodefs.data.model.OperationStatus.PENDING }
    val conflictCount: Int get() = operations.count { it.status == com.dmonlab.nodefs.data.model.OperationStatus.CONFLICT }
    val failedCount: Int get() = operations.count { it.status == com.dmonlab.nodefs.data.model.OperationStatus.FAILED }
    val doneCount: Int get() = operations.count { it.status == com.dmonlab.nodefs.data.model.OperationStatus.DONE || it.status == com.dmonlab.nodefs.data.model.OperationStatus.SKIPPED }
    val outstandingCount: Int get() = operations.count { it.isActive }
}

class QueueViewModel(private val container: AppContainer) : ViewModel() {
    private val repository = container.queueRepository

    val state: StateFlow<QueueUiState> = combine(
        repository.operations,
        repository.running,
        repository.pauseRequested,
    ) { operations, running, pauseRequested ->
        QueueUiState(operations = operations, running = running, pauseRequested = pauseRequested)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), QueueUiState())

    fun runAll() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.runAll() }
                .onFailure {
                    if (it is CancellationException) throw it
                    container.messages.show(it.message ?: "Could not run the queue.")
                }
        }
    }

    fun runSingle(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.runSingle(id) }
                .onFailure {
                    if (it is CancellationException) throw it
                    container.messages.show(it.message ?: "Could not run this action.")
                }
        }
    }

    fun resolveConflict(id: Long, policy: ConflictPolicy) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.resolveConflict(id, policy) }
                .onFailure {
                    if (it is CancellationException) throw it
                    container.messages.show(it.message ?: "Could not resolve the conflict.")
                }
        }
    }

    fun retry(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.retry(id) }
                .onFailure {
                    if (it is CancellationException) throw it
                    container.messages.show(it.message ?: "Could not retry this action.")
                }
        }
    }

    fun remove(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.remove(id) }
                .onFailure {
                    if (it is CancellationException) throw it
                    container.messages.show(it.message ?: "Could not remove this action.")
                }
        }
    }

    fun pauseAfterCurrent() {
        repository.pauseAfterCurrent()
    }

    fun clearFinished() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.clearFinished() }
                .onFailure {
                    if (it is CancellationException) throw it
                    container.messages.show(it.message ?: "Could not clear finished actions.")
                }
        }
    }
}
