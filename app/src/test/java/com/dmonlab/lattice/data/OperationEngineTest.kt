package com.dmonlab.lattice.data

import com.dmonlab.lattice.data.model.ConflictPolicy
import com.dmonlab.lattice.data.model.OperationStatus
import com.dmonlab.lattice.data.model.OperationType
import com.dmonlab.lattice.data.model.PendingOperation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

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
