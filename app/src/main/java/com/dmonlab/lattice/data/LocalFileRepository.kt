package com.dmonlab.lattice.data

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.system.Os
import androidx.annotation.RequiresApi
import com.dmonlab.lattice.data.model.CategorySummary
import com.dmonlab.lattice.data.model.FileEntry
import com.dmonlab.lattice.data.model.FileKind
import com.dmonlab.lattice.data.model.FileProperties
import com.dmonlab.lattice.data.model.QuickCategory
import com.dmonlab.lattice.data.model.StorageRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.FileVisitOption
import java.nio.file.FileVisitor
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max

/**
 * Local file-system access for Lattice. Full functionality uses All files access (Android 11+)
 * or legacy storage permission (Android 8–10). Virtual collections (Images, Documents, Audio,
 * Archives) are built by scanning mounted volumes, skipping hidden folders, Android/data and our
 * own Trash so the results match what a file manager user expects to see.
 */
class LocalFileRepository(private val context: Context) {
    private data class ScanResult(
        val summary: CategorySummary,
        val items: Map<QuickCategory, List<FileEntry>>,
        val builtAt: Long,
    )

    private val scanMutex = Mutex()

    @Volatile
    private var scanCache: ScanResult? = null

    private val trashDirProvider: () -> File = {
        val primary = File(Environment.getExternalStorageDirectory(), "$INTERNAL_DIR/trash")
        val appFallback = context.getExternalFilesDir(null)?.let { File(it, "trash") }
        if (canWriteDirectory(primary) || appFallback == null) primary else appFallback
    }

    fun invalidateCategoryCache() {
        scanCache = null
    }

    fun trashDirectory(): File = trashDirProvider().also { dir -> if (!dir.exists()) dir.mkdirs() }

    @Suppress("DEPRECATION")
    fun downloadsDirectory(): File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    fun storageRoots(): List<StorageRoot> {
        val byPath = LinkedHashMap<String, StorageRoot>()
        fun add(label: String, path: String, isPrimary: Boolean, removable: Boolean) {
            if (path.isBlank()) return
            val dir = File(path)
            if (!dir.exists() || !dir.isDirectory) return
            val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (byPath.containsKey(canonical)) return
            var total = 0L
            var free = 0L
            runCatching {
                val stat = StatFs(canonical)
                total = stat.blockCountLong * stat.blockSizeLong
                free = stat.availableBlocksLong * stat.blockSizeLong
            }
            byPath[canonical] = StorageRoot(
                id = if (isPrimary) "primary" else "volume-${byPath.size}",
                label = label,
                path = canonical,
                isPrimary = isPrimary,
                removable = removable,
                totalBytes = total,
                freeBytes = free,
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val storageManager = context.getSystemService(StorageManager::class.java)
            val volumes = runCatching { storageManager.storageVolumes }.getOrNull().orEmpty()
                .sortedByDescending { runCatching { it.isPrimary }.getOrDefault(false) }
            for (volume in volumes) {
                val state = runCatching { volume.state }.getOrNull()
                if (state != null && state != Environment.MEDIA_MOUNTED) continue
                val dir = runCatching { volume.directory }.getOrNull() ?: continue
                val isPrimary = runCatching { volume.isPrimary }.getOrDefault(false)
                val removable = runCatching { volume.isRemovable }.getOrDefault(!isPrimary)
                val label = if (isPrimary) {
                    "Internal storage"
                } else {
                    val described = runCatching { volume.getDescription(context) }.getOrNull()?.toString().orEmpty()
                    if (described.isBlank() || described.equals("Internal shared storage", ignoreCase = true)) "SD card" else described
                }
                add(label, dir.absolutePath, isPrimary, removable)
            }
        }

        @Suppress("DEPRECATION")
        val primary = Environment.getExternalStorageDirectory()
        if (primary != null) {
            val canonical = runCatching { primary.canonicalPath }.getOrDefault(primary.absolutePath)
            if (!byPath.containsKey(canonical)) {
                add("Internal storage", primary.absolutePath, isPrimary = true, removable = false)
            }
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val externalDirs = runCatching { context.getExternalFilesDirs(null) }.getOrNull().orEmpty()
            externalDirs.drop(1).forEachIndexed { index, dir ->
                if (dir != null) {
                    val rootPath = dir.absolutePath.substringBefore("/Android/data/")
                    add("SD card${if (index > 0) " ${index + 1}" else ""}", rootPath, isPrimary = false, removable = true)
                }
            }
        }

        return byPath.values.sortedWith(compareByDescending<StorageRoot> { it.isPrimary }.thenBy { it.label.lowercase(Locale.ROOT) })
    }

    fun listDirectory(directory: File): List<FileEntry> {
        if (!directory.exists()) throw IOException("Folder not found: ${directory.absolutePath}")
        if (!directory.isDirectory) throw IOException("Not a folder: ${directory.absolutePath}")
        val children = directory.listFiles()
            ?: throw IOException("Can't read this folder. Grant All files access in Settings and try again.")
        return children
            .filter { it.name != INTERNAL_DIR }
            .map { child ->
                val isDirectory = child.isDirectory
                FileEntry(
                    path = child.absolutePath,
                    name = child.name,
                    isDirectory = isDirectory,
                    size = if (isDirectory) 0L else child.length(),
                    lastModified = child.lastModified(),
                    kind = FileClassifier.kindFor(child.name, isDirectory),
                )
            }
    }

    fun listDirectory(path: String): List<FileEntry> = listDirectory(File(path))

    suspend fun categorySummary(force: Boolean = false): CategorySummary = scan(force).summary

    suspend fun categoryEntries(category: QuickCategory, force: Boolean = false): List<FileEntry> {
        if (!category.isVirtualCollection) return emptyList()
        return scan(force).items[category].orEmpty()
    }

    private suspend fun scan(force: Boolean): ScanResult {
        val now = System.currentTimeMillis()
        scanCache?.takeIf { !force && now - it.builtAt < SCAN_TTL_MS }?.let { return it }
        return scanMutex.withLock {
            val cached = scanCache
            val current = System.currentTimeMillis()
            if (!force && cached != null && current - cached.builtAt < SCAN_TTL_MS) return@withLock cached
            val built = withContext(Dispatchers.IO) { performScan() }
            scanCache = built
            built
        }
    }

    private fun performScan(): ScanResult {
        val items = QuickCategory.entries.filter { it.isVirtualCollection }.associateWith { mutableListOf<FileEntry>() }
        var visited = 0
        var truncated = false
        val trashCanonical = runCatching { File(trashDirProvider().absolutePath).canonicalPath }.getOrNull()

        for (root in storageRoots().map { File(it.path) }) {
            if (truncated) break
            val rootPath = root.toPath()
            try {
                Files.walkFileTree(rootPath, emptySet<FileVisitOption>(), MAX_SCAN_DEPTH, object : FileVisitor<Path> {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        val folder = dir.toFile()
                        if (dir != rootPath) {
                            val name = folder.name
                            if (name.startsWith(".") || name == "Android" || name == "LOST.DIR") return FileVisitResult.SKIP_SUBTREE
                            val canonical = runCatching { folder.canonicalPath }.getOrNull()
                            if (trashCanonical != null && canonical == trashCanonical) return FileVisitResult.SKIP_SUBTREE
                        }
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        if (!attrs.isRegularFile) return FileVisitResult.CONTINUE
                        visited++
                        if (visited > MAX_SCANNED_FILES) {
                            truncated = true
                            return FileVisitResult.TERMINATE
                        }
                        val name = file.fileName.toString()
                        val kind = FileClassifier.kindFor(name)
                        val category = FileClassifier.quickCategoryFor(name, kind) ?: return FileVisitResult.CONTINUE
                        val entry = FileEntry(
                            path = file.toAbsolutePath().toString(),
                            name = name,
                            isDirectory = false,
                            size = attrs.size(),
                            lastModified = attrs.lastModifiedTime().toMillis(),
                            kind = kind,
                        )
                        items.getValue(category).add(entry)
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: Path, exc: IOException?): FileVisitResult = FileVisitResult.CONTINUE
                    override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult = FileVisitResult.CONTINUE
                })
            } catch (_: IOException) {
                // Continue with other volumes when one cannot be scanned.
            } catch (_: SecurityException) {
                // Ignore volumes we cannot read.
            }
        }

        val counts = mutableMapOf<QuickCategory, Int>()
        val sizes = mutableMapOf<QuickCategory, Long>()
        items.forEach { (category, entries) ->
            counts[category] = entries.size
            sizes[category] = entries.sumOf { it.size }
        }
        return ScanResult(
            summary = CategorySummary(counts = counts, sizes = sizes, truncated = truncated),
            items = items.mapValues { (_, entries) ->
                entries.sortedWith(compareBy<FileEntry> { it.name.lowercase(Locale.ROOT) }.thenBy { it.name })
            },
            builtAt = System.currentTimeMillis(),
        )
    }

    suspend fun properties(entry: FileEntry): FileProperties = withContext(Dispatchers.IO) {
        val file = File(entry.path)
        if (!FileOps.existsNoFollow(file)) throw IOException("${entry.name} no longer exists.")
        val isDirectory = file.isDirectory
        val size = if (isDirectory) FileOps.measureSize(file) else file.length()
        val itemCount = if (isDirectory) countFiles(file) else null
        FileProperties(
            name = file.name,
            format = if (isDirectory) {
                val count = itemCount ?: 0
                "Folder · $count item${if (count == 1) "" else "s"}"
            } else {
                FileClassifier.formatLabel(file.name)
            },
            sizeBytes = size,
            path = file.absolutePath,
            modifiedAt = file.lastModified(),
            permissions = permissionsString(file),
            checksums = if (isDirectory) emptyMap() else checksums(file),
            itemCount = itemCount,
            isDirectory = isDirectory,
        )
    }

    suspend fun createDirectory(parent: File, rawName: String): File = withContext(Dispatchers.IO) {
        val name = rawName.trim()
        FileOps.validateNewName(name)
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Parent folder no longer exists.")
        val target = File(parent, name)
        if (FileOps.existsNoFollow(target)) throw IOException("An item named $name already exists here.")
        if (!target.mkdirs()) throw IOException("Could not create folder $name.")
        invalidateCategoryCache()
        target
    }

    suspend fun createFile(parent: File, rawName: String, template: FileTemplate): File = withContext(Dispatchers.IO) {
        val name = FileTemplates.resolveName(rawName, template)
        FileOps.validateNewName(name)
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Parent folder no longer exists.")
        val target = File(parent, name)
        if (FileOps.existsNoFollow(target)) throw IOException("An item named $name already exists here.")
        target.writeText(template.content, Charsets.UTF_8)
        invalidateCategoryCache()
        scanMedia(listOf(target.absolutePath))
        target
    }

    suspend fun saveText(path: String, text: String): File = withContext(Dispatchers.IO) {
        val target = File(path)
        val parent = target.parentFile ?: throw IOException("Can't save this file.")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("The file's folder no longer exists.")
        if (target.exists() && target.isDirectory) throw IOException("That path is a folder.")
        // Write to a sibling temp file first, then replace, so a failed write doesn't truncate the original.
        val temp = File(parent, ".${target.name}.${System.nanoTime()}.tmp")
        try {
            temp.writeText(text, Charsets.UTF_8)
            FileOps.movePath(temp, target)
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
        invalidateCategoryCache()
        scanMedia(listOf(target.absolutePath))
        target
    }

    suspend fun readText(path: String, maxBytes: Long = MAX_EDITOR_BYTES): String = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.isFile) throw IOException("File not found: ${file.name}")
        if (file.length() > maxBytes) throw IOException("This file is too large to edit here (${FileFormats.formatSize(file.length())}).")
        file.readText(Charsets.UTF_8)
    }

    fun scanMedia(paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching { MediaScannerConnection.scanFile(context.applicationContext, paths.toTypedArray(), null, null) }
    }

    private fun canWriteDirectory(dir: File): Boolean {
        return try {
            if (!dir.exists() && !dir.mkdirs()) return false
            val probe = File(dir, ".probe-${System.nanoTime()}")
            probe.createNewFile().also { probe.delete() }
        } catch (_: Throwable) {
            false
        }
    }

    private fun countFiles(directory: File): Int {
        var count = 0
        runCatching {
            Files.walkFileTree(directory.toPath(), object : java.nio.file.SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    count++
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException?): FileVisitResult = FileVisitResult.CONTINUE
            })
        }
        return count
    }

    private fun permissionsString(file: File): String {
        val mode = runCatching { Os.stat(file.absolutePath).st_mode and 0x1FF }.getOrNull()
        if (mode != null) {
            val chars = CharArray(9)
            val letters = "rwxrwxrwx"
            for (index in 0 until 9) {
                val bit = 8 - index
                chars[index] = if (mode and (1 shl bit) != 0) letters[index] else '-'
            }
            return "${String(chars)} · ${String.format(Locale.US, "%03o", mode)}"
        }
        val fallback = buildString {
            append(if (file.canRead()) 'r' else '-')
            append(if (file.canWrite()) 'w' else '-')
            append(if (file.canExecute()) 'x' else '-')
            append("r--r--r--")
        }
        return "$fallback · unknown"
    }

    private fun checksums(file: File): Map<String, String> {
        val algorithms = listOf("MD5", "SHA-1", "SHA-256")
        val digests = algorithms.map { it to MessageDigest.getInstance(it) }
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digests.forEach { (_, digest) -> digest.update(buffer, 0, read) }
            }
        }
        return algorithms.zip(digests).associate { (name, pair) -> name to pair.second.digest().toHex() }
    }

    private fun ByteArray.toHex(): String = buildString(size * 2) {
        for (byte in this@toHex) append(String.format(Locale.US, "%02x", byte.toInt() and 0xFF))
    }

    companion object {
        const val INTERNAL_DIR = ".lattice"
        const val MAX_EDITOR_BYTES = 2L * 1024L * 1024L
        private const val MAX_SCANNED_FILES = 30_000
        private const val MAX_SCAN_DEPTH = 16
        private const val SCAN_TTL_MS = 8_000L
    }
}
