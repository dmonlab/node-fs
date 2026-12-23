package com.dmonlab.nodefs.ui.browse

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.ArchiveFormat
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.FileTemplates
import com.dmonlab.nodefs.data.LocalFileRepository
import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.StorageRoot
import com.dmonlab.nodefs.ui.components.NodeFsTray
import com.dmonlab.nodefs.ui.components.rememberNodeFsTrayState
import com.dmonlab.nodefs.ui.components.rememberTrayHideThen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    helper: String? = null,
    validate: (String) -> String? = { value -> if (value.isBlank()) "This field can't be empty." else null },
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
) {
    var value by remember {
        mutableStateOf(TextFieldValue(initialValue, selection = TextRange(0, initialValue.length)))
    }
    var error by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    val submit = {
        val trimmed = value.text.trim()
        val message = validate(trimmed)
        if (message != null) {
            error = message
        } else {
            onConfirm(trimmed)
        }
    }
    NodeFsTray(
        title = title,
        onDismissRequest = onDismiss,
        actions = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = { submit() }) { Text(confirmLabel) }
        },
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = { value = it; error = null },
            label = { Text(label) },
            singleLine = true,
            shape = MaterialTheme.shapes.large,
            isError = error != null,
            supportingText = {
                when {
                    error != null -> Text(error.orEmpty())
                    helper != null -> Text(helper)
                }
            },
            keyboardOptions = keyboardOptions,
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewFileDialog(
    onConfirm: (name: String, templateId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var template by remember { mutableStateOf(FileTemplates.all.first()) }
    var fileName by remember { mutableStateOf(template.defaultFileName) }
    var error by remember { mutableStateOf<String?>(null) }
    val trayState = rememberNodeFsTrayState()
    fun submit() {
        val resolved = FileTemplates.resolveName(fileName, template)
        val message = when {
            resolved.isBlank() -> "Enter a file name."
            resolved.contains('/') || resolved.contains('\\') -> "Names can't contain slashes."
            resolved == "." || resolved == ".." -> "That name isn't allowed."
            else -> null
        }
        if (message != null) {
            error = message
        } else {
            val templateId = template.id
            trayState.hideAndThen { onConfirm(resolved, templateId) }
        }
    }
    NodeFsTray(
        title = "New file",
        subtitle = "Start from a template, then name the file.",
        trayState = trayState,
        onDismissRequest = onDismiss,
        actions = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = { submit() }) { Text("Create & edit") }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                shape = MaterialTheme.shapes.largeIncreased,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Start from a template",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FileTemplates.all.forEach { option ->
                            FilterChip(
                                selected = template.id == option.id,
                                onClick = {
                                    val previousDefault = template.defaultFileName
                                    template = option
                                    if (fileName.isBlank() || fileName == previousDefault) fileName = option.defaultFileName
                                    error = null
                                },
                                label = { Text(option.label) },
                            )
                        }
                    }
                }
            }
            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it; error = null },
                label = { Text("File name") },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                isError = error != null,
                supportingText = {
                    Text(error ?: "Extension ${template.extension} is added if you omit one.")
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompressDialog(
    entries: List<FileEntry>,
    destinationDir: String,
    onConfirm: (archiveName: String, format: ArchiveFormat, password: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val suggestedBase = when {
        entries.size > 1 -> "Archive"
        entries.firstOrNull()?.isDirectory == true -> entries.first().name
        else -> entries.firstOrNull()?.let { FileClassifier.stemOf(it.name) }?.ifBlank { "Archive" } ?: "Archive"
    }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var archiveName by remember { mutableStateOf("$suggestedBase.zip") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    fun selectFormat(next: ArchiveFormat) {
        format = next
        archiveName = ArchiveFormat.withFormatExtension(archiveName, next)
        error = null
    }
    fun submit() {
        val trimmed = archiveName.trim()
        val message = when {
            trimmed.isBlank() -> "Enter an archive name."
            trimmed.contains('/') || trimmed.contains('\\') -> "Names can't contain slashes."
            else -> null
        }
        if (message != null) error = message else onConfirm(trimmed, format, if (format == ArchiveFormat.SEVEN_Z) password else "")
    }
    NodeFsTray(
        title = "Compress to archive",
        subtitle = "${entries.size} item${if (entries.size == 1) "" else "s"} selected",
        onDismissRequest = onDismiss,
        actions = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = { submit() }) { Text("Stage compress") }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                shape = MaterialTheme.shapes.largeIncreased,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Archive format",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ArchiveFormat.entries.forEach { option ->
                            FilterChip(
                                selected = format == option,
                                onClick = { selectFormat(option) },
                                label = { Text(option.label) },
                            )
                        }
                    }
                }
            }
            OutlinedTextField(
                value = archiveName,
                onValueChange = { archiveName = it; error = null },
                label = { Text("Archive name") },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                isError = error != null,
                supportingText = {
                    Text(error ?: "Final name: ${ArchiveFormat.withFormatExtension(archiveName, format)}")
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
            if (format == ArchiveFormat.SEVEN_Z) {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password (optional)") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    supportingText = { Text("Encrypts the 7z archive. Leave blank for an ordinary archive.") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Surface(
                shape = MaterialTheme.shapes.largeIncreased,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Destination",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = destinationDir,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "The archive is created when you run the queue.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    NodeFsTray(
        title = title,
        onDismissRequest = onDismiss,
        leadingIcon = if (destructive) R.drawable.ic_delete else null,
        leadingTint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        actions = {
            val runAfterHide = rememberTrayHideThen()
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(
                onClick = { runAfterHide(onConfirm) },
                colors = if (destructive) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) { Text(confirmLabel) }
        },
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun buildFolderStack(startPath: String, roots: List<StorageRoot>): List<String> {
    val normalized = runCatching { File(startPath).canonicalPath }.getOrDefault(File(startPath).absolutePath)
    val root = roots.firstOrNull { normalized == it.path || normalized.startsWith(it.path + File.separator) }
        ?: return listOf(normalized)
    val result = mutableListOf(root.path)
    val relative = normalized.removePrefix(root.path).trimStart('/')
    if (relative.isNotEmpty()) {
        var current = root.path
        for (part in relative.split('/').filter { it.isNotEmpty() }) {
            current = "$current/$part"
            result.add(current)
        }
    }
    return result
}

/**
 * Folder-only destination chooser. It walks real directories (never virtual collections) and lets
 * the user switch volumes or climb to a parent with the trail of folder chips.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FolderPickerSheet(
    title: String,
    confirmLabel: String,
    startPath: String,
    localRepository: LocalFileRepository,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val roots = remember { localRepository.storageRoots() }
    var trail by remember {
        mutableStateOf(buildFolderStack(runCatching { File(startPath).canonicalPath }.getOrDefault(startPath), roots))
    }
    val currentPath = trail.last()
    var folders by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableStateOf(0) }

    LaunchedEffect(currentPath, reloadNonce) {
        loading = true
        error = null
        runCatching {
            withContext(Dispatchers.IO) {
                localRepository.listDirectory(currentPath)
                    .filter { it.isDirectory }
                    .sortedWith(compareBy<FileEntry> { it.name.lowercase() }.thenBy { it.name })
            }
        }.onSuccess { result ->
            folders = result
            loading = false
        }.onFailure { failure ->
            folders = emptyList()
            error = failure.message ?: "Can't read this folder."
            loading = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Choose a folder on this device. The action is staged, not run yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            if (roots.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    roots.forEach { root ->
                        FilterChip(
                            selected = currentPath == root.path || currentPath.startsWith(root.path + File.separator),
                            onClick = { trail = listOf(root.path) },
                            label = { Text(root.label) },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_storage),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Surface(
                shape = MaterialTheme.shapes.largeIncreased,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_folder),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = currentPath,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.StartEllipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { if (trail.size > 1) trail = trail.dropLast(1) },
                        enabled = trail.size > 1,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_upward),
                            contentDescription = "Parent folder",
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 340.dp)
                    .weight(1f, fill = false),
            ) {
                when {
                    loading -> Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator()
                    }
                    error != null -> Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = error.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { reloadNonce++ }) { Text("Try again") }
                        TextButton(onClick = { if (trail.size > 1) trail = trail.dropLast(1) }, enabled = trail.size > 1) {
                            Text("Go to parent folder")
                        }
                    }
                    folders.isEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No subfolders here.\nYou can still choose this folder.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(folders, key = { it.path }) { folder ->
                            Surface(
                                onClick = { trail = trail + folder.path },
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_folder),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = folder.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        painter = painterResource(R.drawable.ic_chevron_right),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onConfirm(currentPath) },
                    enabled = !loading && error == null,
                ) { Text(confirmLabel) }
            }
        }
    }
}


@Composable
fun PasswordInputDialog(
    title: String,
    subtitle: String? = null,
    confirmLabel: String,
    requireConfirmation: Boolean = false,
    initialError: String? = null,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var error by remember(initialError) { mutableStateOf(initialError) }
    fun submit() {
        when {
            password.isEmpty() -> error = "Enter a password."
            requireConfirmation && password != confirmation -> error = "Passwords don't match."
            else -> onConfirm(password)
        }
    }
    NodeFsTray(
        title = title,
        subtitle = subtitle,
        leadingIcon = R.drawable.ic_lock,
        onDismissRequest = onDismiss,
        actions = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = { submit() }) { Text(confirmLabel) }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it; error = null },
                label = { Text("Password") },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = if (requireConfirmation) ImeAction.Next else ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { if (!requireConfirmation) submit() }),
                isError = error != null,
                supportingText = { if (error != null) Text(error.orEmpty()) },
                modifier = Modifier.fillMaxWidth(),
            )
            if (requireConfirmation) {
                OutlinedTextField(
                    value = confirmation,
                    onValueChange = { confirmation = it; error = null },
                    label = { Text("Confirm password") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
