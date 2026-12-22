package com.dmonlab.nodefs.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.LocalFileRepository
import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.fileIconRes
import com.dmonlab.nodefs.ui.components.kindTint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Independent second browsing pane for landscape/tablet layouts. The left pane stays controlled
 * by [BrowseViewModel]; this pane can walk folders on its own and opens files through the shared
 * viewer/archive events.
 */
@Composable
fun DualPaneBrowser(
    initialPath: String,
    localRepository: LocalFileRepository,
    showHiddenFiles: Boolean,
    onOpenFile: (FileEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    var path by remember(initialPath) { mutableStateOf(initialPath) }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(path, showHiddenFiles, reloadNonce) {
        loading = true
        error = null
        runCatching {
            withContext(Dispatchers.IO) { localRepository.listDirectory(path) }
        }.onSuccess { loaded ->
            entries = loaded
                .filter { showHiddenFiles || !it.name.startsWith(".") }
                .sortedWith(compareBy<FileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
            loading = false
        }.onFailure { failure ->
            entries = emptyList()
            error = failure.message ?: "Can't read this folder."
            loading = false
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = File(path).name.ifEmpty { path },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = path,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
            IconButton(onClick = { File(path).parentFile?.let { path = it.absolutePath } }) {
                Icon(painter = painterResource(R.drawable.ic_arrow_upward), contentDescription = "Up in second pane")
            }
            IconButton(onClick = { reloadNonce++ }) {
                Icon(painter = painterResource(R.drawable.ic_refresh), contentDescription = "Refresh second pane")
            }
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("This folder is empty", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(entries, key = { it.path }) { entry ->
                    Surface(
                        onClick = { if (entry.isDirectory) path = entry.path else onOpenFile(entry) },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NodeFsIconTile(
                                icon = fileIconRes(entry.kind, entry.name),
                                tint = kindTint(entry.kind),
                                size = 34.dp,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(11.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}
