package com.dmonlab.nodefs.data.remote

import com.dmonlab.nodefs.data.db.BookmarkDao
import com.dmonlab.nodefs.data.db.RemoteConnectionDao
import com.dmonlab.nodefs.data.db.RemoteConnectionEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Saved remote connections. Passwords are encrypted by [SecretVault] before they reach Room;
 * editing a connection with an empty password field keeps the existing secret.
 */
class RemoteConnectionRepository(
    private val dao: RemoteConnectionDao,
    private val bookmarkDao: BookmarkDao,
    private val vault: SecretVault,
    private val factory: RemoteBackendFactory,
    private val appScope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    val connections: Flow<List<RemoteConnectionEntity>> = dao.observeAll()

    suspend fun get(id: Long): RemoteConnectionEntity? = dao.getById(id)

    suspend fun save(draft: ConnectionDraft): Long {
        validateConnectionDraft(draft)?.let { throw IllegalArgumentException(it) }
        val existing = draft.id?.let { dao.getById(it) }
        val now = clock()
        val type = draft.type
        val host = if (type == RemoteType.CLOUD) "" else draft.host.trim()
        val port = effectivePort(type, draft.port, draft.useTls)
        val username = if (type == RemoteType.CLOUD) "" else draft.username.trim()
        val rootPath = when (type) {
            RemoteType.CLOUD -> draft.rootPath.trim()
            else -> normalizeRemotePath(draft.rootPath)
        }
        val privateKeyPath = if (type == RemoteType.SFTP) draft.privateKeyPath.trim() else ""
        val encryptedPassword = when {
            type == RemoteType.CLOUD || (type == RemoteType.SFTP && privateKeyPath.isNotEmpty()) -> ""
            draft.password.isNotEmpty() -> vault.encrypt(draft.password)
            existing != null && existing.type == type.name && existing.privateKeyPath == privateKeyPath -> existing.encryptedPassword
            else -> ""
        }
        val encryptedPassphrase = when {
            type != RemoteType.SFTP || privateKeyPath.isEmpty() -> ""
            draft.passphrase.isNotEmpty() -> vault.encrypt(draft.passphrase)
            existing != null && existing.type == type.name && existing.privateKeyPath == privateKeyPath -> existing.encryptedPassphrase
            else -> ""
        }
        val sameTarget = existing != null &&
            existing.type == type.name && existing.host == host && existing.port == port && existing.username == username
        val fingerprint = if (sameTarget) existing?.hostKeyFingerprint.orEmpty() else ""
        val entity = RemoteConnectionEntity(
            id = existing?.id ?: 0L,
            name = draft.name.trim(),
            type = type.name,
            host = host,
            port = port,
            username = username,
            encryptedPassword = encryptedPassword,
            rootPath = rootPath,
            useTls = if (type == RemoteType.WEBDAV) draft.useTls else true,
            hostKeyFingerprint = fingerprint,
            privateKeyPath = privateKeyPath,
            encryptedPassphrase = encryptedPassphrase,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        return dao.upsert(entity)
    }

    suspend fun delete(id: Long) {
        dao.deleteById(id)
        bookmarkDao.deleteForRemote(id)
    }

    fun openBackend(connection: RemoteConnectionEntity, onHostKeyLearned: (String) -> Unit = {}): RemoteBackend {
        val password = try {
            vault.decrypt(connection.encryptedPassword)
        } catch (error: Throwable) {
            throw IOException("Couldn't decrypt the saved password. Edit the connection and enter it again.", error)
        }
        val passphrase = if (connection.encryptedPassphrase.isNotBlank()) {
            try {
                vault.decrypt(connection.encryptedPassphrase)
            } catch (error: Throwable) {
                throw IOException("Couldn't decrypt the saved key passphrase. Edit the connection and enter it again.", error)
            }
        } else {
            ""
        }
        return factory.open(connection, password, passphrase, onHostKeyLearned)
    }

    fun rememberHostKeyAsync(id: Long, fingerprint: String) {
        appScope.launch(Dispatchers.IO) {
            runCatching {
                val current = dao.getById(id) ?: return@runCatching
                if (current.hostKeyFingerprint.isBlank()) {
                    dao.upsert(current.copy(hostKeyFingerprint = fingerprint, updatedAt = clock()))
                }
            }
        }
    }

    /** Opens the backend, lists the start path and returns the entry count, then closes it. */
    suspend fun test(draft: ConnectionDraft): Int {
        validateConnectionDraft(draft)?.let { throw IllegalArgumentException(it) }
        val existing = draft.id?.let { dao.getById(it) }
        val type = draft.type
        val host = if (type == RemoteType.CLOUD) "" else draft.host.trim()
        val port = effectivePort(type, draft.port, draft.useTls)
        val username = if (type == RemoteType.CLOUD) "" else draft.username.trim()
        val rootPath = if (type == RemoteType.CLOUD) draft.rootPath.trim() else normalizeRemotePath(draft.rootPath)
        val privateKeyPath = if (type == RemoteType.SFTP) draft.privateKeyPath.trim() else ""
        val sameTarget = existing != null &&
            existing.type == type.name && existing.host == host && existing.port == port && existing.username == username &&
            existing.privateKeyPath == privateKeyPath
        val password = when {
            type == RemoteType.CLOUD || (type == RemoteType.SFTP && privateKeyPath.isNotEmpty()) -> ""
            draft.password.isNotEmpty() -> draft.password
            sameTarget -> existing?.encryptedPassword?.let { encrypted ->
                runCatching { vault.decrypt(encrypted) }.getOrDefault("")
            } ?: ""
            else -> ""
        }
        val passphrase = when {
            type != RemoteType.SFTP || privateKeyPath.isEmpty() -> ""
            draft.passphrase.isNotEmpty() -> draft.passphrase
            sameTarget -> existing?.encryptedPassphrase?.let { encrypted ->
                runCatching { vault.decrypt(encrypted) }.getOrDefault("")
            } ?: ""
            else -> ""
        }
        val candidate = RemoteConnectionEntity(
            id = 0L,
            name = draft.name.trim().ifBlank { "Test" },
            type = type.name,
            host = host,
            port = port,
            username = username,
            encryptedPassword = "",
            rootPath = rootPath,
            useTls = if (type == RemoteType.WEBDAV) draft.useTls else true,
            hostKeyFingerprint = if (sameTarget) existing?.hostKeyFingerprint.orEmpty() else "",
            privateKeyPath = privateKeyPath,
            encryptedPassphrase = "",
        )
        return factory.open(candidate, password, passphrase, onHostKeyLearned = {}).use { backend ->
            backend.list(candidate.startPath()).size
        }
    }
}
