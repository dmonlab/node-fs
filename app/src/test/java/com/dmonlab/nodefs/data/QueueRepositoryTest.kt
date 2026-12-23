package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.db.PendingOperationDao
import com.dmonlab.nodefs.data.db.PendingOperationEntity
import com.dmonlab.nodefs.data.db.TrashItemDao
import com.dmonlab.nodefs.data.db.TrashItemEntity
import com.dmonlab.nodefs.data.model.OperationStatus
import com.dmonlab.nodefs.data.model.OperationType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

class QueueRepositoryTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun cancellationDuringExecutionPersistsPendingStatusWithNonCancellable() = runBlocking {
        val opDao = FakePendingOperationDao()
        val trashDao = FakeTrashItemDao()
        val ioExecutor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "queue-test-io") }
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        try {
            val engine = OperationEngine(TrashStore { File(temp.root, ".trash") })
            val src = temp.newFile("a.txt").apply { writeText("hello") }
            val dest = temp.newFolder("dest")
            val decryptThread = AtomicReference<String>()
            val jobRef = AtomicReference<Job>()
            val repo = QueueRepository(
                operationDao = opDao,
                trashDao = trashDao,
                engine = engine,
                decryptSecret = {
                    decryptThread.set(Thread.currentThread().name)
                    jobRef.get()?.cancel()
                    throw CancellationException("simulated cancel")
                },
                ioDispatcher = ioDispatcher,
            )

            val id = repo.stage(
                type = OperationType.COPY,
                sources = listOf(src.absolutePath),
                destinationPath = dest.absolutePath,
                archivePassword = "secret",
            )

            val job = launch { repo.runSingle(id) }
            jobRef.set(job)
            job.join()
            assertTrue(job.isCancelled)
            assertTrue(decryptThread.get().startsWith("queue-test-io"))
            assertEquals(OperationStatus.PENDING.name, opDao.getById(id)?.status)
        } finally {
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    @Test
    fun trashRestoreRunsOnIoDispatcher() = runBlocking {
        val opDao = FakePendingOperationDao()
        val trashDao = FakeTrashItemDao()
        val ioExecutor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "trash-test-io") }
        val ioDispatcher = ioExecutor.asCoroutineDispatcher()
        try {
            val trashDir = temp.newFolder("trash-dir")
            val originalDir = temp.newFolder("orig-dir")
            val trashedFile = File(trashDir, "item.txt").apply { writeText("restored") }
            val originalFile = File(originalDir, "item.txt")
            val scanThread = AtomicReference<String>()
            val repo = QueueRepository(
                operationDao = opDao,
                trashDao = trashDao,
                engine = OperationEngine(TrashStore { trashDir }),
                mediaScan = { scanThread.set(Thread.currentThread().name) },
                ioDispatcher = ioDispatcher,
            )

            val trashId = trashDao.insert(
                TrashItemEntity(
                    name = "item.txt",
                    originalPath = originalFile.absolutePath,
                    trashPath = trashedFile.absolutePath,
                    isDirectory = false,
                    sizeBytes = 8L,
                    deletedAt = 100L,
                ),
            )
            val result = repo.restoreTrash(trashId)
            assertTrue(result.isSuccess)
            assertTrue(scanThread.get().startsWith("trash-test-io"))
            assertEquals("restored", originalFile.readText())
        } finally {
            ioDispatcher.close()
            ioExecutor.shutdownNow()
        }
    }

    private class FakePendingOperationDao : PendingOperationDao {
        private var nextId = 1L
        private val items = LinkedHashMap<Long, PendingOperationEntity>()
        private val flow = MutableStateFlow<List<PendingOperationEntity>>(emptyList())

        override fun observeAll(): Flow<List<PendingOperationEntity>> = flow
        override suspend fun getAll(): List<PendingOperationEntity> = items.values.toList()
        override suspend fun getById(id: Long): PendingOperationEntity? = items[id]
        override suspend fun getPending(): List<PendingOperationEntity> =
            items.values.filter { it.status == OperationStatus.PENDING.name }

        override suspend fun insert(entity: PendingOperationEntity): Long {
            val id = if (entity.id == 0L) nextId++ else entity.id
            items[id] = entity.copy(id = id)
            flow.value = items.values.toList()
            return id
        }

        override suspend fun update(entity: PendingOperationEntity) {
            if (!coroutineContext.isActive) throw CancellationException("DAO update called on cancelled coroutine")
            items[entity.id] = entity
            flow.value = items.values.toList()
        }

        override suspend fun deleteById(id: Long) {
            items.remove(id)
            flow.value = items.values.toList()
        }

        override suspend fun clearFinished() {
            items.entries.removeIf { it.value.status in setOf(OperationStatus.DONE.name, OperationStatus.SKIPPED.name) }
            flow.value = items.values.toList()
        }

        override suspend fun clearInactive() {
            items.entries.removeIf {
                it.value.status !in setOf(
                    OperationStatus.PENDING.name,
                    OperationStatus.RUNNING.name,
                    OperationStatus.CONFLICT.name,
                    OperationStatus.FAILED.name,
                )
            }
            flow.value = items.values.toList()
        }

        override suspend fun recoverInterrupted(now: Long) {
            items.replaceAll { _, v ->
                if (v.status == OperationStatus.RUNNING.name) {
                    v.copy(status = OperationStatus.PENDING.name, conflictPolicy = null, message = null, updatedAt = now)
                } else {
                    v
                }
            }
            flow.value = items.values.toList()
        }
    }

    private class FakeTrashItemDao : TrashItemDao {
        private var nextId = 1L
        private val items = LinkedHashMap<Long, TrashItemEntity>()
        private val flow = MutableStateFlow<List<TrashItemEntity>>(emptyList())

        override fun observeAll(): Flow<List<TrashItemEntity>> = flow
        override suspend fun getAll(): List<TrashItemEntity> = items.values.toList()
        override suspend fun getById(id: Long): TrashItemEntity? = items[id]

        override suspend fun insert(entity: TrashItemEntity): Long {
            val id = if (entity.id == 0L) nextId++ else entity.id
            items[id] = entity.copy(id = id)
            flow.value = items.values.toList()
            return id
        }

        override suspend fun deleteById(id: Long) {
            items.remove(id)
            flow.value = items.values.toList()
        }

        override suspend fun deleteAll() {
            items.clear()
            flow.value = emptyList()
        }
    }
}
