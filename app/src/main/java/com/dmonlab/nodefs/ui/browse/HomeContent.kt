package com.dmonlab.nodefs.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.db.RemoteConnectionEntity
import com.dmonlab.nodefs.data.model.Bookmark
import com.dmonlab.nodefs.data.model.QuickCategory
import com.dmonlab.nodefs.data.model.RecentLocation
import com.dmonlab.nodefs.data.model.RefreshControls
import com.dmonlab.nodefs.data.model.StorageRoot
import com.dmonlab.nodefs.data.remote.RemoteType
import com.dmonlab.nodefs.data.remote.remoteType
import com.dmonlab.nodefs.ui.components.CenteredMaxWidthBox
import com.dmonlab.nodefs.ui.components.NodeFsBrandMark
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.NodeFsPullToRefreshBox
import com.dmonlab.nodefs.ui.components.SectionHeader
import com.dmonlab.nodefs.ui.components.StatusPill
import com.dmonlab.nodefs.ui.components.categoryIconRes
import com.dmonlab.nodefs.ui.components.kindTint
import com.dmonlab.nodefs.ui.components.remoteTypeIconRes

private sealed interface HomeStorageCard {
    data class Local(val root: StorageRoot) : HomeStorageCard
    data class Remote(val connection: RemoteConnectionEntity) : HomeStorageCard
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeContent(
    state: BrowseUiState,
    onOpenRoot: (StorageRoot) -> Unit,
    onOpenCategory: (QuickCategory) -> Unit,
    onOpenSettings: () -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onRequestAccess: () -> Unit,
    onOpenPinned: () -> Unit,
    onOpenBookmark: (Bookmark) -> Unit,
    onOpenRemote: (RemoteConnectionEntity) -> Unit,
    onDismissHero: () -> Unit,
    onNewTab: () -> Unit,
    onOpenRecent: (RecentLocation) -> Unit,
    onClearRecent: () -> Unit,
    tabsBar: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val showRefreshButton = state.refreshControls != RefreshControls.PULL_ONLY
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val storageCards = buildList {
        state.roots.sortedByDescending { it.isPrimary }.forEach { add(HomeStorageCard.Local(it)) }
        state.storageConnections.forEach { add(HomeStorageCard.Remote(it)) }
    }
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            NodeFsBrandMark(size = 36.dp, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.app_name))
                        }
                    },
                    actions = {
                        IconButton(onClick = onNewTab) {
                            Icon(
                                painter = painterResource(R.drawable.ic_add),
                                contentDescription = "New tab",
                            )
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                painter = painterResource(R.drawable.ic_settings),
                                contentDescription = stringResource(R.string.cd_settings),
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
                tabsBar?.invoke()
            }
        },
    ) { padding ->
        NodeFsPullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            enabled = state.refreshControls != RefreshControls.BUTTON_ONLY,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            CenteredMaxWidthBox {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                if (!state.heroDismissed) {
                    item(key = "hero") {
                        HeroCard(accessGranted = state.accessGranted, onDismiss = onDismissHero)
                    }
                }
                if (!state.accessGranted) {
                    item(key = "access") {
                        AccessBanner(onRequestAccess = onRequestAccess)
                    }
                }
                item(key = "storage-header") {
                    SectionHeader(
                        title = "Storage",
                        actionLabel = if (showRefreshButton) stringResource(R.string.action_refresh) else null,
                        onAction = if (showRefreshButton) onRefresh else null,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (storageCards.isEmpty()) {
                    item(key = "storage-empty") {
                        TonalInfoCard(
                            title = "No storage volumes found",
                            body = "Mount internal storage or an SD card, then refresh. If access is limited, grant All files access above.",
                        )
                    }
                } else {
                    item(key = "storage-grid") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            storageCards.chunked(2).forEach { rowCards ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    rowCards.forEach { card ->
                                        when (card) {
                                            is HomeStorageCard.Local -> StorageCard(
                                                root = card.root,
                                                onClick = { onOpenRoot(card.root) },
                                                modifier = Modifier.weight(1f),
                                            )
                                            is HomeStorageCard.Remote -> RemoteStorageCard(
                                                connection = card.connection,
                                                onClick = { onOpenRemote(card.connection) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "quick-header") {
                    SectionHeader(title = "Quick access", modifier = Modifier.padding(top = 10.dp))
                }
                item(key = "quick-grid") {
                    QuickAccessGrid(state = state, onOpenCategory = onOpenCategory)
                }
                if (state.recentLocations.isNotEmpty()) {
                    item(key = "recent-header") {
                        SectionHeader(
                            title = "Recent",
                            actionLabel = "Clear",
                            onAction = onClearRecent,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    item(key = "recent-row") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(state.recentLocations, key = { it.key }) { location ->
                                RecentLocationCard(location = location, onClick = { onOpenRecent(location) })
                            }
                        }
                    }
                }
                if (state.bookmarks.isNotEmpty()) {
                    item(key = "pins-header") {
                        SectionHeader(
                            title = "Pinned",
                            actionLabel = "See all",
                            onAction = onOpenPinned,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    item(key = "pins-row") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(state.bookmarks.take(8), key = { it.id }) { bookmark ->
                                PinnedPreviewCard(bookmark = bookmark, onClick = { onOpenBookmark(bookmark) })
                            }
                        }
                    }
                }
                item(key = "footer") {
                    Text(
                        text = "Folders and files stay on this device. Remote passwords are encrypted with the Android Keystore.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 14.dp, start = 4.dp, end = 4.dp),
                    )
                }
                }
            }
        }
    }
}

@Composable
private fun HeroCard(accessGranted: Boolean, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val endTint = lerp(scheme.primaryContainer, scheme.secondaryContainer, 0.45f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(listOf(scheme.primaryContainer, endTint))),
    ) {
        Column(modifier = Modifier.padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NodeFsBrandMark(size = 44.dp, tint = scheme.onPrimaryContainer)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "NODE FS",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    letterSpacing = 1.6.sp,
                    color = scheme.onPrimaryContainer.copy(alpha = 0.86f),
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onDismiss,
                    enabled = accessGranted,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = scheme.onPrimaryContainer,
                        disabledContentColor = scheme.onPrimaryContainer.copy(alpha = 0.38f),
                    ),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Dismiss")
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.app_tagline),
                style = MaterialTheme.typography.headlineMediumEmphasized,
                color = scheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Browse anything, stage every change, and keep the final say before it touches your files.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onPrimaryContainer.copy(alpha = 0.88f),
            )
            Spacer(Modifier.height(16.dp))
            StatusPill(
                text = if (accessGranted) "All files access active" else "Limited storage access",
                container = if (accessGranted) scheme.onPrimaryContainer.copy(alpha = 0.11f) else scheme.errorContainer,
                content = if (accessGranted) scheme.onPrimaryContainer else scheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun AccessBanner(onRequestAccess: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    painter = painterResource(R.drawable.ic_lock),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Grant all files access", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Node FS needs it to list every folder, create files and run queued actions across this device.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onRequestAccess,
                modifier = Modifier.align(Alignment.End),
            ) { Text("Open settings") }
        }
    }
}

@Composable
private fun TonalInfoCard(title: String, body: String) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StorageCard(root: StorageRoot, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = modifier.heightIn(min = 148.dp),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NodeFsIconTile(
                    icon = if (root.removable) R.drawable.ic_storage else R.drawable.ic_smartphone,
                    tint = MaterialTheme.colorScheme.primary,
                    size = 44.dp,
                    iconSize = 24.dp,
                    shape = MaterialTheme.shapes.medium,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = root.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = root.path,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { root.usedFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (root.totalBytes > 0L) {
                    val usedPercent = (root.usedFraction * 100f).roundToInt().coerceIn(0, 100)
                    "$usedPercent% used · ${FileFormats.formatSize(root.freeBytes)} free of ${FileFormats.formatSize(root.totalBytes)}"
                } else {
                    "Storage volume"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RemoteStorageCard(connection: RemoteConnectionEntity, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val type = connection.remoteType()
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = modifier.heightIn(min = 148.dp),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NodeFsIconTile(
                    icon = remoteTypeIconRes(type),
                    tint = scheme.primary,
                    size = 44.dp,
                    iconSize = 24.dp,
                    shape = MaterialTheme.shapes.medium,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = connection.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = type.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = when {
                    type == RemoteType.CLOUD -> stringResource(R.string.tag_cloud_folder)
                    connection.host.isNotBlank() -> connection.host
                    else -> stringResource(R.string.tag_remote_storage)
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.tag_tap_to_browse),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.primary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun RecentLocationCard(location: RecentLocation, onClick: () -> Unit) {
    val category = if (location.kind == "category") QuickCategory.fromName(location.value) else null
    val icon = when {
        category != null -> categoryIconRes(category)
        else -> R.drawable.ic_folder
    }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.width(188.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NodeFsIconTile(
                icon = icon,
                tint = MaterialTheme.colorScheme.primary,
                size = 40.dp,
                iconSize = 22.dp,
                shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = location.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (category != null) "Collection" else location.value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QuickAccessGrid(state: BrowseUiState, onOpenCategory: (QuickCategory) -> Unit) {
    val rows = listOf(
        listOf(QuickCategory.DOWNLOADS, QuickCategory.IMAGES, QuickCategory.DOCUMENTS),
        listOf(QuickCategory.AUDIO, QuickCategory.ARCHIVES, QuickCategory.TRASH),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { category ->
                    CategoryTile(
                        category = category,
                        subtitle = categorySubtitle(category, state),
                        onClick = { onOpenCategory(category) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun categoryTint(category: QuickCategory): Color = when (category) {
    QuickCategory.DOWNLOADS -> MaterialTheme.colorScheme.primary
    QuickCategory.IMAGES -> MaterialTheme.colorScheme.tertiary
    QuickCategory.DOCUMENTS -> MaterialTheme.colorScheme.secondary
    QuickCategory.AUDIO -> MaterialTheme.colorScheme.primary
    QuickCategory.ARCHIVES -> MaterialTheme.colorScheme.tertiary
    QuickCategory.TRASH -> MaterialTheme.colorScheme.error
}

fun categorySubtitle(category: QuickCategory, state: BrowseUiState): String = when (category) {
    QuickCategory.DOWNLOADS -> state.downloadsCount?.let { count -> "$count item${if (count == 1) "" else "s"}" } ?: "Folder"
    QuickCategory.TRASH -> state.trashItems.size.let { count -> if (count == 0) "Empty" else "$count item${if (count == 1) "" else "s"}" }
    else -> state.categorySummary.counts[category]?.let { count -> "$count item${if (count == 1) "" else "s"}" } ?: "Scanning…"
}

@Composable
private fun CategoryTile(
    category: QuickCategory,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = categoryTint(category)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.heightIn(min = 116.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            NodeFsIconTile(
                icon = categoryIconRes(category),
                tint = tint,
                size = 40.dp,
                iconSize = 22.dp,
                shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.height(10.dp))
            Column {
                Text(
                    text = category.title,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PinnedPreviewCard(bookmark: Bookmark, onClick: () -> Unit) {
    val icon = if (bookmark.remoteId != null) R.drawable.ic_bookmark else com.dmonlab.nodefs.ui.components.fileIconRes(bookmark.kind, bookmark.name)
    val tint = if (bookmark.remoteId != null) MaterialTheme.colorScheme.primary else kindTint(bookmark.kind)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.width(200.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NodeFsIconTile(
                icon = icon,
                tint = tint,
                size = 40.dp,
                iconSize = 22.dp,
                shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bookmark.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        bookmark.remoteId != null -> stringResource(R.string.tag_remote)
                        bookmark.isDirectory -> stringResource(R.string.tag_folder)
                        else -> stringResource(R.string.tag_file)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
