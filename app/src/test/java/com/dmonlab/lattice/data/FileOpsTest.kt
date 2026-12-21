package com.dmonlab.lattice.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class FileOpsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun isInsideRespectsPathBoundaries() {
        val parent = temp.newFolder("parent")
        val child = File(parent, "a/b.txt")
        val siblingPrefix = temp.newFolder("parent2")
        assertTrue(FileOps.isInside(parent, parent))
        assertTrue(FileOps.isInside(child, parent))
        assertFalse(FileOps.isInside(siblingPrefix, parent))
        assertFalse(FileOps.isInside(parent, child))
        assertFalse(FileOps.isStrictlyInside(parent, parent))
        assertTrue(FileOps.isStrictlyInside(child, parent))
    }

    @Test
    fun copyPathCopiesNestedDirectoriesAndFiles() {
        val source = temp.newFolder("src")
        val nested = File(source, "nested/deep")
        nested.mkdirs()
        File(source, "a.txt").writeText("alpha")
        File(nested, "b.txt").writeText("beta")

        val target = File(temp.root, "copied")
        FileOps.copyPath(source, target)

        assertTrue(File(target, "a.txt").isFile)
        assertEquals("alpha", File(target, "a.txt").readText())
        assertEquals("beta", File(target, "nested/deep/b.txt").readText())
        // Source remains intact.
        assertTrue(File(source, "a.txt").isFile)
    }

    @Test
    fun movePathMovesRecursivelyAndRemovesSource() {
        val source = temp.newFolder("moveSrc")
        val nested = File(source, "sub")
        nested.mkdirs()
        File(nested, "f.txt").writeText("payload")

        val target = File(temp.newFolder("dest"), "moved")
        FileOps.movePath(source, target)

        assertFalse(source.exists())
        assertEquals("payload", File(target, "sub/f.txt").readText())
    }

    @Test
    fun movePathOverwritesExistingFile() {
        val source = File(temp.root, "one.txt").apply { writeText("new") }
        val target = File(temp.root, "two.txt").apply { writeText("old") }
        FileOps.movePath(source, target)
        assertEquals("new", target.readText())
        assertFalse(source.exists())
    }

    @Test
    fun deletePathRecursivelyRemovesMissingSafely() {
        val dir = temp.newFolder("trashme")
        File(dir, "x/y.txt").apply { parentFile?.mkdirs(); writeText("x") }
        FileOps.deletePathRecursively(dir)
        assertFalse(dir.exists())
        // Idempotent on a missing path.
        FileOps.deletePathRecursively(dir)
    }

    @Test
    fun uniqueDestinationAddsNumericSuffixBeforeExtension() {
        val dir = temp.newFolder("uniq")
        val first = File(dir, "photo.jpg").apply { writeText("1") }
        assertEquals("photo (1).jpg", FileOps.uniqueDestination(dir, "photo.jpg", false).name)
        File(dir, "photo (1).jpg").writeText("2")
        val next = FileOps.uniqueDestination(dir, "photo.jpg", false)
        assertEquals("photo (2).jpg", next.name)
        assertTrue(first.exists())

        val folderTarget = FileOps.uniqueDestination(dir, "photo.jpg", isDirectory = true)
        assertEquals("photo.jpg (1)", folderTarget.name)
    }

    @Test
    fun sanitizeFileNameStripsPathsAndDangerousNames() {
        assertEquals("file.txt", FileOps.sanitizeFileName("dir/sub/file.txt", false))
        assertEquals("file.txt", FileOps.sanitizeFileName("dir\\sub\\file.txt", false))
        assertEquals("file", FileOps.sanitizeFileName("", false))
        assertEquals("file", FileOps.sanitizeFileName("..", false))
        assertEquals("file", FileOps.sanitizeFileName(".", true))
        assertEquals("file.env", FileOps.sanitizeFileName(".env", false))
        assertEquals(".env", FileOps.sanitizeFileName(".env", true))
        assertEquals("ab", FileOps.sanitizeFileName("a\u0000b", false))
        val longName = FileOps.sanitizeFileName("a".repeat(200) + ".txt", false)
        assertTrue(longName.length <= 180)
        assertTrue(longName.endsWith(".txt"))
    }

    @Test
    fun validateNewNameRejectsUnsafeInput() {
        FileOps.validateNewName("good.txt")
        for (bad in listOf("", "   ", ".", "..", "a/b", "a\\b", "a\u0000b")) {
            try {
                FileOps.validateNewName(bad)
                fail("Expected rejection for '$bad'")
            } catch (_: IOException) {
                // expected
            }
        }
    }

    @Test
    fun measureSizeSumsNestedFiles() {
        val dir = temp.newFolder("measure")
        File(dir, "a.bin").writeBytes(ByteArray(100))
        val sub = File(dir, "sub").apply { mkdirs() }
        File(sub, "b.bin").writeBytes(ByteArray(23))
        assertEquals(123L, FileOps.measureSize(dir))
        assertEquals(100L, FileOps.measureSize(File(dir, "a.bin")))
        assertEquals(0L, FileOps.measureSize(File(dir, "missing")))
    }

    @Test
    fun lowerExtensionNormalizes() {
        assertEquals("pdf", FileOps.lowerExtension("Doc.PDF"))
        assertEquals("", FileOps.lowerExtension(".env"))
        assertEquals("", FileOps.lowerExtension("noext"))
        assertEquals("", FileOps.lowerExtension("trailing."))
    }
}
