package com.dmonlab.nodefs.ui.viewer

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.ui.browse.ConfirmDialog
import com.dmonlab.nodefs.ui.components.BackIconButton
import com.dmonlab.nodefs.ui.components.EmptyState

/**
 * Built-in editor for plain text, configuration, markup and source-code files. Highlights tokens
 * while editing, tracks unsaved changes, saves atomically through a sibling temp file, and
 * confirms before discarding edits.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmDiscard by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is EditorEvent.Saved -> onMessage("Saved ${event.fileName}")
                is EditorEvent.Message -> onMessage(event.text)
            }
        }
    }

    val attemptBack: () -> Unit = {
        if (state.dirty) confirmDiscard = true else onBack()
    }
    // Only intercept back when there are unsaved changes; clean back uses NavHost's predictive transition.
    PredictiveBackHandler(enabled = state.dirty) { progress ->
        progress.collect { }
        confirmDiscard = true
    }

    val syntaxColors = rememberSyntaxColors()
    val transformation = remember(state.fileName, syntaxColors) {
        SyntaxHighlightTransformation(state.fileName, syntaxColors)
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(state.loading) {
        if (!state.loading && state.loadError == null) runCatching { focusRequester.requestFocus() }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = buildString {
                                when {
                                    state.loading -> append("Opening…")
                                    state.saving -> append("Saving…")
                                    state.dirty -> append("Unsaved changes")
                                    state.loadError != null -> append("Read-only")
                                    else -> append("Saved")
                                }
                                if (!state.loading && state.loadError == null) {
                                    append(" · ").append(state.lineCount).append(if (state.lineCount == 1) " line" else " lines")
                                    append(" · ").append(state.charCount).append(if (state.charCount == 1) " char" else " chars")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.dirty) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                },
                navigationIcon = { BackIconButton(onClick = attemptBack) },
                actions = {
                    if (state.saving) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .size(20.dp),
                            strokeWidth = 2.5.dp,
                        )
                    }
                    IconButton(onClick = viewModel::revert, enabled = state.dirty && !state.saving) {
                        Icon(painter = painterResource(R.drawable.ic_restore), contentDescription = "Revert changes")
                    }
                    IconButton(onClick = viewModel::save, enabled = state.dirty && !state.saving) {
                        Icon(painter = painterResource(R.drawable.ic_save), contentDescription = "Save")
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .imePadding()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    CircularProgressIndicator()
                }

                state.loadError != null -> EmptyState(
                    icon = R.drawable.ic_file,
                    title = "Can't edit this file",
                    message = state.loadError.orEmpty(),
                    actionLabel = "Go back",
                    onAction = onBack,
                    modifier = Modifier.align(androidx.compose.ui.Alignment.Center),
                )

                else -> BasicTextField(
                    value = state.text,
                    onValueChange = viewModel::onTextChange,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 21.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    visualTransformation = transformation,
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(focusRequester)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    decorationBox = { innerTextField ->
                        if (state.text.isEmpty()) {
                            Text(
                                text = "Start writing…",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    lineHeight = 21.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            )
                        }
                        innerTextField()
                    },
                )
            }
        }
    }

    if (confirmDiscard) {
        ConfirmDialog(
            title = "Discard changes?",
            message = "Your edits to ${state.fileName} haven't been saved.",
            confirmLabel = "Discard",
            destructive = true,
            onConfirm = {
                confirmDiscard = false
                onBack()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
}
