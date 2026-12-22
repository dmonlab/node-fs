package com.dmonlab.nodefs.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

class LocalHttpServerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var server: LocalHttpServer? = null

    @After
    fun tearDown() {
        server?.close()
    }

    private fun start(root: File, user: String = "", password: String = "", readOnly: Boolean = true): URL {
        val instance = LocalHttpServer(root, 0, user, password, readOnly)
        server = instance
        instance.start()
        return URL("http://127.0.0.1:${instance.port}/")
    }

    @Test
    fun servesFilesAndDirectoryListingsOverHttp() {
        val root = temp.newFolder("share")
        File(root, "hello.txt").writeText("hello share")
        File(root, "folder").mkdirs()
        val base = start(root)

        val get = (URL(base, "hello.txt").openConnection() as HttpURLConnection).apply { connectTimeout = 3000; readTimeout = 3000 }
        assertEquals(200, get.responseCode)
        assertEquals("hello share", get.inputStream.bufferedReader().readText())

        val listing = (base.openConnection() as HttpURLConnection).apply { connectTimeout = 3000; readTimeout = 3000 }
        assertEquals(200, listing.responseCode)
        val html = listing.inputStream.bufferedReader().readText()
        assertTrue(html.contains("hello.txt"))
        assertTrue(html.contains("folder/"))
    }

    @Test
    fun requiresBasicAuthWhenConfigured() {
        val root = temp.newFolder("auth-share")
        File(root, "secret.txt").writeText("secret")
        val base = start(root, "alice", "s3cret")

        val denied = (URL(base, "secret.txt").openConnection() as HttpURLConnection).apply { connectTimeout = 3000; readTimeout = 3000 }
        assertEquals(401, denied.responseCode)

        val allowed = (URL(base, "secret.txt").openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 3000
            setRequestProperty("Authorization", "Basic " + Base64.getEncoder().encodeToString("alice:s3cret".toByteArray()))
        }
        assertEquals(200, allowed.responseCode)
        assertEquals("secret", allowed.inputStream.bufferedReader().readText())
    }

    @Test
    fun rejectsTraversalAndRespectsReadOnlyWrites() {
        val root = temp.newFolder("write-share")
        File(root, "existing.txt").writeText("old")
        val base = start(root, readOnly = true)

        val traversal = (URL(base, "../outside.txt").openConnection() as HttpURLConnection).apply { connectTimeout = 3000; readTimeout = 3000 }
        assertEquals(403, traversal.responseCode)

        val puts = (URL(base, "new.txt").openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 3000
            requestMethod = "PUT"
            doOutput = true
            setFixedLengthStreamingMode(3)
            outputStream.use { it.write("new".toByteArray()) }
        }
        assertEquals(403, puts.responseCode)
        assertFalse(File(root, "new.txt").exists())

        server?.close()
        val writable = start(root, readOnly = false)
        val put = (URL(writable, "new.txt").openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 3000
            requestMethod = "PUT"
            doOutput = true
            setFixedLengthStreamingMode(3)
            outputStream.use { it.write("new".toByteArray()) }
        }
        assertEquals(201, put.responseCode)
        assertEquals("new", File(root, "new.txt").readText())
    }

    @Test
    fun supportsWebDavPropfindMultiStatus() {
        val root = temp.newFolder("dav-share")
        File(root, "doc.txt").writeText("abc")
        val base = start(root)
        val port = base.port
        java.net.Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 3000
            val writer = socket.getOutputStream().bufferedWriter()
            writer.write("PROPFIND / HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nDepth: 1\r\nConnection: close\r\n\r\n")
            writer.flush()
            val raw = socket.getInputStream().bufferedReader().readText()
            assertTrue(raw.startsWith("HTTP/1.1 207 "))
            assertTrue(raw.contains("<D:multistatus"))
            assertTrue(raw.contains("doc.txt"))
            assertTrue(raw.contains("<D:getcontentlength>3</D:getcontentlength>"))
        }
    }
}
