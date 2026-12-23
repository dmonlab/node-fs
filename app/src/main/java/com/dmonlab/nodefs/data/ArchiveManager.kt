package com.dmonlab.nodefs.data

import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.zip.Zip64Mode
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater

enum class ArchiveFormat(val label: String, val extension: String) {
    ZIP("ZIP", ".zip"),
    SEVEN_Z("7z", ".7z"),
    TAR("TAR", ".tar"),
    TAR_GZ("TAR.GZ", ".tar.gz"),
    TAR_BZ2("TAR.BZ2", ".tar.bz2"),
    TAR_XZ("TAR.XZ", ".tar.xz"),
    TAR_ZST("TAR.ZST", ".tar.zst");

    companion object {
        private val knownExtensions = listOf(
            ".tar.gz", ".tgz", ".tar.bz2", ".tbz2", ".tar.xz", ".txz", ".tar.zst", ".tzst",
            ".zip", ".tar", ".7z",
        )

        fun detect(fileName: String): ArchiveFormat? {
            val lower = fileName.lowercase(Locale.US)
            return when {
                lower.endsWith(".zip") -> ZIP
                lower.endsWith(".7z") -> SEVEN_Z
                lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> TAR_GZ
                lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> TAR_BZ2
                lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> TAR_XZ
                lower.endsWith(".tar.zst") || lower.endsWith(".tzst") -> TAR_ZST
                lower.endsWith(".tar") -> TAR
                else -> null
            }
        }

        fun fromName(value: String?): ArchiveFormat? = entries.firstOrNull { it.name == value }

        /** Replaces a known archive extension (if any) with the chosen format's extension. */
        fun withFormatExtension(rawName: String, format: ArchiveFormat): String {
            var base = rawName.trim().ifBlank { "Archive" }
            val lower = base.lowercase(Locale.US)
            knownExtensions.firstOrNull { lower.endsWith(it) }?.let { suffix ->
                base = base.dropLast(suffix.length)
            }
            base = base.trim().ifBlank { "Archive" }
            return base + format.extension
        }

        fun defaultName(format: ArchiveFormat): String = "Archive" + format.extension
    }
}

data class ArchiveEntryInfo(
    val path: String,
    val size: Long,
    val compressedSize: Long?,
    val lastModified: Long,
)

data class ArchiveListing(
    val entries: List<ArchiveEntryInfo>,
    val totalSize: Long,
    val archiveSize: Long,
)

class ArchivePasswordRequiredException : IOException("This archive is password-protected. Enter its password to continue.")

/**
 * Pure-JVM archive engine using Apache Commons Compress. ZIP, TAR, TAR.GZ and 7z are supported for
 * listing, creation, extraction and single-entry preview. Paths are validated against traversal
 * ("zip slip") before anything is written.
 */
class ArchiveManager(
    private val maxExtractEntries: Int = DEFAULT_MAX_EXTRACT_ENTRIES,
    private val maxExtractBytes: Long = DEFAULT_MAX_EXTRACT_BYTES,
) {
    private interface Visitor {
        fun onDirectory(name: String): Boolean = true
        fun onFile(info: ArchiveEntryInfo, input: InputStream): Boolean
    }

    fun listing(archive: File, password: String? = null): ArchiveListing {
        if (!archive.isFile) throw IOException("Archive not found: ${archive.name}")
        val format = formatOf(archive)
        val entries = mutableListOf<ArchiveEntryInfo>()
        walkArchive(archive, format, password, readPayloads = false, visitor = object : Visitor {
            override fun onFile(info: ArchiveEntryInfo, input: InputStream): Boolean {
                entries.add(info)
                return true
            }
        })
        val sorted = entries.sortedWith(compareBy<ArchiveEntryInfo> { it.path.lowercase(Locale.ROOT) }.thenBy { it.path })
        return ArchiveListing(
            entries = sorted,
            totalSize = sorted.sumOf { it.size.coerceAtLeast(0L) },
            archiveSize = archive.length(),
        )
    }

    fun conflictingEntries(archive: File, destinationDir: File, password: String? = null): List<String> {
        if (!destinationDir.exists()) return emptyList()
        val format = formatOf(archive)
        val conflicts = mutableListOf<String>()
        walkArchive(archive, format, password, readPayloads = false, visitor = object : Visitor {
            override fun onDirectory(name: String): Boolean {
                safeRelativePath(name)?.let { rel ->
                    val target = File(destinationDir, rel)
                    if (target.exists() && !target.isDirectory) conflicts.add(rel)
                }
                return true
            }

            override fun onFile(info: ArchiveEntryInfo, input: InputStream): Boolean {
                val rel = safeRelativePath(info.path) ?: return true
                if (File(destinationDir, rel).exists()) conflicts.add(rel)
                return true
            }
        })
        return conflicts.distinct().take(8)
    }

    fun extractAll(archive: File, destinationDir: File, overwrite: Boolean = true, password: String? = null) {
        if (!archive.isFile) throw IOException("Archive not found: ${archive.name}")
        val format = formatOf(archive)
        if (!destinationDir.exists() && !destinationDir.mkdirs()) {
            throw IOException("Could not create destination folder: ${destinationDir.absolutePath}")
        }
        val destRoot = destinationDir.canonicalFile
        var entryCount = 0
        var totalBytes = 0L
        walkArchive(archive, format, password, readPayloads = true, visitor = object : Visitor {
            override fun onDirectory(name: String): Boolean {
                if (++entryCount > maxExtractEntries) {
                    throw IOException("Archive exceeds maximum entry count ($maxExtractEntries).")
                }
                val rel = safeRelativePath(name) ?: return true
                val dir = resolveInside(destRoot, rel)
                if (!dir.exists() && !dir.mkdirs()) throw IOException("Could not create folder: $rel")
                return true
            }

            override fun onFile(info: ArchiveEntryInfo, input: InputStream): Boolean {
                if (++entryCount > maxExtractEntries) {
                    throw IOException("Archive exceeds maximum entry count ($maxExtractEntries).")
                }
                val rel = safeRelativePath(info.path)
                    ?: throw IOException("Archive contains an unsafe path: ${info.path}")
                val target = resolveInside(destRoot, rel)
                if (target.exists() && !overwrite) return true
                val parent = target.parentFile ?: throw IOException("Invalid destination path: $rel")
                if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not create folder: ${parent.name}")
                val temp = File(parent, ".${target.name}.${System.nanoTime()}.part")
                try {
                    FileOutputStream(temp).use { output ->
                        val written = copyBounded(input, output, maxExtractBytes - totalBytes)
                        totalBytes += written
                    }
                    if (info.lastModified > 0L) temp.setLastModified(info.lastModified)
                    replaceExtractedTarget(temp, target)
                } catch (error: Throwable) {
                    temp.delete()
                    throw error
                }
                return true
            }
        })
    }

    fun extractEntry(archive: File, entryPath: String, target: File, password: String? = null) {
        val format = formatOf(archive)
        val wanted = normalizeEntryName(entryPath)
        var found = false
        val parent = target.parentFile ?: throw IOException("Invalid extraction target.")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not create folder: ${parent.name}")
        walkArchive(archive, format, password, readPayloads = true, visitor = object : Visitor {
            override fun onFile(info: ArchiveEntryInfo, input: InputStream): Boolean {
                if (!found && info.path == wanted) {
                    val temp = File(parent, ".${target.name}.${System.nanoTime()}.part")
                    try {
                        FileOutputStream(temp).use { output ->
                            copyBounded(input, output, maxExtractBytes)
                        }
                        if (info.lastModified > 0L) temp.setLastModified(info.lastModified)
                        replaceExtractedTarget(temp, target)
                    } catch (error: Throwable) {
                        temp.delete()
                        throw error
                    }
                    found = true
                    return false
                }
                return true
            }
        })
        if (!found) throw IOException("Entry not found in archive: $entryPath")
    }

    fun create(sources: List<File>, target: File, format: ArchiveFormat, password: String? = null) {
        if (sources.isEmpty()) throw IOException("Nothing selected to compress")
        sources.firstOrNull { !it.exists() }?.let { throw IOException("Source no longer exists: ${it.name}") }
        val parent = target.parentFile ?: throw IOException("Invalid archive destination")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not create destination folder: ${parent.name}")
        val temp = File(parent, ".${target.name}.${System.nanoTime()}.part")
        try {
            val planned = planEntries(sources, target.canonicalFile, temp.canonicalFile)
            when (format) {
                ArchiveFormat.ZIP -> writeZip(temp, planned)
                ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ, ArchiveFormat.TAR_ZST ->
                    writeTar(temp, planned, format)
                ArchiveFormat.SEVEN_Z -> writeSevenZ(temp, planned, password)
            }
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    private data class PlannedEntry(
        val name: String,
        val file: File?,
        val isDirectory: Boolean,
        val size: Long,
        val lastModified: Long,
    )

    private fun planEntries(sources: List<File>, targetCanonical: File, tempCanonical: File): List<PlannedEntry> {
        val planned = mutableListOf<PlannedEntry>()
        val topNames = mutableSetOf<String>()
        sources.forEach { source ->
            val topName = uniqueName(source.name.ifBlank { "item" }, source.isDirectory, topNames)
            topNames.add(topName.lowercase(Locale.ROOT))
            if (source.isDirectory) {
                addDirectory(source, topName, planned, targetCanonical, tempCanonical, depth = 0)
            } else {
                planned.add(PlannedEntry(topName, source, false, source.length(), source.lastModified()))
            }
        }
        if (planned.none { !it.isDirectory }) throw IOException("Nothing to compress")
        return planned
    }

    private fun addDirectory(
        dir: File,
        entryName: String,
        planned: MutableList<PlannedEntry>,
        targetCanonical: File,
        tempCanonical: File,
        depth: Int,
    ) {
        if (depth > 64) throw IOException("Folder nesting is too deep: ${dir.name}")
        if (Files.isSymbolicLink(dir.toPath())) return
        planned.add(PlannedEntry(entryName, null, true, 0L, dir.lastModified()))
        val children = dir.listFiles()?.sortedWith(compareBy<File> { it.name.lowercase(Locale.ROOT) }.thenBy { it.name }) ?: return
        for (child in children) {
            val canonical = runCatching { child.canonicalFile }.getOrNull() ?: continue
            if (canonical == targetCanonical || canonical == tempCanonical) continue
            val childName = "$entryName/${child.name}"
            if (child.isDirectory) {
                addDirectory(child, childName, planned, targetCanonical, tempCanonical, depth + 1)
            } else if (child.isFile) {
                planned.add(PlannedEntry(childName, child, false, child.length(), child.lastModified()))
            }
        }
    }

    private fun writeZip(target: File, entries: List<PlannedEntry>) {
        ZipArchiveOutputStream(target).use { output ->
            output.setLevel(Deflater.DEFAULT_COMPRESSION)
            output.setUseZip64(Zip64Mode.AsNeeded)
            for (planned in entries) {
                val entry = ZipArchiveEntry(if (planned.isDirectory) planned.name.trimEnd('/') + "/" else planned.name)
                if (!planned.isDirectory) entry.size = planned.size
                if (planned.lastModified > 0L) entry.time = planned.lastModified
                output.putArchiveEntry(entry)
                if (!planned.isDirectory && planned.file != null) {
                    FileInputStream(planned.file).use { input -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
                }
                output.closeArchiveEntry()
            }
            output.finish()
        }
    }

    private fun writeTar(target: File, entries: List<PlannedEntry>, format: ArchiveFormat) {
        val buffered = BufferedOutputStream(FileOutputStream(target))
        val compressed: OutputStream = when (format) {
            ArchiveFormat.TAR_GZ -> GzipCompressorOutputStream(buffered)
            ArchiveFormat.TAR_BZ2 -> BZip2CompressorOutputStream(buffered)
            ArchiveFormat.TAR_XZ -> XZCompressorOutputStream(buffered)
            ArchiveFormat.TAR_ZST -> ZstdCompressorOutputStream(buffered)
            else -> buffered
        }
        TarArchiveOutputStream(compressed).use { output ->
            output.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            for (planned in entries) {
                val name = if (planned.isDirectory) planned.name.trimEnd('/') + "/" else planned.name
                val entry = TarArchiveEntry(name)
                if (planned.isDirectory) entry.setSize(0L) else entry.setSize(planned.size)
                if (planned.lastModified > 0L) entry.setModTime(planned.lastModified)
                output.putArchiveEntry(entry)
                if (!planned.isDirectory && planned.file != null) {
                    FileInputStream(planned.file).use { input -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
                }
                output.closeArchiveEntry()
            }
            output.finish()
        }
    }

    private fun writeSevenZ(target: File, entries: List<PlannedEntry>, password: String?) {
        val sevenZ = if (!password.isNullOrEmpty()) SevenZOutputFile(target, password.toCharArray()) else SevenZOutputFile(target)
        sevenZ.use { output ->
            for (planned in entries) {
                val entry = SevenZArchiveEntry()
                entry.name = if (planned.isDirectory) planned.name.trimEnd('/') + "/" else planned.name
                entry.isDirectory = planned.isDirectory
                if (planned.lastModified > 0L) entry.lastModifiedDate = Date(planned.lastModified)
                if (!planned.isDirectory) {
                    entry.size = planned.size
                    output.putArchiveEntry(entry)
                    if (planned.file != null) {
                        FileInputStream(planned.file).use { input -> output.write(input) }
                    }
                } else {
                    output.putArchiveEntry(entry)
                }
                output.closeArchiveEntry()
            }
            output.finish()
        }
    }

    private fun walkArchive(
        archive: File,
        format: ArchiveFormat,
        password: String?,
        readPayloads: Boolean,
        visitor: Visitor,
    ) {
        when (format) {
            ArchiveFormat.ZIP -> {
                ZipArchiveInputStream(BufferedInputStream(FileInputStream(archive))).use { input ->
                    while (true) {
                        val entry = input.nextEntry ?: break
                        val name = normalizeEntryName(entry.name)
                        if (name.isEmpty()) continue
                        val keepGoing = if (entry.isDirectory) {
                            visitor.onDirectory(name)
                        } else if (!entry.isUnixSymlink) {
                            visitor.onFile(
                                ArchiveEntryInfo(
                                    path = name,
                                    size = entry.size.coerceAtLeast(0L),
                                    compressedSize = entry.compressedSize.takeIf { it >= 0L },
                                    lastModified = entry.time,
                                ),
                                input,
                            )
                        } else {
                            true
                        }
                        if (!keepGoing) break
                    }
                }
            }

            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ, ArchiveFormat.TAR_ZST -> {
                val fileInput = BufferedInputStream(FileInputStream(archive))
                val tarInput: InputStream = when (format) {
                    ArchiveFormat.TAR_GZ -> GzipCompressorInputStream(fileInput)
                    ArchiveFormat.TAR_BZ2 -> BZip2CompressorInputStream(fileInput)
                    ArchiveFormat.TAR_XZ -> XZCompressorInputStream(fileInput)
                    ArchiveFormat.TAR_ZST -> ZstdCompressorInputStream(fileInput)
                    else -> fileInput
                }
                TarArchiveInputStream(tarInput).use { input ->
                    while (true) {
                        val entry = input.nextEntry ?: break
                        val name = normalizeEntryName(entry.name)
                        if (name.isEmpty()) continue
                        val keepGoing = when {
                            entry.isDirectory -> visitor.onDirectory(name)
                            entry.isSymbolicLink || entry.isLink || entry.isCharacterDevice || entry.isBlockDevice || entry.isFIFO -> true
                            else -> visitor.onFile(
                                ArchiveEntryInfo(
                                    path = name,
                                    size = entry.size.coerceAtLeast(0L),
                                    compressedSize = null,
                                    lastModified = entry.modTime?.time ?: 0L,
                                ),
                                input,
                            )
                        }
                        if (!keepGoing) break
                    }
                }
            }

            ArchiveFormat.SEVEN_Z -> {
                val pwd = password?.takeIf { it.isNotEmpty() }
                try {
                    val sevenZ = if (pwd != null) SevenZFile(archive, pwd.toCharArray()) else SevenZFile(archive)
                    sevenZ.use { archiveFile ->
                        if (!readPayloads) {
                            walkSevenZMetadataOnly(archiveFile, visitor)
                        } else {
                            val sink = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val entry: SevenZArchiveEntry = archiveFile.nextEntry ?: break
                                val name = normalizeEntryName(entry.name)
                                if (name.isEmpty()) continue
                                val keepGoing = if (entry.isDirectory) {
                                    visitor.onDirectory(name)
                                } else if (!entry.isAntiItem) {
                                    val stream = object : InputStream() {
                                        override fun read(): Int = archiveFile.read()
                                        override fun read(b: ByteArray): Int = archiveFile.read(b)
                                        override fun read(b: ByteArray, off: Int, len: Int): Int = archiveFile.read(b, off, len)
                                    }
                                    visitor.onFile(
                                        ArchiveEntryInfo(
                                            path = name,
                                            size = entry.size.coerceAtLeast(0L),
                                            compressedSize = null,
                                            lastModified = if (entry.hasLastModifiedDate) entry.lastModifiedDate?.time ?: 0L else 0L,
                                        ),
                                        stream,
                                    )
                                } else {
                                    true
                                }
                                if (!keepGoing) break
                                // SevenZFile streams entries sequentially: consume any bytes the visitor left.
                                while (archiveFile.read(sink) != -1) {
                                    // drain
                                }
                            }
                        }
                    }
                } catch (_: PasswordRequiredException) {
                    throw ArchivePasswordRequiredException()
                } catch (error: IOException) {
                    if (pwd != null && error.message.orEmpty().contains("password", ignoreCase = true).not()) {
                        throw IOException("Wrong password, or this 7z archive is damaged.", error)
                    }
                    throw error
                }
            }
        }
    }

    /**
     * Reads 7z entry metadata from the central header without decompressing every payload.
     * When entries have unencrypted headers but encrypted streams (as produced by SevenZOutputFile),
     * verifies the password against the smallest non-empty encrypted entry instead of decompressing
     * the whole archive.
     */
    private fun walkSevenZMetadataOnly(archiveFile: SevenZFile, visitor: Visitor) {
        val entries = archiveFile.entries.toList()
        // SevenZArchiveEntry.getContentMethods() is not populated when reading in
        // commons-compress 1.28, so probe the smallest non-empty stream by reading a
        // single byte: a missing password throws PasswordRequiredException, a wrong
        // password fails authentication, and unencrypted archives succeed cheaply.
        val probeEntry = entries
            .asSequence()
            .filter { entry ->
                !entry.isDirectory && !entry.isAntiItem && entry.hasStream() && entry.size > 0L
            }
            .minByOrNull { it.size }
        if (probeEntry != null) {
            archiveFile.getInputStream(probeEntry).use { stream ->
                stream.read()
            }
        }
        val emptyStream = ByteArrayInputStream(ByteArray(0))
        for (entry in entries) {
            val name = normalizeEntryName(entry.name)
            if (name.isEmpty()) continue
            val keepGoing = if (entry.isDirectory) {
                visitor.onDirectory(name)
            } else if (!entry.isAntiItem) {
                visitor.onFile(
                    ArchiveEntryInfo(
                        path = name,
                        size = entry.size.coerceAtLeast(0L),
                        compressedSize = null,
                        lastModified = if (entry.hasLastModifiedDate) entry.lastModifiedDate?.time ?: 0L else 0L,
                    ),
                    emptyStream,
                )
            } else {
                true
            }
            if (!keepGoing) break
        }
    }

    /** Adds a file to a ZIP archive, replacing an existing entry with the same path. */
    fun addOrReplaceZipEntry(archive: File, source: File, entryName: String) {
        requireZip(archive)
        if (!source.isFile) throw IOException("Choose a file to add to the archive.")
        val safeName = safeRelativePath(entryName) ?: throw IOException("Invalid archive entry name: $entryName")
        rewriteZip(archive) { writer ->
            var replaced = false
            zipEntries(archive) { rawName, isDirectory, lastModified, input ->
                val name = normalizeEntryName(rawName)
                if (name.equals(safeName, ignoreCase = false)) {
                    replaced = true
                    return@zipEntries
                }
                writeZipEntry(writer, name, isDirectory, lastModified, input)
            }
            source.inputStream().use { input ->
                writeZipEntry(writer, safeName, isDirectory = false, lastModified = source.lastModified(), input = input)
            }
            if (!replaced) Unit
        }
    }

    fun deleteZipEntry(archive: File, entryPath: String) {
        requireZip(archive)
        val target = safeRelativePath(entryPath) ?: throw IOException("Invalid archive entry: $entryPath")
        var removed = false
        rewriteZip(archive) { writer ->
            zipEntries(archive) { rawName, isDirectory, lastModified, input ->
                val name = normalizeEntryName(rawName)
                if (name == target) {
                    removed = true
                    return@zipEntries
                }
                writeZipEntry(writer, name, isDirectory, lastModified, input)
            }
        }
        if (!removed) throw IOException("Entry not found in archive: $entryPath")
    }

    fun renameZipEntry(archive: File, entryPath: String, newPath: String) {
        requireZip(archive)
        val from = safeRelativePath(entryPath) ?: throw IOException("Invalid archive entry: $entryPath")
        val to = safeRelativePath(newPath) ?: throw IOException("Invalid archive entry name: $newPath")
        if (from == to) return
        val existing = listing(archive).entries.map { it.path }.toSet()
        if (to in existing) throw IOException("An archive entry named $to already exists.")
        var renamed = false
        rewriteZip(archive) { writer ->
            zipEntries(archive) { rawName, isDirectory, lastModified, input ->
                val name = normalizeEntryName(rawName)
                if (name == from) {
                    renamed = true
                    writeZipEntry(writer, to, isDirectory, lastModified, input)
                } else {
                    writeZipEntry(writer, name, isDirectory, lastModified, input)
                }
            }
        }
        if (!renamed) throw IOException("Entry not found in archive: $entryPath")
    }

    private fun requireZip(archive: File) {
        if (!archive.isFile) throw IOException("Archive not found: ${archive.name}")
        if (ArchiveFormat.detect(archive.name) != ArchiveFormat.ZIP) throw IOException("In-place archive editing is available for ZIP files.")
    }

    private fun rewriteZip(archive: File, block: (ZipArchiveOutputStream) -> Unit) {
        val parent = archive.parentFile ?: throw IOException("Invalid archive location.")
        val temp = File(parent, ".${archive.name}.${System.nanoTime()}.part")
        try {
            ZipArchiveOutputStream(temp).use { writer ->
                writer.setLevel(Deflater.DEFAULT_COMPRESSION)
                writer.setUseZip64(Zip64Mode.AsNeeded)
                block(writer)
                writer.finish()
            }
            try {
                Files.move(temp.toPath(), archive.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), archive.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    private fun zipEntries(
        archive: File,
        visitor: (name: String, isDirectory: Boolean, lastModified: Long, input: InputStream) -> Unit,
    ) {
        ZipArchiveInputStream(BufferedInputStream(FileInputStream(archive))).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                val name = normalizeEntryName(entry.name)
                if (name.isEmpty()) continue
                if (entry.isDirectory) {
                    visitor(name, true, entry.time, ByteArrayInputStream(ByteArray(0)))
                } else if (!entry.isUnixSymlink) {
                    visitor(name, false, entry.time, input)
                }
            }
        }
    }

    private fun writeZipEntry(
        writer: ZipArchiveOutputStream,
        name: String,
        isDirectory: Boolean,
        lastModified: Long,
        input: InputStream,
    ) {
        val entry = ZipArchiveEntry(if (isDirectory) name.trimEnd('/') + "/" else name)
        if (lastModified > 0L) entry.time = lastModified
        writer.putArchiveEntry(entry)
        if (!isDirectory) input.copyTo(writer, DEFAULT_BUFFER_SIZE)
        writer.closeArchiveEntry()
    }

    private fun formatOf(archive: File): ArchiveFormat =
        ArchiveFormat.detect(archive.name)
            ?: if (archive.name.lowercase(Locale.US).endsWith(".apk")) ArchiveFormat.ZIP else null
            ?: throw IOException("Unsupported archive format: ${archive.name}")

    private fun normalizeEntryName(raw: String): String =
        raw.replace('\\', '/').trimStart('/').trimEnd('/')

    /** Returns a safe relative path, or null when the entry is empty or attempts path traversal. */
    internal fun safeRelativePath(raw: String): String? {
        if (raw.contains('\u0000')) return null
        val normalized = normalizeEntryName(raw)
        if (normalized.isEmpty()) return null
        if (DRIVE_PREFIX.containsMatchIn(normalized)) return null
        val parts = normalized.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || DRIVE_PREFIX.containsMatchIn(it) }) return null
        return parts.joinToString("/")
    }

    private fun copyBounded(input: InputStream, output: OutputStream, maxBytes: Long): Long {
        if (maxBytes < 0L) throw IOException("Archive exceeds maximum extraction size.")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var written = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            written += read
            if (written > maxBytes) throw IOException("Archive exceeds maximum extraction size.")
            output.write(buffer, 0, read)
        }
        return written
    }

    private fun replaceExtractedTarget(temp: File, target: File) {
        if (target.exists() && target.isDirectory && !Files.isSymbolicLink(target.toPath())) {
            val parent = target.parentFile ?: throw IOException("Invalid destination path.")
            val backup = File(parent, ".${target.name}.${System.nanoTime()}.bak")
            Files.move(target.toPath(), backup.toPath())
            try {
                Files.move(temp.toPath(), target.toPath())
            } catch (error: Throwable) {
                runCatching { Files.move(backup.toPath(), target.toPath()) }
                throw error
            }
            deleteRecursively(backup)
            return
        }
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun resolveInside(root: File, relative: String): File {
        val target = File(root, relative).canonicalFile
        val rootPath = root.path
        if (target.path != rootPath && !target.path.startsWith(rootPath + File.separator)) {
            throw IOException("Archive entry escapes the destination: $relative")
        }
        return target
    }

    private fun uniqueName(name: String, isDirectory: Boolean, existingLowercase: Set<String>): String {
        if (name.lowercase(Locale.ROOT) !in existingLowercase) return name
        val dot = if (isDirectory) -1 else name.lastIndexOf('.').takeIf { it > 0 } ?: -1
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = "$base ($index)$ext"
            if (candidate.lowercase(Locale.ROOT) !in existingLowercase) return candidate
            index++
        }
    }

    private fun deleteRecursively(target: File) {
        if (target.isDirectory && !Files.isSymbolicLink(target.toPath())) {
            target.listFiles()?.forEach { deleteRecursively(it) }
        }
        Files.deleteIfExists(target.toPath())
    }

    companion object {
        private val DRIVE_PREFIX = Regex("^[A-Za-z]:")
        const val DEFAULT_MAX_EXTRACT_ENTRIES = 50_000
        const val DEFAULT_MAX_EXTRACT_BYTES = 4L * 1024L * 1024L * 1024L
    }
}
