package com.dmonlab.nodefs.data

import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipFile

data class EpubChapter(val title: String, val text: String)
data class EpubBook(val title: String, val author: String, val chapters: List<EpubChapter>)

/** Minimal EPUB reader: follows container.xml/OPF spine order when present, otherwise falls back to HTML files. */
object EpubParser {
    fun parse(file: File): EpubBook {
        ZipFile(file).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toList()
            val container = names.firstOrNull { it.equals("META-INF/container.xml", ignoreCase = true) }
            val opfPath = container?.let { path -> readText(zip, path)?.let { parseRootfile(it) } }
            val opf = opfPath?.let { readText(zip, it) }
            val opfDir = opfPath?.substringBeforeLast('/', "") ?: ""
            val title = opf?.let { parseMeta(it, "title") }?.ifBlank { null } ?: file.nameWithoutExtension
            val author = opf?.let { parseMeta(it, "creator") }.orEmpty()
            val manifest = opf?.let { parseManifest(it, opfDir) }.orEmpty()
            val spineIds = opf?.let { parseSpine(it) }.orEmpty()
            val chapterPaths = buildList {
                spineIds.forEach { id -> manifest[id]?.let { add(it) } }
                if (isEmpty()) {
                    manifest.values.forEach { add(it) }
                }
                if (isEmpty()) {
                    names.filter { it.lowercase(Locale.US).let { n -> n.endsWith(".xhtml") || n.endsWith(".html") || n.endsWith(".htm") } }
                        .sorted()
                        .forEach { add(it) }
                }
            }.distinct()
            val chapters = chapterPaths.mapNotNull { path ->
                val html = readText(zip, path) ?: return@mapNotNull null
                val chapterTitle = Regex("""(?is)<h[1-3][^>]*>(.*?)</h[1-3]>""").find(html)?.groupValues?.get(1)?.let(::stripHtml)?.takeIf { it.isNotBlank() }
                val rawText = extractText(html)
                // The heading is already shown as the chapter title; don't repeat it as body text.
                val deduped = if (chapterTitle != null) {
                    val lines = rawText.split('\n')
                    if (lines.firstOrNull()?.trim().equals(chapterTitle.trim(), ignoreCase = true)) {
                        lines.drop(1).joinToString("\n")
                    } else {
                        rawText
                    }
                } else {
                    rawText
                }
                val text = deduped.trim().ifBlank { rawText }
                if (text.isBlank()) null else EpubChapter(chapterTitle ?: path.substringAfterLast('/'), text)
            }
            if (chapters.isEmpty()) throw IOException("This EPUB doesn't contain readable chapters.")
            return EpubBook(title, author, chapters)
        }
    }

    private fun readText(zip: ZipFile, path: String): String? {
        val entry = zip.getEntry(path) ?: zip.getEntry(path.trimStart('/')) ?: return null
        return zip.getInputStream(entry).use { input ->
            val bytes = input.readBytes()
            if (bytes.size > MAX_CHAPTER_BYTES) bytes.take(MAX_CHAPTER_BYTES).toByteArray() else bytes
        }.toString(Charsets.UTF_8)
    }

    private fun parseRootfile(containerXml: String): String? =
        Regex("""full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(containerXml)?.groupValues?.get(1)

    private fun parseMeta(opf: String, tag: String): String? =
        Regex("""(?is)<dc:$tag[^>]*>(.*?)</dc:$tag>""").find(opf)?.groupValues?.get(1)?.let(::stripHtml)?.trim()

    private fun parseManifest(opf: String, baseDir: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        Regex("""(?is)<item\b([^>]+)>""").findAll(opf).forEach { match ->
            val attrs = match.groupValues[1]
            val id = attr(attrs, "id") ?: return@forEach
            val href = attr(attrs, "href")?.substringBefore('#') ?: return@forEach
            result[id] = resolvePath(baseDir, href)
        }
        return result
    }

    private fun parseSpine(opf: String): List<String> {
        val result = mutableListOf<String>()
        Regex("""(?is)<itemref\b([^>]+)>""").findAll(opf).forEach { match ->
            attr(match.groupValues[1], "idref")?.let(result::add)
        }
        return result
    }

    private fun attr(attrs: String, name: String): String? =
        Regex("""(?i)\b$name\s*=\s*["']([^"']*)["']""").find(attrs)?.groupValues?.get(1)

    private fun resolvePath(baseDir: String, href: String): String {
        val decoded = runCatching { java.net.URLDecoder.decode(href, "UTF-8") }.getOrDefault(href)
        val parts = ArrayDeque<String>()
        (baseDir.split('/').filter { it.isNotBlank() } + decoded.split('/')).forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(part)
            }
        }
        return parts.joinToString("/")
    }

    private fun extractText(html: String): String {
        val withoutHead = html.replace(Regex("""(?is)<(head|style|script)[^>]*>.*?</\1>"""), " ")
        val withBreaks = withoutHead
            .replace(Regex("""(?i)<br\s*/?>"""), "\n")
            .replace(Regex("""(?i)</(p|div|li|h[1-6]|tr|section|article)>"""), "\n")
            .replace(Regex("""(?i)<li[^>]*>"""), "• ")
        val stripped = stripHtml(withBreaks)
        return stripped.lines().map { it.replace(Regex("""\s+"""), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun stripHtml(value: String): String =
        value.replace(Regex("""(?is)<[^>]+>"""), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("""&#(\d+);""")) { match -> match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value }
            .replace(Regex("""&#x([0-9a-fA-F]+);""")) { match -> match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value }

    private const val MAX_CHAPTER_BYTES = 512 * 1024
}
