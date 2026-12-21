package com.dmonlab.lattice.data

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local recycle bin. Deleted items keep their extension and receive a timestamp suffix so
 * restoring is unambiguous even when several files share a name.
 */
class TrashStore(private val directoryProvider: () -> File) {
    fun directory(): File {
        val dir = directoryProvider()
        if (!dir.exists() && !dir.mkdirs()) error("Could not create Trash folder at ${dir.absolutePath}")
        return dir
    }

    fun moveToTrash(source: File): File {
        val dir = directory()
        val target = FileOps.uniqueDestination(dir, trashedName(source.name, source.isDirectory, System.currentTimeMillis()), source.isDirectory)
        FileOps.movePath(source, target)
        return target
    }

    companion object {
        fun trashedName(originalName: String, isDirectory: Boolean, timestamp: Long): String {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(timestamp))
            if (isDirectory) return "$originalName (deleted $stamp)"
            val dot = originalName.lastIndexOf('.')
            return if (dot > 0) {
                val stem = originalName.substring(0, dot)
                val ext = originalName.substring(dot)
                "$stem (deleted $stamp)$ext"
            } else {
                "$originalName (deleted $stamp)"
            }
        }
    }
}
