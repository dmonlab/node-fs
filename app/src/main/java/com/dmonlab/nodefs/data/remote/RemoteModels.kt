package com.dmonlab.nodefs.data.remote

import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.db.RemoteConnectionEntity
import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.FileKind
import java.io.Closeable
import java.io.File
import java.util.Locale

enum class RemoteType(
    val label: String,
    val tagline: String,
    val defaultPort: Int?,
) {
    SFTP("SFTP", "Secure shell file transfer", 22),
    FTP("FTP", "Classic file transfer", 21),
    FTPS("FTPS", "FTP over explicit TLS", 21),
    SMB("SMB", "Network folder / NAS share", 445),
    WEBDAV("WebDAV", "Cloud & NAS over WebDAV", 443),
    CLOUD("Cloud drive", "Google Drive, OneDrive, Dropbox via system providers", null);

    val requiresHost: Boolean get() = this != CLOUD
}

fun RemoteConnectionEntity.remoteType(): RemoteType =
    RemoteType.entries.firstOrNull { it.name == type } ?: RemoteType.SFTP

/** Collapses duplicate slashes and resolves "." / ".." without ever escaping above root. */
fun normalizeRemotePath(path: String): String {
    val segments = path.trim().replace('\\', '/').split('/')
    val stack = ArrayDeque<String>()
    for (segment in segments) {
        when (segment) {
            "", "." -> Unit
            ".." -> if (stack.isNotEmpty()) stack.removeLast()
            else -> stack.addLast(segment)
        }
    }
    return if (stack.isEmpty()) "/" else "/" + stack.joinToString("/")
}

fun joinRemotePath(parent: String, name: String): String {
    val base = parent.trimEnd('/')
    return when {
        base.isEmpty() -> "/$name"
        else -> "$base/$name"
    }
}

fun RemoteConnectionEntity.startPath(): String = when (remoteType()) {
    RemoteType.CLOUD -> rootPath
    else -> normalizeRemotePath(rootPath.ifBlank { "/" })
}

/**
 * Saved connections that represent attached/cloud storage on Home: cloud drives, WebDAV and SMB.
 * SFTP/FTP/FTPS are transfer connections and stay on the Network screen only.
 */
fun RemoteConnectionEntity.isStorageCardSource(): Boolean = when (remoteType()) {
    RemoteType.SFTP, RemoteType.FTP, RemoteType.FTPS -> false
    RemoteType.SMB, RemoteType.WEBDAV, RemoteType.CLOUD -> true
}

fun RemoteType.typeIconName(): String = when (this) {
    RemoteType.SFTP -> "terminal"
    RemoteType.FTP, RemoteType.FTPS, RemoteType.SMB -> "server"
    RemoteType.WEBDAV, RemoteType.CLOUD -> "cloud"
}

data class RemoteItem(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val kind: FileKind = FileClassifier.kindFor(name, isDirectory),
) {
    fun toEntry(remoteId: Long): FileEntry = FileEntry(
        path = path,
        name = name,
        isDirectory = isDirectory,
        size = size,
        lastModified = lastModified,
        kind = kind,
        remoteId = remoteId,
    )
}

/** Opaque-path backend: paths are POSIX remote paths, SMB `/share/folder`, or SAF document URIs. */
interface RemoteBackend : Closeable {
    fun list(path: String): List<RemoteItem>
    fun download(path: String, target: File)
}

data class ConnectionDraft(
    val id: Long? = null,
    val name: String = "",
    val type: RemoteType = RemoteType.SFTP,
    val host: String = "",
    val port: String = "",
    val username: String = "",
    val password: String = "",
    val rootPath: String = "",
    val useTls: Boolean = true,
    val privateKeyPath: String = "",
    val passphrase: String = "",
)

fun effectivePort(type: RemoteType, rawPort: String, useTls: Boolean): Int {
    val parsed = rawPort.trim().toIntOrNull()
    if (parsed != null && parsed in 1..65535) return parsed
    return when (type) {
        RemoteType.WEBDAV -> if (useTls) 443 else 80
        RemoteType.CLOUD -> 0
        else -> type.defaultPort ?: 0
    }
}

fun validateConnectionDraft(draft: ConnectionDraft): String? {
    if (draft.name.isBlank()) return "Give this connection a name."
    if (draft.type == RemoteType.CLOUD) {
        return if (draft.rootPath.isBlank()) "Choose a cloud folder to connect." else null
    }
    if (draft.host.isBlank()) return "Host is required."
    if (draft.host.any { it.isWhitespace() }) return "Host can't contain spaces."
    if (draft.host.contains("://") || draft.host.contains('/') || draft.host.contains('\\')) {
        return "Enter only the host name or IP address, without http:// or a path."
    }
    val rawPort = draft.port.trim()
    if (rawPort.isNotEmpty()) {
        val port = rawPort.toIntOrNull()
        if (port == null || port !in 1..65535) return "Port must be a number between 1 and 65535."
    }
    return when (draft.type) {
        RemoteType.SFTP -> when {
        draft.username.isBlank() -> "Username is required."
        draft.privateKeyPath.isNotBlank() && draft.password.isNotBlank() ->
            "Choose password authentication or a private key, not both."
        else -> null
    }
    RemoteType.FTP, RemoteType.FTPS -> if (draft.username.isBlank()) "Username is required." else null
        RemoteType.SMB -> if (normalizeRemotePath(draft.rootPath) == "/") {
            "Enter the share name first, for example media or media/Photos."
        } else {
            null
        }
        RemoteType.WEBDAV, RemoteType.CLOUD -> null
    }
}

fun RemoteConnectionEntity.fingerprintOrNull(): String? = hostKeyFingerprint.takeIf { it.isNotBlank() }

/** Maps low-level protocol exceptions to calm, actionable messages for the UI. */
fun friendlyRemoteError(error: Throwable): String {
    val chain = generateSequence(error) { it.cause }.take(10).toList()
    val combined = chain.joinToString(" | ") { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }.lowercase(Locale.US)
    return when {
        "host key" in combined || "key was rejected" in combined || "verification failed" in combined ->
            "Host key verification failed. If the server was rebuilt, remove this connection and add it again."
        "auth fail" in combined || "authentication" in combined || "logon_failure" in combined ||
            "login incorrect" in combined || "530 " in combined || "401 " in combined ->
            "Login failed. Check the username and password."
        "unknownhost" in combined || "unable to resolve host" in combined || "no address associated" in combined ||
            "name or service not known" in combined ->
            "Server not found. Check the host name."
        "timed out" in combined || "timeout" in combined ->
            "Connection timed out. Check the address, port and network."
        "connection refused" in combined || "econnrefused" in combined ->
            "Connection refused. Check the host and port."
        "403 " in combined || "access denied" in combined || "permission denied" in combined || "access_denied" in combined ->
            "Access was denied by the server."
        "404 " in combined || "not found" in combined || "no such file" in combined || "no_such_file" in combined ->
            "The remote path was not found."
        "no route to host" in combined || "network is unreachable" in combined || "failed to connect" in combined ||
            "connectexception" in combined || "socket" in combined ->
            "Could not reach the server. Check the address and network."
        else -> chain.firstOrNull { !it.message.isNullOrBlank() }?.message?.takeIf { it.isNotBlank() }
            ?: "Remote connection failed."
    }
}
