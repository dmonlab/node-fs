package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.remote.ConnectionDraft
import com.dmonlab.nodefs.data.remote.RemoteType
import com.dmonlab.nodefs.data.remote.effectivePort
import com.dmonlab.nodefs.data.remote.isStorageCardSource
import com.dmonlab.nodefs.data.remote.joinRemotePath
import com.dmonlab.nodefs.data.remote.normalizeRemotePath
import com.dmonlab.nodefs.data.remote.validateConnectionDraft
import com.dmonlab.nodefs.data.db.RemoteConnectionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteModelsTest {
    @Test
    fun normalizeRemotePathCollapsesAndNeverEscapesRoot() {
        assertEquals("/", normalizeRemotePath(""))
        assertEquals("/", normalizeRemotePath("   "))
        assertEquals("/", normalizeRemotePath("/"))
        assertEquals("/a/b", normalizeRemotePath("a//b/"))
        assertEquals("/a/c", normalizeRemotePath("/a/./b/../c"))
        assertEquals("/", normalizeRemotePath("/../../.."))
        assertEquals("/x/y", normalizeRemotePath("\\x\\y"))
        assertEquals("/top", normalizeRemotePath("/../top"))
    }

    @Test
    fun joinRemotePathHandlesRootAndTrailingSlash() {
        assertEquals("/name", joinRemotePath("/", "name"))
        assertEquals("/", joinRemotePath("", ""))
        assertEquals("/a/name", joinRemotePath("/a/", "name"))
        assertEquals("/a/b/name", joinRemotePath("/a/b", "name"))
    }

    @Test
    fun effectivePortPrefersValidExplicitPort() {
        assertEquals(8080, effectivePort(RemoteType.WEBDAV, " 8080 ", useTls = false))
        assertEquals(443, effectivePort(RemoteType.WEBDAV, "", useTls = true))
        assertEquals(80, effectivePort(RemoteType.WEBDAV, "", useTls = false))
        assertEquals(22, effectivePort(RemoteType.SFTP, "", useTls = false))
        assertEquals(21, effectivePort(RemoteType.FTP, "", useTls = false))
        assertEquals(445, effectivePort(RemoteType.SMB, "", useTls = false))
        assertEquals(0, effectivePort(RemoteType.CLOUD, "", useTls = false))
        // Out-of-range or unparsable values fall back to the protocol default.
        assertEquals(21, effectivePort(RemoteType.FTP, "99999", useTls = false))
        assertEquals(21, effectivePort(RemoteType.FTP, "abc", useTls = false))
    }

    @Test
    fun validateConnectionDraftChecksRequiredFields() {
        val base = ConnectionDraft(name = "Box", type = RemoteType.WEBDAV, host = "10.0.2.2")
        assertNull(validateConnectionDraft(base))
        assertNull(validateConnectionDraft(base.copy(username = "", password = "", port = "8765", rootPath = "/")))

        assertEquals("Give this connection a name.", validateConnectionDraft(base.copy(name = " ")))
        assertEquals("Host is required.", validateConnectionDraft(base.copy(host = "")))
        assertNotNull(validateConnectionDraft(base.copy(host = "http://example.com")))
        assertNotNull(validateConnectionDraft(base.copy(host = "bad host")))
        assertNotNull(validateConnectionDraft(base.copy(port = "0")))
        assertNotNull(validateConnectionDraft(base.copy(port = "70000")))
        assertNotNull(validateConnectionDraft(base.copy(port = "abc")))
        assertEquals("Username is required.", validateConnectionDraft(base.copy(type = RemoteType.SFTP)))
        assertNull(validateConnectionDraft(base.copy(type = RemoteType.SFTP, username = "rgb")))
        assertNotNull(validateConnectionDraft(base.copy(type = RemoteType.SMB, rootPath = "/")))
        assertNull(validateConnectionDraft(base.copy(type = RemoteType.SMB, rootPath = "/share/folder")))
        assertNull(validateConnectionDraft(base.copy(type = RemoteType.CLOUD, host = "", rootPath = "content://tree/1")))
        assertNotNull(validateConnectionDraft(base.copy(type = RemoteType.CLOUD, host = "", rootPath = "")))
    }

    @Test
    fun queueSourceEncodingRoundTripsAndHandlesEmpty() {
        assertEquals(emptyList<String>(), QueueRepository.decodeSources(""))
        val paths = listOf("/storage/emulated/0/a b.txt", "/sdcard/ünïcode/€.pdf")
        val encoded = QueueRepository.encodeSources(paths)
        assertEquals(paths, QueueRepository.decodeSources(encoded))
        assertEquals(30L * 24L * 60L * 60L * 1000L, QueueRepository.TRASH_RETENTION_MS)
    }

    @Test
    fun storageCardSourcesExcludeFileTransferConnections() {
        fun connection(type: RemoteType) = RemoteConnectionEntity(name = type.label, type = type.name)
        assertEquals(false, connection(RemoteType.SFTP).isStorageCardSource())
        assertEquals(false, connection(RemoteType.FTP).isStorageCardSource())
        assertEquals(false, connection(RemoteType.FTPS).isStorageCardSource())
        assertEquals(true, connection(RemoteType.SMB).isStorageCardSource())
        assertEquals(true, connection(RemoteType.WEBDAV).isStorageCardSource())
        assertEquals(true, connection(RemoteType.CLOUD).isStorageCardSource())
    }
}
