package com.dmonlab.nodefs.ui.components

import androidx.annotation.DrawableRes
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.FileClassifier
import com.dmonlab.nodefs.data.model.FileKind
import com.dmonlab.nodefs.data.model.OperationType
import com.dmonlab.nodefs.data.model.QuickCategory
import com.dmonlab.nodefs.data.remote.RemoteType

private val codeExtensions = setOf(
    "kt", "kts", "java", "py", "js", "mjs", "cjs", "ts", "tsx", "jsx", "c", "h", "cpp", "cc", "cxx", "hpp",
    "cs", "go", "rs", "rb", "php", "sh", "bash", "zsh", "fish", "bat", "cmd", "ps1", "sql", "html", "htm",
    "css", "scss", "sass", "less", "vue", "svelte", "swift", "dart", "lua", "pl", "r", "gradle", "groovy",
    "json", "xml", "yaml", "yml", "toml", "ini", "cfg", "conf", "properties", "cmake", "mk", "dockerfile",
)

@DrawableRes
fun fileIconRes(kind: FileKind, name: String = ""): Int = when (kind) {
    FileKind.FOLDER -> R.drawable.ic_folder
    FileKind.IMAGE -> R.drawable.ic_image
    FileKind.VIDEO -> R.drawable.ic_video
    FileKind.AUDIO -> R.drawable.ic_audio
    FileKind.PDF -> R.drawable.ic_pdf
    FileKind.DOCUMENT -> R.drawable.ic_description
    FileKind.ARCHIVE -> R.drawable.ic_archive
    FileKind.TEXT -> if (FileClassifier.extensionOf(name) in codeExtensions) R.drawable.ic_code else R.drawable.ic_text
    FileKind.APK -> R.drawable.ic_apk
    FileKind.OTHER -> R.drawable.ic_file
}

@DrawableRes
fun categoryIconRes(category: QuickCategory): Int = when (category) {
    QuickCategory.DOWNLOADS -> R.drawable.ic_download
    QuickCategory.IMAGES -> R.drawable.ic_image
    QuickCategory.DOCUMENTS -> R.drawable.ic_description
    QuickCategory.AUDIO -> R.drawable.ic_audio
    QuickCategory.ARCHIVES -> R.drawable.ic_archive
    QuickCategory.TRASH -> R.drawable.ic_delete
}

@DrawableRes
fun remoteTypeIconRes(type: RemoteType): Int = when (type) {
    RemoteType.SFTP -> R.drawable.ic_terminal
    RemoteType.FTP, RemoteType.FTPS, RemoteType.SMB -> R.drawable.ic_server
    RemoteType.WEBDAV, RemoteType.CLOUD -> R.drawable.ic_cloud
}

@DrawableRes
fun operationIconRes(type: OperationType): Int = when (type) {
    OperationType.COPY -> R.drawable.ic_copy
    OperationType.DUPLICATE -> R.drawable.ic_copy
    OperationType.CUT -> R.drawable.ic_cut
    OperationType.MOVE -> R.drawable.ic_move
    OperationType.RENAME -> R.drawable.ic_edit
    OperationType.DELETE -> R.drawable.ic_delete
    OperationType.COMPRESS -> R.drawable.ic_archive
    OperationType.EXTRACT -> R.drawable.ic_extract
}
