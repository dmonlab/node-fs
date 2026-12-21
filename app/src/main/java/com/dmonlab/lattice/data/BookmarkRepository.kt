package com.dmonlab.lattice.data

import com.dmonlab.lattice.data.db.BookmarkDao
import com.dmonlab.lattice.data.db.BookmarkEntity
import com.dmonlab.lattice.data.model.Bookmark
import com.dmonlab.lattice.data.model.FileKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class BookmarkRepository(private val dao: BookmarkDao) {
    val bookmarks: Flow<List<Bookmark>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    /** Pins an item. Returns true when it was newly added; false if it was already pinned. */
    suspend fun add(
        name: String,
        path: String,
        remoteId: Long? = null,
        parentPath: String? = null,
        isDirectory: Boolean = true,
        kind: FileKind = if (isDirectory) FileKind.FOLDER else FileKind.OTHER,
    ): Boolean {
        if (dao.find(path, remoteId) != null) return false
        dao.insert(
            BookmarkEntity(
                name = name,
                path = path,
                remoteId = remoteId,
                parentPath = parentPath,
                isDirectory = isDirectory,
                kind = kind.name,
                createdAt = System.currentTimeMillis(),
            ),
        )
        return true
    }

    suspend fun removeByTarget(path: String, remoteId: Long? = null): Boolean {
        val existing = dao.find(path, remoteId) ?: return false
        dao.deleteById(existing.id)
        return true
    }

    /** Returns true when the item is pinned after toggling. */
    suspend fun toggle(
        name: String,
        path: String,
        remoteId: Long? = null,
        parentPath: String? = null,
        isDirectory: Boolean = true,
        kind: FileKind = if (isDirectory) FileKind.FOLDER else FileKind.OTHER,
    ): Boolean {
        if (removeByTarget(path, remoteId)) return false
        add(name, path, remoteId, parentPath, isDirectory, kind)
        return true
    }

    suspend fun remove(id: Long) {
        dao.deleteById(id)
    }
}

fun BookmarkEntity.toDomain(): Bookmark = Bookmark(
    id = id,
    name = name,
    path = path,
    remoteId = remoteId,
    parentPath = parentPath,
    isDirectory = isDirectory,
    kind = FileKind.entries.firstOrNull { it.name == kind } ?: if (isDirectory) FileKind.FOLDER else FileKind.OTHER,
    createdAt = createdAt,
)
