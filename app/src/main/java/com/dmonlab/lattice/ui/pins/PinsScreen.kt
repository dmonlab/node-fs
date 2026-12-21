package com.dmonlab.lattice.ui.pins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.lattice.R
import com.dmonlab.lattice.data.FileClassifier
import com.dmonlab.lattice.data.model.Bookmark
import com.dmonlab.lattice.ui.components.EmptyState
import com.dmonlab.lattice.ui.components.LatticeIconTile
import com.dmonlab.lattice.ui.components.fileIconRes
import com.dmonlab.lattice.ui.components.kindTint
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PinsScreen(
    viewModel: PinsViewModel,
    onOpenBookmark: (Bookmark) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Pinned") },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (state.bookmarks.isEmpty()) {
            EmptyState(
                icon = R.drawable.ic_bookmark_border,
                title = "Nothing pinned yet",
                message = "Pin folders, individual files, remote folders or mounts with the Pin action to keep them one tap away.",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(padding)
                    .padding(top = 56.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.bookmarks, key = { it.id }) { bookmark ->
                    PinnedCard(
                        bookmark = bookmark,
                        subtitle = pinnedSubtitle(bookmark, state.rootLabels),
                        onClick = { onOpenBookmark(bookmark) },
                        onUnpin = { viewModel.unpin(bookmark) },
                    )
                }
            }
        }
    }
}

private fun pinnedSubtitle(bookmark: Bookmark, rootLabels: Map<String, String>): String {
    if (bookmark.remoteId != null) {
        val connection = rootLabels["remote:${bookmark.remoteId}"] ?: "Remote"
        val type = if (bookmark.isDirectory) "Folder" else FileClassifier.formatLabel(bookmark.name, bookmark.kind)
        return "$connection · $type"
    }
    val kind = when {
        bookmark.isDirectory -> {
            val rootLabel = rootLabels[bookmark.path]
            if (rootLabel != null) rootLabel else "Folder · ${File(bookmark.path).parent ?: bookmark.path}"
        }
        else -> FileClassifier.formatLabel(bookmark.name, bookmark.kind)
    }
    return "$kind · ${bookmark.path}"
}

@Composable
private fun PinnedCard(
    bookmark: Bookmark,
    subtitle: String,
    onClick: () -> Unit,
    onUnpin: () -> Unit,
) {
    val remote = bookmark.remoteId != null
    val icon = when {
        remote -> R.drawable.ic_cloud
        else -> fileIconRes(bookmark.kind, bookmark.name)
    }
    val tint = if (remote) MaterialTheme.colorScheme.primary else kindTint(bookmark.kind)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LatticeIconTile(
                icon = icon,
                tint = tint,
                size = 48.dp,
                iconSize = 26.dp,
                shape = RoundedCornerShape(16.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = bookmark.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (remote) {
                    Text(
                        text = "Network / cloud",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(onClick = onUnpin) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = "Unpin ${bookmark.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
