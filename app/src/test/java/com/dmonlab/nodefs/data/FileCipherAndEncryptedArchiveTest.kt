package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.model.OperationStatus
import com.dmonlab.nodefs.data.model.OperationType
import com.dmonlab.nodefs.data.model.PendingOperation
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class FileCipherAndEncryptedArchiveTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun encryptDecryptRoundTripAndWrongPassword() {
        val source = temp.newFile("notes.txt")
        val payload = ByteArray(4096) { (it * 31 % 251).toByte() }
        source.writeBytes(payload)
        val encrypted = File(temp.root, FileCipher.encryptedName(source.name))
        FileCipher.encrypt(source, encrypted, "correct horse".toCharArray())

        assertTrue(FileCipher.isEncrypted(encrypted))
        assertTrue(FileCipher.isEncryptedName(encrypted.name))
        assertEquals("notes.txt", FileCipher.decryptedName(encrypted.name))
        assertEquals("plain.bin.decrypted", FileCipher.decryptedName("plain.bin"))
        assertEquals("decrypted", FileCipher.decryptedName(".nfsenc"))
        assertFalse(FileCipher.isEncrypted(source))
        val cipherText = encrypted.readBytes()
        assertTrue(String(cipherText, Charsets.ISO_8859_1).startsWith("NFSENC01"))
        assertFalse(cipherText.takeLast(payload.size).toByteArray().contentEquals(payload))

        val restored = File(temp.root, "restored.txt")
        FileCipher.decrypt(encrypted, restored, "correct horse".toCharArray())
        assertArrayEquals(payload, restored.readBytes())

        val wrongTarget = File(temp.root, "wrong.txt")
        try {
            FileCipher.decrypt(encrypted, wrongTarget, "wrong password".toCharArray())
            fail("Expected wrong password to fail")
        } catch (_: IOException) {
            assertFalse(wrongTarget.exists())
        }

        try {
            FileCipher.encrypt(source, encrypted, "again".toCharArray())
            fail("Expected existing target to be rejected")
        } catch (_: IOException) {
            // expected
        }
        try {
            FileCipher.decrypt(source, File(temp.root, "not-encrypted.txt"), "x".toCharArray())
            fail("Expected non-encrypted source to fail")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun passwordProtectedSevenZipRequiresPasswordForListingAndExtraction() {
        val manager = ArchiveManager()
        val sourceDir = temp.newFolder("source")
        File(sourceDir, "secret.txt").writeText("top secret")
        File(sourceDir, "inner").mkdirs()
        File(sourceDir, "inner/data.bin").writeBytes(byteArrayOf(1, 2, 3, 4))
        val archive = File(temp.root, "protected.7z")
        manager.create(listOf(File(sourceDir, "secret.txt"), File(sourceDir, "inner")), archive, ArchiveFormat.SEVEN_Z, "s3cret")

        try {
            manager.listing(archive)
            fail("Expected listing without a password to fail")
        } catch (_: ArchivePasswordRequiredException) {
            // expected
        }
        try {
            manager.listing(archive, "wrong")
            fail("Expected listing with a wrong password to fail")
        } catch (_: IOException) {
            // expected
        }

        val listing = manager.listing(archive, "s3cret")
        assertEquals(setOf("secret.txt", "inner/data.bin"), listing.entries.map { it.path }.toSet())

        val preview = File(temp.root, "preview.txt")
        manager.extractEntry(archive, "secret.txt", preview, "s3cret")
        assertEquals("top secret", preview.readText())

        val destination = File(temp.root, "extracted")
        manager.extractAll(archive, destination, overwrite = true, password = "s3cret")
        assertEquals("top secret", File(destination, "secret.txt").readText())
        assertTrue(File(destination, "inner/data.bin").readBytes().contentEquals(byteArrayOf(1, 2, 3, 4)))

        val conflictDest = temp.newFolder("conflict")
        File(conflictDest, "secret.txt").writeText("existing")
        assertEquals(listOf("secret.txt"), manager.conflictingEntries(archive, conflictDest, "s3cret"))

        val unencrypted = File(temp.root, "plain.7z")
        manager.create(listOf(File(sourceDir, "secret.txt")), unencrypted, ArchiveFormat.SEVEN_Z)
        assertEquals(listOf("secret.txt"), manager.listing(unencrypted).entries.map { it.path })
    }

    @Test
    fun operationEnginePassesArchivePasswordThroughCompressAndExtract() {
        val manager = ArchiveManager()
        val engine = OperationEngine(TrashStore { temp.newFolder("trash") }, manager)
        val sourceDir = temp.newFolder("engine-source")
        val source = File(sourceDir, "payload.txt").apply { writeText("encoded payload") }
        val archive = File(temp.root, "engine.7z")
        val compressed = engine.execute(
            PendingOperation(
                id = 1,
                type = OperationType.COMPRESS,
                status = OperationStatus.PENDING,
                sources = listOf(source.absolutePath),
                destinationPath = archive.absolutePath,
                newName = null,
                archiveFormat = ArchiveFormat.SEVEN_Z.name,
                archivePassword = "pw123",
                conflictPolicy = null,
                message = null,
                resultPath = null,
                attempts = 0,
                createdAt = 0,
                updatedAt = 0,
            ),
        )
        assertTrue(compressed is EngineOutcome.Success)
        try {
            manager.listing(archive)
            fail("Expected engine-created 7z to be password protected")
        } catch (_: ArchivePasswordRequiredException) {
            // expected
        }
        val outDir = temp.newFolder("engine-out")
        val extracted = engine.execute(
            PendingOperation(
                id = 2,
                type = OperationType.EXTRACT,
                status = OperationStatus.PENDING,
                sources = listOf(archive.absolutePath),
                destinationPath = outDir.absolutePath,
                newName = null,
                archiveFormat = null,
                archivePassword = "pw123",
                conflictPolicy = null,
                message = null,
                resultPath = null,
                attempts = 0,
                createdAt = 0,
                updatedAt = 0,
            ),
        )
        assertTrue(extracted is EngineOutcome.Success)
        assertEquals("encoded payload", File(outDir, "payload.txt").readText())
    }
}
