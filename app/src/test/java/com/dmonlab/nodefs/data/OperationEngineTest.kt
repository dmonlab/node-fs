package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.model.ConflictPolicy
import com.dmonlab.nodefs.data.model.OperationStatus
import com.dmonlab.nodefs.data.model.OperationType
import com.dmonlab.nodefs.data.model.PendingOperation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files

class OperationEngineTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val trashDir by lazy { File(temp.root, ".trash") }
    private val engine by lazy { OperationEngine(TrashStore { trashDir }) }

    @Test
    fun copyCopiesFileAndDirectory() {
        val src = temp.newFolder("src")
        val file = File(src, "a.txt").apply { writeText("alpha") }
        val dest = temp.newFolder("dest")

        val outcome = engine.execute(op(OperationType.COPY, file.path, destination = dest.path))
        assertTrue(outcome is EngineOutcome.Success)
        assertEquals("alpha", File(dest, "a.txt").readText())
        assertTrue(file.exists())

        val folder = File(src, "nested").apply { mkdirs() }
        File(folder, "inner.txt").writeText("inner")
        val dirOutcome = engine.execute(op(OperationType.COPY, folder.path, destination = dest.path))
        assertTrue(dirOutcome is EngineOutcome.Success)
        assertEquals("inner", File(dest, "nested/inner.txt").readText())
    }

    @Test
    fun duplicateCreatesUniqueCopyBesideSource() {
        val dir = temp.newFolder("dupes")
        val file = File(dir, "note.txt").apply { writeText("first") }
        val first = engine.execute(op(OperationType.DUPLICATE, file.path))
        assertTrue(first is EngineOutcome.Success)
        assertTrue(File(dir, "note (1).txt").isFile)
        assertEquals("first", File(dir, "note (1).txt").readText())
        val second = engine.execute(op(OperationType.DUPLICATE, file.path))
        assertTrue(second is EngineOutcome.Success)
        assertTrue(File(dir, "note (2).txt").isFile)

        val folder = File(dir, "Folder").apply { mkdirs() }
        File(folder, "inner.txt").writeText("inner")
        val folderCopy = engine.execute(op(OperationType.DUPLICATE, folder.path))
        assertTrue(folderCopy is EngineOutcome.Success)
        assertEquals("inner", File(dir, "Folder (1)/inner.txt").readText())
        assertEquals("first", file.readText())
    }

    @Test
    fun copyConflictPausesThenPoliciesApply() {
        val src = temp.newFolder("src")
        val file = File(src, "report.txt").apply { writeText("new") }
        val dest = temp.newFolder("dest")
        File(dest, "report.txt").writeText("existing")

        val paused = engine.execute(op(OperationType.COPY, file.path, destination = dest.path))
        assertTrue(paused is EngineOutcome.Conflict)
        assertTrue((paused as EngineOutcome.Conflict).detail.contains("report.txt"))
        assertEquals("existing", File(dest, "report.txt").readText())

        val skipped = engine.execute(op(OperationType.COPY, file.path, destination = dest.path), ConflictPolicy.SKIP)
        assertTrue(skipped is EngineOutcome.Skipped)
        assertEquals("existing", File(dest, "report.txt").readText())

        val kept = engine.execute(op(OperationType.COPY, file.path, destination = dest.path), ConflictPolicy.KEEP_BOTH)
        assertTrue(kept is EngineOutcome.Success)
        assertEquals("existing", File(dest, "report.txt").readText())
        assertEquals("new", File(dest, "report (1).txt").readText())

        val overwritten = engine.execute(op(OperationType.COPY, file.path, destination = dest.path), ConflictPolicy.OVERWRITE)
        assertTrue(overwritten is EngineOutcome.Success)
        assertEquals("new", File(dest, "report.txt").readText())
    }

    @Test
    fun moveAndCutRelocateSource() {
        val src = temp.newFolder("src")
        val file = File(src, "move.txt").apply { writeText("payload") }
        val dest = temp.newFolder("dest")

        val moved = engine.execute(op(OperationType.MOVE, file.path, destination = dest.path))
        assertTrue(moved is EngineOutcome.Success)
        assertFalse(file.exists())
        assertEquals("payload", File(dest, "move.txt").readText())

        val second = File(src, "cut.txt").apply { writeText("cut payload") }
        val cut = engine.execute(op(OperationType.CUT, second.path, destination = dest.path))
        assertTrue(cut is EngineOutcome.Success)
        assertFalse(second.exists())
        assertEquals("cut payload", File(dest, "cut.txt").readText())
    }

    @Test
    fun copyIntoOwnFolderAndFolderIntoItselfAreRejected() {
        val src = temp.newFolder("src")
        val file = File(src, "a.txt").apply { writeText("x") }

        try {
            engine.execute(op(OperationType.COPY, file.path, destination = src.path))
            fail("Copying an item into its own folder should fail")
        } catch (_: IOException) {
            // expected
        }

        val nested = File(src, "child").apply { mkdirs() }
        try {
            engine.execute(op(OperationType.COPY, src.path, destination = nested.path))
            fail("Copying a folder into itself should fail")
        } catch (_: IOException) {
            // expected
        }

        val missingDest = File(temp.root, "no-such-dir")
        try {
            engine.execute(op(OperationType.COPY, file.path, destination = missingDest.path))
            fail("Copy to a missing destination should fail")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun renameHandlesSuccessUnchangedConflictAndInvalidNames() {
        val dir = temp.newFolder("renames")
        val file = File(dir, "old.txt").apply { writeText("data") }
        File(dir, "taken.txt").writeText("other")

        val ok = engine.execute(op(OperationType.RENAME, file.path, newName = "new.txt"))
        assertTrue(ok is EngineOutcome.Success)
        assertEquals("data", File(dir, "new.txt").readText())
        assertFalse(file.exists())

        val unchanged = engine.execute(op(OperationType.RENAME, File(dir, "new.txt").path, newName = "new.txt"))
        assertTrue(unchanged is EngineOutcome.Skipped)

        val conflict = engine.execute(op(OperationType.RENAME, File(dir, "new.txt").path, newName = "taken.txt"))
        assertTrue(conflict is EngineOutcome.Conflict)
        assertEquals("data", File(dir, "new.txt").readText())
        assertEquals("other", File(dir, "taken.txt").readText())

        val kept = engine.execute(op(OperationType.RENAME, File(dir, "new.txt").path, newName = "taken.txt"), ConflictPolicy.KEEP_BOTH)
        assertTrue(kept is EngineOutcome.Success)
        assertEquals("data", File(dir, "taken (1).txt").readText())

        try {
            engine.execute(op(OperationType.RENAME, File(dir, "taken.txt").path, newName = "bad/name.txt"))
            fail("Invalid rename target should fail")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun deleteMovesToTrashAndReportsMetadata() {
        val dir = temp.newFolder("deletes")
        val folder = File(dir, "Folder").apply { mkdirs() }
        File(folder, "a.txt").writeText("12345")

        val outcome = engine.execute(op(OperationType.DELETE, folder.path))
        assertTrue(outcome is EngineOutcome.Success)
        val success = outcome as EngineOutcome.Success
        assertFalse(folder.exists())
        val trashed = success.trash
        assertTrue(trashed != null)
        assertEquals(folder.absolutePath, trashed!!.originalPath)
        assertEquals("Folder", trashed.name)
        assertTrue(trashed.isDirectory)
        assertEquals(5L, trashed.sizeBytes)
        assertTrue(trashed.trashFile.isDirectory)
        assertEquals("12345", File(trashed.trashFile, "a.txt").readText())
    }

    @Test
    fun compressCreatesArchiveAndRespectsConflictPolicies() {
        val src = temp.newFolder("compress-src")
        val file = File(src, "doc.txt").apply { writeText("compress me") }
        val outDir = temp.newFolder("compress-out")
        val archive = File(outDir, "pack.zip")

        val created = engine.execute(
            op(OperationType.COMPRESS, file.path, destination = archive.path, archiveFormat = "ZIP"),
        )
        assertTrue(created is EngineOutcome.Success)
        val listing = ArchiveManager().listing(archive)
        assertEquals(listOf("doc.txt"), listing.entries.map { it.path })

        val conflict = engine.execute(
            op(OperationType.COMPRESS, file.path, destination = archive.path, archiveFormat = "ZIP"),
        )
        assertTrue(conflict is EngineOutcome.Conflict)

        val kept = engine.execute(
            op(OperationType.COMPRESS, file.path, destination = archive.path, archiveFormat = "ZIP"),
            ConflictPolicy.KEEP_BOTH,
        )
        assertTrue(kept is EngineOutcome.Success)
        assertTrue(File(outDir, "pack (1).zip").isFile)

        val skipped = engine.execute(
            op(OperationType.COMPRESS, file.path, destination = archive.path, archiveFormat = "ZIP"),
            ConflictPolicy.SKIP,
        )
        assertTrue(skipped is EngineOutcome.Skipped)
    }

    @Test
    fun extractHandlesConflictsSkipKeepBothAndOverwrite() {
        val src = temp.newFolder("extract-src")
        File(src, "a.txt").writeText("archived")
        val archive = File(temp.root, "bundle.zip")
        ArchiveManager().create(listOf(File(src, "a.txt")), archive, ArchiveFormat.ZIP)

        val parent = temp.newFolder("extract-parent")
        val dest = File(parent, "out").apply { mkdirs() }
        File(dest, "a.txt").writeText("existing")

        val conflict = engine.execute(op(OperationType.EXTRACT, archive.path, destination = dest.path))
        assertTrue(conflict is EngineOutcome.Conflict)
        assertTrue((conflict as EngineOutcome.Conflict).detail.contains("a.txt"))
        assertEquals("existing", File(dest, "a.txt").readText())

        val skipped = engine.execute(op(OperationType.EXTRACT, archive.path, destination = dest.path), ConflictPolicy.SKIP)
        assertTrue(skipped is EngineOutcome.Skipped)
        assertEquals("existing", File(dest, "a.txt").readText())

        val kept = engine.execute(op(OperationType.EXTRACT, archive.path, destination = dest.path), ConflictPolicy.KEEP_BOTH)
        assertTrue(kept is EngineOutcome.Success)
        assertEquals("archived", File(parent, "out (1)/a.txt").readText())
        assertEquals("existing", File(dest, "a.txt").readText())

        val overwritten = engine.execute(op(OperationType.EXTRACT, archive.path, destination = dest.path), ConflictPolicy.OVERWRITE)
        assertTrue(overwritten is EngineOutcome.Success)
        assertEquals("archived", File(dest, "a.txt").readText())
    }

    @Test
    fun extractConflictWhenDestinationPathIsAFile() {
        val src = temp.newFolder("extract-file-src")
        File(src, "a.txt").writeText("archived")
        val archive = File(temp.root, "file-conflict.zip")
        ArchiveManager().create(listOf(File(src, "a.txt")), archive, ArchiveFormat.ZIP)

        val parent = temp.newFolder("extract-file-parent")
        val fileDest = File(parent, "target").apply { writeText("i am a file") }

        val conflict = engine.execute(op(OperationType.EXTRACT, archive.path, destination = fileDest.path))
        assertTrue(conflict is EngineOutcome.Conflict)

        val skipped = engine.execute(op(OperationType.EXTRACT, archive.path, destination = fileDest.path), ConflictPolicy.SKIP)
        assertTrue(skipped is EngineOutcome.Skipped)

        val kept = engine.execute(op(OperationType.EXTRACT, archive.path, destination = fileDest.path), ConflictPolicy.KEEP_BOTH)
        assertTrue(kept is EngineOutcome.Success)
        assertEquals("archived", File(parent, "target (1)/a.txt").readText())
        assertEquals("i am a file", fileDest.readText())
    }

    @Test
    fun transferRejectsDestinationContainingSourceForCopyMoveAndCut() {
        val root = temp.newFolder("contains-root")
        val outer = File(root, "b").apply { mkdirs() }
        val sibling = File(outer, "sibling.txt").apply { writeText("stay") }
        val innerDir = File(outer, "b").apply { mkdirs() }
        val nestedFile = File(innerDir, "nested.txt").apply { writeText("keep") }
        val deepDir = File(outer, "deep").apply { mkdirs() }
        val deepFile = File(deepDir, "b").apply { writeText("deep-keep") }

        val policies = listOf(null, ConflictPolicy.OVERWRITE, ConflictPolicy.KEEP_BOTH, ConflictPolicy.SKIP)
        for (type in listOf(OperationType.COPY, OperationType.MOVE, OperationType.CUT)) {
            for (policy in policies) {
                try {
                    engine.execute(op(type, innerDir.path, destination = root.path), policy)
                    fail("$type of ${innerDir.path} into ${root.path} with policy=$policy should fail")
                } catch (e: IOException) {
                    assertTrue(e.message.orEmpty().contains("contains", ignoreCase = true))
                }
                assertTrue(innerDir.isDirectory)
                assertEquals("keep", nestedFile.readText())
                assertEquals("stay", sibling.readText())
            }

            try {
                engine.execute(op(type, deepFile.path, destination = root.path), ConflictPolicy.OVERWRITE)
                fail("$type of nested file ${deepFile.path} into ${root.path} should fail")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("contains", ignoreCase = true))
            }
            assertEquals("deep-keep", deepFile.readText())
        }
    }

    @Test
    fun transferPreservesConflictBehaviorWhenSourceIsOutsideCandidate() {
        val root = temp.newFolder("outside-root")
        val existing = File(root, "b").apply { mkdirs() }
        File(existing, "old.txt").writeText("old")

        // Prefix-similar sibling folder "b2" must not be confused with "b".
        val siblingDir = File(root, "b2/b").apply { mkdirs() }
        File(siblingDir, "new.txt").writeText("new")

        val conflict = engine.execute(op(OperationType.COPY, siblingDir.path, destination = root.path))
        assertTrue(conflict is EngineOutcome.Conflict)
        assertEquals("old", File(existing, "old.txt").readText())

        val skipped = engine.execute(op(OperationType.COPY, siblingDir.path, destination = root.path), ConflictPolicy.SKIP)
        assertTrue(skipped is EngineOutcome.Skipped)
        assertEquals("old", File(existing, "old.txt").readText())

        val kept = engine.execute(op(OperationType.COPY, siblingDir.path, destination = root.path), ConflictPolicy.KEEP_BOTH)
        assertTrue(kept is EngineOutcome.Success)
        assertEquals("new", File(root, "b (1)/new.txt").readText())
        assertEquals("old", File(existing, "old.txt").readText())

        val overwritten = engine.execute(op(OperationType.COPY, siblingDir.path, destination = root.path), ConflictPolicy.OVERWRITE)
        assertTrue(overwritten is EngineOutcome.Success)
        assertEquals("new", File(existing, "new.txt").readText())
        assertFalse(File(existing, "old.txt").exists())
        assertEquals("new", File(siblingDir, "new.txt").readText())

        val externalFile = File(root, "other/b").apply {
            parentFile!!.mkdirs()
            writeText("external-file")
        }
        val moved = engine.execute(op(OperationType.MOVE, externalFile.path, destination = root.path), ConflictPolicy.OVERWRITE)
        assertTrue(moved is EngineOutcome.Success)
        assertTrue(File(root, "b").isFile)
        assertEquals("external-file", File(root, "b").readText())
        assertFalse(externalFile.exists())
    }

    @Test
    fun transferRejectsSymlinkSourceInsideCandidate() {
        val root = temp.newFolder("symlink-contains-root")
        val outer = File(root, "b").apply { mkdirs() }
        val outsideTarget = File(temp.newFolder("symlink-outside"), "target.txt").apply { writeText("target") }
        val linkInside = File(outer, "b")
        createSymlinkOrSkip(linkInside, outsideTarget)

        for (type in listOf(OperationType.COPY, OperationType.MOVE, OperationType.CUT)) {
            try {
                engine.execute(op(type, linkInside.path, destination = root.path), ConflictPolicy.OVERWRITE)
                fail("$type of symlink ${linkInside.path} into ${root.path} should fail")
            } catch (_: IOException) {
                // expected
            }
            assertTrue(Files.isSymbolicLink(linkInside.toPath()))
            assertEquals("target", outsideTarget.readText())
        }

        // Also verify a dangling symlink inside candidate is rejected without destroying candidate/source.
        val danglingRoot = temp.newFolder("dangling-contains-root")
        val danglingOuter = File(danglingRoot, "b").apply { mkdirs() }
        val danglingLink = File(danglingOuter, "b")
        createSymlinkOrSkip(danglingLink, File(danglingRoot, "nonexistent-target"))

        try {
            engine.execute(op(OperationType.MOVE, danglingLink.path, destination = danglingRoot.path), ConflictPolicy.OVERWRITE)
            fail("MOVE of dangling symlink inside candidate should fail")
        } catch (_: IOException) {
            // expected
        }
        assertTrue(Files.isSymbolicLink(danglingLink.toPath()))
    }

    @Test
    fun renameCaseOnlyWithoutCollisionSucceedsAcrossPolicies() {
        val dir = temp.newFolder("rename-case-only")
        val lower = File(dir, "a.txt").apply { writeText("payload") }

        val toUpper = engine.execute(op(OperationType.RENAME, lower.path, newName = "A.txt"))
        assertTrue(toUpper is EngineOutcome.Success)
        assertEquals(listOf("A.txt"), dir.list()?.toList())
        assertEquals("payload", File(dir, "A.txt").readText())

        val backToLower = engine.execute(
            op(OperationType.RENAME, File(dir, "A.txt").path, newName = "a.txt"),
            ConflictPolicy.OVERWRITE,
        )
        assertTrue(backToLower is EngineOutcome.Success)
        assertEquals(listOf("a.txt"), dir.list()?.toList())
        assertEquals("payload", File(dir, "a.txt").readText())

        val toUpperWithSkip = engine.execute(
            op(OperationType.RENAME, File(dir, "a.txt").path, newName = "A.txt"),
            ConflictPolicy.SKIP,
        )
        assertTrue(toUpperWithSkip is EngineOutcome.Success)
        assertEquals(listOf("A.txt"), dir.list()?.toList())
        assertEquals("payload", File(dir, "A.txt").readText())
    }

    @Test
    fun renameCaseDifferenceWithDistinctTargetTriggersConflictHandling() {
        val dir = temp.newFolder("rename-case-conflict")
        assumeTrue("Requires a case-sensitive filesystem", isCaseSensitiveVolume(dir))

        val lower = File(dir, "a.txt").apply { writeText("lower") }
        val upper = File(dir, "A.txt").apply { writeText("upper") }

        val conflict = engine.execute(op(OperationType.RENAME, lower.path, newName = "A.txt"))
        assertTrue(conflict is EngineOutcome.Conflict)
        assertEquals("lower", lower.readText())
        assertEquals("upper", upper.readText())

        val skipped = engine.execute(op(OperationType.RENAME, lower.path, newName = "A.txt"), ConflictPolicy.SKIP)
        assertTrue(skipped is EngineOutcome.Skipped)
        assertEquals("lower", lower.readText())
        assertEquals("upper", upper.readText())

        val kept = engine.execute(op(OperationType.RENAME, lower.path, newName = "A.txt"), ConflictPolicy.KEEP_BOTH)
        assertTrue(kept is EngineOutcome.Success)
        assertFalse(lower.exists())
        assertEquals("upper", upper.readText())
        assertEquals("lower", File(dir, "A (1).txt").readText())

        lower.writeText("replacement")
        val overwritten = engine.execute(op(OperationType.RENAME, lower.path, newName = "A.txt"), ConflictPolicy.OVERWRITE)
        assertTrue(overwritten is EngineOutcome.Success)
        assertFalse(lower.exists())
        assertEquals("replacement", upper.readText())
    }

    @Test
    fun renameCaseDifferenceWithHardLinkTriggersConflictHandling() {
        val dir = temp.newFolder("rename-case-hardlink")
        assumeTrue("Requires a case-sensitive filesystem", isCaseSensitiveVolume(dir))

        val lower = File(dir, "a.txt").apply { writeText("shared") }
        val upper = File(dir, "A.txt")
        try {
            Files.createLink(upper.toPath(), lower.toPath())
        } catch (_: UnsupportedOperationException) {
            assumeTrue("Filesystem does not support hard links", false)
        } catch (_: IOException) {
            assumeTrue("Filesystem does not support hard links", false)
        }

        val conflict = engine.execute(op(OperationType.RENAME, lower.path, newName = "A.txt"))
        assertTrue(conflict is EngineOutcome.Conflict)
        assertTrue(lower.exists())
        assertTrue(upper.exists())

        val overwritten = engine.execute(op(OperationType.RENAME, lower.path, newName = "A.txt"), ConflictPolicy.OVERWRITE)
        assertTrue(overwritten is EngineOutcome.Success)
        assertFalse(lower.exists())
        assertEquals("shared", upper.readText())
    }

    @Test
    fun renameCaseDifferenceWithSymlinksHandlesConflictsSafely() {
        val dir = temp.newFolder("rename-case-symlink")
        assumeTrue("Requires a case-sensitive filesystem", isCaseSensitiveVolume(dir))

        val sharedTarget = File(temp.newFolder("rename-symlink-target"), "target.txt").apply { writeText("shared") }
        val linkLower = File(dir, "a.txt")
        val linkUpper = File(dir, "A.txt")
        createSymlinkOrSkip(linkLower, sharedTarget)
        createSymlinkOrSkip(linkUpper, sharedTarget)

        // Two distinct symlinks pointing to the same target must still trigger conflict handling.
        val sameTargetConflict = engine.execute(op(OperationType.RENAME, linkLower.path, newName = "A.txt"))
        assertTrue(sameTargetConflict is EngineOutcome.Conflict)
        assertTrue(Files.isSymbolicLink(linkLower.toPath()))
        assertTrue(Files.isSymbolicLink(linkUpper.toPath()))

        val sameTargetOverwrite = engine.execute(op(OperationType.RENAME, linkLower.path, newName = "A.txt"), ConflictPolicy.OVERWRITE)
        assertTrue(sameTargetOverwrite is EngineOutcome.Success)
        assertFalse(FileOps.existsNoFollow(linkLower))
        assertTrue(Files.isSymbolicLink(linkUpper.toPath()))
        assertEquals("shared", sharedTarget.readText())

        // Symlink pointing directly at a distinct real file whose name differs only by case.
        val realUpper = File(dir, "B.txt").apply { writeText("real-upper") }
        val linkToUpper = File(dir, "b.txt")
        createSymlinkOrSkip(linkToUpper, realUpper)

        val linkToRealConflict = engine.execute(op(OperationType.RENAME, linkToUpper.path, newName = "B.txt"))
        assertTrue(linkToRealConflict is EngineOutcome.Conflict)
        assertTrue(Files.isSymbolicLink(linkToUpper.toPath()))
        assertFalse(Files.isSymbolicLink(realUpper.toPath()))
        assertEquals("real-upper", realUpper.readText())

        // Real file renamed to a case-differing symlink that points back to the real file.
        val realLower = File(dir, "c.txt").apply { writeText("real-lower") }
        val linkToLower = File(dir, "C.txt")
        createSymlinkOrSkip(linkToLower, realLower)

        val realToLinkConflict = engine.execute(op(OperationType.RENAME, realLower.path, newName = "C.txt"))
        assertTrue(realToLinkConflict is EngineOutcome.Conflict)
        assertEquals("real-lower", realLower.readText())
        assertTrue(Files.isSymbolicLink(linkToLower.toPath()))

        val realToLinkOverwrite = engine.execute(op(OperationType.RENAME, realLower.path, newName = "C.txt"), ConflictPolicy.OVERWRITE)
        assertTrue(realToLinkOverwrite is EngineOutcome.Success)
        assertFalse(FileOps.existsNoFollow(realLower))
        assertFalse(Files.isSymbolicLink(linkToLower.toPath()))
        assertEquals("real-lower", linkToLower.readText())

        // Two distinct dangling symlinks differing only by case.
        val missing = File(dir, "does-not-exist")
        val danglingLower = File(dir, "d.txt")
        val danglingUpper = File(dir, "D.txt")
        createSymlinkOrSkip(danglingLower, missing)
        createSymlinkOrSkip(danglingUpper, missing)

        val danglingConflict = engine.execute(op(OperationType.RENAME, danglingLower.path, newName = "D.txt"))
        assertTrue(danglingConflict is EngineOutcome.Conflict)
        assertTrue(Files.isSymbolicLink(danglingLower.toPath()))
        assertTrue(Files.isSymbolicLink(danglingUpper.toPath()))
    }

    @Test
    fun missingSourceFailsForSingleSourceOperations() {
        val missing = File(temp.root, "ghost.txt").path
        for (type in listOf(OperationType.COPY, OperationType.MOVE, OperationType.RENAME, OperationType.DELETE)) {
            try {
                engine.execute(op(type, missing, destination = temp.root.path, newName = "renamed.txt"))
                fail("Expected missing source to fail for $type")
            } catch (_: IOException) {
                // expected
            }
        }
    }

    @Test
    fun failedOverwritePreservesExistingDestination() {
        // Compress of an empty folder fails in ArchiveManager.create; existing destination must survive.
        val emptyFolder = temp.newFolder("empty-compress-src")
        val existingArchive = File(temp.root, "keep.zip").apply { writeText("precious archive") }
        try {
            engine.execute(
                op(OperationType.COMPRESS, emptyFolder.path, destination = existingArchive.path, archiveFormat = "ZIP"),
                ConflictPolicy.OVERWRITE,
            )
            fail("Expected empty folder compress to fail")
        } catch (_: IOException) {
            // expected
        }
        assertEquals("precious archive", existingArchive.readText())

        // Extract of an archive that fails mid-extraction over an existing file must leave the existing file intact.
        val badArchive = File(temp.root, "bad-extract.zip")
        org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream(badArchive).use { out ->
            out.putArchiveEntry(org.apache.commons.compress.archivers.zip.ZipArchiveEntry("../escape.txt"))
            out.write("evil".toByteArray())
            out.closeArchiveEntry()
        }
        val preserved = File(temp.root, "preserved-target").apply { writeText("do not lose me") }
        try {
            engine.execute(
                op(OperationType.EXTRACT, badArchive.path, destination = preserved.path),
                ConflictPolicy.OVERWRITE,
            )
            fail("Expected traversal archive extract to fail")
        } catch (_: IOException) {
            // expected
        }
        assertTrue(preserved.isFile)
        assertEquals("do not lose me", preserved.readText())
    }

    private fun isCaseSensitiveVolume(dir: File): Boolean {
        val probeLower = File(dir, ".case-probe")
        val probeUpper = File(dir, ".CASE-PROBE")
        probeLower.writeText("probe")
        return try {
            !probeUpper.exists()
        } finally {
            probeLower.delete()
        }
    }

    private fun createSymlinkOrSkip(link: File, target: File) {
        try {
            Files.createSymbolicLink(link.toPath(), target.toPath())
        } catch (_: UnsupportedOperationException) {
            assumeTrue("Filesystem does not support symlinks", false)
        } catch (_: IOException) {
            assumeTrue("Filesystem does not support symlinks", false)
        }
    }

    private fun op(
        type: OperationType,
        source: String,
        destination: String? = null,
        newName: String? = null,
        archiveFormat: String? = null,
    ) = PendingOperation(
        id = 1L,
        type = type,
        status = OperationStatus.PENDING,
        sources = listOf(source),
        destinationPath = destination,
        newName = newName,
        archiveFormat = archiveFormat,
        conflictPolicy = null,
        message = null,
        resultPath = null,
        attempts = 0,
        createdAt = 0L,
        updatedAt = 0L,
    )
}
