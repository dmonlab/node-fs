package com.dmonlab.nodefs.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.BuildConfig
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.LocalServerConfig
import com.dmonlab.nodefs.data.LocalServerManager
import com.dmonlab.nodefs.data.StorageAccess
import com.dmonlab.nodefs.data.model.AppSettings
import com.dmonlab.nodefs.data.model.MaterialYouStyle
import com.dmonlab.nodefs.data.model.RefreshControls
import com.dmonlab.nodefs.data.model.SortDirection
import com.dmonlab.nodefs.data.model.SortField
import com.dmonlab.nodefs.data.model.SortOrder
import com.dmonlab.nodefs.data.model.ThemeMode
import com.dmonlab.nodefs.data.model.TimestampFormat
import com.dmonlab.nodefs.data.model.ViewMode
import com.dmonlab.nodefs.service.LocalServerService
import com.dmonlab.nodefs.ui.browse.FolderPickerSheet
import com.dmonlab.nodefs.ui.components.BackIconButton
import com.dmonlab.nodefs.ui.components.CenteredMaxWidthBox
import com.dmonlab.nodefs.ui.components.NodeFsBrandMark
import com.dmonlab.nodefs.ui.components.NodeFsIconTile
import com.dmonlab.nodefs.ui.components.SingleChoiceConnectedGroup
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var accessGranted by remember { mutableStateOf(StorageAccess.hasFullAccess(context)) }
    val serverState by LocalServerManager.state.collectAsStateWithLifecycle()
    var serverRoot by remember { mutableStateOf(container.localRepository.downloadsDirectory().absolutePath) }
    var serverPort by remember { mutableStateOf(LocalServerManager.state.value.port.toString()) }
    var serverUser by remember { mutableStateOf(LocalServerManager.state.value.username) }
    var serverPassword by remember { mutableStateOf(LocalServerManager.state.value.password) }
    var serverReadOnly by remember { mutableStateOf(LocalServerManager.state.value.readOnly) }
    var choosingServerRoot by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) accessGranted = StorageAccess.hasFullAccess(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun openAccessSettings() {
        val intent = StorageAccess.settingsIntent(context)
        val launched = intent != null && runCatching { context.startActivity(intent) }.isSuccess
        if (!launched) StorageAccess.fallbackSettingsIntent()?.let { fallback -> runCatching { context.startActivity(fallback) } }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val layoutDirection = LocalLayoutDirection.current

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(stringResource(R.string.title_settings)) },
                navigationIcon = { BackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        CenteredMaxWidthBox(
            modifier = Modifier.padding(
                start = padding.calculateStartPadding(layoutDirection),
                end = padding.calculateEndPadding(layoutDirection),
                top = padding.calculateTopPadding(),
            ),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 36.dp + padding.calculateBottomPadding(),
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "appearance") {
                    SettingsSection(title = "Appearance") {
                        Text("Theme", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        SingleChoiceConnectedGroup(
                            options = ThemeMode.entries,
                            selected = settings.themeMode,
                            onSelect = { mode -> scope.launch { container.settingsStore.setThemeMode(mode) } },
                            labelOf = { it.label },
                        )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dynamic color", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    "Follow the wallpaper palette when available."
                                } else {
                                    "Available on Android 12 and newer. Node FS uses its navy, periwinkle and coral palette here."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                            onCheckedChange = { enabled -> scope.launch { container.settingsStore.setDynamicColor(enabled) } },
                            enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                        )
                    }
                    if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Spacer(Modifier.height(10.dp))
                        Text("Material You style", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Choose how the wallpaper seed is expanded into Material 3 Expressive roles. No custom palettes or seeds.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            MaterialYouStyle.entries.forEach { style ->
                                FilterChip(
                                    selected = settings.materialYouStyle == style,
                                    onClick = { scope.launch { container.settingsStore.setMaterialYouStyle(style) } },
                                    label = { Text(style.label) },
                                    leadingIcon = if (settings.materialYouStyle == style) {
                                        { Icon(painter = painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp)) }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "browsing") {
                SettingsSection(title = "Browsing defaults") {
                    Text("Layout", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceConnectedGroup(
                        options = ViewMode.entries,
                        selected = settings.viewMode,
                        onSelect = { mode -> scope.launch { container.settingsStore.setViewMode(mode) } },
                        labelOf = { mode -> if (mode == ViewMode.LIST) "List" else "Grid" },
                        iconOf = { mode -> if (mode == ViewMode.LIST) R.drawable.ic_list else R.drawable.ic_grid },
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    Text("Sort by", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        SortField.entries.forEach { field ->
                            FilterChip(
                                selected = settings.sortOrder.field == field,
                                onClick = {
                                    scope.launch {
                                        container.settingsStore.setSortOrder(
                                            SortOrder(field = field, direction = settings.sortOrder.direction),
                                        )
                                    }
                                },
                                label = { Text(field.label) },
                                leadingIcon = if (settings.sortOrder.field == field) {
                                    { Icon(painter = painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp)) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Show hidden files", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Display dot-files and dot-folders in local folders and remote listings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = settings.showHiddenFiles,
                            onCheckedChange = { enabled -> scope.launch { container.settingsStore.setShowHiddenFiles(enabled) } },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Direction", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceConnectedGroup(
                        options = SortDirection.entries,
                        selected = settings.sortOrder.direction,
                        onSelect = { direction ->
                            scope.launch {
                                container.settingsStore.setSortOrder(settings.sortOrder.copy(direction = direction))
                            }
                        },
                        labelOf = { direction -> if (direction == SortDirection.ASCENDING) "Ascending" else "Descending" },
                    )
                }
            }

            item(key = "timestamps") {
                SettingsSection(title = "Dates & timestamps") {
                    Text("Timestamp style", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "How modified dates appear in file lists, remote folders, archives, Trash and Properties. Date only hides the time and relative ages.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    SingleChoiceConnectedGroup(
                        options = TimestampFormat.entries,
                        selected = settings.timestampFormat,
                        onSelect = { format -> scope.launch { container.settingsStore.setTimestampFormat(format) } },
                        labelOf = { it.label },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = when (settings.timestampFormat) {
                            TimestampFormat.EXACT_TIME -> "Example: ${FileFormats.formatTimestamp(System.currentTimeMillis(), TimestampFormat.EXACT_TIME)}"
                            TimestampFormat.RELATIVE -> "Example: ${FileFormats.formatRelativeTime(System.currentTimeMillis() - 60_000L)}"
                            TimestampFormat.DATE_ONLY -> "Example: ${FileFormats.formatTimestamp(System.currentTimeMillis(), TimestampFormat.DATE_ONLY)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            item(key = "refresh") {
                SettingsSection(title = "Refresh controls") {
                    Text("Show refresh actions", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Choose whether to refresh by pulling down in lists, with Refresh buttons in Home, Browse and remote folders, or both.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    SingleChoiceConnectedGroup(
                        options = RefreshControls.entries,
                        selected = settings.refreshControls,
                        onSelect = { controls -> scope.launch { container.settingsStore.setRefreshControls(controls) } },
                        labelOf = { it.label },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = when (settings.refreshControls) {
                            RefreshControls.PULL_ONLY -> stringResource(R.string.action_refresh_controls_pull_only)
                            RefreshControls.BUTTON_ONLY -> stringResource(R.string.action_refresh_controls_button_only)
                            RefreshControls.BOTH -> stringResource(R.string.action_refresh_controls_both)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            item(key = "storage") {
                SettingsSection(title = "Storage & privacy") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NodeFsIconTile(
                            icon = R.drawable.ic_lock,
                            tint = if (accessGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            size = 42.dp,
                            iconSize = 22.dp,
                            shape = MaterialTheme.shapes.medium,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("All files access", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (accessGranted) "Granted — local file actions are available." else "Not granted — browsing and queue actions are limited.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!accessGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            TextButton(onClick = { openAccessSettings() }) { Text("Allow") }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    Text("Trash retention", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Deleted items stay restorable for 30 days. After that they are removed the next time Trash is opened.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    Text("Remote credentials", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Passwords are encrypted with an AES-256-GCM key held in the Android Keystore. SFTP host keys are trusted on first use and verified on every later connection. Plain FTP and HTTP WebDAV are available for local servers; use FTPS, SFTP or HTTPS elsewhere.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "sharing") {
                SettingsSection(title = "Local sharing server") {
                    Text("HTTP / WebDAV share", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Share a folder over the local network with optional HTTP Basic authentication and a read-only mode. Runs as a foreground service with a notification.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = MaterialTheme.shapes.largeIncreased,
                        color = if (serverState.running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (serverState.running) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = if (serverState.running) "Sharing on port ${serverState.port}" else "Server stopped",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            if (serverState.running) {
                                Text(
                                    text = buildList {
                                        LocalServerManager.localAddresses().forEach { add("http://$it:${serverState.port}") }
                                        add("http://127.0.0.1:${serverState.port}")
                                    }.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Text(
                                    text = "Folder: ${serverState.rootPath} · ${if (serverState.readOnly) "read-only" else "read/write"}${if (serverState.username.isNotBlank()) " · user ${serverState.username}" else " · no auth"}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            serverState.lastError?.let { error ->
                                Spacer(Modifier.height(4.dp))
                                Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = MaterialTheme.shapes.largeIncreased,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Shared folder", style = MaterialTheme.typography.titleSmall)
                                Text(serverRoot, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(onClick = { choosingServerRoot = true }, enabled = !serverState.running) {
                                Text("Choose…")
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = serverPort,
                            onValueChange = { value -> if (value.length <= 5 && value.all { it.isDigit() }) serverPort = value },
                            label = { Text("Port") },
                            singleLine = true,
                            shape = MaterialTheme.shapes.large,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            enabled = !serverState.running,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = serverUser,
                            onValueChange = { serverUser = it },
                            label = { Text("Username") },
                            singleLine = true,
                            shape = MaterialTheme.shapes.large,
                            enabled = !serverState.running,
                            modifier = Modifier.weight(1.5f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = serverPassword,
                        onValueChange = { serverPassword = it },
                        label = { Text("Password") },
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        enabled = !serverState.running,
                        supportingText = { Text("Leave username and password blank to disable authentication.") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Read-only", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Reject PUT, DELETE and MKCOL from clients.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = serverReadOnly,
                            onCheckedChange = { serverReadOnly = it },
                            enabled = !serverState.running,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (serverState.running) {
                            OutlinedButton(onClick = { LocalServerService.stop(context) }) { Text("Stop server") }
                        } else {
                            Button(
                                onClick = {
                                    LocalServerService.start(
                                        context,
                                        LocalServerConfig(
                                            rootPath = serverRoot,
                                            port = serverPort.toIntOrNull() ?: 8080,
                                            username = serverUser.trim(),
                                            password = serverPassword,
                                            readOnly = serverReadOnly,
                                        ),
                                    )
                                },
                            ) { Text("Start server") }
                        }
                    }
                }
            }

            item(key = "about") {
                SettingsSection(title = "About") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NodeFsBrandMark(size = 52.dp, contentDescription = "Node FS icon")
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Node FS", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = stringResource(R.string.app_tagline),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Version ${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "A Material 3 Expressive file manager: local and remote browsing, a persistent staged-action queue, ZIP/TAR/7z archives, native previews, a built-in editor, and share/open-with integration.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            }
        }
    }

    if (choosingServerRoot) {
        FolderPickerSheet(
            title = "Choose folder to share",
            confirmLabel = "Share this folder",
            startPath = serverRoot,
            localRepository = container.localRepository,
            onConfirm = { chosen ->
                serverRoot = chosen
                choosingServerRoot = false
            },
            onDismiss = { choosingServerRoot = false },
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
        )
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                content()
            }
        }
    }
}
