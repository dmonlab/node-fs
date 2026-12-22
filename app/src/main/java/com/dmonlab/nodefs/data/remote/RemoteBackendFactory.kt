package com.dmonlab.nodefs.data.remote

import android.content.Context
import com.dmonlab.nodefs.data.db.RemoteConnectionEntity

/** Creates a fresh, short-lived backend for each listing or download; callers close it when done. */
class RemoteBackendFactory(private val context: Context) {
    fun open(
        connection: RemoteConnectionEntity,
        password: String,
        passphrase: String = "",
        onHostKeyLearned: (String) -> Unit = {},
    ): RemoteBackend {
        return when (val type = connection.remoteType()) {
            RemoteType.SFTP -> SftpBackend(
                host = connection.host,
                port = connection.port.takeIf { it > 0 } ?: 22,
                username = connection.username,
                password = password,
                expectedFingerprint = connection.fingerprintOrNull(),
                privateKeyPath = connection.privateKeyPath,
                passphrase = passphrase,
                onHostKeyLearned = onHostKeyLearned,
            )

            RemoteType.FTP -> FtpBackend(
                host = connection.host,
                port = connection.port.takeIf { it > 0 } ?: 21,
                username = connection.username,
                password = password,
                explicitTls = false,
            )

            RemoteType.FTPS -> FtpBackend(
                host = connection.host,
                port = connection.port.takeIf { it > 0 } ?: 21,
                username = connection.username,
                password = password,
                explicitTls = true,
            )

            RemoteType.SMB -> SmbBackend(
                host = connection.host,
                port = connection.port.takeIf { it > 0 } ?: 445,
                username = connection.username,
                password = password,
                rootPath = connection.rootPath,
            )

            RemoteType.WEBDAV -> WebDavBackend(
                host = connection.host,
                port = connection.port.takeIf { it > 0 } ?: if (connection.useTls) 443 else 80,
                useTls = connection.useTls,
                username = connection.username,
                password = password,
            )

            RemoteType.CLOUD -> CloudSafBackend(context, connection.rootPath)
        }
    }
}
