package com.dmonlab.lattice.ui

import android.net.Uri
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
import com.dmonlab.lattice.AppContainer
import com.dmonlab.lattice.R
import com.dmonlab.lattice.data.ArchiveFormat
import com.dmonlab.lattice.data.FileFormats
import com.dmonlab.lattice.data.model.AppSettings
import com.dmonlab.lattice.data.model.Bookmark
import com.dmonlab.lattice.data.remote.RemoteType
import com.dmonlab.lattice.data.remote.remoteType
import com.dmonlab.lattice.data.remote.startPath
import com.dmonlab.lattice.ui.archive.ArchiveBrowserScreen
import com.dmonlab.lattice.ui.archive.ArchiveBrowserViewModel
import com.dmonlab.lattice.ui.browse.BrowseScreen
import com.dmonlab.lattice.ui.browse.BrowseViewModel
import com.dmonlab.lattice.ui.network.NetworkScreen
import com.dmonlab.lattice.ui.network.NetworkViewModel
import com.dmonlab.lattice.ui.network.RemoteBrowserScreen
import com.dmonlab.lattice.ui.network.RemoteBrowserViewModel
import com.dmonlab.lattice.ui.pins.PinsScreen
import com.dmonlab.lattice.ui.pins.PinsViewModel
import com.dmonlab.lattice.ui.queue.QueueScreen
import com.dmonlab.lattice.ui.queue.QueueViewModel
import com.dmonlab.lattice.ui.settings.SettingsScreen
import com.dmonlab.lattice.ui.theme.LatticeTheme
import com.dmonlab.lattice.ui.viewer.EditorScreen
import com.dmonlab.lattice.ui.viewer.EditorViewModel
import com.dmonlab.lattice.ui.viewer.ViewerScreen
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

private fun viewerRoute(path: String, title: String, readOnly: Boolean): String =
    "viewer?path=${Uri.encode(path)}&title=${Uri.encode(title)}&readOnly=$readOnly"

private fun editorRoute(path: String): String = "editor?path=${Uri.encode(path)}"

private fun archiveRoute(path: String, title: String): String =
    "archive?path=${Uri.encode(path)}&title=${Uri.encode(title)}"

private fun remoteRoute(id: Long, path: String = "", label: String = "", openFile: String = ""): String =
    "remote/$id?path=${Uri.encode(path)}&label=${Uri.encode(label)}&openFile=${Uri.encode(openFile)}"

@Composable
fun LatticeApp(container: AppContainer) {
    val settings by container.settingsStore.settings.collectAsStateWithLifecycle(initialValue = AppSettings())

    LatticeTheme(themeMode = settings.themeMode, dynamicColor = settings.dynamicColor) {
        val navController = rememberNavController()
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()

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
        val isDetailRoute = currentRoute != null && !isRootRoute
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
                                    painter = painterResource(if (currentRoute == ROUTE_BROWSE) R.drawable.ic_folder else R.drawable.ic_folder),
                                    contentDescription = "Browse",
                                )
                            },
                            label = { Text("Browse") },
                        )
                        NavigationBarItem(
                            selected = currentRoute == ROUTE_QUEUE,
                            onClick = { navigateRoot(ROUTE_QUEUE) },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (outstanding > 0) {
                                            Badge { Text(if (outstanding > 99) "99+" else outstanding.toString()) }
                                        }
                                    },
                                ) {
                                    Icon(painter = painterResource(R.drawable.ic_queue), contentDescription = "Queue")
                                }
                            },
                            label = { Text("Queue") },
                        )
                        NavigationBarItem(
                            selected = currentRoute == ROUTE_NETWORK,
                            onClick = { navigateRoot(ROUTE_NETWORK) },
                            icon = { Icon(painter = painterResource(R.drawable.ic_cloud), contentDescription = "Connections") },
                            label = { Text("Network") },
                        )
                        NavigationBarItem(
                            selected = currentRoute == ROUTE_PINS,
                            onClick = { navigateRoot(ROUTE_PINS) },
                            icon = { Icon(painter = painterResource(R.drawable.ic_bookmark), contentDescription = "Pinned") },
                            label = { Text("Pinned") },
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
                    .consumeWindowInsets(innerPadding)
                    .then(if (isDetailRoute) Modifier.navigationBarsPadding() else Modifier),
            ) {
                composable(ROUTE_BROWSE) {
                    BrowseScreen(
                        viewModel = browseViewModel,
                        container = container,
                        onOpenArchive = { path -> navController.navigate(archiveRoute(path, File(path).name)) },
                        onOpenViewer = { path, readOnly -> navController.navigate(viewerRoute(path, "", readOnly)) },
                        onOpenEditor = { path -> navController.navigate(editorRoute(path)) },
                        onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                        onOpenPinned = { navigateRoot(ROUTE_PINS) },
                        onOpenBookmark = ::openBookmark,
                    )
                }

                composable(ROUTE_QUEUE) {
                    QueueScreen(viewModel = queueViewModel)
                }

                composable(ROUTE_NETWORK) {
                    NetworkScreen(
                        viewModel = networkViewModel,
                        onOpenConnection = { connection -> navController.navigate(remoteRoute(connection.id)) },
                    )
                }

                composable(ROUTE_PINS) {
                    PinsScreen(viewModel = pinsViewModel, onOpenBookmark = ::openBookmark)
                }

                composable(ROUTE_SETTINGS) {
                    SettingsScreen(container = container, onBack = { navController.popBackStack() })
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
                    ViewerScreen(
                        path = path,
                        title = title,
                        readOnly = readOnly,
                        container = container,
                        onBack = { navController.popBackStack() },
                        onEdit = { editPath -> navController.navigate(editorRoute(editPath)) },
                    )
                }

                composable(
                    route = ROUTE_EDITOR,
                    arguments = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "" }),
                ) {
                    val editorViewModel: EditorViewModel = viewModel(
                        factory = viewModelFactory { initializer { EditorViewModel(container, createSavedStateHandle()) } },
                    )
                    EditorScreen(
                        viewModel = editorViewModel,
                        onBack = { navController.popBackStack() },
                        onMessage = container.messages::show,
                    )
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
