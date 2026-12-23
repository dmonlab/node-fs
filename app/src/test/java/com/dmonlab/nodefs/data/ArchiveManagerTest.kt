package com.dmonlab.nodefs.data

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ArchiveManagerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val manager = ArchiveManager()

    @Test
    fun archiveFormatHelpers() {
        assertEquals(ArchiveFormat.ZIP, ArchiveFormat.detect("a.ZIP"))
        assertEquals(ArchiveFormat.SEVEN_Z, ArchiveFormat.detect("a.7z"))
        assertEquals(ArchiveFormat.TAR_GZ, ArchiveFormat.detect("a.tar.gz"))
        assertEquals(ArchiveFormat.TAR_GZ, ArchiveFormat.detect("a.tgz"))
        assertEquals(ArchiveFormat.TAR, ArchiveFormat.detect("a.tar"))
        assertEquals(ArchiveFormat.TAR_BZ2, ArchiveFormat.detect("a.tar.bz2"))
        assertEquals(ArchiveFormat.TAR_BZ2, ArchiveFormat.detect("a.tbz2"))
        assertEquals(ArchiveFormat.TAR_XZ, ArchiveFormat.detect("a.tar.xz"))
        assertEquals(ArchiveFormat.TAR_XZ, ArchiveFormat.detect("a.txz"))
        assertEquals(ArchiveFormat.TAR_ZST, ArchiveFormat.detect("a.tar.zst"))
        assertEquals(ArchiveFormat.TAR_ZST, ArchiveFormat.detect("a.tzst"))
        assertEquals(null, ArchiveFormat.detect("a.gz"))
        assertEquals("Archive", ArchiveFormat.defaultName(ArchiveFormat.SEVEN_Z).removeSuffix(".7z"))
        assertEquals("Photos.tar.gz", ArchiveFormat.withFormatExtension("Photos.zip", ArchiveFormat.TAR_GZ))
        assertEquals("Photos.7z", ArchiveFormat.withFormatExtension("Photos.tar.gz", ArchiveFormat.SEVEN_Z))
        assertEquals("Archive.zip", ArchiveFormat.withFormatExtension("   ", ArchiveFormat.ZIP))
        // Only known archive extensions are replaced; other extensions are preserved.
        assertEquals("New name.txt.tar", ArchiveFormat.withFormatExtension("New name.txt", ArchiveFormat.TAR))
        assertEquals(ArchiveFormat.ZIP, ArchiveFormat.fromName("ZIP"))
        assertEquals(null, ArchiveFormat.fromName("RAR"))
    }

    @Test
    fun roundTripEachFormatPreservesContent() {
        val sourceDir = temp.newFolder("source")
        val folder = File(sourceDir, "Folder").apply { mkdirs() }
        File(folder, "hello.txt").writeText("hello nodefs")
        val bytes = ByteArray(2048) { (it % 251).toByte() }
        File(folder, "blob.bin").writeBytes(bytes)
        val single = File(sourceDir, "note.md").apply { writeText("# Title\n") }

        for (format in ArchiveFormat.entries) {
            val target = File(temp.root, "out-${format.name}${format.extension}")
            manager.create(listOf(folder, single), target, format)
            assertTrue("${format.name} archive should exist", target.isFile && target.length() > 0)

            val listing = manager.listing(target)
            val paths = listing.entries.map { it.path }.toSet()
            assertTrue("${format.name}: missing hello.txt in $paths", "Folder/hello.txt" in paths)
            assertTrue("${format.name}: missing blob.bin in $paths", "Folder/blob.bin" in paths)
            assertTrue("${format.name}: missing note.md in $paths", "note.md" in paths)

            val dest = File(temp.root, "extract-${format.name}")
            manager.extractAll(target, dest, overwrite = true)
            assertEquals("hello nodefs", File(dest, "Folder/hello.txt").readText())
            assertTrue(bytes.contentEquals(File(dest, "Folder/blob.bin").readBytes()))
            assertEquals("# Title\n", File(dest, "note.md").readText())
        }
    }

    @Test
    fun listingSortsAndSumsSizes() {
        val sourceDir = temp.newFolder("listing")
        File(sourceDir, "b.txt").writeText("12345")
        File(sourceDir, "a.txt").writeText("12")
        val target = File(temp.root, "list.zip")
        manager.create(listOf(File(sourceDir, "b.txt"), File(sourceDir, "a.txt")), target, ArchiveFormat.ZIP)

        val listing = manager.listing(target)
        assertEquals(listOf("a.txt", "b.txt"), listing.entries.map { it.path })
        assertEquals(7L, listing.totalSize)
        assertEquals(target.length(), listing.archiveSize)
    }

    @Test
    fun extractEntryWritesOnlyTheRequestedFile() {
        val sourceDir = temp.newFolder("single")
        File(sourceDir, "dir").mkdirs()
        File(sourceDir, "dir/one.txt").writeText("one")
        File(sourceDir, "dir/two.txt").writeText("two")
        val target = File(temp.root, "single.zip")
        manager.create(listOf(File(sourceDir, "dir")), target, ArchiveFormat.ZIP)

        val out = File(temp.root, "picked/one.txt")
        manager.extractEntry(target, "/dir/one.txt", out)
        assertEquals("one", out.readText())
        assertFalse(File(temp.root, "picked/two.txt").exists())

        try {
            manager.extractEntry(target, "dir/missing.txt", File(temp.root, "missing.txt"))
            fail("Expected missing entry to fail")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun createSkipsItsOwnOutputWhenInsideSourceFolder() {
        val folder = temp.newFolder("selfcontained")
        File(folder, "data.txt").writeText("data")
        val target = File(folder, "bundle.zip")
        manager.create(listOf(folder), target, ArchiveFormat.ZIP)
        val listing = manager.listing(target)
        assertTrue(listing.entries.any { it.path.endsWith("data.txt") })
        assertFalse(listing.entries.any { it.path.endsWith("bundle.zip") })
    }

    @Test
    fun extractRespectsOverwriteFlagAndReportsConflicts() {
        val folder = temp.newFolder("overwrite-src")
        File(folder, "same.txt").writeText("new content")
        val archive = File(temp.root, "conflict.zip")
        manager.create(listOf(File(folder, "same.txt")), archive, ArchiveFormat.ZIP)

        val dest = temp.newFolder("conflict-dest")
        File(dest, "same.txt").writeText("old content")
        assertEquals(listOf("same.txt"), manager.conflictingEntries(archive, dest))

        manager.extractAll(archive, dest, overwrite = false)
        assertEquals("old content", File(dest, "same.txt").readText())

        manager.extractAll(archive, dest, overwrite = true)
        assertEquals("new content", File(dest, "same.txt").readText())
    }

    @Test
    fun extractRejectsPathTraversalEntries() {
        val archive = File(temp.root, "slip.zip")
        ZipArchiveOutputStream(archive).use { out ->
            out.putArchiveEntry(ZipArchiveEntry("safe.txt"))
            out.write("safe".toByteArray())
            out.closeArchiveEntry()
            out.putArchiveEntry(ZipArchiveEntry("../escaped.txt"))
            out.write("evil".toByteArray())
            out.closeArchiveEntry()
        }
        val dest = File(temp.root, "slip-dest")
        try {
            manager.extractAll(archive, dest, overwrite = true)
            fail("Expected path traversal to be rejected")
        } catch (_: IOException) {
            // expected
        }
        assertFalse(File(temp.root, "escaped.txt").exists())
    }

    @Test
    fun createRejectsEmptyOrMissingSources() {
        try {
            manager.create(emptyList(), File(temp.root, "empty.zip"), ArchiveFormat.ZIP)
            fail("Expected empty selection failure")
        } catch (_: IOException) {
            // expected
        }
        try {
            manager.create(listOf(File(temp.root, "ghost.txt")), File(temp.root, "ghost.zip"), ArchiveFormat.ZIP)
            fail("Expected missing source failure")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun listingRejectsUnknownArchiveFormat() {
        val plain = File(temp.root, "notanarchive.bin").apply { writeText("nope") }
        try {
            manager.listing(plain)
            fail("Expected unsupported format failure")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun editsZipEntriesOnTheFly() {
        val sourceDir = temp.newFolder("zip-edit-src")
        File(sourceDir, "one.txt").writeText("one")
        File(sourceDir, "two.txt").writeText("two")
        val archive = File(temp.root, "edit.zip")
        manager.create(listOf(File(sourceDir, "one.txt"), File(sourceDir, "two.txt")), archive, ArchiveFormat.ZIP)

        val replacement = File(temp.root, "updated.txt").apply { writeText("updated") }
        manager.addOrReplaceZipEntry(archive, replacement, "one.txt")
        manager.renameZipEntry(archive, "two.txt", "nested/renamed.txt")
        val added = File(temp.root, "three.txt").apply { writeText("three") }
        manager.addOrReplaceZipEntry(archive, added, "nested/three.txt")

        val entries = manager.listing(archive).entries.map { it.path }.toSet()
        assertEquals(setOf("one.txt", "nested/renamed.txt", "nested/three.txt"), entries)
        val out = File(temp.root, "zip-edit-out")
        manager.extractAll(archive, out, overwrite = true)
        assertEquals("updated", File(out, "one.txt").readText())
        assertEquals("two", File(out, "nested/renamed.txt").readText())
        assertEquals("three", File(out, "nested/three.txt").readText())

        manager.deleteZipEntry(archive, "nested/renamed.txt")
        assertEquals(setOf("one.txt", "nested/three.txt"), manager.listing(archive).entries.map { it.path }.toSet())
    }

    @Test
    fun zipEditingRejectsUnsafeOrDuplicateTargets() {
        val src = File(temp.root, "unsafe-src.txt").apply { writeText("x") }
        val archive = File(temp.root, "unsafe.zip")
        manager.create(listOf(src), archive, ArchiveFormat.ZIP)
        try {
            manager.addOrReplaceZipEntry(archive, src, "../escape.txt")
            fail("Expected traversal entry name to fail")
        } catch (_: IOException) {
            // expected
        }
        try {
            manager.renameZipEntry(archive, "unsafe-src.txt", "")
            fail("Expected blank rename target to fail")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun safeRelativePathRejectsDrivePrefixesTraversalAndNul() {
        assertEquals(null, manager.safeRelativePath("C:/Windows/evil.txt"))
        assertEquals(null, manager.safeRelativePath("C:\\Windows\\evil.txt"))
        assertEquals(null, manager.safeRelativePath("c:relative.txt"))
        assertEquals(null, manager.safeRelativePath("sub/D:bad.txt"))
        assertEquals(null, manager.safeRelativePath("../escape.txt"))
        assertEquals(null, manager.safeRelativePath("a/b/../c.txt"))
        assertEquals(null, manager.safeRelativePath("bad\u0000name.txt"))
        assertEquals("folder/normal.txt", manager.safeRelativePath("/folder/normal.txt"))
    }

    @Test
    fun extractAllEnforcesEntryCountAndByteLimitsWithoutClobberingExisting() {
        val archive = File(temp.root, "limited.zip")
        ZipArchiveOutputStream(archive).use { out ->
            out.putArchiveEntry(ZipArchiveEntry("first.txt"))
            out.write("1234567890".toByteArray())
            out.closeArchiveEntry()
            out.putArchiveEntry(ZipArchiveEntry("second.txt"))
            out.write("1234567890".toByteArray())
            out.closeArchiveEntry()
        }

        val byteLimited = ArchiveManager(maxExtractEntries = 10, maxExtractBytes = 12L)
        val byteDest = temp.newFolder("byte-limit-dest")
        val existingSecond = File(byteDest, "second.txt").apply { writeText("keep") }
        try {
            byteLimited.extractAll(archive, byteDest, overwrite = true)
            fail("Expected byte limit to reject archive")
        } catch (_: IOException) {
            // expected
        }
        assertEquals("keep", existingSecond.readText())

        val countLimited = ArchiveManager(maxExtractEntries = 1, maxExtractBytes = 1024L)
        val countDest = temp.newFolder("count-limit-dest")
        try {
            countLimited.extractAll(archive, countDest, overwrite = true)
            fail("Expected entry count limit to reject archive")
        } catch (_: IOException) {
            // expected
        }

        val entryTarget = File(temp.root, "entry-keep.txt").apply { writeText("original") }
        val tinyByteLimited = ArchiveManager(maxExtractEntries = 10, maxExtractBytes = 5L)
        try {
            tinyByteLimited.extractEntry(archive, "first.txt", entryTarget)
            fail("Expected extractEntry byte limit to fail")
        } catch (_: IOException) {
            // expected
        }
        assertEquals("original", entryTarget.readText())
    }
}
