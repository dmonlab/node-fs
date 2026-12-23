package com.dmonlab.nodefs.ui.archive

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.ArchiveEntryInfo
import com.dmonlab.nodefs.data.ArchiveFormat
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.FileOps
import com.dmonlab.nodefs.data.model.TimestampFormat
import com.dmonlab.nodefs.ui.browse.ConfirmDialog
import com.dmonlab.nodefs.ui.browse.FolderPickerSheet
import com.dmonlab.nodefs.ui.browse.PasswordInputDialog
import com.dmonlab.nodefs.ui.browse.TextInputDialog
import com.dmonlab.nodefs.ui.components.BackIconButton
import com.dmonlab.nodefs.ui.components.EmptyState
import com.dmonlab.nodefs.ui.components.NodeFsActionTray
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.NodeFsLoadingIndicator
import com.dmonlab.nodefs.ui.components.TrayActionItem
import com.dmonlab.nodefs.ui.components.fileIconRes
import com.dmonlab.nodefs.ui.components.kindTint
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveBrowserScreen(
    viewModel: ArchiveBrowserViewModel,
    container: AppContainer,
    onBack: () -> Unit,
    onOpenPreview: (path: String, title: String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDestinationPicker by remember { mutableStateOf(false) }
    var selectedEntry by remember { mutableStateOf<ArchiveEntryInfo?>(null) }
    var renameEntry by remember { mutableStateOf<ArchiveEntryInfo?>(null) }
    var deleteEntry by remember { mutableStateOf<ArchiveEntryInfo?>(null) }
    var pendingZipEntryName by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ArchiveEvent.OpenPreview -> onOpenPreview(event.path, event.title)
            }
        }
    }

    val archiveFormat = remember(state.displayName) { ArchiveFormat.detect(state.displayName) }
    val isZip = (ArchiveFormat.detect(state.path) ?: archiveFormat) == ArchiveFormat.ZIP
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val requestedName = pendingZipEntryName
            scope.launch {
                val picked = withContext(Dispatchers.IO) { copyZipPick(context, uri) }
                if (picked != null) {
                    viewModel.addOrReplaceZipEntry(picked, requestedName ?: picked.name)
                }
                pendingZipEntryName = null
            }
        } else {
            pendingZipEntryName = null
        }
    }
    val pickerStart = remember {
        val downloads = container.localRepository.downloadsDirectory()
        if (downloads.exists()) downloads.absolutePath else container.localRepository.storageRoots().firstOrNull()?.path ?: "/"
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(state.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = {
                    Text(
                        text = "${archiveFormat?.label ?: if (state.apkInfo != null) "APK" else "Archive"} · ${state.listing?.entries?.size ?: 0} file${if (state.listing?.entries?.size == 1) "" else "s"}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { BackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection),
                    top = padding.calculateTopPadding(),
                ),
        ) {
            when {
                state.loading -> NodeFsLoadingIndicator()

                state.error != null -> EmptyState(
                    icon = R.drawable.ic_archive,
                    title = "Can't open this archive",
                    message = state.error.orEmpty(),
                    actionLabel = "Try again",
                    onAction = viewModel::load,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(bottom = padding.calculateBottomPadding()),
                )

                else -> {
                    val listing = state.listing
                    val entries = listing?.entries.orEmpty()
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 8.dp,
                            bottom = 32.dp + padding.calculateBottomPadding(),
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "summary") {
                            ArchiveSummaryCard(
                                archiveName = state.displayName,
                                entryCount = entries.size,
                                totalSize = listing?.totalSize ?: 0L,
                                archiveSize = listing?.archiveSize ?: File(state.path).length(),
                                formatLabel = archiveFormat?.label ?: if (state.apkInfo != null) "APK" else "Archive",
                                apkInfo = state.apkInfo,
                                zipEditable = isZip,
                                editing = state.editing,
                                onExtract = { showDestinationPicker = true },
                                onAddFile = {
                                    pendingZipEntryName = null
                                    zipPicker.launch(arrayOf("*/*"))
                                },
                                onInstallApk = {
                                    installApk(context, File(state.path)) { message -> viewModel.onMessage(message) }
                                },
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
                                    style = MaterialTheme.typography.titleLargeEmphasized,
                                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                                )
                            }
                            items(entries, key = { it.path }) { entry ->
                                ArchiveEntryRow(
                                    entry = entry,
                                    previewing = state.previewingPath == entry.path,
                                    enabled = state.previewingPath == null,
                                    timestampFormat = state.timestampFormat,
                                    zipEditable = isZip,
                                    onClick = { viewModel.preview(entry) },
                                    onMore = { selectedEntry = entry },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (state.passwordPrompt) {
        PasswordInputDialog(
            title = "Archive password",
            subtitle = "${state.displayName} is password-protected.",
            confirmLabel = "Unlock archive",
            initialError = state.passwordError,
            onConfirm = { password -> viewModel.submitPassword(password) },
            onDismiss = viewModel::dismissPasswordPrompt,
        )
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

    selectedEntry?.let { entry ->
        NodeFsActionTray(
            title = entry.path,
            subtitle = "ZIP entry actions",
            onDismissRequest = { selectedEntry = null },
        ) {
            TrayActionItem(
                label = "Preview",
                icon = R.drawable.ic_open_in_new,
                onClick = {
                    selectedEntry = null
                    viewModel.preview(entry)
                },
            )
            TrayActionItem(
                label = "Rename entry…",
                icon = R.drawable.ic_edit,
                onClick = {
                    selectedEntry = null
                    renameEntry = entry
                },
            )
            TrayActionItem(
                label = "Replace with file…",
                icon = R.drawable.ic_refresh,
                onClick = {
                    selectedEntry = null
                    pendingZipEntryName = entry.path
                    zipPicker.launch(arrayOf("*/*"))
                },
            )
            TrayActionItem(
                label = "Delete entry…",
                icon = R.drawable.ic_delete,
                destructive = true,
                onClick = {
                    selectedEntry = null
                    deleteEntry = entry
                },
            )
        }
    }

    renameEntry?.let { entry ->
        TextInputDialog(
            title = "Rename archive entry",
            label = "Entry path",
            initialValue = entry.path,
            confirmLabel = "Rename",
            helper = "Nested paths use forward slashes.",
            validate = { value ->
                when {
                    value.isBlank() -> "Enter an entry path."
                    value.startsWith("/") || value.startsWith("\\") -> "Use a relative path inside the archive."
                    value.split('/').any { it == ".." || it == "." || it.isEmpty() } -> "Path segments can't be empty, . or .."
                    else -> null
                }
            },
            onConfirm = { newPath ->
                viewModel.renameZipEntry(entry, newPath)
                renameEntry = null
            },
            onDismiss = { renameEntry = null },
        )
    }

    deleteEntry?.let { entry ->
        ConfirmDialog(
            title = "Delete archive entry?",
            message = "Remove ${entry.path} from ${state.displayName}? The archive is rewritten atomically.",
            confirmLabel = "Delete entry",
            destructive = true,
            onConfirm = {
                viewModel.deleteZipEntry(entry)
                deleteEntry = null
            },
            onDismiss = { deleteEntry = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchiveSummaryCard(
    archiveName: String,
    entryCount: Int,
    totalSize: Long,
    archiveSize: Long,
    formatLabel: String,
    apkInfo: com.dmonlab.nodefs.data.model.ApkInfo?,
    zipEditable: Boolean,
    editing: Boolean,
    onExtract: () -> Unit,
    onAddFile: () -> Unit,
    onInstallApk: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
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
                    shape = MaterialTheme.shapes.large,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$entryCount file${if (entryCount == 1) "" else "s"} · $formatLabel",
                        style = MaterialTheme.typography.titleMediumEmphasized,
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
            if (apkInfo != null) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = scheme.onPrimaryContainer.copy(alpha = 0.10f),
                    contentColor = scheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${apkInfo.label} · ${apkInfo.packageName}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Version ${apkInfo.versionName} (${apkInfo.versionCode}) · min SDK ${apkInfo.minSdk} · target SDK ${apkInfo.targetSdk}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (apkInfo.permissions.isNotEmpty()) {
                            Text(
                                "Requests ${apkInfo.permissions.size} permission${if (apkInfo.permissions.size == 1) "" else "s"}: ${apkInfo.permissions.take(6).joinToString(", ") { it.substringAfterLast('.') }}${if (apkInfo.permissions.size > 6) "…" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (apkInfo.signatures.isEmpty()) "No APK signature found" else "Signing certificates",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        apkInfo.signatures.take(4).forEach { signature ->
                            Text(
                                text = "${signature.scheme} · ${signature.subject}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "SHA-256 ${signature.sha256}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (signature.validTo > 0L) {
                                Text(
                                    text = "Valid ${FileFormats.formatShortDate(signature.validFrom)} – ${FileFormats.formatShortDate(signature.validTo)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onPrimaryContainer.copy(alpha = 0.82f),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onExtract, enabled = entryCount > 0) {
                    Icon(painter = painterResource(R.drawable.ic_extract), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Extract all…")
                }
                if (zipEditable) {
                    FilledTonalButton(onClick = onAddFile, enabled = !editing) {
                        Icon(painter = painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add / replace file…")
                    }
                }
                if (apkInfo != null) {
                    OutlinedButton(onClick = onInstallApk) {
                        Icon(painter = painterResource(R.drawable.ic_apk), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Install APK")
                    }
                }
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
    zipEditable: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    val name = entry.path.substringAfterLast('/').ifBlank { entry.path }
    val kind = FileClassifier.kindFor(name, isDirectory = false)
    val inFolder = entry.path.substringBeforeLast('/', missingDelimiterValue = "")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NodeFsIconTile(
            icon = fileIconRes(kind, name),
            tint = kindTint(kind),
            size = 44.dp,
            iconSize = 24.dp,
            shape = MaterialTheme.shapes.medium,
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
        if (zipEditable) {
            IconButton(onClick = onMore, enabled = enabled) {
                Icon(
                    painter = painterResource(R.drawable.ic_more_vert),
                    contentDescription = "Archive entry actions for $name",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun copyZipPick(context: Context, uri: Uri): File? {
    return runCatching {
        val displayName = context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "picked-file"
        val safeName = FileOps.sanitizeFileName(displayName, isDirectory = false)
        val dir = File(context.cacheDir, "archive_edits").apply { mkdirs() }
        val target = File(dir, "${System.currentTimeMillis()}_$safeName")
        val input = context.contentResolver.openInputStream(uri) ?: return null
        input.use { source -> target.outputStream().use { output -> source.copyTo(output) } }
        target
    }.getOrNull()
}

private fun installApk(context: Context, file: File, onMessage: (String) -> Unit) {
    runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }.onFailure { onMessage(it.message ?: "No package installer is available.") }
}
