package com.dmonlab.nodefs.data.remote

import com.dmonlab.nodefs.data.FileClassifier
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.PublicKey
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * SFTP backend. Host keys use trust-on-first-use: the first successful handshake stores the
 * SHA-256 fingerprint in the connection; later handshakes must present the same key.
 */
class SftpBackend(
    host: String,
    port: Int,
    username: String,
    password: String,
    expectedFingerprint: String?,
    privateKeyPath: String = "",
    passphrase: String = "",
    onHostKeyLearned: (String) -> Unit,
) : RemoteBackend {
    private val ssh = SSHClient()
    private val sftp: SFTPClient

    init {
        NodeFsSecurity.installBouncyCastle()
        val learned = AtomicReference<String?>(null)
        ssh.addHostKeyVerifier(object : HostKeyVerifier {
            override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
                val fingerprint = sha256Fingerprint(key.encoded)
                val expected = expectedFingerprint?.takeIf { it.isNotBlank() }
                if (expected == null) {
                    learned.set(fingerprint)
                    return true
                }
                return expected.equals(fingerprint, ignoreCase = true)
            }

            override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
        })
        ssh.connectTimeout = 15_000
        ssh.timeout = 20_000
        try {
            ssh.connect(host, port)
            try {
                val keyFile = privateKeyPath.trim().takeIf { it.isNotEmpty() }?.let(::File)
                if (keyFile != null) {
                    if (!keyFile.isFile) throw IOException("Private key file not found: ${keyFile.absolutePath}")
                    val provider = if (passphrase.isNotEmpty()) {
                        ssh.loadKeys(keyFile.absolutePath, passphrase.toCharArray())
                    } else {
                        ssh.loadKeys(keyFile.absolutePath)
                    }
                    ssh.authPublickey(username, provider)
                } else {
                    ssh.authPassword(username, password)
                }
            } catch (error: Throwable) {
                throw IOException(error.message?.takeIf { it.isNotBlank() } ?: "SFTP authentication failed.", error)
            }
            learned.get()?.let(onHostKeyLearned)
            sftp = ssh.newSFTPClient()
        } catch (error: Throwable) {
            runCatching { ssh.close() }
            if (error is IOException) throw error
            throw IOException(error.message?.takeIf { it.isNotBlank() } ?: "SFTP connection failed.", error)
        }
    }

    override fun list(path: String): List<RemoteItem> {
        val parent = normalizeRemotePath(path)
        return sftp.ls(parent).mapNotNull { info ->
            val name = info.name
            if (name == "." || name == ".." || name.isEmpty()) return@mapNotNull null
            val isDirectory = info.isDirectory
            val attributes = info.attributes
            RemoteItem(
                path = joinRemotePath(parent, name),
                name = name,
                isDirectory = isDirectory,
                size = if (isDirectory) 0L else attributes.size,
                lastModified = if (attributes.mtime > 0L) attributes.mtime * 1000L else 0L,
                kind = FileClassifier.kindFor(name, isDirectory),
            )
        }
    }

    override fun download(path: String, target: File) {
        target.parentFile?.mkdirs()
        try {
            sftp.get(normalizeRemotePath(path), target.absolutePath)
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
        if (!target.exists()) throw IOException("The server didn't return file data.")
    }

    override fun close() {
        runCatching { sftp.close() }
        runCatching { ssh.close() }
    }

    companion object {
        fun sha256Fingerprint(encodedKey: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(encodedKey)
            return "SHA256:" + digest.joinToString(":") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
        }
    }
}
