package com.dmonlab.nodefs.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * State holder for a [NodeFsTray] / [NodeFsActionTray] bottom sheet.
 *
 * [hideAndThen] mirrors the m3e-template hide-before-navigate pattern: navigate, open another
 * sheet or start a follow-up action only once the current tray has finished hiding, so two modal
 * sheets never stack during the transition.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
class NodeFsTrayState internal constructor(
    internal val sheetState: SheetState,
    private val scope: CoroutineScope,
) {
    fun hideAndThen(action: () -> Unit) {
        scope.launch { sheetState.hide() }.invokeOnCompletion { cause ->
            if (cause == null && !sheetState.isVisible) action()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberNodeFsTrayState(): NodeFsTrayState {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()
    return remember(sheetState, scope) { NodeFsTrayState(sheetState, scope) }
}

/**
 * Lets tray content run an action after the enclosing tray has finished hiding. Tray action rows
 * use it automatically; custom buttons can read it inside a tray's `actions` slot.
 */
private val LocalTrayHideThen = staticCompositionLocalOf<((() -> Unit) -> Unit)?> { null }

@Composable
fun rememberTrayHideThen(): (() -> Unit) -> Unit {
    val hideThen = LocalTrayHideThen.current
    return hideThen ?: { action -> action() }
}

/**
 * Shared Material 3 Expressive bottom tray for forms, confirmations and pickers.
 *
 * Content slides up from the bottom, uses the theme's expanded sheet shape and drag handle, and
 * scrolls inside the sheet so fields and helper text are never clipped - including at large font
 * scales or when the keyboard is open. Actions stay at the end of the tray (or pinned to the bottom
 * when [fillHeight] is true for long forms such as the connection editor).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NodeFsTray(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    trayState: NodeFsTrayState = rememberNodeFsTrayState(),
    subtitle: String? = null,
    @DrawableRes leadingIcon: Int? = null,
    leadingTint: Color = MaterialTheme.colorScheme.primary,
    fillHeight: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = trayState.sheetState
    val hideThen = remember(trayState) {
        { action: () -> Unit -> trayState.hideAndThen(action) }
    }
    CompositionLocalProvider(LocalTrayHideThen provides hideThen) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            modifier = modifier,
        ) {
            if (fillHeight) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .imePadding(),
                ) {
                    TrayHeader(
                        title = title,
                        subtitle = subtitle,
                        leadingIcon = leadingIcon,
                        leadingTint = leadingTint,
                        trailing = trailing,
                        modifier = Modifier.padding(start = 20.dp, end = 12.dp),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                            .padding(top = 16.dp, bottom = 8.dp),
                        content = content,
                    )
                    if (actions != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .padding(top = 8.dp, bottom = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            content = actions,
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 24.dp),
                ) {
                    TrayHeader(
                        title = title,
                        subtitle = subtitle,
                        leadingIcon = leadingIcon,
                        leadingTint = leadingTint,
                        trailing = trailing,
                    )
                    Spacer(Modifier.height(16.dp))
                    content()
                    if (actions != null) {
                        Spacer(Modifier.height(20.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                            content = actions,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrayHeader(
    title: String,
    subtitle: String?,
    @DrawableRes leadingIcon: Int?,
    leadingTint: Color,
    trailing: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            NodeFsIconTile(
                icon = leadingIcon,
                tint = leadingTint,
                size = 44.dp,
                iconSize = 24.dp,
                shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (trailing != null) trailing()
    }
}

/**
 * Shared bottom action tray replacing anchored popup menus. It slides up from the bottom, can hold
 * any number of actions, and scrolls so long menus stay usable on small screens or large fonts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NodeFsActionTray(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    trayState: NodeFsTrayState = rememberNodeFsTrayState(),
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = trayState.sheetState
    val hideThen = remember(trayState) {
        { action: () -> Unit -> trayState.hideAndThen(action) }
    }
    CompositionLocalProvider(LocalTrayHideThen provides hideThen) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            modifier = modifier,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                content()
            }
        }
    }
}

/**
 * One row inside [NodeFsActionTray]. Selected rows use the secondary container colour; destructive
 * actions use the error colour so they read as risky without breaking the tray's visual rhythm.
 */
@Composable
fun TrayActionItem(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    subtitle: String? = null,
    destructive: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
    iconRotation: Float = 0f,
) {
    val container = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    val hideThen = LocalTrayHideThen.current
    Surface(
        onClick = { hideThen?.invoke(onClick) ?: onClick() },
        enabled = enabled,
        shape = MaterialTheme.shapes.largeIncreased,
        color = container,
        contentColor = contentColor,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(contentColor.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(icon),
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(iconRotation),
                    )
                }
                Spacer(Modifier.width(14.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.75f),
                    )
                }
            }
        }
    }
}
