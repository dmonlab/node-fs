package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.FileFilter
import com.dmonlab.nodefs.data.model.FileKind
import com.dmonlab.nodefs.data.model.QuickCategory
import java.net.URLConnection
import java.util.Locale

/**
 * Extension-based classification shared by local browsing, virtual collections, archives and remote
 * backends. Kept free of Android dependencies so it can be unit tested on the JVM.
 */
object FileClassifier {
    private val imageExt = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "svg",
        "tga", "ico", "cur", "tif", "tiff", "dng", "cr2", "nef", "arw", "orf", "rw2", "raf", "pef", "srw",
    )
    private val rawExt = setOf("cr2", "nef", "arw", "orf", "rw2", "raf", "pef", "srw")
    private val fontExt = setOf("ttf", "otf", "ttc", "woff", "woff2")
    private val fontPreviewExt = setOf("ttf", "otf", "ttc")
    private val videoExt = setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "ts", "mpg", "mpeg", "flv", "wmv")
    private val audioExt = setOf("mp3", "flac", "wav", "ogg", "oga", "m4a", "aac", "opus", "wma", "amr", "mid", "midi")
    private val documentExt = setOf("doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "ppt", "pptx", "odp", "epub") + fontExt
    private val textExt = setOf(
        "txt", "text", "md", "markdown", "rst", "log", "csv", "tsv", "json", "jsonl", "xml", "yaml", "yml",
        "toml", "ini", "cfg", "conf", "properties", "env", "kt", "kts", "java", "py", "js", "mjs", "cjs", "ts",
        "tsx", "jsx", "c", "h", "cpp", "cc", "cxx", "hpp", "cs", "go", "rs", "rb", "php", "sh", "bash", "zsh",
        "fish", "bat", "cmd", "ps1", "sql", "html", "htm", "xhtml", "css", "scss", "sass", "less", "vue", "svelte",
        "swift", "dart", "lua", "pl", "r", "tex", "gradle", "groovy", "cmake", "mk", "make", "dockerfile",
        "gitignore", "editorconfig", "srt", "vtt", "asc", "pem",
    )
    private val apkExt = setOf("apk", "apks", "xapk", "aab")
    private val specialTextNames = setOf("makefile", "dockerfile", "rakefile", "gemfile", "procfile", "license", "readme", "changelog")

    private val formatLabels = mapOf(
        "png" to "PNG image", "jpg" to "JPEG image", "jpeg" to "JPEG image", "gif" to "GIF image",
        "webp" to "WebP image", "bmp" to "Bitmap image", "heic" to "HEIC image", "heif" to "HEIF image",
        "avif" to "AVIF image", "svg" to "SVG vector image", "tga" to "Targa image",
        "ico" to "ICO icon", "cur" to "Windows cursor", "tif" to "TIFF image", "tiff" to "TIFF image",
        "dng" to "Digital Negative raw image", "cr2" to "Canon RAW image", "nef" to "Nikon RAW image",
        "arw" to "Sony RAW image", "orf" to "Olympus RAW image", "rw2" to "Panasonic RAW image",
        "raf" to "Fujifilm RAW image", "pef" to "Pentax RAW image", "srw" to "Samsung RAW image",
        "ttf" to "TrueType font", "otf" to "OpenType font", "ttc" to "TrueType font collection",
        "woff" to "Web Open Font Format", "woff2" to "Web Open Font Format 2",
        "mp4" to "MP4 video", "mkv" to "Matroska video", "webm" to "WebM video", "mov" to "QuickTime video",
        "avi" to "AVI video", "3gp" to "3GP video", "m4v" to "M4V video", "ts" to "Transport stream video",
        "mpg" to "MPEG video", "mpeg" to "MPEG video", "flv" to "Flash video", "wmv" to "Windows Media video",
        "mp3" to "MP3 audio", "flac" to "FLAC audio", "wav" to "WAV audio", "ogg" to "Ogg audio",
        "oga" to "Ogg audio", "m4a" to "M4A audio", "aac" to "AAC audio", "opus" to "Opus audio",
        "wma" to "Windows Media audio", "amr" to "AMR audio", "mid" to "MIDI audio", "midi" to "MIDI audio",
        "pdf" to "PDF document", "doc" to "Word document", "docx" to "Word document (OOXML)",
        "odt" to "OpenDocument text", "rtf" to "Rich Text document", "xls" to "Excel spreadsheet",
        "xlsx" to "Excel spreadsheet (OOXML)", "ods" to "OpenDocument spreadsheet", "ppt" to "PowerPoint presentation",
        "pptx" to "PowerPoint presentation (OOXML)", "odp" to "OpenDocument presentation", "epub" to "EPUB ebook",
        "csv" to "CSV spreadsheet", "tsv" to "TSV data",
        "txt" to "Plain text", "text" to "Plain text", "md" to "Markdown document", "markdown" to "Markdown document",
        "rst" to "reStructuredText document", "log" to "Log file", "json" to "JSON data", "jsonl" to "JSON Lines data",
        "xml" to "XML document", "yaml" to "YAML data", "yml" to "YAML data", "toml" to "TOML configuration",
        "ini" to "Configuration file", "cfg" to "Configuration file", "conf" to "Configuration file",
        "properties" to "Properties file", "env" to "Environment file", "kt" to "Kotlin source", "kts" to "Kotlin script",
        "java" to "Java source", "py" to "Python source", "js" to "JavaScript source", "mjs" to "JavaScript module",
        "cjs" to "JavaScript module", "ts" to "TypeScript source", "tsx" to "TypeScript React source",
        "jsx" to "JavaScript React source", "c" to "C source", "h" to "C/C++ header", "cpp" to "C++ source",
        "cc" to "C++ source", "cxx" to "C++ source", "hpp" to "C++ header", "cs" to "C# source", "go" to "Go source",
        "rs" to "Rust source", "rb" to "Ruby source", "php" to "PHP source", "sh" to "Shell script",
        "bash" to "Bash script", "zsh" to "Zsh script", "fish" to "Fish script", "bat" to "Batch script",
        "cmd" to "Command script", "ps1" to "PowerShell script", "sql" to "SQL script", "html" to "HTML document",
        "htm" to "HTML document", "xhtml" to "XHTML document", "css" to "Stylesheet", "scss" to "Sass stylesheet",
        "sass" to "Sass stylesheet", "less" to "Less stylesheet", "vue" to "Vue component", "svelte" to "Svelte component",
        "swift" to "Swift source", "dart" to "Dart source", "lua" to "Lua script", "pl" to "Perl script",
        "r" to "R script", "tex" to "LaTeX document", "gradle" to "Gradle build script", "groovy" to "Groovy source",
        "cmake" to "CMake script", "mk" to "Makefile fragment", "make" to "Makefile", "dockerfile" to "Dockerfile",
        "gitignore" to "Git ignore rules", "editorconfig" to "EditorConfig file", "srt" to "SubRip subtitles",
        "vtt" to "WebVTT subtitles", "apk" to "Android app package", "apks" to "Android app bundle set",
        "xapk" to "Android app package set", "aab" to "Android app bundle",
    )

    private val mimeOverrides = mapOf(
        "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif",
        "webp" to "image/webp", "bmp" to "image/bmp", "heic" to "image/heic", "heif" to "image/heif",
        "avif" to "image/avif", "svg" to "image/svg+xml", "tga" to "image/x-tga",
        "ico" to "image/x-icon", "cur" to "image/x-icon", "tif" to "image/tiff", "tiff" to "image/tiff",
        "dng" to "image/x-adobe-dng", "cr2" to "image/x-canon-cr2", "nef" to "image/x-nikon-nef",
        "arw" to "image/x-sony-arw", "orf" to "image/x-olympus-orf", "rw2" to "image/x-panasonic-rw2",
        "raf" to "image/x-fuji-raf", "pef" to "image/x-pentax-pef", "srw" to "image/x-samsung-srw",
        "ttf" to "font/ttf", "otf" to "font/otf", "ttc" to "font/collection",
        "woff" to "font/woff", "woff2" to "font/woff2",
        "mp4" to "video/mp4", "mkv" to "video/x-matroska", "webm" to "video/webm", "mov" to "video/quicktime",
        "avi" to "video/x-msvideo", "3gp" to "video/3gpp", "m4v" to "video/x-m4v",
        "mp3" to "audio/mpeg", "flac" to "audio/flac", "wav" to "audio/wav", "ogg" to "audio/ogg",
        "oga" to "audio/ogg", "m4a" to "audio/mp4", "aac" to "audio/aac", "opus" to "audio/opus",
        "wma" to "audio/x-ms-wma", "amr" to "audio/amr",
        "pdf" to "application/pdf", "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "odt" to "application/vnd.oasis.opendocument.text", "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "odp" to "application/vnd.oasis.opendocument.presentation", "epub" to "application/epub+zip",
        "rtf" to "application/rtf", "zip" to "application/zip", "tar" to "application/x-tar",
        "gz" to "application/gzip", "tgz" to "application/gzip", "7z" to "application/x-7z-compressed",
        "txt" to "text/plain", "text" to "text/plain", "md" to "text/markdown", "markdown" to "text/markdown",
        "csv" to "text/csv", "tsv" to "text/tab-separated-values", "log" to "text/plain",
        "json" to "application/json", "jsonl" to "application/x-ndjson", "xml" to "application/xml",
        "yaml" to "application/yaml", "yml" to "application/yaml", "toml" to "application/toml",
        "html" to "text/html", "htm" to "text/html", "css" to "text/css", "js" to "text/javascript",
        "mjs" to "text/javascript", "ts" to "text/typescript", "kt" to "text/x-kotlin", "kts" to "text/x-kotlin",
        "java" to "text/x-java-source", "py" to "text/x-python", "c" to "text/x-c", "h" to "text/x-c",
        "cpp" to "text/x-c++", "sh" to "application/x-sh", "sql" to "application/sql",
        "apk" to "application/vnd.android.package-archive",
    )

    fun extensionOf(name: String): String {
        val base = name.substringAfterLast('/')
        val dot = base.lastIndexOf('.')
        if (dot <= 0 || dot == base.lastIndex) return ""
        return base.substring(dot + 1).lowercase(Locale.US)
    }

    fun stemOf(name: String): String {
        val base = name.substringAfterLast('/')
        val dot = base.lastIndexOf('.')
        return if (dot <= 0) base else base.substring(0, dot)
    }

    fun kindFor(name: String, isDirectory: Boolean = false): FileKind {
        if (isDirectory) return FileKind.FOLDER
        val lower = name.lowercase(Locale.US)
        val ext = extensionOf(name)
        return when {
            ArchiveFormat.detect(name) != null -> FileKind.ARCHIVE
            ext in imageExt -> FileKind.IMAGE
            ext in videoExt -> FileKind.VIDEO
            ext in audioExt -> FileKind.AUDIO
            ext == "pdf" -> FileKind.PDF
            ext in documentExt -> FileKind.DOCUMENT
            ext in apkExt -> FileKind.APK
            ext in textExt -> FileKind.TEXT
            lower in specialTextNames || lower.substringAfterLast('/') in specialTextNames -> FileKind.TEXT
            else -> FileKind.OTHER
        }
    }

    fun mimeTypeFor(name: String): String {
        val ext = extensionOf(name)
        mimeOverrides[ext]?.let { return it }
        return runCatching { URLConnection.guessContentTypeFromName(name) }.getOrNull() ?: "application/octet-stream"
    }

    fun formatLabel(entry: FileEntry): String = formatLabel(entry.name, entry.kind)

    fun formatLabel(name: String, kind: FileKind = kindFor(name)): String {
        return when (kind) {
            FileKind.FOLDER -> {
                val count = Regex("""\((\d+) items?\)""").find(name)?.groupValues?.getOrNull(1)
                if (count != null) "Folder · $count items" else "Folder"
            }
            FileKind.ARCHIVE -> ArchiveFormat.detect(name)?.let { "${it.label} archive" } ?: "Archive"
            else -> {
                val ext = extensionOf(name)
                formatLabels[ext]
                    ?: when {
                        name.lowercase(Locale.US).substringAfterLast('/') in specialTextNames -> "Text file"
                        ext.isNotEmpty() -> "${ext.uppercase(Locale.US)} file"
                        else -> kind.label
                    }
            }
        }
    }

    fun supportsTextEditor(name: String): Boolean = kindFor(name) == FileKind.TEXT

    fun isEpub(name: String): Boolean = extensionOf(name) == "epub"

    fun isFont(name: String): Boolean = extensionOf(name) in fontExt

    fun supportsFontPreview(name: String): Boolean = extensionOf(name) in fontPreviewExt

    fun isHtmlDocument(name: String): Boolean = extensionOf(name) in setOf("html", "htm", "xhtml")

    fun isRawImage(name: String): Boolean = extensionOf(name) in rawExt

    fun supportsNativePreview(entry: FileEntry): Boolean {
        if (entry.isDirectory) return false
        return when (entry.kind) {
            FileKind.IMAGE, FileKind.VIDEO, FileKind.AUDIO, FileKind.PDF, FileKind.TEXT, FileKind.ARCHIVE -> true
            FileKind.DOCUMENT -> isEpub(entry.name) || supportsFontPreview(entry.name)
            else -> false
        }
    }

    fun quickCategoryFor(name: String, kind: FileKind): QuickCategory? = when (kind) {
        FileKind.IMAGE -> QuickCategory.IMAGES
        FileKind.PDF, FileKind.DOCUMENT -> QuickCategory.DOCUMENTS
        FileKind.AUDIO -> QuickCategory.AUDIO
        FileKind.ARCHIVE -> QuickCategory.ARCHIVES
        else -> null
    }

    fun filterMatches(filter: FileFilter, entry: FileEntry, pinnedKeys: Set<String>): Boolean = when (filter) {
        FileFilter.ALL -> true
        FileFilter.UNSORTED -> !entry.isDirectory && entry.kind == FileKind.OTHER
        FileFilter.PDFS -> !entry.isDirectory && entry.kind == FileKind.PDF
        FileFilter.IMAGES -> !entry.isDirectory && entry.kind == FileKind.IMAGE
        FileFilter.VIDEOS -> !entry.isDirectory && entry.kind == FileKind.VIDEO
        FileFilter.AUDIO -> !entry.isDirectory && entry.kind == FileKind.AUDIO
        FileFilter.DOCUMENTS -> !entry.isDirectory && entry.kind == FileKind.DOCUMENT
        FileFilter.ARCHIVES -> !entry.isDirectory && entry.kind == FileKind.ARCHIVE
        FileFilter.TEXT -> !entry.isDirectory && entry.kind == FileKind.TEXT
        FileFilter.APPS -> !entry.isDirectory && entry.kind == FileKind.APK
        FileFilter.FOLDERS -> entry.isDirectory
        FileFilter.PINNED -> entry.key in pinnedKeys
    }

    /**
     * Chips are derived from what the folder actually contains. "Unsorted" stays visible in real
     * folders so the state filter is always reachable, and drops out of collections where it is empty.
     */
    fun availableFilters(
        entries: List<FileEntry>,
        pinnedKeys: Set<String>,
        alwaysShowUnsorted: Boolean,
    ): List<FileFilter> {
        val present = entries.mapTo(mutableSetOf()) { entry ->
            when {
                entry.isDirectory -> FileFilter.FOLDERS
                entry.kind == FileKind.IMAGE -> FileFilter.IMAGES
                entry.kind == FileKind.VIDEO -> FileFilter.VIDEOS
                entry.kind == FileKind.AUDIO -> FileFilter.AUDIO
                entry.kind == FileKind.PDF -> FileFilter.PDFS
                entry.kind == FileKind.DOCUMENT -> FileFilter.DOCUMENTS
                entry.kind == FileKind.ARCHIVE -> FileFilter.ARCHIVES
                entry.kind == FileKind.TEXT -> FileFilter.TEXT
                entry.kind == FileKind.APK -> FileFilter.APPS
                else -> FileFilter.UNSORTED
            }
        }
        val hasPinned = entries.any { it.key in pinnedKeys }
        val ordered = listOf(
            FileFilter.ALL,
            FileFilter.UNSORTED,
            FileFilter.PDFS,
            FileFilter.IMAGES,
            FileFilter.VIDEOS,
            FileFilter.AUDIO,
            FileFilter.DOCUMENTS,
            FileFilter.ARCHIVES,
            FileFilter.TEXT,
            FileFilter.APPS,
            FileFilter.FOLDERS,
        ).filter { filter ->
            when (filter) {
                FileFilter.ALL -> true
                FileFilter.UNSORTED -> alwaysShowUnsorted || FileFilter.UNSORTED in present
                else -> filter in present
            }
        }.toMutableList()
        if (hasPinned) ordered.add(FileFilter.PINNED)
        return ordered
    }
}
