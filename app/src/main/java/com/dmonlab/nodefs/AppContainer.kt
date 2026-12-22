package com.dmonlab.nodefs

import android.app.Application
import com.dmonlab.nodefs.data.ArchiveManager
import com.dmonlab.nodefs.data.BookmarkRepository
import com.dmonlab.nodefs.data.IncomingHandler
import com.dmonlab.nodefs.data.IncomingResult
import com.dmonlab.nodefs.data.LocalFileRepository
import com.dmonlab.nodefs.data.OperationEngine
import com.dmonlab.nodefs.data.QueueRepository
import com.dmonlab.nodefs.data.SettingsStore
import com.dmonlab.nodefs.data.StorageAccess
import com.dmonlab.nodefs.data.TrashStore
import com.dmonlab.nodefs.data.UiMessageBus
import com.dmonlab.nodefs.data.db.NodeFsDatabase
import com.dmonlab.nodefs.data.remote.RemoteBackendFactory
import com.dmonlab.nodefs.data.remote.RemoteConnectionRepository
import com.dmonlab.nodefs.data.remote.SecretVault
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
    val database: NodeFsDatabase by lazy { NodeFsDatabase.create(app) }

    val queueRepository: QueueRepository by lazy {
        QueueRepository(
            operationDao = database.pendingOperationDao(),
            trashDao = database.trashItemDao(),
            engine = operationEngine,
            mediaScan = { paths -> localRepository.scanMedia(paths) },
            encryptSecret = { secretVault.encrypt(it) },
            decryptSecret = { secretVault.decrypt(it) },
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
