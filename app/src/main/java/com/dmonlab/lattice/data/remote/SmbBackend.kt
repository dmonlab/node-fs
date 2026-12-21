package com.dmonlab.lattice.data.remote

import com.dmonlab.lattice.data.FileClassifier
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * SMB 2/3 backend (SMBJ). Paths are shown as `/share/folder`; the first segment selects the share.
 * Leave the username empty for guest shares, or use `DOMAIN\user` for domain accounts.
 */
class SmbBackend(
    host: String,
    port: Int,
    username: String,
    password: String,
    private val rootPath: String,
) : RemoteBackend {
    private val client: SMBClient
    private val connection: Connection
    private val session: Session

    init {
        val config = SmbConfig.builder()
            .withTimeout(15, TimeUnit.SECONDS)
            .withReadTimeout(30, TimeUnit.SECONDS)
            .withWriteTimeout(30, TimeUnit.SECONDS)
            .withSoTimeout(30, TimeUnit.SECONDS)
            .withMultiProtocolNegotiate(true)
            .build()
        client = SMBClient(config)
        try {
            connection = client.connect(host, port)
            val auth = buildAuth(username.trim(), password)
            session = connection.authenticate(auth) ?: throw IOException("SMB authentication failed.")
        } catch (error: Throwable) {
            runCatching { client.close() }
            throw error
        }
        // Fail early with a clear message if the configured share is missing.
        parsePath(normalizeRemotePath(rootPath))
    }

    private fun buildAuth(username: String, password: String): AuthenticationContext {
        if (username.isEmpty()) return AuthenticationContext.guest()
        val slash = username.indexOf('\\')
        val domain: String
        val user: String
        if (slash > 0) {
            domain = username.substring(0, slash)
            user = username.substring(slash + 1)
        } else {
            domain = ""
            user = username
        }
        return AuthenticationContext(user, password.toCharArray(), domain)
    }

    override fun list(path: String): List<RemoteItem> {
        val normalized = normalizeRemotePath(path)
        val (shareName, relative) = parsePath(normalized)
        val share = openShare(shareName)
        share.use { disk ->
            val entries = try {
                disk.list(relative)
            } catch (error: Throwable) {
                throw IOException(error.message?.takeIf { it.isNotBlank() } ?: "Could not list the SMB folder.", error)
            }
            return entries.mapNotNull { info ->
                val entryName = info.fileName
                if (entryName.isNullOrEmpty() || entryName == "." || entryName == "..") return@mapNotNull null
                val isDirectory = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                val modified = runCatching { info.lastWriteTime.toEpochMillis() }.getOrDefault(0L)
                RemoteItem(
                    path = joinRemotePath(normalized, entryName),
                    name = entryName,
                    isDirectory = isDirectory,
                    size = if (isDirectory) 0L else info.endOfFile.coerceAtLeast(0L),
                    lastModified = modified,
                    kind = FileClassifier.kindFor(entryName, isDirectory),
                )
            }
        }
    }

    override fun download(path: String, target: File) {
        val (shareName, relative) = parsePath(normalizeRemotePath(path))
        if (relative.isEmpty()) throw IOException("Choose a file to download, not the share root.")
        target.parentFile?.mkdirs()
        val share = openShare(shareName)
        share.use { disk ->
            try {
                val remote = disk.openFile(
                    relative,
                    setOf(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                )
                remote.use { source ->
                    target.outputStream().use { output -> source.read(output) }
                }
            } catch (error: Throwable) {
                target.delete()
                throw error
            }
        }
    }

    private fun openShare(shareName: String): DiskShare {
        val share = try {
            session.connectShare(shareName)
        } catch (error: Throwable) {
            throw IOException(error.message?.takeIf { it.isNotBlank() } ?: "Could not open SMB share $shareName.", error)
        }
        return share as? DiskShare
            ?: throw IOException("\"$shareName\" isn't a disk share. Use the share that holds your files, for example media or Users.")
    }

    private fun parsePath(path: String): Pair<String, String> {
        val segments = path.trim('/').split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) throw IOException("SMB paths must start with a share name, for example /media/Photos.")
        return segments.first() to segments.drop(1).joinToString("\\")
    }

    override fun close() {
        runCatching { session.close() }
        runCatching { connection.close() }
        runCatching { client.close() }
    }
}
