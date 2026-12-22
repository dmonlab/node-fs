package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.model.FileEntry
import com.dmonlab.nodefs.data.model.FileFilter
import com.dmonlab.nodefs.data.model.SortDirection
import com.dmonlab.nodefs.data.model.SortField
import com.dmonlab.nodefs.data.model.SortOrder
import java.io.File
import java.util.Locale

/** Case-insensitive natural ordering so "file2" sorts before "file10". */
fun naturalCompare(a: String, b: String): Int {
    val x = a.lowercase(Locale.ROOT)
    val y = b.lowercase(Locale.ROOT)
    var i = 0
    var j = 0
    while (i < x.length && j < y.length) {
        val cx = x[i]
        val cy = y[j]
        if (cx.isDigit() && cy.isDigit()) {
            val startX = i
            while (i < x.length && x[i].isDigit()) i++
            val startY = j
            while (j < y.length && y[j].isDigit()) j++
            val numX = x.substring(startX, i).trimStart('0')
            val numY = y.substring(startY, j).trimStart('0')
            if (numX.length != numY.length) return numX.length.compareTo(numY.length)
            val cmp = numX.compareTo(numY)
            if (cmp != 0) return cmp
        } else {
            if (cx != cy) return cx.compareTo(cy)
            i++
            j++
        }
    }
    return (x.length - i).compareTo(y.length - j)
}

private val naturalNameComparator = Comparator<FileEntry> { a, b ->
    naturalCompare(a.name, b.name).let { if (it != 0) it else a.name.compareTo(b.name) }
}

fun filterEntries(
    entries: List<FileEntry>,
    filter: FileFilter,
    pinnedKeys: Set<String>,
): List<FileEntry> = entries.filter { FileClassifier.filterMatches(filter, it, pinnedKeys) }

/**
 * Sorts folders before files (the familiar file-manager convention), then applies the selected
 * field and direction inside each group. Name is the stable tie-breaker.
 */
fun sortEntries(entries: List<FileEntry>, order: SortOrder): List<FileEntry> {
    val fieldComparator: Comparator<FileEntry> = when (order.field) {
        SortField.NAME -> naturalNameComparator
        SortField.MODIFIED -> compareBy { it.lastModified }
        SortField.SIZE -> compareBy { it.size }
        SortField.TYPE -> compareBy { it.kind.ordinal }
    }
    val directed = if (order.direction == SortDirection.ASCENDING) fieldComparator else fieldComparator.reversed()
    val foldersFirst = Comparator<FileEntry> { a, b -> (if (a.isDirectory) 0 else 1).compareTo(if (b.isDirectory) 0 else 1) }
    return entries.sortedWith(foldersFirst.then(directed).then(naturalNameComparator))
}

fun filterAndSortEntries(
    entries: List<FileEntry>,
    filter: FileFilter,
    order: SortOrder,
    pinnedKeys: Set<String>,
): List<FileEntry> = sortEntries(filterEntries(entries, filter, pinnedKeys), order)

/**
 * Name-based search in [root]. Non-recursive searches only direct children; recursive searches
 * descend up to 20 levels, skipping hidden entries (and Node FS's own `.nodefs` folder) unless
 * [includeHidden] is true. Results are capped at [limit] and returned in natural name order.
 */
fun searchEntries(
    root: File,
    query: String,
    recursive: Boolean,
    includeHidden: Boolean,
    limit: Int = 200,
): List<FileEntry> {
    val needle = query.trim()
    if (needle.isEmpty() || !root.isDirectory) return emptyList()
    val results = mutableListOf<FileEntry>()
    val queue = ArrayDeque<Pair<File, Int>>()
    queue.add(root to 0)
    var visited = 0
    while (queue.isNotEmpty() && results.size < limit && visited < MAX_SEARCH_ENTRIES) {
        val (directory, depth) = queue.removeFirst()
        val children = runCatching { directory.listFiles() }.getOrNull() ?: continue
        for (child in children) {
            visited++
            val name = child.name
            if (name == LocalFileRepository.INTERNAL_DIR) continue
            if (!includeHidden && name.startsWith(".")) continue
            val isDirectory = child.isDirectory
            if (name.contains(needle, ignoreCase = true)) {
                results.add(
                    FileEntry(
                        path = child.absolutePath,
                        name = name,
                        isDirectory = isDirectory,
                        size = if (isDirectory) 0L else child.length(),
                        lastModified = child.lastModified(),
                        kind = FileClassifier.kindFor(name, isDirectory),
                    ),
                )
                if (results.size >= limit) break
            }
            if (recursive && isDirectory && depth < MAX_SEARCH_DEPTH) {
                queue.add(child to depth + 1)
            }
        }
    }
    return results.sortedWith(compareBy<FileEntry> { it.name.lowercase(Locale.ROOT) }.thenBy { it.name })
}

private const val MAX_SEARCH_ENTRIES = 20_000
private const val MAX_SEARCH_DEPTH = 20
