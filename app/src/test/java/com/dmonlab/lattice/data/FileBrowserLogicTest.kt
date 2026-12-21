package com.dmonlab.lattice.data

import com.dmonlab.lattice.data.model.FileEntry
import com.dmonlab.lattice.data.model.FileFilter
import com.dmonlab.lattice.data.model.FileKind
import com.dmonlab.lattice.data.model.SortDirection
import com.dmonlab.lattice.data.model.SortField
import com.dmonlab.lattice.data.model.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileBrowserLogicTest {
    @Test
    fun naturalCompareOrdersNumbersNumericallyAndIgnoresCase() {
        assertTrue(naturalCompare("file2.txt", "file10.txt") < 0)
        assertTrue(naturalCompare("file10.txt", "file2.txt") > 0)
        assertEquals(0, naturalCompare("File2", "file2"))
        assertTrue(naturalCompare("img001.png", "img2.png") < 0)
        assertEquals(0, naturalCompare("a1b", "A01B"))
        assertTrue(naturalCompare("alpha", "beta") < 0)
        assertTrue(naturalCompare("beta", "beta2") < 0)
    }

    @Test
    fun sortKeepsFoldersFirstInBothDirections() {
        val folderB = entry("bFolder", isDirectory = true, modified = 10, size = 0)
        val folderA = entry("aFolder", isDirectory = true, modified = 30, size = 0)
        val file2 = entry("file2.txt", modified = 20, size = 20)
        val file10 = entry("file10.txt", modified = 5, size = 10)
        val entries = listOf(file2, folderB, file10, folderA)

        val ascName = sortEntries(entries, SortOrder(SortField.NAME, SortDirection.ASCENDING))
        assertEquals(listOf("aFolder", "bFolder", "file2.txt", "file10.txt"), ascName.map { it.name })

        val descName = sortEntries(entries, SortOrder(SortField.NAME, SortDirection.DESCENDING))
        // Folders still lead; inside each group the field direction applies.
        assertEquals(listOf("bFolder", "aFolder", "file10.txt", "file2.txt"), descName.map { it.name })

        val descSize = sortEntries(entries, SortOrder(SortField.SIZE, SortDirection.DESCENDING))
        assertEquals(listOf("aFolder", "bFolder", "file2.txt", "file10.txt"), descSize.map { it.name })

        val ascModified = sortEntries(entries, SortOrder(SortField.MODIFIED, SortDirection.ASCENDING))
        assertEquals(listOf("bFolder", "aFolder", "file10.txt", "file2.txt"), ascModified.map { it.name })
    }

    @Test
    fun sortByTypeUsesKindOrder() {
        val txt = entry("a.txt")
        val png = entry("b.png")
        val folder = entry("zdir", isDirectory = true)
        val ordered = sortEntries(listOf(txt, png, folder), SortOrder(SortField.TYPE, SortDirection.ASCENDING))
        assertEquals(listOf("zdir", "b.png", "a.txt"), ordered.map { it.name })
        assertEquals(FileKind.IMAGE, ordered[1].kind)
    }

    @Test
    fun filterAndSortCompose() {
        val folder = entry("docs", isDirectory = true)
        val img2 = entry("img2.png")
        val img10 = entry("img10.png")
        val pdf = entry("report.pdf")
        val result = filterAndSortEntries(
            entries = listOf(pdf, img10, folder, img2),
            filter = FileFilter.IMAGES,
            order = SortOrder(SortField.NAME, SortDirection.ASCENDING),
            pinnedKeys = emptySet(),
        )
        assertEquals(listOf("img2.png", "img10.png"), result.map { it.name })
    }

    private fun entry(name: String, isDirectory: Boolean = false, modified: Long = 0, size: Long = 0) = FileEntry(
        path = "/tmp/$name",
        name = name,
        isDirectory = isDirectory,
        size = size,
        lastModified = modified,
    )
}
