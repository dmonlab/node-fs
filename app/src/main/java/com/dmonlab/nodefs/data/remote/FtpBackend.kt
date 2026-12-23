package com.dmonlab.nodefs.data.remote

import com.dmonlab.nodefs.data.FileClassifier
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPSClient
import org.apache.commons.net.util.TrustManagerUtils
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import javax.net.ssl.HttpsURLConnection

/** FTP and explicit-TLS FTPS backend built on Apache Commons Net. */
class FtpBackend(
    host: String,
    port: Int,
    username: String,
    password: String,
    explicitTls: Boolean,
) : RemoteBackend {
    private val client: FTPClient = if (explicitTls) secureClient() else FTPClient()

    init {
        client.connectTimeout = 15_000
        client.defaultTimeout = 20_000
        client.setDataTimeout(30_000)
        client.setListHiddenFiles(false)
        try {
            client.connect(host, port)
            if (!client.login(username, password)) {
                throw IOException("Login failed (${client.replyCode} ${client.replyString.orEmpty().trim()}).")
            }
            if (client is FTPSClient) {
                client.execPBSZ(0)
                client.execPROT("P")
            }
            val typeSet = client.setFileType(FTP.BINARY_FILE_TYPE)
            if (!typeSet) throw IOException("The server refused binary transfer mode.")
            client.enterLocalPassiveMode()
        } catch (error: Throwable) {
            runCatching { client.disconnect() }
            throw error
        }
    }

    override fun list(path: String): List<RemoteItem> {
        val parent = normalizeRemotePath(path)
        val files: Array<FTPFile> = try {
            client.mlistDir(parent) ?: client.listFiles(parent)
        } catch (_: IOException) {
            client.listFiles(parent)
        } ?: throw IOException("The server didn't return a directory listing.")
        return files.mapNotNull { file -> file.toRemoteItem(parent) }
    }

    private fun FTPFile.toRemoteItem(parent: String): RemoteItem? {
        val entryName = name?.substringAfterLast('/') ?: return null
        if (entryName.isEmpty() || entryName == "." || entryName == "..") return null
        val isDirectory = isDirectory
        val modified = runCatching { getTimestampInstant() }.getOrNull()?.toEpochMilli()
            ?: timestamp?.timeInMillis
            ?: 0L
        return RemoteItem(
            path = joinRemotePath(parent, entryName),
            name = entryName,
            isDirectory = isDirectory,
            size = if (isDirectory) 0L else size.coerceAtLeast(0L),
            lastModified = modified,
            kind = FileClassifier.kindFor(entryName, isDirectory),
        )
    }

    override fun download(path: String, target: File) {
        target.parentFile?.mkdirs()
        val remotePath = normalizeRemotePath(path)
        val succeeded = try {
            FileOutputStream(target).use { output -> client.retrieveFile(remotePath, output) }
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
        if (!succeeded) {
            target.delete()
            throw IOException("FTP download failed (${client.replyCode} ${client.replyString.orEmpty().trim()}).")
        }
    }

    override fun close() {
        runCatching { client.logout() }
        runCatching { client.disconnect() }
    }

    internal companion object {
        /**
         * Explicit-TLS client that validates the server certificate chain against the platform's
         * trust anchors (honoring the app's network security config) and checks that the
         * certificate matches the host name. Commons Net's default trust manager only checks the
         * certificate validity dates, which would accept any self-signed or MITM certificate.
         */
        internal fun secureClient(): FTPSClient = FTPSClient("TLS", false).apply {
            trustManager = TrustManagerUtils.getDefaultTrustManager(null)
            hostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
        }
    }
}
