package com.dmonlab.lattice.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FileTemplatesAndTrashTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun templatesHaveUniqueIdsAndResolveNames() {
        val templates = FileTemplates.all
        assertEquals(templates.size, templates.map { it.id }.toSet().size)
        assertEquals(templates.size, templates.map { it.defaultFileName }.toSet().size)
        templates.forEach { template ->
            assertEquals(template.id, FileTemplates.byId(template.id).id)
            assertTrue(template.extension.startsWith("."))
            assertTrue(template.defaultFileName.endsWith(template.extension))
        }
        assertEquals("blank", FileTemplates.byId("does-not-exist").id)
    }

    @Test
    fun resolveNameAddsTemplateExtensionOnlyWhenMissing() {
        val note = FileTemplates.byId("note")
        assertEquals("", FileTemplates.resolveName("  ", note))
        assertEquals("ideas.md", FileTemplates.resolveName("  ideas ", note))
        assertEquals("ideas.txt", FileTemplates.resolveName("ideas.txt", note))
        assertEquals("dir/ideas.md", FileTemplates.resolveName("dir/ideas", note))
        // A dot in a parent folder name must not count as an extension.
        assertEquals("dir.v2/ideas.md", FileTemplates.resolveName("dir.v2/ideas", note))
    }

    @Test
    fun trashedNamePreservesExtensionAndTimestamp() {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(1_700_000_000_000L))
        assertEquals("photo (deleted $stamp).jpg", TrashStore.trashedName("photo.jpg", false, 1_700_000_000_000L))
        assertEquals("README (deleted $stamp)", TrashStore.trashedName("README", false, 1_700_000_000_000L))
        assertEquals("Projects (deleted $stamp)", TrashStore.trashedName("Projects", true, 1_700_000_000_000L))
    }

    @Test
    fun moveToTrashMovesFilesAndDirectoriesAndAvoidsCollisions() {
        val workspace = temp.newFolder("workspace")
        val trashDir = File(workspace, ".lattice/trash")
        val store = TrashStore { trashDir }

        val file = File(workspace, "note.txt").apply { writeText("hi") }
        val trashed = store.moveToTrash(file)
        assertFalse(file.exists())
        assertTrue(trashed.isFile)
        assertEquals("hi", trashed.readText())
        assertTrue(trashed.name.startsWith("note (deleted "))
        assertTrue(trashed.name.endsWith(".txt"))

        val dir = File(workspace, "folder").apply { mkdirs() }
        File(dir, "child.txt").writeText("child")
        val trashedDir = store.moveToTrash(dir)
        assertFalse(dir.exists())
        assertTrue(trashedDir.isDirectory)
        assertEquals("child", File(trashedDir, "child.txt").readText())
        assertTrue(trashedDir.name.startsWith("folder (deleted "))
    }
}
