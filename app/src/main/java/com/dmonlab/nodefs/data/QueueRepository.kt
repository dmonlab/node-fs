package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.db.PendingOperationDao
import com.dmonlab.nodefs.data.db.PendingOperationEntity
import com.dmonlab.nodefs.data.db.TrashItemDao
import com.dmonlab.nodefs.data.db.TrashItemEntity
import com.dmonlab.nodefs.data.model.ConflictPolicy
import com.dmonlab.nodefs.data.model.OperationStatus
import com.dmonlab.nodefs.data.model.OperationType
import com.dmonlab.nodefs.data.model.PendingOperation
import com.dmonlab.nodefs.data.model.TrashItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException

/**
 * Persistent queue of staged file operations plus the Trash metadata that goes with it.
 *
 * Staging only writes rows to Room. File-system changes happen when [runAll], [runSingle] or
 * [resolveConflict] are called, one operation at a time. A collision pauses that operation in
 * [OperationStatus.CONFLICT] until the user chooses Overwrite, Keep both or Skip.
 */
class QueueRepository(
    private val operationDao: PendingOperationDao,
    private val trashDao: TrashItemDao,
    private val engine: OperationEngine,
    private val mediaScan: (List<String>) -> Unit = {},
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val encryptSecret: (String) -> String = { it },
    private val decryptSecret: (String) -> String = { it },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()
    private val _pauseRequested = MutableStateFlow(false)
    val pauseRequested: StateFlow<Boolean> = _pauseRequested.asStateFlow()

    val operations: Flow<List<PendingOperation>> = operationDao.observeAll().map { rows -> rows.map { it.toDomain() } }
    val trashItems: Flow<List<TrashItem>> = trashDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    init {
        // Recover from a process death mid-run: nothing is executed automatically, the item just
        // returns to Staged so the user can review and run it again.
        // The repository owner triggers recoverInterrupted() explicitly from Application scope.
    }

    suspend fun recoverInterrupted() {
        operationDao.recoverInterrupted(clock())
    }

    suspend fun stage(
        type: OperationType,
        sources: List<String>,
        destinationPath: String? = null,
        newName: String? = null,
        archiveFormat: ArchiveFormat? = null,
        archivePassword: String? = null,
    ): Long = withContext(ioDispatcher) {
        require(sources.isNotEmpty()) { "An operation needs at least one source." }
        val now = clock()
        operationDao.insert(
            PendingOperationEntity(
                type = type.name,
                status = OperationStatus.PENDING.name,
                sourcePaths = encodeSources(sources),
                destinationPath = destinationPath,
                newName = newName,
                archiveFormat = archiveFormat?.name,
                encryptedArchivePassword = if (archivePassword.isNullOrEmpty()) "" else encryptSecret(archivePassword),
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    fun pauseAfterCurrent() {
        if (_running.value) _pauseRequested.value = true
    }

    suspend fun runAll() {
        if (!mutex.tryLock()) return
        _running.value = true
        _pauseRequested.value = false
        try {
            for (entity in operationDao.getPending()) {
                if (_pauseRequested.value) break
                executeWithPolicy(entity, policy = null)
            }
        } finally {
            _pauseRequested.value = false
            _running.value = false
            mutex.unlock()
        }
    }

    suspend fun runSingle(id: Long) {
        mutex.withLock {
            val entity = operationDao.getById(id) ?: return
            if (entity.status != OperationStatus.PENDING.name) return
            _running.value = true
            try {
                executeWithPolicy(entity, policy = null)
            } finally {
                _running.value = false
            }
        }
    }

    suspend fun resolveConflict(id: Long, policy: ConflictPolicy) {
        mutex.withLock {
            val entity = operationDao.getById(id) ?: return
            if (entity.status != OperationStatus.CONFLICT.name) return
            if (policy == ConflictPolicy.SKIP) {
                operationDao.update(
                    entity.copy(
                        status = OperationStatus.SKIPPED.name,
                        conflictPolicy = policy.name,
                        message = "Skipped ${primaryName(entity)}.",
                        resultPath = null,
                        updatedAt = clock(),
                    ),
                )
                return
            }
            _running.value = true
            try {
                executeWithPolicy(entity.copy(conflictPolicy = policy.name), policy)
            } finally {
                _running.value = false
            }
        }
    }

    suspend fun retry(id: Long) {
        mutex.withLock {
            val entity = operationDao.getById(id) ?: return
            if (entity.status != OperationStatus.FAILED.name) return
            _running.value = true
            try {
                executeWithPolicy(entity.copy(status = OperationStatus.PENDING.name, conflictPolicy = null, message = null), policy = null)
            } finally {
                _running.value = false
            }
        }
    }

    suspend fun remove(id: Long) {
        mutex.withLock {
            val entity = operationDao.getById(id) ?: return
            if (entity.status == OperationStatus.RUNNING.name) return
            operationDao.deleteById(id)
        }
    }

    suspend fun clearFinished() {
        mutex.withLock { operationDao.clearFinished() }
    }

    private suspend fun executeWithPolicy(entity: PendingOperationEntity, policy: ConflictPolicy?): Unit = withContext(ioDispatcher) {
        val startedAt = clock()
        operationDao.update(
            entity.copy(
                status = OperationStatus.RUNNING.name,
                message = null,
                resultPath = null,
                attempts = entity.attempts + 1,
                conflictPolicy = policy?.name ?: entity.conflictPolicy,
                updatedAt = startedAt,
            ),
        )
        val running = entity.copy(
            status = OperationStatus.RUNNING.name,
            attempts = entity.attempts + 1,
            conflictPolicy = policy?.name ?: entity.conflictPolicy,
            updatedAt = startedAt,
        )
        val operation = running.toDomain()
        try {
            val password = if (entity.encryptedArchivePassword.isBlank()) "" else decryptSecret(entity.encryptedArchivePassword)
            when (val outcome = engine.execute(operation.copy(archivePassword = password), policy)) {
                is EngineOutcome.Success -> {
                    outcome.trash?.let { trashed ->
                        trashDao.insert(
                            TrashItemEntity(
                                name = trashed.name,
                                originalPath = trashed.originalPath,
                                trashPath = trashed.trashFile.absolutePath,
                                isDirectory = trashed.isDirectory,
                                sizeBytes = trashed.sizeBytes,
                                deletedAt = clock(),
                            ),
                        )
                    }
                    operationDao.update(
                        running.copy(
                            status = OperationStatus.DONE.name,
                            conflictPolicy = null,
                            message = outcome.summary,
                            resultPath = outcome.resultPath,
                            updatedAt = clock(),
                        ),
                    )
                    if (outcome.trash == null) {
                        mediaScan(operation.sources + listOfNotNull(outcome.resultPath))
                    }
                }

                is EngineOutcome.Skipped -> {
                    operationDao.update(
                        running.copy(
                            status = OperationStatus.SKIPPED.name,
                            message = outcome.summary,
                            resultPath = null,
                            updatedAt = clock(),
                        ),
                    )
                }

                is EngineOutcome.Conflict -> {
                    operationDao.update(
                        running.copy(
                            status = OperationStatus.CONFLICT.name,
                            message = outcome.detail,
                            resultPath = null,
                            updatedAt = clock(),
                        ),
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                operationDao.update(
                    running.copy(
                        status = OperationStatus.PENDING.name,
                        message = null,
                        conflictPolicy = null,
                        updatedAt = clock(),
                    ),
                )
            }
            throw cancelled
        } catch (error: Throwable) {
            operationDao.update(
                running.copy(
                    status = OperationStatus.FAILED.name,
                    conflictPolicy = null,
                    message = friendlyError(error),
                    resultPath = null,
                    updatedAt = clock(),
                ),
            )
        }
    }

    // ---- Trash -------------------------------------------------------------------------------

    suspend fun purgeExpiredTrash(olderThanMillis: Long = TRASH_RETENTION_MS): Int = withContext(ioDispatcher) {
        val cutoff = clock() - olderThanMillis
        var purged = 0
        for (item in trashDao.getAll()) {
            if (item.deletedAt < cutoff) {
                runCatching {
                    FileOps.deletePathRecursively(File(item.trashPath))
                    trashDao.deleteById(item.id)
                }.onFailure { if (it is CancellationException) throw it }
                    .onSuccess { purged++ }
            }
        }
        purged
    }

    suspend fun restoreTrash(id: Long): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val item = trashDao.getById(id) ?: throw IOException("That item is no longer in Trash.")
            val trashed = File(item.trashPath)
            if (!FileOps.existsNoFollow(trashed)) {
                trashDao.deleteById(id)
                throw IOException("The trashed item is no longer on disk.")
            }
            val original = File(item.originalPath)
            if (FileOps.existsNoFollow(original)) {
                throw IOException("An item named ${original.name} already exists in the original folder.")
            }
            original.parentFile?.let { parent ->
                if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not recreate ${parent.name}.")
            }
            FileOps.movePath(trashed, original)
            trashDao.deleteById(id)
            mediaScan(listOf(original.absolutePath))
        }.onFailure { if (it is CancellationException) throw it }
    }

    suspend fun deleteTrashItem(id: Long): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val item = trashDao.getById(id) ?: return@runCatching
            FileOps.deletePathRecursively(File(item.trashPath))
            trashDao.deleteById(id)
        }.onFailure { if (it is CancellationException) throw it }
    }

    suspend fun emptyTrash(): Int = withContext(ioDispatcher) {
        var removed = 0
        for (item in trashDao.getAll()) {
            runCatching {
                FileOps.deletePathRecursively(File(item.trashPath))
                trashDao.deleteById(item.id)
            }.onFailure { if (it is CancellationException) throw it }
                .onSuccess { removed++ }
        }
        removed
    }

    private fun primaryName(entity: PendingOperationEntity): String =
        decodeSources(entity.sourcePaths).firstOrNull()?.let { File(it).name } ?: "action"

    private fun friendlyError(error: Throwable): String = when (error) {
        is AccessDeniedException -> "Permission denied. Check All files access in Settings."
        is SecurityException -> "Permission denied. Grant All files access to continue."
        is IOException -> error.message?.takeIf { it.isNotBlank() } ?: "The operation could not be completed."
        else -> error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
    }

    companion object {
        const val TRASH_RETENTION_MS: Long = 30L * 24L * 60L * 60L * 1000L

        fun encodeSources(paths: List<String>): String = paths.joinToString("\u0000")
        fun decodeSources(encoded: String): List<String> = if (encoded.isEmpty()) emptyList() else encoded.split('\u0000')
    }
}

fun PendingOperationEntity.toDomain(): PendingOperation = PendingOperation(
    id = id,
    type = OperationType.entries.firstOrNull { it.name == type } ?: OperationType.MOVE,
    status = OperationStatus.entries.firstOrNull { it.name == status } ?: OperationStatus.PENDING,
    sources = QueueRepository.decodeSources(sourcePaths),
    destinationPath = destinationPath,
    newName = newName,
    archiveFormat = archiveFormat,
    archivePassword = "",
    conflictPolicy = conflictPolicy?.let { value -> ConflictPolicy.entries.firstOrNull { it.name == value } },
    message = message,
    resultPath = resultPath,
    attempts = attempts,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun TrashItemEntity.toDomain(): TrashItem = TrashItem(
    id = id,
    name = name,
    originalPath = originalPath,
    trashPath = trashPath,
    isDirectory = isDirectory,
    sizeBytes = sizeBytes,
    deletedAt = deletedAt,
)
