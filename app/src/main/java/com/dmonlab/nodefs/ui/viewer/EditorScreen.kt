package com.dmonlab.nodefs.ui.viewer

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.LineEnding
import com.dmonlab.nodefs.ui.browse.ConfirmDialog
import com.dmonlab.nodefs.ui.components.BackIconButton
import com.dmonlab.nodefs.ui.components.EmptyState
import com.dmonlab.nodefs.ui.components.NodeFsActionTray
import com.dmonlab.nodefs.ui.components.NodeFsLoadingIndicator
import com.dmonlab.nodefs.ui.components.TrayActionItem

/**
 * Built-in editor for plain text, configuration, markup and source-code files. Highlights tokens
 * while editing, tracks unsaved changes, supports find/replace, soft-wrap and LF/CRLF line-ending
 * selection, saves atomically through a sibling temp file, and confirms before discarding edits.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onBack: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current
    var confirmDiscard by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var fieldValue by remember { mutableStateOf(TextFieldValue("")) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is EditorEvent.Saved -> onMessage("Saved ${event.fileName}")
                is EditorEvent.Message -> onMessage(event.text)
            }
        }
    }

    LaunchedEffect(state.text) {
        if (state.text != fieldValue.text) {
            val start = fieldValue.selection.start.coerceIn(0, state.text.length)
            val end = fieldValue.selection.end.coerceIn(0, state.text.length)
            fieldValue = TextFieldValue(state.text, selection = TextRange(start, end))
        }
    }

    LaunchedEffect(state.matches, state.matchIndex) {
        val match = state.matches.getOrNull(state.matchIndex) ?: return@LaunchedEffect
        if (fieldValue.text == state.text) {
            fieldValue = fieldValue.copy(selection = TextRange(match.start, match.end))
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
    val scheme = MaterialTheme.colorScheme
    val transformation = remember(state.fileName, syntaxColors, state.matches, state.matchIndex, scheme) {
        EditorHighlightTransformation(
            fileName = state.fileName,
            colors = syntaxColors,
            matches = state.matches,
            currentIndex = state.matchIndex,
            matchBackground = scheme.tertiaryContainer.copy(alpha = 0.5f),
            currentBackground = scheme.primaryContainer.copy(alpha = 0.85f),
        )
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(state.loading, state.loadError) {
        if (!state.loading && state.loadError == null) runCatching { focusRequester.requestFocus() }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(state.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = {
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
                                append(" · ").append(state.lineEnding.label)
                            }
                        },
                        color = if (state.dirty) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
                    IconButton(onClick = { showFind = !showFind }) {
                        Icon(painter = painterResource(R.drawable.ic_search), contentDescription = "Find and replace")
                    }
                    IconButton(onClick = viewModel::revert, enabled = state.dirty && !state.saving) {
                        Icon(painter = painterResource(R.drawable.ic_restore), contentDescription = "Revert changes")
                    }
                    IconButton(onClick = viewModel::save, enabled = state.dirty && !state.saving) {
                        Icon(painter = painterResource(R.drawable.ic_save), contentDescription = stringResource(R.string.action_save))
                    }
                    IconButton(onClick = { showMenu = true }) {
                        Icon(painter = painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.action_more_actions))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection),
                    top = padding.calculateTopPadding(),
                )
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .background(MaterialTheme.colorScheme.surface),
        ) {
            if (showFind && state.loadError == null) {
                FindReplaceBar(
                    state = state,
                    onFindQuery = viewModel::onFindQueryChange,
                    onReplaceQuery = viewModel::onReplaceQueryChange,
                    onToggleCase = viewModel::toggleMatchCase,
                    onPrevious = viewModel::previousMatch,
                    onNext = viewModel::nextMatch,
                    onReplace = viewModel::replaceCurrent,
                    onReplaceAll = viewModel::replaceAll,
                    onClose = {
                        showFind = false
                        viewModel.clearFind()
                    },
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.loading -> NodeFsLoadingIndicator()

                    state.loadError != null -> EmptyState(
                        icon = R.drawable.ic_file,
                        title = "Can't edit this file",
                        message = state.loadError.orEmpty(),
                        actionLabel = "Go back",
                        onAction = onBack,
                        modifier = Modifier.align(Alignment.Center),
                    )

                    else -> BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val maxLineLength = remember(state.text) {
                            state.text.lineSequence().maxOfOrNull { it.length } ?: 0
                        }
                        val contentWidth = if (state.wrapLines) {
                            maxWidth
                        } else {
                            maxOf(maxWidth, (maxLineLength.coerceAtMost(4000) * 8).dp + 40.dp)
                        }
                        val horizontalScroll = rememberScrollState()
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (state.wrapLines) Modifier else Modifier.horizontalScroll(horizontalScroll)),
                        ) {
                            BasicTextField(
                                value = fieldValue,
                                onValueChange = { value ->
                                    fieldValue = value
                                    viewModel.onTextChange(value.text)
                                },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    lineHeight = 21.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                visualTransformation = transformation,
                                modifier = Modifier
                                    .width(contentWidth)
                                    .fillMaxHeight()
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
            }
        }
    }

    if (showMenu) {
        NodeFsActionTray(
            title = "Editor options",
            subtitle = state.fileName,
            onDismissRequest = { showMenu = false },
        ) {
            TrayActionItem(
                label = if (state.wrapLines) "Soft wrap: On" else "Soft wrap: Off",
                subtitle = if (state.wrapLines) "Long lines wrap to the screen width" else "Long lines scroll horizontally",
                icon = R.drawable.ic_text,
                selected = state.wrapLines,
                onClick = {
                    viewModel.toggleWrapLines()
                    showMenu = false
                },
            )
            LineEnding.entries.forEach { ending ->
                TrayActionItem(
                    label = "Line endings: ${ending.label}",
                    subtitle = when (ending) {
                        LineEnding.LF -> "Unix newline (\\n)"
                        LineEnding.CRLF -> "Windows newline (\\r\\n)"
                        LineEnding.CR -> "Classic Mac newline (\\r)"
                    },
                    selected = state.lineEnding == ending,
                    onClick = {
                        viewModel.setLineEnding(ending)
                        showMenu = false
                    },
                )
            }
            TrayActionItem(
                label = "Find & replace",
                icon = R.drawable.ic_search,
                onClick = {
                    showFind = true
                    showMenu = false
                },
            )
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

@Composable
private fun FindReplaceBar(
    state: EditorUiState,
    onFindQuery: (String) -> Unit,
    onReplaceQuery: (String) -> Unit,
    onToggleCase: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onReplace: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedTextField(
                    value = state.findQuery,
                    onValueChange = onFindQuery,
                    label = { Text("Find") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose) {
                    Icon(painter = painterResource(R.drawable.ic_close), contentDescription = "Close find")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = state.matchCase,
                    onClick = onToggleCase,
                    label = { Text("Aa") },
                )
                Text(
                    text = when {
                        state.findQuery.isEmpty() -> ""
                        state.matches.isEmpty() -> "No matches"
                        else -> "${state.matchIndex + 1} / ${state.matches.size}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 6.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onPrevious, enabled = state.matches.isNotEmpty()) {
                    Icon(painter = painterResource(R.drawable.ic_arrow_upward), contentDescription = "Previous match")
                }
                IconButton(onClick = onNext, enabled = state.matches.isNotEmpty()) {
                    Icon(painter = painterResource(R.drawable.ic_chevron_down), contentDescription = "Next match")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = state.replaceQuery,
                    onValueChange = onReplaceQuery,
                    label = { Text("Replace") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onReplace, enabled = state.matches.isNotEmpty()) { Text("Replace") }
                TextButton(onClick = onReplaceAll, enabled = state.matches.isNotEmpty()) { Text("All") }
            }
        }
    }
}
