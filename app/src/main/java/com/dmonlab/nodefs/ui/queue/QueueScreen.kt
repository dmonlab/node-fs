package com.dmonlab.nodefs.ui.queue

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.ArchiveFormat
import com.dmonlab.nodefs.data.model.ConflictPolicy
import com.dmonlab.nodefs.data.model.OperationStatus
import com.dmonlab.nodefs.data.model.OperationType
import com.dmonlab.nodefs.data.model.PendingOperation
import com.dmonlab.nodefs.ui.components.CenteredMaxWidthBox
import com.dmonlab.nodefs.ui.components.EmptyState
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.SectionHeader
import com.dmonlab.nodefs.ui.components.StatusPill
import com.dmonlab.nodefs.ui.components.operationIconRes
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueScreen(
    viewModel: QueueViewModel,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    val needsAttention = state.operations.filter { it.status == OperationStatus.CONFLICT || it.status == OperationStatus.FAILED }
    val waiting = state.operations.filter { it.status == OperationStatus.PENDING || it.status == OperationStatus.RUNNING }
    val history = state.operations.filter { it.status == OperationStatus.DONE || it.status == OperationStatus.SKIPPED }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.nav_queue)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings),
                            contentDescription = stringResource(R.string.cd_settings),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        CenteredMaxWidthBox(modifier = Modifier.padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
            item(key = "summary") {
                QueueSummaryCard(
                    state = state,
                    onRunAll = viewModel::runAll,
                    onPause = viewModel::pauseAfterCurrent,
                    onClearFinished = viewModel::clearFinished,
                )
            }

            if (state.operations.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = R.drawable.ic_queue,
                        title = "Queue is clear",
                        message = "Use Copy, Cut, Move, Rename, Delete or Compress in any folder to stage actions here. Nothing runs until you say so.",
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }
            }

            if (needsAttention.isNotEmpty()) {
                item(key = "attention-header") {
                    SectionHeader(title = "Needs attention", modifier = Modifier.padding(top = 8.dp))
                }
                items(needsAttention, key = { "op-${it.id}" }) { operation ->
                    OperationCard(operation = operation, running = state.running, viewModel = viewModel)
                }
            }

            if (waiting.isNotEmpty()) {
                item(key = "waiting-header") {
                    SectionHeader(title = "Waiting", modifier = Modifier.padding(top = 8.dp))
                }
                items(waiting, key = { "op-${it.id}" }) { operation ->
                    OperationCard(operation = operation, running = state.running, viewModel = viewModel)
                }
            }

            if (history.isNotEmpty()) {
                item(key = "history-header") {
                    SectionHeader(title = "History", modifier = Modifier.padding(top = 8.dp))
                }
                items(history, key = { "op-${it.id}" }) { operation ->
                    OperationCard(operation = operation, running = state.running, viewModel = viewModel)
                }
            }
            }
        }
    }
}

@Composable
private fun QueueSummaryCard(
    state: QueueUiState,
    onRunAll: () -> Unit,
    onPause: () -> Unit,
    onClearFinished: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.primaryContainer,
        contentColor = scheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NodeFsIconTile(
                    icon = R.drawable.ic_queue,
                    tint = scheme.onPrimaryContainer,
                    container = scheme.onPrimaryContainer.copy(alpha = 0.12f),
                    size = 46.dp,
                    iconSize = 25.dp,
                    shape = MaterialTheme.shapes.large,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            state.running -> "Running the queue…"
                            state.outstandingCount == 0 -> "Queue is clear"
                            state.outstandingCount == 1 -> "1 action in the queue"
                            else -> "${state.outstandingCount} actions in the queue"
                        },
                        style = MaterialTheme.typography.titleLargeEmphasized,
                    )
                    Text(
                        text = if (state.running) {
                            if (state.pauseRequested) "Pausing after the current action…" else "Applying actions one at a time. Conflicts pause for your decision."
                        } else {
                            "Review staged actions before anything touches your files."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onPrimaryContainer.copy(alpha = 0.82f),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onRunAll,
                    enabled = state.pendingCount > 0 && !state.running,
                ) {
                    if (state.running) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.5.dp,
                            color = scheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            state.running -> "Running"
                            state.pendingCount > 0 -> "Run queue (${state.pendingCount})"
                            else -> "Run queue"
                        },
                    )
                }
                val secondaryButtonColors = ButtonDefaults.outlinedButtonColors(
                    contentColor = scheme.onPrimaryContainer,
                    disabledContentColor = scheme.onPrimaryContainer.copy(alpha = 0.38f),
                )
                val secondaryBorder = BorderStroke(
                    1.dp,
                    scheme.onPrimaryContainer.copy(alpha = if (state.running && !state.pauseRequested || !state.running && state.doneCount > 0) 0.38f else 0.16f),
                )
                if (state.running) {
                    OutlinedButton(
                        onClick = onPause,
                        enabled = !state.pauseRequested,
                        colors = secondaryButtonColors,
                        border = secondaryBorder,
                    ) { Text(if (state.pauseRequested) "Pausing…" else "Pause after current") }
                } else {
                    OutlinedButton(
                        onClick = onClearFinished,
                        enabled = state.doneCount > 0,
                        colors = secondaryButtonColors,
                        border = secondaryBorder,
                    ) { Text("Clear finished") }
                }
            }
            if (state.conflictCount > 0 || state.failedCount > 0) {
                Spacer(Modifier.height(12.dp))
                val parts = buildList {
                    if (state.conflictCount > 0) add("${state.conflictCount} conflict${if (state.conflictCount == 1) "" else "s"}")
                    if (state.failedCount > 0) add("${state.failedCount} failed")
                }
                StatusPill(
                    text = "Needs attention: ${parts.joinToString(" · ")}",
                    container = scheme.errorContainer,
                    content = scheme.onErrorContainer,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OperationCard(
    operation: PendingOperation,
    running: Boolean,
    viewModel: QueueViewModel,
) {
    val scheme = MaterialTheme.colorScheme
    val attention = operation.status == OperationStatus.CONFLICT || operation.status == OperationStatus.FAILED
    val tint = when (operation.status) {
        OperationStatus.CONFLICT, OperationStatus.FAILED -> scheme.error
        OperationStatus.DONE -> scheme.primary
        else -> scheme.secondary
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = if (attention) scheme.errorContainer.copy(alpha = 0.5f) else scheme.surfaceContainerLow,
        tonalElevation = if (attention) 0.dp else 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                NodeFsIconTile(
                    icon = operationIconRes(operation.type),
                    tint = tint,
                    size = 44.dp,
                    iconSize = 23.dp,
                    shape = MaterialTheme.shapes.medium,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = operationTitle(operation),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = sourceSummary(operation),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (operation.status != OperationStatus.DONE || operation.type == OperationType.COMPRESS || operation.type == OperationType.EXTRACT) {
                        Text(
                            text = targetSummary(operation),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(
                    text = operation.status.label,
                    container = statusContainer(operation.status),
                    content = statusContent(operation.status),
                )
            }

            if (operation.status == OperationStatus.RUNNING) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            operation.message?.takeIf { it.isNotBlank() }?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (attention) scheme.error else scheme.onSurfaceVariant,
                )
            }

            if (operation.attempts > 1 && operation.status != OperationStatus.DONE) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Attempts: ${operation.attempts}",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            when (operation.status) {
                OperationStatus.CONFLICT -> {
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(
                            onClick = { viewModel.resolveConflict(operation.id, ConflictPolicy.OVERWRITE) },
                            enabled = !running,
                        ) { Text("Overwrite") }
                        FilledTonalButton(
                            onClick = { viewModel.resolveConflict(operation.id, ConflictPolicy.KEEP_BOTH) },
                            enabled = !running,
                        ) { Text("Keep both") }
                        OutlinedButton(
                            onClick = { viewModel.resolveConflict(operation.id, ConflictPolicy.SKIP) },
                            enabled = !running,
                        ) { Text("Skip") }
                    }
                }

                OperationStatus.FAILED -> {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = { viewModel.retry(operation.id) },
                            enabled = !running,
                        ) {
                            Icon(painter = painterResource(R.drawable.ic_refresh), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Retry")
                        }
                        TextButton(
                            onClick = { viewModel.remove(operation.id) },
                            enabled = !running,
                        ) { Text("Remove") }
                    }
                }

                OperationStatus.PENDING -> {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = { viewModel.remove(operation.id) },
                            enabled = !running,
                        ) { Text("Remove") }
                        FilledTonalButton(
                            onClick = { viewModel.runSingle(operation.id) },
                            enabled = !running,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Run now")
                        }
                    }
                }

                OperationStatus.DONE, OperationStatus.SKIPPED -> {
                    Spacer(Modifier.height(4.dp))
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        TextButton(
                            onClick = { viewModel.remove(operation.id) },
                            enabled = !running,
                        ) { Text("Remove") }
                    }
                }

                OperationStatus.RUNNING -> Unit
            }
        }
    }
}

@Composable
private fun statusContainer(status: OperationStatus): Color = when (status) {
    OperationStatus.PENDING -> MaterialTheme.colorScheme.secondaryContainer
    OperationStatus.RUNNING -> MaterialTheme.colorScheme.primaryContainer
    OperationStatus.CONFLICT, OperationStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
    OperationStatus.DONE -> MaterialTheme.colorScheme.primaryContainer
    OperationStatus.SKIPPED -> MaterialTheme.colorScheme.surfaceContainerHighest
}

@Composable
private fun statusContent(status: OperationStatus): Color = when (status) {
    OperationStatus.PENDING -> MaterialTheme.colorScheme.onSecondaryContainer
    OperationStatus.RUNNING -> MaterialTheme.colorScheme.onPrimaryContainer
    OperationStatus.CONFLICT, OperationStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
    OperationStatus.DONE -> MaterialTheme.colorScheme.onPrimaryContainer
    OperationStatus.SKIPPED -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun sourceName(operation: PendingOperation): String =
    operation.sources.firstOrNull()?.let { File(it).name } ?: "item"

private fun operationTitle(operation: PendingOperation): String = when (operation.type) {
    OperationType.COPY -> "Copy ${sourceName(operation)}"
    OperationType.DUPLICATE -> "Duplicate ${sourceName(operation)}"
    OperationType.CUT -> "Cut ${sourceName(operation)}"
    OperationType.MOVE -> "Move ${sourceName(operation)}"
    OperationType.RENAME -> "Rename ${sourceName(operation)} → ${operation.newName.orEmpty()}"
    OperationType.DELETE -> "Delete ${sourceName(operation)}"
    OperationType.COMPRESS -> if (operation.sources.size == 1) "Compress ${sourceName(operation)}" else "Compress ${operation.sources.size} items"
    OperationType.EXTRACT -> "Extract ${sourceName(operation)}"
}

private fun middleEllipsis(value: String, maxLength: Int = 56): String {
    if (value.length <= maxLength) return value
    val head = (maxLength - 1) / 2
    val tail = maxLength - 1 - head
    return value.take(head) + "…" + value.takeLast(tail)
}

private fun sourceSummary(operation: PendingOperation): String {
    return when {
        operation.sources.size <= 1 -> "From  ${middleEllipsis(operation.sources.firstOrNull() ?: "")}"
        else -> {
            val names = operation.sources.take(3).joinToString(", ") { File(it).name }
            val extra = if (operation.sources.size > 3) " +${operation.sources.size - 3} more" else ""
            "From  $names$extra"
        }
    }
}

private fun targetSummary(operation: PendingOperation): String {
    val result = operation.resultPath
    return when (operation.type) {
        OperationType.DUPLICATE -> {
            if (operation.status == OperationStatus.DONE && result != null) {
                "To    ${middleEllipsis(result)}"
            } else {
                "Create a copy next to the original"
            }
        }

        OperationType.COPY, OperationType.CUT, OperationType.MOVE -> {
            if (operation.status == OperationStatus.DONE && result != null) {
                "To    ${middleEllipsis(result)}"
            } else {
                val destination = operation.destinationPath.orEmpty()
                "To    ${middleEllipsis(destination.trimEnd('/') + "/" + sourceName(operation))}"
            }
        }

        OperationType.RENAME -> {
            val parent = operation.sources.firstOrNull()?.let { File(it).parent }.orEmpty()
            "To    ${middleEllipsis("$parent/${operation.newName.orEmpty()}")}"
        }

        OperationType.DELETE -> when (operation.status) {
            OperationStatus.DONE -> "Moved to Trash · restorable for 30 days"
            else -> "To    Trash"
        }

        OperationType.COMPRESS -> {
            val format = ArchiveFormat.fromName(operation.archiveFormat)?.label
            "To    ${middleEllipsis(operation.destinationPath.orEmpty())}${if (format != null) "  ·  $format" else ""}"
        }

        OperationType.EXTRACT -> "To    ${middleEllipsis(operation.destinationPath.orEmpty())}"
    }
}
