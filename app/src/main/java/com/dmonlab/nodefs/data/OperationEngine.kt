package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.model.ConflictPolicy
import com.dmonlab.nodefs.data.model.OperationType
import com.dmonlab.nodefs.data.model.PendingOperation
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

sealed interface EngineOutcome {
    data class Success(
        val summary: String,
        val resultPath: String?,
        val trash: TrashedItem? = null,
    ) : EngineOutcome

    data class Skipped(val summary: String) : EngineOutcome
    data class Conflict(val detail: String) : EngineOutcome
}

data class TrashedItem(
    val trashFile: File,
    val originalPath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
)

/**
 * Executes one queued action. It never decides when to run — the repository owns scheduling and
 * persistence — but it enforces safety (no moving folders into themselves), detects conflicts and
 * applies the user's chosen conflict policy. When [policy] is null a collision is reported as
 * [EngineOutcome.Conflict] without touching either side.
 */
class OperationEngine(
    private val trashStore: TrashStore,
    private val archiveManager: ArchiveManager = ArchiveManager(),
) {
    private class ConflictSignal(val detail: String) : Exception(detail)
    private data class ResolvedTarget(val file: File, val overwriteExisting: Boolean)

    fun execute(operation: PendingOperation, policy: ConflictPolicy? = null): EngineOutcome {
        return try {
            executeInner(operation, policy)
        } catch (signal: ConflictSignal) {
            EngineOutcome.Conflict(signal.detail)
        }
    }

    private fun executeInner(operation: PendingOperation, policy: ConflictPolicy?): EngineOutcome {
        return when (operation.type) {
            OperationType.COPY -> transfer(operation, policy, move = false, verb = "Copied")
            OperationType.DUPLICATE -> duplicate(operation)
            OperationType.CUT -> transfer(operation, policy, move = true, verb = "Cut")
            OperationType.MOVE -> transfer(operation, policy, move = true, verb = "Moved")
            OperationType.RENAME -> rename(operation, policy)
            OperationType.DELETE -> delete(operation)
            OperationType.COMPRESS -> compress(operation, policy)
            OperationType.EXTRACT -> extract(operation, policy)
        }
    }

    private fun duplicate(operation: PendingOperation): EngineOutcome {
        val source = File(singleSource(operation))
        if (!FileOps.existsNoFollow(source)) throw IOException("${source.name} no longer exists.")
        val parent = source.parentFile ?: throw IOException("Can't duplicate this location.")
        val target = FileOps.uniqueDestination(parent, source.name, source.isDirectory)
        FileOps.copyPath(source, target)
        return EngineOutcome.Success("Duplicated ${source.name}", target.absolutePath)
    }

    private fun transfer(operation: PendingOperation, policy: ConflictPolicy?, move: Boolean, verb: String): EngineOutcome {
        val source = File(singleSource(operation))
        if (!FileOps.existsNoFollow(source)) throw IOException("${source.name} no longer exists.")
        val destinationDir = File(operation.destinationPath ?: throw IOException("No destination folder was chosen."))
        if (!destinationDir.exists()) throw IOException("Destination folder no longer exists: ${destinationDir.absolutePath}")
        if (!destinationDir.isDirectory) throw IOException("Destination is not a folder: ${destinationDir.absolutePath}")

        val candidate = File(destinationDir, source.name)
        if (candidate.canonicalFile == source.canonicalFile) {
            throw IOException("${source.name} is already in this folder.")
        }
        if (source.isDirectory && FileOps.isStrictlyInside(candidate, source)) {
            throw IOException("Can't ${if (move) "move" else "copy"} a folder into itself.")
        }
        val sourceParent = source.absoluteFile.parentFile
        if (candidate.isDirectory && sourceParent != null && FileOps.isInside(sourceParent, candidate)) {
            val action = when (operation.type) {
                OperationType.COPY -> "copy"
                OperationType.CUT -> "cut"
                else -> "move"
            }
            throw IOException("Can't $action ${source.name} because destination ${candidate.name} contains the source.")
        }

        val resolved = resolveTarget(candidate, policy, "${candidate.name} already exists in ${destinationDir.name.ifEmpty { destinationDir.absolutePath }}.")
            ?: return EngineOutcome.Skipped("Skipped ${source.name}")
        val target = resolved.file
        if (resolved.overwriteExisting) {
            if (move) {
                moveOverwritingSafely(source, target)
            } else {
                copyOverwritingSafely(source, target)
            }
        } else {
            if (move) FileOps.movePath(source, target) else FileOps.copyPath(source, target)
        }
        return EngineOutcome.Success("$verb ${source.name}", target.absolutePath)
    }

    private fun rename(operation: PendingOperation, policy: ConflictPolicy?): EngineOutcome {
        val source = File(singleSource(operation))
        if (!FileOps.existsNoFollow(source)) throw IOException("${source.name} no longer exists.")
        val newName = operation.newName?.trim().orEmpty()
        FileOps.validateNewName(newName)
        if (source.name == newName) return EngineOutcome.Skipped("Name is unchanged.")
        val parent = source.parentFile ?: throw IOException("Can't rename this location.")
        val candidate = File(parent, newName)
        // A case-only rename on a case-insensitive volume resolves to the same entry; don't delete it.
        val caseOnlyRename = source.name.equals(newName, ignoreCase = true) &&
            isSameDirectoryEntry(parent, source, candidate)
        if (caseOnlyRename) {
            FileOps.movePath(source, candidate)
            return EngineOutcome.Success("Renamed ${source.name} to ${candidate.name}", candidate.absolutePath)
        }
        val resolved = resolveTarget(candidate, policy, "An item named ${candidate.name} already exists here.")
            ?: return EngineOutcome.Skipped("Skipped ${source.name}")
        val target = resolved.file
        if (resolved.overwriteExisting) {
            replaceWithBackup(source, target)
        } else {
            FileOps.movePath(source, target)
        }
        return EngineOutcome.Success("Renamed ${source.name} to ${target.name}", target.absolutePath)
    }

    private fun delete(operation: PendingOperation): EngineOutcome {
        val source = File(singleSource(operation))
        if (!FileOps.existsNoFollow(source)) throw IOException("${source.name} no longer exists.")
        val wasDirectory = source.isDirectory
        val size = FileOps.measureSize(source)
        val trashed = trashStore.moveToTrash(source)
        return EngineOutcome.Success(
            summary = "Moved ${source.name} to Trash",
            resultPath = trashed.absolutePath,
            trash = TrashedItem(
                trashFile = trashed,
                originalPath = source.absolutePath,
                name = source.name,
                isDirectory = wasDirectory,
                sizeBytes = size,
            ),
        )
    }

    private fun compress(operation: PendingOperation, policy: ConflictPolicy?): EngineOutcome {
        val sources = operation.sources.map(::File)
        if (sources.isEmpty()) throw IOException("Nothing selected to compress.")
        sources.firstOrNull { !FileOps.existsNoFollow(it) }?.let { throw IOException("${it.name} no longer exists.") }
        val destination = File(operation.destinationPath ?: throw IOException("No archive destination was chosen."))
        val format = ArchiveFormat.fromName(operation.archiveFormat)
            ?: ArchiveFormat.detect(destination.name)
            ?: throw IOException("Unsupported archive format.")
        val parent = destination.parentFile ?: throw IOException("Invalid archive destination.")
        val resolved = resolveTarget(destination, policy, "${destination.name} already exists here.")
            ?: return EngineOutcome.Skipped("Skipped ${destination.name}")
        val target = resolved.file
        if (resolved.overwriteExisting && isRealDirectory(target)) {
            val staged = uniqueSiblingTemp(parent, target.name, "stage")
            try {
                archiveManager.create(sources, staged, format, operation.archivePassword.ifBlank { null })
                replacePathSafely(staged, target)
            } catch (error: Throwable) {
                runCatching { FileOps.deletePathRecursively(staged) }
                throw error
            }
        } else {
            // ArchiveManager.create writes to a sibling temp file and replaces target atomically.
            archiveManager.create(sources, target, format, operation.archivePassword.ifBlank { null })
        }
        return EngineOutcome.Success("Created ${target.name}", target.absolutePath)
    }

    private fun extract(operation: PendingOperation, policy: ConflictPolicy?): EngineOutcome {
        val archive = File(singleSource(operation))
        if (!archive.isFile) throw IOException("${archive.name} no longer exists.")
        val preferredDestination = File(operation.destinationPath ?: throw IOException("No extraction folder was chosen."))
        var destinationDir = preferredDestination
        var overwriteNonDirectory = false

        if (FileOps.existsNoFollow(destinationDir) && !destinationDir.isDirectory) {
            val resolved = resolveTarget(
                destinationDir,
                policy,
                "A file named ${destinationDir.name} already exists at the destination.",
            ) ?: return EngineOutcome.Skipped("Skipped ${archive.name}")
            destinationDir = resolved.file
            overwriteNonDirectory = resolved.overwriteExisting
        }

        val password = operation.archivePassword.ifBlank { null }
        if (overwriteNonDirectory) {
            val parent = destinationDir.parentFile ?: throw IOException("Invalid extraction folder.")
            val stagedDir = uniqueSiblingTemp(parent, destinationDir.name, "extract")
            try {
                archiveManager.extractAll(archive, stagedDir, overwrite = true, password = password)
                replacePathSafely(stagedDir, destinationDir)
            } catch (error: Throwable) {
                runCatching { FileOps.deletePathRecursively(stagedDir) }
                throw error
            }
            return EngineOutcome.Success(
                "Extracted ${archive.name} to ${destinationDir.name.ifEmpty { destinationDir.absolutePath }}",
                destinationDir.absolutePath,
            )
        }

        val conflicts = if (destinationDir.isDirectory) archiveManager.conflictingEntries(archive, destinationDir, password) else emptyList()
        if (conflicts.isNotEmpty()) {
            when (policy) {
                null -> {
                    val extra = if (conflicts.size > 1) " and ${conflicts.size - 1} more" else ""
                    throw ConflictSignal("Destination already contains ${conflicts.first()}$extra.")
                }
                ConflictPolicy.OVERWRITE -> Unit
                ConflictPolicy.KEEP_BOTH -> {
                    val parent = destinationDir.parentFile ?: throw IOException("Invalid extraction folder.")
                    destinationDir = FileOps.uniqueDestination(parent, destinationDir.name, true)
                }
                ConflictPolicy.SKIP -> return EngineOutcome.Skipped("Skipped ${archive.name}")
            }
        }

        archiveManager.extractAll(archive, destinationDir, overwrite = policy == ConflictPolicy.OVERWRITE, password = password)
        return EngineOutcome.Success(
            "Extracted ${archive.name} to ${destinationDir.name.ifEmpty { destinationDir.absolutePath }}",
            destinationDir.absolutePath,
        )
    }

    private fun resolveTarget(candidate: File, policy: ConflictPolicy?, conflictMessage: String): ResolvedTarget? {
        if (!FileOps.existsNoFollow(candidate)) return ResolvedTarget(candidate, overwriteExisting = false)
        return when (policy) {
            null -> throw ConflictSignal(conflictMessage)
            ConflictPolicy.OVERWRITE -> ResolvedTarget(candidate, overwriteExisting = true)
            ConflictPolicy.KEEP_BOTH -> {
                val parent = candidate.parentFile ?: throw IOException("Invalid destination.")
                ResolvedTarget(FileOps.uniqueDestination(parent, candidate.name, candidate.isDirectory), overwriteExisting = false)
            }
            ConflictPolicy.SKIP -> null
        }
    }

    private fun copyOverwritingSafely(source: File, target: File) {
        val parent = target.parentFile ?: throw IOException("Invalid destination.")
        val staged = uniqueSiblingTemp(parent, target.name, "stage")
        try {
            FileOps.copyPath(source, staged)
            replacePathSafely(staged, target)
        } catch (error: Throwable) {
            runCatching { FileOps.deletePathRecursively(staged) }
            throw error
        }
    }

    private fun moveOverwritingSafely(source: File, target: File) {
        val parent = target.parentFile ?: throw IOException("Invalid destination.")
        val staged = uniqueSiblingTemp(parent, target.name, "stage")
        val movedDirectly = try {
            Files.move(source.toPath(), staged.toPath())
            true
        } catch (_: IOException) {
            false
        }
        if (movedDirectly) {
            try {
                replacePathSafely(staged, target)
            } catch (error: Throwable) {
                runCatching { Files.move(staged.toPath(), source.toPath()) }
                throw error
            }
            return
        }
        try {
            FileOps.copyPath(source, staged)
            replacePathSafely(staged, target)
        } catch (error: Throwable) {
            runCatching { FileOps.deletePathRecursively(staged) }
            throw error
        }
        FileOps.deletePathRecursively(source)
    }

    private fun replacePathSafely(staged: File, target: File) {
        if (!isRealDirectory(staged) && !isRealDirectory(target)) {
            try {
                Files.move(staged.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(staged.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return
        }
        replaceWithBackup(staged, target)
    }

    private fun replaceWithBackup(replacement: File, target: File) {
        val parent = target.parentFile ?: throw IOException("Invalid destination.")
        val backup = uniqueSiblingTemp(parent, target.name, "bak")
        Files.move(target.toPath(), backup.toPath())
        try {
            Files.move(replacement.toPath(), target.toPath())
        } catch (error: Throwable) {
            runCatching { Files.move(backup.toPath(), target.toPath()) }
            throw error
        }
        FileOps.deletePathRecursively(backup)
    }

    private fun isRealDirectory(file: File): Boolean =
        Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    private fun uniqueSiblingTemp(parent: File, name: String, suffix: String): File {
        var attempt = 0
        while (true) {
            val candidate = File(parent, ".$name.${System.nanoTime()}.$attempt.$suffix")
            if (!FileOps.existsNoFollow(candidate)) return candidate
            attempt++
        }
    }

    private fun isSameDirectoryEntry(parent: File, source: File, candidate: File): Boolean {
        val sourceAttrs = try {
            Files.readAttributes(source.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (_: IOException) {
            return false
        }
        val candidateAttrs = try {
            Files.readAttributes(candidate.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (_: IOException) {
            return false
        }
        if (sourceAttrs.isSymbolicLink != candidateAttrs.isSymbolicLink ||
            sourceAttrs.isDirectory != candidateAttrs.isDirectory ||
            sourceAttrs.isRegularFile != candidateAttrs.isRegularFile
        ) {
            return false
        }
        val sourceKey = sourceAttrs.fileKey()
        val candidateKey = candidateAttrs.fileKey()
        if (sourceKey != null && candidateKey != null && sourceKey != candidateKey) return false
        // Hard links share a fileKey, so reject when the parent lists both exact entry names.
        val entries = parent.list() ?: return false
        return !(entries.contains(source.name) && entries.contains(candidate.name))
    }

    private fun singleSource(operation: PendingOperation): String =
        operation.sources.firstOrNull() ?: throw IOException("No source was specified.")
}
