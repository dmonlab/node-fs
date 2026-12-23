package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.db.RemoteConnectionEntity
import com.dmonlab.nodefs.data.remote.RemoteConnectionRepository
import com.dmonlab.nodefs.data.remote.RemoteType
import com.dmonlab.nodefs.data.remote.WebDavBackend
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class WebDavAndRemoteRepoTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun webDavRedirectValidationAllowsSameOriginAndRejectsCrossOriginOrDowngrade() {
        val base = "https://nas.example.com:8443/dav/folder".toHttpUrl()
        val sameOrigin = WebDavBackend.validateRedirectTarget(base, "/dav/folder/")
        assertEquals("https://nas.example.com:8443/dav/folder/", sameOrigin.toString())

        val cases = listOf(
            null,
            "  ",
            "http://nas.example.com:8443/dav/folder/", // scheme downgrade
            "https://other.example.com:8443/dav/folder/", // different host
            "https://nas.example.com:443/dav/folder/", // different port
        )
        for (location in cases) {
            try {
                WebDavBackend.validateRedirectTarget(base, location)
                fail("Expected redirect to $location to be rejected")
            } catch (_: IOException) {
                // expected
            }
        }
    }

    @Test
    fun webDavDownloadRejectsCrossOriginRedirect() {
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            val port = server.localPort
            val worker = thread(isDaemon = true) {
                runCatching {
                    server.accept().use { client ->
                        client.soTimeout = 3000
                        val reader = client.getInputStream().bufferedReader()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val response = "HTTP/1.1 302 Found\r\n" +
                            "Location: http://127.0.0.1:${port + 1}/evil.txt\r\n" +
                            "Content-Length: 0\r\nConnection: close\r\n\r\n"
                        client.getOutputStream().write(response.toByteArray())
                        client.getOutputStream().flush()
                    }
                }
            }
            val backend = WebDavBackend("127.0.0.1", port, useTls = false, username = "u", password = "p")
            val out = File(temp.root, "dl.txt")
            try {
                backend.download("/secret.txt", out)
                fail("Expected cross-port redirect on download to be rejected")
            } catch (_: IOException) {
                // expected
            }
            assertFalse(out.exists())
            worker.join(3000)
        }
    }

    @Test
    fun remoteConnectionPreservesSecretsOnlyWhenTargetUnchanged() {
        val existing = RemoteConnectionEntity(
            id = 1L,
            name = "NAS",
            type = RemoteType.WEBDAV.name,
            host = "nas.local",
            port = 443,
            username = "alice",
            encryptedPassword = "enc-password",
            rootPath = "/dav",
            useTls = true,
            privateKeyPath = "",
            encryptedPassphrase = "",
        )

        // Same endpoint, user, TLS -> allowed (e.g. renaming connection or changing rootPath).
        assertTrue(
            RemoteConnectionRepository.canPreserveSavedSecrets(
                existing, RemoteType.WEBDAV, "nas.local", 443, "alice", useTls = true, privateKeyPath = "",
            ),
        )
        // Host changed -> must NOT preserve saved password.
        assertFalse(
            RemoteConnectionRepository.canPreserveSavedSecrets(
                existing, RemoteType.WEBDAV, "evil.local", 443, "alice", useTls = true, privateKeyPath = "",
            ),
        )
        // Port changed -> must NOT preserve.
        assertFalse(
            RemoteConnectionRepository.canPreserveSavedSecrets(
                existing, RemoteType.WEBDAV, "nas.local", 8080, "alice", useTls = true, privateKeyPath = "",
            ),
        )
        // Username changed -> must NOT preserve.
        assertFalse(
            RemoteConnectionRepository.canPreserveSavedSecrets(
                existing, RemoteType.WEBDAV, "nas.local", 443, "bob", useTls = true, privateKeyPath = "",
            ),
        )
        // TLS downgraded -> must NOT preserve.
        assertFalse(
            RemoteConnectionRepository.canPreserveSavedSecrets(
                existing, RemoteType.WEBDAV, "nas.local", 443, "alice", useTls = false, privateKeyPath = "",
            ),
        )
        // Protocol type changed -> must NOT preserve.
        assertFalse(
            RemoteConnectionRepository.canPreserveSavedSecrets(
                existing, RemoteType.FTP, "nas.local", 443, "alice", useTls = true, privateKeyPath = "",
            ),
        )

        // SFTP key passphrase preservation also requires unchanged target & key path.
        val sftp = existing.copy(
            type = RemoteType.SFTP.name,
            port = 22,
            privateKeyPath = "/keys/id_ed25519",
            encryptedPassphrase = "enc-passphrase",
        )
        assertTrue(
            RemoteConnectionRepository.canPreserveSavedSecrets(
                sftp, RemoteType.SFTP, "nas.local", 22, "alice", useTls = true, privateKeyPath = "/keys/id_ed25519",
            ),
        )
        assertFalse(
            RemoteConnectionRepository.canPreserveSavedSecrets(
                sftp, RemoteType.SFTP, "other.local", 22, "alice", useTls = true, privateKeyPath = "/keys/id_ed25519",
            ),
        )
        assertFalse(
            RemoteConnectionRepository.canPreserveSavedSecrets(
                sftp, RemoteType.SFTP, "nas.local", 22, "alice", useTls = true, privateKeyPath = "/keys/other_key",
            ),
        )
    }
}
