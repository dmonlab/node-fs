package com.dmonlab.nodefs.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.LocalFileRepository
import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.FileProperties
import com.dmonlab.nodefs.data.model.TimestampFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface PropertiesUiState {
    data object Loading : PropertiesUiState
    data class Ready(val properties: FileProperties) : PropertiesUiState
    data class Failed(val message: String) : PropertiesUiState
}

/**
 * Properties sheet for a local file or folder: format, recursive size, full path, modified date,
 * POSIX permissions and MD5/SHA-1/SHA-256 checksums. Checksums stream the file on an IO thread.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PropertiesSheet(
    entry: FileEntry,
    localRepository: LocalFileRepository,
    timestampFormat: TimestampFormat,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val context = LocalContext.current
    val state by produceState<PropertiesUiState>(initialValue = PropertiesUiState.Loading, key1 = entry.path, key2 = entry.lastModified) {
        value = PropertiesUiState.Loading
        value = try {
            val properties = withContext(Dispatchers.IO) { localRepository.properties(entry) }
            PropertiesUiState.Ready(properties)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            PropertiesUiState.Failed(error.message ?: "Could not read properties.")
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NodeFsIconTile(
                    icon = fileIconRes(entry.kind, entry.name),
                    tint = kindTint(entry.kind),
                    size = 56.dp,
                    iconSize = 30.dp,
                    shape = MaterialTheme.shapes.large,
                )
                Spacer(Modifier.size(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                    )
                    Text(
                        text = FileClassifier.formatLabel(entry),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            when (val current = state) {
                PropertiesUiState.Loading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.size(12.dp))
                        Text(
                            text = if (entry.isDirectory) "Measuring folder contents…" else "Reading metadata and checksums…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                is PropertiesUiState.Failed -> {
                    Text(
                        text = current.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                is PropertiesUiState.Ready -> {
                    val props = current.properties
                    HorizontalDivider()
                    LabeledValue(label = "Format", value = props.format)
                    HorizontalDivider()
                    LabeledValue(
                        label = "Size",
                        value = "${FileFormats.formatSize(props.sizeBytes)}  ·  ${props.sizeBytes} bytes",
                    )
                    HorizontalDivider()
                    LabeledValue(
                        label = "Location",
                        value = props.path,
                        monospace = true,
                        trailing = {
                            CopyIconButton(label = "Path", value = props.path, context = context, onMessage = onMessage)
                        },
                    )
                    HorizontalDivider()
                    LabeledValue(label = "Modified", value = FileFormats.formatTimestamp(props.modifiedAt, timestampFormat))
                    HorizontalDivider()
                    LabeledValue(label = "Permissions", value = props.permissions, monospace = true)
                    HorizontalDivider()
                    if (props.isDirectory) {
                        Text(
                            text = "Checksums apply to files only. This folder contains ${props.itemCount ?: 0} file${if (props.itemCount == 1) "" else "s"}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                    } else {
                        Text(
                            text = "Checksums",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                        )
                        props.checksums.forEach { (algorithm, digest) ->
                            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = algorithm,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    CopyIconButton(
                                        label = algorithm,
                                        value = digest,
                                        context = context,
                                        onMessage = onMessage,
                                    )
                                }
                                Text(
                                    text = digest,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CopyIconButton(
    label: String,
    value: String,
    context: Context,
    onMessage: (String) -> Unit,
) {
    IconButton(
        onClick = {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
            onMessage("Copied $label")
        },
        modifier = Modifier.size(36.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_copy),
            contentDescription = "Copy $label",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
    }
}
