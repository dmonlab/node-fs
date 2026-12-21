package com.dmonlab.lattice.ui.network

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.lattice.R
import com.dmonlab.lattice.data.db.RemoteConnectionEntity
import com.dmonlab.lattice.data.remote.ConnectionDraft
import com.dmonlab.lattice.data.remote.RemoteType
import com.dmonlab.lattice.data.remote.effectivePort
import com.dmonlab.lattice.data.remote.remoteType
import com.dmonlab.lattice.data.remote.startPath
import com.dmonlab.lattice.data.remote.validateConnectionDraft
import com.dmonlab.lattice.ui.components.EmptyState
import com.dmonlab.lattice.ui.components.LatticeIconTile
import com.dmonlab.lattice.ui.components.remoteTypeIconRes
import com.dmonlab.lattice.ui.browse.ConfirmDialog

private fun newDraft(): ConnectionDraft = ConnectionDraft(
    name = "",
    type = RemoteType.SFTP,
    host = "",
    port = "",
    username = "",
    password = "",
    rootPath = "/",
    useTls = true,
)

private fun RemoteConnectionEntity.toDraft(): ConnectionDraft = ConnectionDraft(
    id = id,
    name = name,
    type = remoteType(),
    host = host,
    port = port.takeIf { it > 0 }?.toString().orEmpty(),
    username = username,
    password = "",
    rootPath = rootPath,
    useTls = useTls,
)

private fun connectionAddress(connection: RemoteConnectionEntity): String {
    val type = connection.remoteType()
    if (type == RemoteType.CLOUD) return "Cloud folder · system document provider"
    val auth = if (connection.username.isNotBlank()) "${connection.username}@" else ""
    val portPart = if (connection.port > 0) ":${connection.port}" else ""
    return "$auth${connection.host}$portPart  ·  ${connection.startPath()}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkScreen(
    viewModel: NetworkViewModel,
    onOpenConnection: (RemoteConnectionEntity) -> Unit,
) {
    val connections by viewModel.connections.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    var editor by remember { mutableStateOf<ConnectionDraft?>(null) }
    var pendingDelete by remember { mutableStateOf<RemoteConnectionEntity?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                NetworkEvent.Saved -> editor = null
                NetworkEvent.Deleted -> Unit
            }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Connections") },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    viewModel.clearTest()
                    editor = newDraft()
                },
                icon = { Icon(painter = painterResource(R.drawable.ic_add), contentDescription = null) },
                text = { Text("Add connection") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "intro") {
                RemoteIntroCard()
            }
            if (connections.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = R.drawable.ic_cloud,
                        title = "No connections yet",
                        message = "Add an SFTP server, FTP/FTPS account, SMB share, WebDAV server or a cloud folder from a provider on this device.",
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            } else {
                items(connections, key = { it.id }) { connection ->
                    ConnectionCard(
                        connection = connection,
                        onClick = { onOpenConnection(connection) },
                        onEdit = {
                            viewModel.clearTest()
                            editor = connection.toDraft()
                        },
                        onDelete = { pendingDelete = connection },
                    )
                }
            }
        }
    }

    editor?.let { draft ->
        ConnectionEditorDialog(
            initialDraft = draft,
            viewModel = viewModel,
            onDismiss = { editor = null },
        )
    }

    pendingDelete?.let { connection ->
        ConfirmDialog(
            title = "Remove connection?",
            message = "Remove ${connection.name} and any pinned items that point to it? Files on the server are not changed.",
            confirmLabel = "Remove",
            destructive = true,
            onConfirm = {
                viewModel.deleteConnection(connection)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun RemoteIntroCard() {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LatticeIconTile(
                icon = R.drawable.ic_cloud,
                tint = MaterialTheme.colorScheme.primary,
                size = 46.dp,
                iconSize = 25.dp,
                shape = RoundedCornerShape(15.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Your servers, one shelf", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "SFTP, FTP/FTPS, SMB, WebDAV and cloud folders from installed providers. Passwords are encrypted with the Android Keystore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    connection: RemoteConnectionEntity,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val type = connection.remoteType()
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LatticeIconTile(
                icon = remoteTypeIconRes(type),
                tint = MaterialTheme.colorScheme.primary,
                size = 48.dp,
                iconSize = 26.dp,
                shape = RoundedCornerShape(16.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = connection.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (connection.encryptedPassword.isNotBlank()) {
                        Spacer(Modifier.width(5.dp))
                        Icon(
                            painter = painterResource(R.drawable.ic_lock),
                            contentDescription = "Saved credentials are encrypted",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Text(
                    text = "${type.label} · ${connectionAddress(connection)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert),
                        contentDescription = "Actions for ${connection.name}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Edit connection") },
                        leadingIcon = {
                            Icon(painter = painterResource(R.drawable.ic_edit), contentDescription = null, modifier = Modifier.size(20.dp))
                        },
                        onClick = {
                            menuExpanded = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Remove connection") },
                        leadingIcon = {
                            Icon(painter = painterResource(R.drawable.ic_delete), contentDescription = null, modifier = Modifier.size(20.dp))
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

private fun defaultRootPath(type: RemoteType): String = when (type) {
    RemoteType.CLOUD, RemoteType.SMB -> ""
    else -> "/"
}

private fun typeHelper(type: RemoteType): String = when (type) {
    RemoteType.SFTP -> "SFTP trusts the host key on first connect and remembers its SHA-256 fingerprint. If the server is rebuilt, remove and re-add the connection."
    RemoteType.FTP -> "FTP sends credentials in clear text. Prefer FTPS or SFTP on untrusted networks."
    RemoteType.FTPS -> "Explicit TLS on port 21 by default. Most servers negotiate TLS after connecting."
    RemoteType.SMB -> "Username may be DOMAIN\\user. Leave username blank for guest shares. SMB 2/3 is supported."
    RemoteType.WEBDAV -> "Use the WebDAV root path, for example /remote.php/dav/files/you on Nextcloud. Basic authentication over HTTPS is recommended."
    RemoteType.CLOUD -> "Choose a folder exposed by any document provider installed on this device: Google Drive, OneDrive, Dropbox, Nextcloud, a NAS app or local storage."
}

@Composable
private fun rootPathSupporting(type: RemoteType): String = when (type) {
    RemoteType.SMB -> "Start with the share name, then an optional folder: media or media/Photos"
    RemoteType.WEBDAV -> "Path on the server to open first. Use / if the host is already the DAV root."
    RemoteType.SFTP -> "Folder to open first, for example / or /home/you"
    RemoteType.FTP, RemoteType.FTPS -> "Folder to open first. Use / in most cases."
    RemoteType.CLOUD -> ""
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionEditorDialog(
    initialDraft: ConnectionDraft,
    viewModel: NetworkViewModel,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf(initialDraft) }
    var attempted by remember { mutableStateOf(false) }
    var cloudPickError by remember { mutableStateOf<String?>(null) }
    val testState by viewModel.testState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val validation = validateConnectionDraft(draft)
    val isEditing = initialDraft.id != null
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val focusManager = LocalFocusManager.current
    val nextAction = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })
    val doneAction = KeyboardActions(onDone = { focusManager.clearFocus() })

    val cloudPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val persisted = runCatching { context.contentResolver.takePersistableUriPermission(uri, readWrite) }.isSuccess ||
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
            draft = draft.copy(rootPath = uri.toString())
            attempted = false
            cloudPickError = if (persisted) null else "Couldn't keep access to that folder. Try choosing it again."
            viewModel.clearTest()
        }
    }

    fun update(next: ConnectionDraft) {
        draft = next
        viewModel.clearTest()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .imePadding(),
                containerColor = MaterialTheme.colorScheme.surface,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    LargeTopAppBar(
                        title = { Text(if (isEditing) "Edit connection" else "New connection") },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_close),
                                    contentDescription = "Close",
                                )
                            }
                        },
                        scrollBehavior = scrollBehavior,
                    )
                },
                bottomBar = {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    attempted = true
                                    if (validation == null) viewModel.testConnection(draft)
                                },
                                enabled = !testState.testing,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (testState.testing) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.5.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Testing…")
                                } else {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_refresh),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Test")
                                }
                            }
                            Button(
                                onClick = {
                                    attempted = true
                                    if (validation == null) viewModel.saveConnection(draft)
                                },
                                enabled = !testState.testing,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(if (isEditing) "Save changes" else "Save")
                            }
                        }
                    }
                },
            ) { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Connection type",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                RemoteType.entries.forEach { type ->
                                    FilterChip(
                                        selected = draft.type == type,
                                        onClick = {
                                            if (draft.type != type) {
                                                update(
                                                    draft.copy(
                                                        type = type,
                                                        host = if (type == RemoteType.CLOUD) "" else draft.host,
                                                        port = "",
                                                        username = if (type == RemoteType.CLOUD) "" else draft.username,
                                                        password = if (type == RemoteType.CLOUD) "" else draft.password,
                                                        rootPath = defaultRootPath(type),
                                                        useTls = true,
                                                    ),
                                                )
                                            }
                                        },
                                        label = { Text(type.label) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = draft.type.tagline,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = draft.name,
                        onValueChange = { update(draft.copy(name = it)) },
                        label = { Text("Connection name") },
                        placeholder = { Text("e.g., Home NAS") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = nextAction,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (draft.type == RemoteType.CLOUD) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    LatticeIconTile(
                                        icon = R.drawable.ic_cloud,
                                        tint = MaterialTheme.colorScheme.primary,
                                        size = 44.dp,
                                        iconSize = 24.dp,
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Cloud folder", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            text = if (draft.rootPath.isBlank()) {
                                                "No folder linked yet"
                                            } else {
                                                Uri.decode(draft.rootPath).substringAfterLast('/').ifBlank { "Folder linked" }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                FilledTonalButton(
                                    onClick = { cloudPicker.launch(null) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(painter = painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (draft.rootPath.isBlank()) "Choose cloud folder" else "Change folder")
                                }
                                cloudPickError?.let { message ->
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                        EditorInfoCard(typeHelper(RemoteType.CLOUD))
                    } else {
                        OutlinedTextField(
                            value = draft.host,
                            onValueChange = { update(draft.copy(host = it)) },
                            label = { Text("Host or IP address") },
                            placeholder = { Text("nas.local or 192.168.1.20") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            keyboardActions = nextAction,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedTextField(
                                value = draft.username,
                                onValueChange = { update(draft.copy(username = it)) },
                                label = { Text("Username") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                keyboardActions = nextAction,
                                modifier = Modifier.weight(1.5f),
                            )
                            OutlinedTextField(
                                value = draft.port,
                                onValueChange = { value -> if (value.length <= 5 && value.all { it.isDigit() }) update(draft.copy(port = value)) },
                                label = { Text("Port") },
                                placeholder = { Text(effectivePort(draft.type, "", draft.useTls).toString()) },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                keyboardActions = nextAction,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        OutlinedTextField(
                            value = draft.password,
                            onValueChange = { update(draft.copy(password = it)) },
                            label = { Text("Password") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = doneAction,
                            supportingText = {
                                Text(
                                    if (isEditing) "Leave blank to keep the saved password." else "Stored encrypted with the Android Keystore.",
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (draft.type == RemoteType.WEBDAV) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Use HTTPS", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "Turn off only for a local HTTP WebDAV server.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Switch(
                                        checked = draft.useTls,
                                        onCheckedChange = { checked ->
                                            val keepPort = if (draft.port.trim() in setOf("", "80", "443")) "" else draft.port
                                            update(draft.copy(useTls = checked, port = keepPort))
                                        },
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = draft.rootPath,
                            onValueChange = { update(draft.copy(rootPath = it)) },
                            label = { Text(if (draft.type == RemoteType.SMB) "Share and start folder" else "Start folder") },
                            placeholder = {
                                Text(
                                    when (draft.type) {
                                        RemoteType.SMB -> "media/Photos"
                                        RemoteType.SFTP -> "/home/you"
                                        RemoteType.WEBDAV -> "/remote.php/dav/files/you"
                                        else -> "/"
                                    },
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = doneAction,
                            supportingText = { Text(rootPathSupporting(draft.type)) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        EditorInfoCard(typeHelper(draft.type))
                    }

                    if (attempted && validation != null) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_info),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = validation,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    if (testState.testing || testState.message != null) {
                        val success = testState.success
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = when (success) {
                                true -> MaterialTheme.colorScheme.primaryContainer
                                false -> MaterialTheme.colorScheme.errorContainer
                                null -> MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (testState.testing) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.5.dp)
                                } else {
                                    Icon(
                                        painter = painterResource(if (success == true) R.drawable.ic_check else R.drawable.ic_info),
                                        contentDescription = null,
                                        tint = if (success == true) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = testState.message ?: "Testing connection…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = when (success) {
                                        true -> MaterialTheme.colorScheme.onPrimaryContainer
                                        false -> MaterialTheme.colorScheme.onErrorContainer
                                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.weight(1f),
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
private fun EditorInfoCard(text: String) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_info),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
