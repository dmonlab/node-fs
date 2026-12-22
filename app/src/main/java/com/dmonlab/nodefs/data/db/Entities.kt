package com.dmonlab.nodefs.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "remote_connections")
data class RemoteConnectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val type: String,
    val host: String = "",
    val port: Int = 0,
    val username: String = "",
    val encryptedPassword: String = "",
    /** Default/start path. For cloud-drive connections this holds the persisted tree document URI. */
    val rootPath: String = "/",
    /** HTTPS toggle for WebDAV. Ignored by other protocols (FTPS has its own type). */
    val useTls: Boolean = true,
    /** Trust-on-first-use SHA-256 fingerprint for SFTP host keys; empty until the first connect. */
    val hostKeyFingerprint: String = "",
    /** Optional SFTP private key file path (OpenSSH/PEM). */
    val privateKeyPath: String = "",
    /** Encrypted passphrase for the SFTP private key. */
    val encryptedPassphrase: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val path: String,
    /** Null for local file-system entries. */
    val remoteId: Long? = null,
    /** For remote files: the folder to open before previewing the pinned file. */
    val parentPath: String? = null,
    val isDirectory: Boolean = true,
    val kind: String = "FOLDER",
    val createdAt: Long = 0L,
)

@Entity(tableName = "pending_operations", indices = [Index("status"), Index("createdAt")])
data class PendingOperationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val type: String,
    val status: String = "PENDING",
    /** NUL-separated absolute paths (NUL can never occur in a path). */
    val sourcePaths: String,
    val destinationPath: String? = null,
    val newName: String? = null,
    val archiveFormat: String? = null,
    val conflictPolicy: String? = null,
    /** Keystore-encrypted password for password-protected archive creation/extraction. */
    val encryptedArchivePassword: String = "",
    val message: String? = null,
    val resultPath: String? = null,
    val attempts: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "trash_items", indices = [Index("deletedAt")])
data class TrashItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val originalPath: String,
    val trashPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val deletedAt: Long,
)
