package com.dmonlab.lattice.data

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale

/** File-system primitives shared by the queued-operation engine, trash and archive previews. */
object FileOps {
    fun existsNoFollow(file: File): Boolean = file.exists() || Files.isSymbolicLink(file.toPath())

    fun isInside(child: File, parent: File): Boolean {
        val parentPath = parent.canonicalFile.path
        val childPath = child.canonicalFile.path
        return childPath == parentPath || childPath.startsWith(parentPath + File.separator)
    }

    fun isStrictlyInside(child: File, parent: File): Boolean {
        val parentPath = parent.canonicalFile.path
        val childPath = child.canonicalFile.path
        return childPath.startsWith(parentPath + File.separator)
    }

    fun copyPath(source: File, target: File) {
        if (source.isDirectory && !Files.isSymbolicLink(source.toPath())) {
            if (!target.exists() && !target.mkdirs()) {
                throw IOException("Could not create folder: ${target.absolutePath}")
            }
            val children = source.listFiles() ?: throw IOException("Could not read folder: ${source.name}")
            for (child in children) copyPath(child, File(target, child.name))
        } else {
            target.parentFile?.let { parent -> if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not create folder: ${parent.name}") }
            Files.copy(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.COPY_ATTRIBUTES,
                LinkOption.NOFOLLOW_LINKS,
            )
            if (target.lastModified() == 0L && source.lastModified() > 0L) target.setLastModified(source.lastModified())
        }
    }

    /**
     * Moves a file or directory, falling back to copy + delete when source and target live on
     * different volumes (for example internal storage and an SD card).
     */
    fun movePath(source: File, target: File) {
        target.parentFile?.let { parent -> if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not create folder: ${parent.name}") }
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return
        } catch (_: IOException) {
            // Cross-volume or non-atomic move: fall through to copy + delete.
        }
        if (!existsNoFollow(source)) throw IOException("Source no longer exists: ${source.name}")
        copyPath(source, target)
        deletePathRecursively(source)
    }

    fun deletePathRecursively(target: File) {
        val path = target.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    fun uniqueDestination(directory: File, name: String, isDirectory: Boolean): File {
        var candidate = File(directory, name)
        if (!existsNoFollow(candidate)) return candidate
        val dot = if (isDirectory) -1 else name.lastIndexOf('.').takeIf { it > 0 } ?: -1
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (true) {
            candidate = File(directory, "$base ($index)$extension")
            if (!existsNoFollow(candidate)) return candidate
            index++
        }
    }

    fun uniqueChild(directory: File, preferredName: String, isDirectory: Boolean): File =
        uniqueDestination(directory, sanitizeFileName(preferredName, isDirectory), isDirectory)

    fun sanitizeFileName(rawName: String, isDirectory: Boolean): String {
        var name = rawName.substringAfterLast('/').substringAfterLast('\\')
        name = name.replace("\u0000", "").trim()
        if (name.isEmpty() || name == "." || name == "..") name = "file"
        if (!isDirectory) {
            // Keep hidden names such as ".env" intact, but don't let a bare extension become invisible.
            if (name.startsWith(".") && name.count { it == '.' } == 1 && name.length > 1) name = "file$name"
            if (name.length > 180) {
                val dot = name.lastIndexOf('.')
                name = if (dot > 0 && name.length - dot <= 16) name.take(180 - (name.length - dot)) + name.substring(dot) else name.take(180)
            }
        } else if (name.length > 180) {
            name = name.take(180)
        }
        return name
    }

    fun measureSize(target: File): Long {
        if (!existsNoFollow(target)) return 0L
        if (!target.isDirectory || Files.isSymbolicLink(target.toPath())) return if (target.isDirectory) 0L else target.length()
        var total = 0L
        try {
            Files.walkFileTree(target.toPath(), object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    total += attrs.size()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException?): FileVisitResult {
                    return FileVisitResult.CONTINUE
                }
            })
        } catch (_: IOException) {
            // Best-effort size only.
        }
        return total
    }

    fun validateNewName(name: String) {
        if (name.isBlank()) throw IOException("Name can't be empty.")
        if (name == "." || name == "..") throw IOException("That name isn't allowed.")
        if (name.contains('/') || name.contains('\\') || name.contains('\u0000')) {
            throw IOException("Names can't contain slashes.")
        }
    }

    fun lowerExtension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0 || dot == name.lastIndex) "" else name.substring(dot + 1).lowercase(Locale.ROOT)
    }
}
