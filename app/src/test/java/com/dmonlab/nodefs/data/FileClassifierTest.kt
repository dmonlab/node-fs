package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.FileFilter
import com.dmonlab.nodefs.data.model.FileKind
import com.dmonlab.nodefs.data.model.QuickCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileClassifierTest {
    @Test
    fun extensionAndStemHandling() {
        assertEquals("pdf", FileClassifier.extensionOf("Report.PDF"))
        assertEquals("gz", FileClassifier.extensionOf("a/b/archive.tar.gz"))
        assertEquals("", FileClassifier.extensionOf(".env"))
        assertEquals("", FileClassifier.extensionOf("README"))
        assertEquals("", FileClassifier.extensionOf("trailing."))
        assertEquals("archive.tar", FileClassifier.stemOf("archive.tar.gz"))
        assertEquals(".env", FileClassifier.stemOf(".env"))
        assertEquals("noext", FileClassifier.stemOf("noext"))
    }

    @Test
    fun kindForKnownExtensions() {
        assertEquals(FileKind.FOLDER, FileClassifier.kindFor("Pictures", isDirectory = true))
        assertEquals(FileKind.IMAGE, FileClassifier.kindFor("photo.JPG"))
        assertEquals(FileKind.IMAGE, FileClassifier.kindFor("icon.svg"))
        assertEquals(FileKind.IMAGE, FileClassifier.kindFor("photo.tga"))
        assertEquals(FileKind.IMAGE, FileClassifier.kindFor("icon.ico"))
        assertEquals(FileKind.IMAGE, FileClassifier.kindFor("scan.TIFF"))
        assertEquals(FileKind.IMAGE, FileClassifier.kindFor("camera.CR2"))
        assertEquals(FileKind.DOCUMENT, FileClassifier.kindFor("book.epub"))
        assertEquals(FileKind.DOCUMENT, FileClassifier.kindFor("Inter.ttf"))
        assertEquals(FileKind.DOCUMENT, FileClassifier.kindFor("Web.woff2"))
        assertEquals(FileKind.VIDEO, FileClassifier.kindFor("clip.mp4"))
        assertEquals(FileKind.AUDIO, FileClassifier.kindFor("song.flac"))
        assertEquals(FileKind.PDF, FileClassifier.kindFor("doc.pdf"))
        assertEquals(FileKind.DOCUMENT, FileClassifier.kindFor("sheet.xlsx"))
        assertEquals(FileKind.TEXT, FileClassifier.kindFor("Main.kt"))
        assertEquals(FileKind.TEXT, FileClassifier.kindFor("notes.md"))
        assertEquals(FileKind.TEXT, FileClassifier.kindFor("Makefile"))
        assertEquals(FileKind.TEXT, FileClassifier.kindFor("dir/LICENSE"))
        assertEquals(FileKind.ARCHIVE, FileClassifier.kindFor("bundle.tar.gz"))
        assertEquals(FileKind.ARCHIVE, FileClassifier.kindFor("data.7z"))
        assertEquals(FileKind.APK, FileClassifier.kindFor("app.apk"))
        assertEquals(FileKind.OTHER, FileClassifier.kindFor("blob.bin"))
        assertEquals(FileKind.TEXT, FileClassifier.kindFor("README"))
    }

    @Test
    fun mimeTypeOverridesAndFallbacks() {
        assertEquals("image/png", FileClassifier.mimeTypeFor("a.PNG"))
        assertEquals("application/pdf", FileClassifier.mimeTypeFor("doc.pdf"))
        assertEquals("text/x-kotlin", FileClassifier.mimeTypeFor("Main.kt"))
        assertEquals("application/vnd.android.package-archive", FileClassifier.mimeTypeFor("app.apk"))
        assertEquals("image/x-tga", FileClassifier.mimeTypeFor("photo.tga"))
        assertEquals("image/tiff", FileClassifier.mimeTypeFor("scan.tif"))
        assertEquals("image/x-icon", FileClassifier.mimeTypeFor("icon.ico"))
        assertEquals("font/ttf", FileClassifier.mimeTypeFor("Inter.ttf"))
        assertEquals("application/octet-stream", FileClassifier.mimeTypeFor("unknown.zzzzz"))
    }

    @Test
    fun formatLabels() {
        assertEquals("PNG image", FileClassifier.formatLabel("photo.png"))
        assertEquals("PDF document", FileClassifier.formatLabel("doc.pdf"))
        assertEquals("ZIP archive", FileClassifier.formatLabel("bundle.zip"))
        assertEquals("7z archive", FileClassifier.formatLabel("bundle.7z"))
        assertEquals("TAR.GZ archive", FileClassifier.formatLabel("bundle.tgz"))
        assertEquals("Folder · 12 items", FileClassifier.formatLabel("Album (12 items)", FileKind.FOLDER))
        assertEquals("Folder", FileClassifier.formatLabel("Album", FileKind.FOLDER))
        assertEquals("Text file", FileClassifier.formatLabel("LICENSE", FileKind.TEXT))
        assertEquals("Targa image", FileClassifier.formatLabel("photo.tga"))
        assertEquals("TIFF image", FileClassifier.formatLabel("scan.tif"))
        assertEquals("TrueType font", FileClassifier.formatLabel("Inter.ttf"))
        assertEquals("EPUB ebook", FileClassifier.formatLabel("book.epub"))
        assertEquals("ZIP file", FileClassifier.formatLabel("thing.zip", FileKind.OTHER))
        assertEquals("File", FileClassifier.formatLabel("blob", FileKind.OTHER))
    }

    @Test
    fun textEditorAndNativePreviewSupport() {
        assertTrue(FileClassifier.supportsTextEditor("notes.md"))
        assertFalse(FileClassifier.supportsTextEditor("photo.png"))
        val image = FileEntry("/tmp/a.png", "a.png", isDirectory = false, size = 1, lastModified = 0)
        val archive = FileEntry("/tmp/a.zip", "a.zip", isDirectory = false, size = 1, lastModified = 0)
        val apk = FileEntry("/tmp/a.apk", "a.apk", isDirectory = false, size = 1, lastModified = 0)
        val folder = FileEntry("/tmp/dir", "dir", isDirectory = true, size = 0, lastModified = 0)
        val epub = FileEntry("/tmp/book.epub", "book.epub", isDirectory = false, size = 1, lastModified = 0)
        val font = FileEntry("/tmp/Inter.ttf", "Inter.ttf", isDirectory = false, size = 1, lastModified = 0)
        val woff = FileEntry("/tmp/Web.woff2", "Web.woff2", isDirectory = false, size = 1, lastModified = 0)
        assertTrue(FileClassifier.isEpub("book.epub"))
        assertTrue(FileClassifier.isFont("Inter.ttf"))
        assertTrue(FileClassifier.isHtmlDocument("page.HTML"))
        assertTrue(FileClassifier.supportsNativePreview(epub))
        assertTrue(FileClassifier.supportsNativePreview(font))
        assertFalse(FileClassifier.supportsNativePreview(woff))
        assertTrue(FileClassifier.supportsNativePreview(image))
        assertTrue(FileClassifier.supportsNativePreview(archive))
        assertFalse(FileClassifier.supportsNativePreview(apk))
        assertFalse(FileClassifier.supportsNativePreview(folder))
    }

    @Test
    fun quickCategories() {
        assertEquals(QuickCategory.IMAGES, FileClassifier.quickCategoryFor("x.png", FileKind.IMAGE))
        assertEquals(QuickCategory.DOCUMENTS, FileClassifier.quickCategoryFor("x.pdf", FileKind.PDF))
        assertEquals(QuickCategory.DOCUMENTS, FileClassifier.quickCategoryFor("x.docx", FileKind.DOCUMENT))
        assertEquals(QuickCategory.AUDIO, FileClassifier.quickCategoryFor("x.mp3", FileKind.AUDIO))
        assertEquals(QuickCategory.ARCHIVES, FileClassifier.quickCategoryFor("x.zip", FileKind.ARCHIVE))
        assertNull(FileClassifier.quickCategoryFor("x.apk", FileKind.APK))
        assertNull(FileClassifier.quickCategoryFor("x.txt", FileKind.TEXT))
        assertNull(FileClassifier.quickCategoryFor("dir", FileKind.FOLDER))
    }

    @Test
    fun filtersMatchEntries() {
        val folder = entry("dir", isDirectory = true)
        val pdf = entry("doc.pdf")
        val png = entry("pic.png")
        val video = entry("clip.mp4")
        val mp3 = entry("song.mp3")
        val docx = entry("sheet.docx")
        val zip = entry("bundle.zip")
        val txt = entry("notes.txt")
        val apk = entry("app.apk")
        val other = entry("blob.bin")

        val all = listOf(folder, pdf, png, video, mp3, docx, zip, txt, apk, other)
        assertTrue(all.all { FileClassifier.filterMatches(FileFilter.ALL, it, emptySet()) })
        assertEquals(listOf(folder), all.filter { FileClassifier.filterMatches(FileFilter.FOLDERS, it, emptySet()) })
        assertEquals(listOf(other), all.filter { FileClassifier.filterMatches(FileFilter.UNSORTED, it, emptySet()) })
        assertEquals(listOf(pdf), all.filter { FileClassifier.filterMatches(FileFilter.PDFS, it, emptySet()) })
        assertEquals(listOf(png), all.filter { FileClassifier.filterMatches(FileFilter.IMAGES, it, emptySet()) })
        assertEquals(listOf(video), all.filter { FileClassifier.filterMatches(FileFilter.VIDEOS, it, emptySet()) })
        assertEquals(listOf(mp3), all.filter { FileClassifier.filterMatches(FileFilter.AUDIO, it, emptySet()) })
        assertEquals(listOf(docx), all.filter { FileClassifier.filterMatches(FileFilter.DOCUMENTS, it, emptySet()) })
        assertEquals(listOf(zip), all.filter { FileClassifier.filterMatches(FileFilter.ARCHIVES, it, emptySet()) })
        assertEquals(listOf(txt), all.filter { FileClassifier.filterMatches(FileFilter.TEXT, it, emptySet()) })
        assertEquals(listOf(apk), all.filter { FileClassifier.filterMatches(FileFilter.APPS, it, emptySet()) })
        assertEquals(
            listOf(pdf, png),
            all.filter { FileClassifier.filterMatches(FileFilter.PINNED, it, setOf(pdf.key, png.key)) },
        )
        // Pinned folders are reachable through the Pinned chip too.
        assertTrue(FileClassifier.filterMatches(FileFilter.PINNED, folder, setOf(folder.key)))
    }

    @Test
    fun availableFiltersFollowContentsAndKeepUnsortedInFolders() {
        val folder = entry("dir", isDirectory = true)
        val png = entry("pic.png")
        val txt = entry("notes.txt")
        val entries = listOf(folder, png, txt)

        assertEquals(
            listOf(FileFilter.ALL, FileFilter.UNSORTED, FileFilter.IMAGES, FileFilter.TEXT, FileFilter.FOLDERS, FileFilter.PINNED),
            FileClassifier.availableFilters(entries, pinnedKeys = setOf(png.key), alwaysShowUnsorted = true),
        )
        // Without alwaysShowUnsorted, Unsorted only appears when a file is actually UNSORTED.
        val noUnsorted = FileClassifier.availableFilters(entries, pinnedKeys = emptySet(), alwaysShowUnsorted = false)
        assertFalse(noUnsorted.contains(FileFilter.UNSORTED))
        assertFalse(noUnsorted.contains(FileFilter.PINNED))

        val withOther = entries + entry("blob.bin")
        assertTrue(FileClassifier.availableFilters(withOther, emptySet(), alwaysShowUnsorted = false).contains(FileFilter.UNSORTED))
    }

    private fun entry(name: String, isDirectory: Boolean = false) = FileEntry(
        path = "/tmp/$name",
        name = name,
        isDirectory = isDirectory,
        size = 0,
        lastModified = 0,
    )
}
