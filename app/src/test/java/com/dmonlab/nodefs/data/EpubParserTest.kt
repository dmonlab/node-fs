package com.dmonlab.nodefs.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubParserTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun readsSpineOrderedChaptersAndMetadata() {
        val file = File(temp.root, "book.epub")
        writeEpub(
            file,
            mapOf(
                "META-INF/container.xml" to """<?xml version="1.0"?><container><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
                "OEBPS/content.opf" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <package xmlns:dc="http://purl.org/dc/elements/1.1/">
                      <metadata><dc:title>Node Book</dc:title><dc:creator>Ada Lovelace</dc:creator></metadata>
                      <manifest>
                        <item id="ch2" href="text/two.xhtml" media-type="application/xhtml+xml"/>
                        <item id="ch1" href="text/one.xhtml" media-type="application/xhtml+xml"/>
                        <item id="cover" href="cover.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine><itemref idref="ch1"/><itemref idref="ch2"/></spine>
                    </package>
                """.trimIndent(),
                "OEBPS/text/one.xhtml" to """
                    <html><head><title>Ignored title</title><style>.x{color:red}</style></head>
                    <body><h1>First &amp; Best</h1><p>Hello&nbsp;world &#65;.</p>
                    <script>alert('hidden')</script><ul><li>One</li><li>Two</li></ul></body></html>
                """.trimIndent(),
                "OEBPS/text/two.xhtml" to "<html><body><h2>Second</h2><p>More <b>text</b></p></body></html>",
                "OEBPS/cover.xhtml" to "<html><body><p>Cover</p></body></html>",
            ),
        )
        val book = EpubParser.parse(file)
        assertEquals("Node Book", book.title)
        assertEquals("Ada Lovelace", book.author)
        assertEquals(2, book.chapters.size)
        assertEquals("First & Best", book.chapters[0].title)
        assertEquals("Second", book.chapters[1].title)
        assertFalse(book.chapters[0].text.lineSequence().first().trim() == "First & Best")
        assertTrue(book.chapters[0].text.contains("Hello world A."))
        assertTrue(book.chapters[0].text.contains("• One"))
        assertTrue(book.chapters[0].text.contains("• Two"))
        assertFalse(book.chapters[0].text.contains("Ignored title"))
        assertFalse(book.chapters[0].text.contains("alert"))
        assertTrue(book.chapters[1].text.contains("More text"))
    }

    @Test
    fun fallsBackToSortedHtmlFilesWithoutContainer() {
        val file = File(temp.root, "fallback.epub")
        writeEpub(
            file,
            mapOf(
                "b.html" to "<h1>B</h1><p>Second file</p>",
                "a.xhtml" to "<h1>A</h1><p>First file</p>",
                "notes.txt" to "ignored",
            ),
        )
        val book = EpubParser.parse(file)
        assertEquals("fallback", book.title)
        assertEquals("", book.author)
        assertEquals(listOf("A", "B"), book.chapters.map { it.title })
    }

    @Test
    fun failsWhenNoReadableChaptersExist() {
        val file = File(temp.root, "empty.epub")
        writeEpub(file, mapOf("readme.txt" to "nothing here"))
        try {
            EpubParser.parse(file)
            fail("Expected an IOException for an empty EPUB")
        } catch (_: IOException) {
            // expected
        }
    }

    @Test
    fun boundsOversizedChapterWithoutOom() {
        val file = File(temp.root, "big.epub")
        val bigParagraph = "A".repeat(700_000)
        writeEpub(file, mapOf("chapter1.xhtml" to "<html><body><h1>Big</h1><p>$bigParagraph</p></body></html>"))
        val book = EpubParser.parse(file)
        assertEquals(1, book.chapters.size)
        assertTrue(book.chapters[0].text.length <= 512 * 1024)
    }

    private fun writeEpub(file: File, entries: Map<String, String>) {
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }
}
