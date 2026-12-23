package com.dmonlab.nodefs.ui

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dmonlab.nodefs.AppContainer
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.ArchiveFormat
import com.dmonlab.nodefs.data.FileFormats
import com.dmonlab.nodefs.data.model.AppSettings
import com.dmonlab.nodefs.data.model.Bookmark
import com.dmonlab.nodefs.data.remote.RemoteType
import com.dmonlab.nodefs.data.remote.remoteType
import com.dmonlab.nodefs.data.remote.startPath
import com.dmonlab.nodefs.ui.archive.ArchiveBrowserScreen
import com.dmonlab.nodefs.ui.archive.ArchiveBrowserViewModel
import com.dmonlab.nodefs.ui.browse.BrowseScreen
import com.dmonlab.nodefs.ui.browse.BrowseViewModel
import com.dmonlab.nodefs.ui.network.NetworkScreen
import com.dmonlab.nodefs.ui.network.NetworkViewModel
import com.dmonlab.nodefs.ui.network.RemoteBrowserScreen
import com.dmonlab.nodefs.ui.network.RemoteBrowserViewModel
import com.dmonlab.nodefs.ui.pins.PinsScreen
import com.dmonlab.nodefs.ui.pins.PinsViewModel
import com.dmonlab.nodefs.ui.queue.QueueScreen
import com.dmonlab.nodefs.ui.queue.QueueViewModel
import com.dmonlab.nodefs.ui.settings.SettingsScreen
import com.dmonlab.nodefs.ui.theme.NodeFsTheme
import com.dmonlab.nodefs.ui.viewer.EditorScreen
import com.dmonlab.nodefs.ui.viewer.EditorViewModel
import com.dmonlab.nodefs.ui.viewer.ViewerScreen
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.io.File

private const val ROUTE_BROWSE = "browse"
private const val ROUTE_QUEUE = "queue"
private const val ROUTE_NETWORK = "network"
private const val ROUTE_PINS = "pins"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_REMOTE = "remote/{id}?path={path}&label={label}&openFile={openFile}"
private const val ROUTE_VIEWER = "viewer?path={path}&title={title}&readOnly={readOnly}"
private const val ROUTE_EDITOR = "editor?path={path}"
private const val ROUTE_ARCHIVE = "archive?path={path}&title={title}"

private val rootRoutes = setOf(ROUTE_BROWSE, ROUTE_QUEUE, ROUTE_NETWORK, ROUTE_PINS)

/**
 * Page motion follows the m3e-template Android predictive-back spec:
 * - forward navigation uses an edge-to-edge shared-axis slide (280 ms, FastOutSlowIn);
 * - back / predictive back scales the outgoing page 100% -> 90% and fades it over the first 35%
 *   of progress, then scales the incoming page 110% -> 100% and fades it in over the remainder.
 * Destinations sit on an opaque surface so previews never reveal the window background.
 */
private val ForwardSlideSpec: FiniteAnimationSpec<IntOffset> =
    tween(durationMillis = 280, easing = FastOutSlowInEasing)

private const val PredictiveBackDurationMillis = 300
private const val FadeThroughThreshold = 0.35f
private const val ExitFadeDurationMillis = (PredictiveBackDurationMillis * FadeThroughThreshold).toInt()
private val PredictiveBackEasing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

private val PredictiveBackScaleSpec: FiniteAnimationSpec<Float> =
    tween(durationMillis = PredictiveBackDurationMillis, easing = PredictiveBackEasing)

private val PredictiveBackExitFadeSpec: FiniteAnimationSpec<Float> =
    tween(durationMillis = ExitFadeDurationMillis, easing = PredictiveBackEasing)

private val PredictiveBackEnterFadeSpec: FiniteAnimationSpec<Float> =
    tween(
        durationMillis = PredictiveBackDurationMillis - ExitFadeDurationMillis,
        delayMillis = ExitFadeDurationMillis,
        easing = PredictiveBackEasing,
    )

private fun topLevelFadeThroughEnter(): EnterTransition =
    fadeIn(
        animationSpec = tween(durationMillis = 210, delayMillis = 90, easing = LinearEasing),
    ) + scaleIn(
        initialScale = 0.92f,
        animationSpec = tween(durationMillis = 210, delayMillis = 90, easing = FastOutSlowInEasing),
    )

private fun topLevelFadeThroughExit(): ExitTransition =
    fadeOut(animationSpec = tween(durationMillis = 90, easing = LinearEasing))

private fun fullScreenPredictivePopEnter(): EnterTransition =
    scaleIn(
        animationSpec = PredictiveBackScaleSpec,
        initialScale = 1.1f,
    ) + fadeIn(animationSpec = PredictiveBackEnterFadeSpec)

private fun fullScreenPredictivePopExit(): ExitTransition =
    scaleOut(
        animationSpec = PredictiveBackScaleSpec,
        targetScale = 0.9f,
    ) + fadeOut(animationSpec = PredictiveBackExitFadeSpec)

private fun viewerRoute(path: String, title: String, readOnly: Boolean): String =
    "viewer?path=${Uri.encode(path)}&title=${Uri.encode(title)}&readOnly=$readOnly"

private fun editorRoute(path: String): String = "editor?path=${Uri.encode(path)}"

private fun archiveRoute(path: String, title: String): String =
    "archive?path=${Uri.encode(path)}&title=${Uri.encode(title)}"

private fun remoteRoute(id: Long, path: String = "", label: String = "", openFile: String = ""): String =
    "remote/$id?path=${Uri.encode(path)}&label=${Uri.encode(label)}&openFile=${Uri.encode(openFile)}"

@Composable
fun NodeFsApp(container: AppContainer) {
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = AppSettings())

    NodeFsTheme(themeMode = settings.themeMode, dynamicColor = settings.dynamicColor, materialYouStyle = settings.materialYouStyle) {
        val navController = rememberNavController()
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val layoutDirection = LocalLayoutDirection.current
        val slideDirection = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f

        val browseViewModel: BrowseViewModel = viewModel(factory = viewModelFactory { initializer { BrowseViewModel(container) } })
        val queueViewModel: QueueViewModel = viewModel(factory = viewModelFactory { initializer { QueueViewModel(container) } })
        val networkViewModel: NetworkViewModel = viewModel(factory = viewModelFactory { initializer { NetworkViewModel(container) } })
        val pinsViewModel: PinsViewModel = viewModel(factory = viewModelFactory { initializer { PinsViewModel(container) } })

        val browseState by browseViewModel.state.collectAsStateWithLifecycle()
        val queueState by queueViewModel.state.collectAsStateWithLifecycle()
        val connections by networkViewModel.connections.collectAsStateWithLifecycle()

        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        val isRootRoute = currentRoute in rootRoutes
        val showBottomBar = isRootRoute && !(currentRoute == ROUTE_BROWSE && browseState.isSelectionMode)
        val outstanding = queueState.operations.count { it.isActive }

        fun navigateRoot(route: String) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }

        fun openBookmark(bookmark: Bookmark) {
            if (bookmark.remoteId == null) {
                val target = File(bookmark.path)
                if (bookmark.isDirectory) {
                    if (!target.isDirectory) {
                        container.messages.show("That pinned folder no longer exists.")
                        return
                    }
                    navigateRoot(ROUTE_BROWSE)
                    browseViewModel.openDirectoryByPath(bookmark.path)
                } else {
                    if (!target.isFile) {
                        container.messages.show("That pinned file no longer exists.")
                        return
                    }
                    if (ArchiveFormat.detect(bookmark.path) != null) {
                        navController.navigate(archiveRoute(bookmark.path, bookmark.name))
                    } else {
                        navController.navigate(viewerRoute(bookmark.path, bookmark.name, readOnly = false))
                    }
                }
            } else {
                val remoteId = bookmark.remoteId
                scope.launch {
                    val connection = container.remoteRepository.get(remoteId)
                    if (connection == null) {
                        container.messages.show("The connection for this pin no longer exists.")
                        return@launch
                    }
                    if (bookmark.isDirectory) {
                        navController.navigate(remoteRoute(remoteId, path = bookmark.path, label = bookmark.name))
                    } else {
                        val parent = bookmark.parentPath ?: connection.startPath()
                        val parentLabel = when {
                            connection.remoteType() == RemoteType.CLOUD -> "Folder"
                            parent == connection.startPath() -> connection.name
                            else -> FileFormats.humanName(parent)
                        }
                        navController.navigate(
                            remoteRoute(remoteId, path = parent, label = parentLabel, openFile = bookmark.path),
                        )
                    }
                }
            }
        }

        LaunchedEffect(Unit) {
            container.messages.messages.collect { message ->
                snackbarHostState.showSnackbar(message)
            }
        }

        LaunchedEffect(Unit) {
            container.incomingResults.receiveAsFlow().collect { incoming ->
                browseViewModel.openDirectoryByPath(incoming.folderPath)
                navigateRoot(ROUTE_BROWSE)
                container.messages.show(incoming.message)
                val preview = incoming.previewPath
                if (preview != null) {
                    val name = File(preview).name
                    if (ArchiveFormat.detect(name) != null) {
                        navController.navigate(archiveRoute(preview, name))
                    } else {
                        navController.navigate(viewerRoute(preview, name, readOnly = false))
                    }
                }
            }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = if (showBottomBar) Modifier else Modifier.navigationBarsPadding(),
                )
            },
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = currentRoute == ROUTE_BROWSE,
                            onClick = { navigateRoot(ROUTE_BROWSE) },
                            icon = {
                                Icon(
                                    painter = painterResource(
                                        if (currentRoute == ROUTE_BROWSE) R.drawable.ic_folder else R.drawable.ic_folder_outlined,
                                    ),
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_browse)) },
                        )
                        NavigationBarItem(
                            selected = currentRoute == ROUTE_QUEUE,
                            onClick = { navigateRoot(ROUTE_QUEUE) },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (outstanding > 0) {
                                            Badge(
                                                modifier = Modifier.semantics {
                                                    contentDescription = "$outstanding active actions"
                                                },
                                            ) {
                                                Text(if (outstanding > 99) "99+" else outstanding.toString())
                                            }
                                        }
                                    },
                                ) {
                                    Icon(
                                        painter = painterResource(
                                            if (currentRoute == ROUTE_QUEUE) R.drawable.ic_queue else R.drawable.ic_queue_outlined,
                                        ),
                                        contentDescription = null,
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_queue)) },
                        )
                        NavigationBarItem(
                            selected = currentRoute == ROUTE_NETWORK,
                            onClick = { navigateRoot(ROUTE_NETWORK) },
                            icon = {
                                Icon(
                                    painter = painterResource(
                                        if (currentRoute == ROUTE_NETWORK) R.drawable.ic_cloud else R.drawable.ic_cloud_outlined,
                                    ),
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_network)) },
                        )
                        NavigationBarItem(
                            selected = currentRoute == ROUTE_PINS,
                            onClick = { navigateRoot(ROUTE_PINS) },
                            icon = {
                                Icon(
                                    painter = painterResource(
                                        if (currentRoute == ROUTE_PINS) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border,
                                    ),
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_pinned)) },
                        )
                    }
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = ROUTE_BROWSE,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
                enterTransition = {
                    val isRootSwitch = initialState.destination.route in rootRoutes && targetState.destination.route in rootRoutes
                    if (isRootSwitch) {
                        topLevelFadeThroughEnter()
                    } else {
                        slideInHorizontally(
                            animationSpec = ForwardSlideSpec,
                            initialOffsetX = { fullWidth -> (fullWidth * slideDirection).toInt() },
                        )
                    }
                },
                exitTransition = {
                    val isRootSwitch = initialState.destination.route in rootRoutes && targetState.destination.route in rootRoutes
                    if (isRootSwitch) {
                        topLevelFadeThroughExit()
                    } else {
                        slideOutHorizontally(
                            animationSpec = ForwardSlideSpec,
                            targetOffsetX = { fullWidth -> (-fullWidth * slideDirection).toInt() },
                        )
                    }
                },
                popEnterTransition = { fullScreenPredictivePopEnter() },
                popExitTransition = { fullScreenPredictivePopExit() },
                predictivePopEnterTransition = { fullScreenPredictivePopEnter() },
                predictivePopExitTransition = { fullScreenPredictivePopExit() },
            ) {
                composable(ROUTE_BROWSE) {
                    RouteSurface {
                        BrowseScreen(
                            viewModel = browseViewModel,
                            container = container,
                            onOpenArchive = { path -> navController.navigate(archiveRoute(path, File(path).name)) },
                            onOpenViewer = { path, readOnly -> navController.navigate(viewerRoute(path, "", readOnly)) },
                            onOpenEditor = { path -> navController.navigate(editorRoute(path)) },
                            onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                            onOpenPinned = { navigateRoot(ROUTE_PINS) },
                            onOpenBookmark = ::openBookmark,
                            onOpenRemote = { connection -> navController.navigate(remoteRoute(connection.id)) },
                        )
                    }
                }

                composable(ROUTE_QUEUE) {
                    RouteSurface {
                        QueueScreen(
                            viewModel = queueViewModel,
                            onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                        )
                    }
                }

                composable(ROUTE_NETWORK) {
                    RouteSurface {
                        NetworkScreen(
                            viewModel = networkViewModel,
                            onOpenConnection = { connection -> navController.navigate(remoteRoute(connection.id)) },
                            onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                        )
                    }
                }

                composable(ROUTE_PINS) {
                    RouteSurface {
                        PinsScreen(
                            viewModel = pinsViewModel,
                            onOpenBookmark = ::openBookmark,
                            onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                        )
                    }
                }

                composable(ROUTE_SETTINGS) {
                    RouteSurface { SettingsScreen(container = container, onBack = { navController.popBackStack() }) }
                }

                composable(
                    route = ROUTE_REMOTE,
                    arguments = listOf(
                        navArgument("id") { type = NavType.LongType },
                        navArgument("path") { type = NavType.StringType; defaultValue = "" },
                        navArgument("label") { type = NavType.StringType; defaultValue = "" },
                        navArgument("openFile") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) {
                    val remoteViewModel: RemoteBrowserViewModel = viewModel(
                        factory = viewModelFactory { initializer { RemoteBrowserViewModel(container, createSavedStateHandle()) } },
                    )
                    RouteSurface {
                        RemoteBrowserScreen(
                            viewModel = remoteViewModel,
                            onBack = { navController.popBackStack() },
                            onOpenViewer = { path, title ->
                                navController.navigate(viewerRoute(path, title, readOnly = true))
                            },
                            onOpenArchive = { path, title ->
                                navController.navigate(archiveRoute(path, title))
                            },
                        )
                    }
                }

                composable(
                    route = ROUTE_VIEWER,
                    arguments = listOf(
                        navArgument("path") { type = NavType.StringType; defaultValue = "" },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                        navArgument("readOnly") { type = NavType.BoolType; defaultValue = false },
                    ),
                ) { entry ->
                    val path = entry.arguments?.getString("path").orEmpty()
                    val title = entry.arguments?.getString("title").orEmpty()
                    val readOnly = entry.arguments?.getBoolean("readOnly") ?: false
                    RouteSurface {
                        ViewerScreen(
                            path = path,
                            title = title,
                            readOnly = readOnly,
                            container = container,
                            onBack = { navController.popBackStack() },
                            onEdit = { editPath -> navController.navigate(editorRoute(editPath)) },
                        )
                    }
                }

                composable(
                    route = ROUTE_EDITOR,
                    arguments = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "" }),
                ) {
                    val editorViewModel: EditorViewModel = viewModel(
                        factory = viewModelFactory { initializer { EditorViewModel(container, createSavedStateHandle()) } },
                    )
                    RouteSurface {
                        EditorScreen(
                            viewModel = editorViewModel,
                            onBack = { navController.popBackStack() },
                            onMessage = container.messages::show,
                        )
                    }
                }

                composable(
                    route = ROUTE_ARCHIVE,
                    arguments = listOf(
                        navArgument("path") { type = NavType.StringType; defaultValue = "" },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) {
                    val archiveViewModel: ArchiveBrowserViewModel = viewModel(
                        factory = viewModelFactory { initializer { ArchiveBrowserViewModel(container, createSavedStateHandle()) } },
                    )
                    RouteSurface {
                        ArchiveBrowserScreen(
                            viewModel = archiveViewModel,
                            container = container,
                            onBack = { navController.popBackStack() },
                            onOpenPreview = { path, title ->
                                navController.navigate(viewerRoute(path, title, readOnly = true))
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteSurface(content: @Composable () -> Unit) {
    // Opaque surface so forward slides and predictive-back previews never expose window background.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        content()
    }
}
