package com.dmonlab.nodefs.ui.archive

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.ArchiveEntryInfo
import com.dmonlab.nodefs.data.ArchiveFormat
import com.dmonlab.nodefs.data.model.TimestampFormat
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.ui.browse.FolderPickerSheet
import com.dmonlab.nodefs.ui.components.BackIconButton
import com.dmonlab.nodefs.ui.components.EmptyState
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.fileIconRes
import com.dmonlab.nodefs.ui.components.kindTint
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveBrowserScreen(
    viewModel: ArchiveBrowserViewModel,
    container: AppContainer,
    onBack: () -> Unit,
    onOpenPreview: (path: String, title: String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showDestinationPicker by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ArchiveEvent.OpenPreview -> onOpenPreview(event.path, event.title)
            }
        }
    }

    BackHandler(onBack = onBack)

    val archiveFormat = remember(state.displayName) { ArchiveFormat.detect(state.displayName) }
    val pickerStart = remember {
        val downloads = container.localRepository.downloadsDirectory()
        if (downloads.exists()) downloads.absolutePath else container.localRepository.storageRoots().firstOrNull()?.path ?: "/"
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "${archiveFormat?.label ?: "Archive"} · ${state.listing?.entries?.size ?: 0} file${if (state.listing?.entries?.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                },
                navigationIcon = { BackIconButton(onClick = onBack) },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

                state.error != null -> EmptyState(
                    icon = R.drawable.ic_archive,
                    title = "Can't open this archive",
                    message = state.error.orEmpty(),
                    actionLabel = "Try again",
                    onAction = viewModel::load,
                    modifier = Modifier.align(Alignment.Center),
                )

                else -> {
                    val listing = state.listing
                    val entries = listing?.entries.orEmpty()
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "summary") {
                            ArchiveSummaryCard(
                                archiveName = state.displayName,
                                entryCount = entries.size,
                                totalSize = listing?.totalSize ?: 0L,
                                archiveSize = listing?.archiveSize ?: File(state.path).length(),
                                formatLabel = archiveFormat?.label ?: "Archive",
                                onExtract = { showDestinationPicker = true },
                            )
                        }
                        if (entries.isEmpty()) {
                            item(key = "empty") {
                                EmptyState(
                                    icon = R.drawable.ic_archive,
                                    title = "This archive is empty",
                                    message = "It doesn't contain any files to preview or extract.",
                                    modifier = Modifier.padding(top = 24.dp),
                                )
                            }
                        } else {
                            item(key = "entries-header") {
                                Text(
                                    text = "Contents",
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                                )
                            }
                            items(entries, key = { it.path }) { entry ->
                                ArchiveEntryRow(
                                    entry = entry,
                                    previewing = state.previewingPath == entry.path,
                                    enabled = state.previewingPath == null,
                                    timestampFormat = state.timestampFormat,
                                    onClick = { viewModel.preview(entry) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDestinationPicker) {
        FolderPickerSheet(
            title = "Extract archive to…",
            confirmLabel = "Extract here",
            startPath = pickerStart,
            localRepository = container.localRepository,
            onConfirm = { destination ->
                viewModel.stageExtract(destination)
                showDestinationPicker = false
            },
            onDismiss = { showDestinationPicker = false },
        )
    }
}

@Composable
private fun ArchiveSummaryCard(
    archiveName: String,
    entryCount: Int,
    totalSize: Long,
    archiveSize: Long,
    formatLabel: String,
    onExtract: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = scheme.primaryContainer,
        contentColor = scheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NodeFsIconTile(
                    icon = R.drawable.ic_archive,
                    tint = scheme.onPrimaryContainer,
                    container = scheme.onPrimaryContainer.copy(alpha = 0.12f),
                    size = 48.dp,
                    iconSize = 26.dp,
                    shape = RoundedCornerShape(16.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$entryCount file${if (entryCount == 1) "" else "s"} · $formatLabel",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${FileFormats.formatSize(totalSize)} uncompressed · ${FileFormats.formatSize(archiveSize)} archive",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onPrimaryContainer.copy(alpha = 0.82f),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Tap a file to preview it. Extraction is staged in Queue so you can review it first.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onPrimaryContainer.copy(alpha = 0.82f),
            )
            Spacer(Modifier.height(14.dp))
            Button(onClick = onExtract, enabled = entryCount > 0) {
                Icon(painter = painterResource(R.drawable.ic_extract), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Extract all…")
            }
        }
    }
}

@Composable
private fun ArchiveEntryRow(
    entry: ArchiveEntryInfo,
    previewing: Boolean,
    enabled: Boolean,
    timestampFormat: TimestampFormat,
    onClick: () -> Unit,
) {
    val name = entry.path.substringAfterLast('/').ifBlank { entry.path }
    val kind = FileClassifier.kindFor(name, isDirectory = false)
    val inFolder = entry.path.substringBeforeLast('/', missingDelimiterValue = "")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NodeFsIconTile(
            icon = fileIconRes(kind, name),
            tint = kindTint(kind),
            size = 44.dp,
            iconSize = 24.dp,
            shape = RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (inFolder.isNotBlank()) {
                Text(
                    text = inFolder,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
            Text(
                text = buildString {
                    append(FileFormats.formatSize(entry.size))
                    entry.compressedSize?.let { append(" · packed ").append(FileFormats.formatSize(it)) }
                    if (entry.lastModified > 0L) append(" · ").append(FileFormats.formatTimestamp(entry.lastModified, timestampFormat))
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (previewing) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_open_in_new),
                contentDescription = "Preview $name",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
