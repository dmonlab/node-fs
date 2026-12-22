package com.dmonlab.nodefs.data.model

import com.dmonlab.nodefs.data.FileClassifier

enum class FileKind(val label: String) {
    FOLDER("Folder"),
    IMAGE("Image"),
    VIDEO("Video"),
    AUDIO("Audio"),
    PDF("PDF"),
    DOCUMENT("Document"),
    ARCHIVE("Archive"),
    TEXT("Text & code"),
    APK("App"),
    OTHER("File"),
}

enum class FileFilter(val label: String) {
    ALL("All"),
    UNSORTED("Unsorted"),
    PDFS("PDFs"),
    IMAGES("Images"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Docs"),
    ARCHIVES("Archives"),
    TEXT("Text"),
    APPS("APKs"),
    FOLDERS("Folders"),
    PINNED("Pinned"),
}

enum class SortField(val label: String) {
    NAME("Name"),
    MODIFIED("Date modified"),
    SIZE("Size"),
    TYPE("File type"),
}

enum class SortDirection { ASCENDING, DESCENDING }

data class SortOrder(
    val field: SortField = SortField.NAME,
    val direction: SortDirection = SortDirection.ASCENDING,
)

enum class ViewMode { LIST, GRID }

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

enum class TimestampFormat(val label: String) {
    EXACT_TIME("Exact time"),
    RELATIVE("Relative"),
    DATE_ONLY("Date only"),
}

enum class MaterialYouStyle(val label: String) {
    SYSTEM("System default"),
    TONAL_SPOT("Tonal spot"),
    VIBRANT("Vibrant"),
    EXPRESSIVE("Expressive"),
}

enum class RefreshControls(val label: String) {
    BOTH("Both"),
    PULL_ONLY("Pull only"),
    BUTTON_ONLY("Button only"),
}

data class BrowseTab(
    val id: Long,
    val stack: List<BrowsePlace>,
) {
    val key: String get() = (stack.lastOrNull() ?: BrowsePlace.Home).let { place ->
        when (place) {
            BrowsePlace.Home -> "home"
            is BrowsePlace.Directory -> place.path
            is BrowsePlace.Category -> place.category.name
        }
    }
}

data class RecentLocation(
    val kind: String,
    val value: String,
    val title: String,
) {
    val key: String get() = "$kind:$value"
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val materialYouStyle: MaterialYouStyle = MaterialYouStyle.SYSTEM,
    val viewMode: ViewMode = ViewMode.LIST,
    val sortOrder: SortOrder = SortOrder(),
    val timestampFormat: TimestampFormat = TimestampFormat.DATE_ONLY,
    val refreshControls: RefreshControls = RefreshControls.PULL_ONLY,
    val showHiddenFiles: Boolean = false,
    val recentLocations: List<RecentLocation> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val heroDismissed: Boolean = false,
)

enum class QuickCategory(val title: String) {
    DOWNLOADS("Downloads"),
    IMAGES("Images"),
    DOCUMENTS("Documents"),
    AUDIO("Audio"),
    ARCHIVES("Archives"),
    TRASH("Trash");

    val isVirtualCollection: Boolean
        get() = this == IMAGES || this == DOCUMENTS || this == AUDIO || this == ARCHIVES

    companion object {
        fun fromName(value: String?): QuickCategory? = entries.firstOrNull { it.name == value }
    }
}

/**
 * One item in a local folder, a virtual collection, or a remote backend.
 * For local items [remoteId] is null. For cloud-drive items [path] can be an opaque document URI.
 */
data class FileEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val kind: FileKind = FileClassifier.kindFor(name, isDirectory),
    val remoteId: Long? = null,
) {
    val key: String
        get() = if (remoteId == null) "local:$path" else "remote:$remoteId:$path"
}

data class StorageRoot(
    val id: String,
    val label: String,
    val path: String,
    val isPrimary: Boolean,
    val removable: Boolean,
    val totalBytes: Long,
    val freeBytes: Long,
) {
    val usedFraction: Float
        get() = if (totalBytes <= 0L) 0f else ((totalBytes - freeBytes).coerceAtLeast(0L).toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
}

data class CategorySummary(
    val counts: Map<QuickCategory, Int> = emptyMap(),
    val sizes: Map<QuickCategory, Long> = emptyMap(),
    val truncated: Boolean = false,
)

sealed interface BrowsePlace {
    data object Home : BrowsePlace
    data class Directory(val path: String) : BrowsePlace
    data class Category(val category: QuickCategory) : BrowsePlace
}

data class Bookmark(
    val id: Long = 0L,
    val name: String,
    val path: String,
    val remoteId: Long? = null,
    val parentPath: String? = null,
    val isDirectory: Boolean = true,
    val kind: FileKind = if (isDirectory) FileKind.FOLDER else FileKind.OTHER,
    val createdAt: Long = 0L,
) {
    val key: String
        get() = if (remoteId == null) "local:$path" else "remote:$remoteId:$path"
}

data class TrashItem(
    val id: Long,
    val name: String,
    val originalPath: String,
    val trashPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val deletedAt: Long,
)

data class FileProperties(
    val name: String,
    val format: String,
    val sizeBytes: Long,
    val path: String,
    val modifiedAt: Long,
    val permissions: String,
    val checksums: Map<String, String> = emptyMap(),
    val itemCount: Int? = null,
    val isDirectory: Boolean = false,
)

data class ApkInfo(
    val label: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val permissions: List<String>,
    val sizeBytes: Long,
    val signatures: List<ApkSignatureInfo> = emptyList(),
)

data class ApkSignatureInfo(
    val scheme: String,
    val subject: String = "",
    val issuer: String = "",
    val sha256: String = "",
    val validFrom: Long = 0L,
    val validTo: Long = 0L,
)

data class RemoteCrumb(
    val label: String,
    val path: String,
)
