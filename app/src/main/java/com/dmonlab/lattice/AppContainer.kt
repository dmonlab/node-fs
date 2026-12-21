package com.dmonlab.lattice

import android.app.Application
import com.dmonlab.lattice.data.ArchiveManager
import com.dmonlab.lattice.data.BookmarkRepository
import com.dmonlab.lattice.data.IncomingHandler
import com.dmonlab.lattice.data.IncomingResult
import com.dmonlab.lattice.data.LocalFileRepository
import com.dmonlab.lattice.data.OperationEngine
import com.dmonlab.lattice.data.QueueRepository
import com.dmonlab.lattice.data.SettingsStore
import com.dmonlab.lattice.data.StorageAccess
import com.dmonlab.lattice.data.TrashStore
import com.dmonlab.lattice.data.UiMessageBus
import com.dmonlab.lattice.data.db.LatticeDatabase
import com.dmonlab.lattice.data.remote.RemoteBackendFactory
import com.dmonlab.lattice.data.remote.RemoteConnectionRepository
import com.dmonlab.lattice.data.remote.SecretVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** Manual dependency graph for the single-activity app. Everything is lazy and process-scoped. */
class AppContainer(val app: Application) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val messages = UiMessageBus()
    val incomingResults = Channel<IncomingResult>(Channel.BUFFERED)

    val settingsStore: SettingsStore by lazy { SettingsStore(app) }
    val localRepository: LocalFileRepository by lazy { LocalFileRepository(app) }
    val archiveManager: ArchiveManager by lazy { ArchiveManager() }
    val trashStore: TrashStore by lazy { TrashStore { localRepository.trashDirectory() } }
    val operationEngine: OperationEngine by lazy { OperationEngine(trashStore, archiveManager) }
    val database: LatticeDatabase by lazy { LatticeDatabase.create(app) }

    val queueRepository: QueueRepository by lazy {
        QueueRepository(
            operationDao = database.pendingOperationDao(),
            trashDao = database.trashItemDao(),
            engine = operationEngine,
            mediaScan = { paths -> localRepository.scanMedia(paths) },
        )
    }

    val bookmarkRepository: BookmarkRepository by lazy { BookmarkRepository(database.bookmarkDao()) }

    val secretVault: SecretVault by lazy { SecretVault(app) }
    val backendFactory: RemoteBackendFactory by lazy { RemoteBackendFactory(app) }
    val remoteRepository: RemoteConnectionRepository by lazy {
        RemoteConnectionRepository(
            dao = database.remoteConnectionDao(),
            bookmarkDao = database.bookmarkDao(),
            vault = secretVault,
            factory = backendFactory,
            appScope = appScope,
        )
    }

    val incomingHandler: IncomingHandler by lazy { IncomingHandler(app) }

    fun hasFullAccess(): Boolean = StorageAccess.hasFullAccess(app)

    fun start() {
        appScope.launch {
            runCatching { queueRepository.recoverInterrupted() }
        }
    }
}
