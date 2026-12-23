package com.dmonlab.nodefs.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class IncomingResult(
    val folderPath: String,
    val previewPath: String?,
    val message: String,
)

/**
 * Handles "Open with" (ACTION_VIEW) and share-target (ACTION_SEND / ACTION_SEND_MULTIPLE) intents.
 * Incoming streams are copied into a user-visible `Downloads/Node FS Inbox` folder when storage
 * access is available (otherwise the app's external inbox), so they behave like real files that
 * can be edited, queued, pinned and shared again.
 */
class IncomingHandler(private val context: Context) {
    private val resolver = context.applicationContext.contentResolver
    private val inbox: File
        get() {
            val publicInbox = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), INBOX_NAME)
            if (isWritableDirectory(publicInbox)) return publicInbox
            val fallback = File(context.getExternalFilesDir(null) ?: context.filesDir, INBOX_NAME)
            if (!fallback.exists()) fallback.mkdirs()
            return fallback
        }

    fun handle(intent: Intent?): Result<IncomingResult?> = runCatching {
        if (intent == null) return@runCatching null
        when (intent.action) {
            Intent.ACTION_VIEW -> handleView(intent)
            Intent.ACTION_SEND -> handleSend(intent)
            Intent.ACTION_SEND_MULTIPLE -> handleSendMultiple(intent)
            else -> null
        }
    }

    private fun handleView(intent: Intent): IncomingResult? {
        val uri = intent.data ?: firstStream(intent) ?: return null
        val target = copyToInbox(uri, intent.type) ?: return null
        return IncomingResult(
            folderPath = target.parentFile?.absolutePath ?: inbox.absolutePath,
            previewPath = target.absolutePath,
            message = "Opened ${target.name} from another app",
        )
    }

    private fun handleSend(intent: Intent): IncomingResult? {
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
        val stream = firstStream(intent)
        if (stream != null) {
            val target = copyToInbox(stream, intent.type) ?: return null
            return IncomingResult(target.parentFile?.absolutePath ?: inbox.absolutePath, target.absolutePath, "Saved ${target.name} to Inbox")
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (text.isNullOrEmpty() && subject.isEmpty()) return null
        val folder = inbox
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val preferred = if (subject.isNotBlank()) "${subject.take(60)}.md" else "Shared note $stamp.md"
        val target = FileOps.uniqueChild(folder, preferred, isDirectory = false)
        val body = buildString {
            if (subject.isNotBlank()) append("# ").append(subject).append("\n\n")
            append(text.orEmpty())
            if (!text.orEmpty().endsWith("\n")) append('\n')
        }
        target.writeText(body, Charsets.UTF_8)
        return IncomingResult(folder.absolutePath, target.absolutePath, "Saved shared text as ${target.name}")
    }

    private fun handleSendMultiple(intent: Intent): IncomingResult? {
        val uris = streamList(intent)
        if (uris.isEmpty()) return handleSend(intent)
        val saved = mutableListOf<File>()
        val failures = mutableListOf<String>()
        for (uri in uris) {
            runCatching { copyToInbox(uri, intent.type) }
                .onSuccess { file -> if (file != null) saved.add(file) }
                .onFailure { error -> failures.add(error.message ?: "copy failed") }
        }
        if (saved.isEmpty()) {
            throw IOException(failures.firstOrNull() ?: "No files were shared.")
        }
        val message = if (failures.isEmpty()) {
            "Saved ${saved.size} file${if (saved.size == 1) "" else "s"} to Inbox"
        } else {
            "Saved ${saved.size} of ${uris.size} files to Inbox"
        }
        return IncomingResult(saved.first().parentFile?.absolutePath ?: inbox.absolutePath, saved.first().absolutePath, message)
    }

    private fun copyToInbox(uri: Uri, mimeTypeHint: String?): File? {
        // Only content:// URIs from other apps are accepted; see IncomingUriPolicy for why file://
        // paths and Node FS's own providers are refused.
        IncomingUriPolicy.rejectionReason(uri.scheme, uri.authority, context.packageName)?.let { reason ->
            throw IOException(reason)
        }
        val source = resolver.openInputStream(uri) ?: throw IOException("The other app didn't provide file data.")
        source.use { input ->
            val folder = inbox
            val displayName = displayName(uri, mimeTypeHint)
            val target = FileOps.uniqueChild(folder, displayName, isDirectory = false)
            try {
                FileOutputStream(target).use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
            } catch (error: Throwable) {
                target.delete()
                throw error
            }
            return target
        }
    }

    private fun displayName(uri: Uri, mimeTypeHint: String?): String {
        var name: String? = null
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) name = cursor.getString(index)
                }
            }
        }
        if (name.isNullOrBlank()) name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
        var safe = FileOps.sanitizeFileName(name ?: "shared-${System.currentTimeMillis()}.bin", isDirectory = false)
        if (!safe.contains('.')) {
            val mime = mimeTypeHint ?: runCatching { resolver.getType(uri) }.getOrNull()
            val extension = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            if (!extension.isNullOrBlank()) safe = "$safe.$extension"
        }
        return safe
    }

    private fun firstStream(intent: Intent): Uri? {
        val direct = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (direct != null) return direct
        val clip = intent.clipData
        if (clip != null && clip.itemCount > 0) return clip.getItemAt(0).uri
        return null
    }

    private fun streamList(intent: Intent): List<Uri> {
        val direct: List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }
        if (direct.isNotEmpty()) return direct
        val clip = intent.clipData ?: return emptyList()
        return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
    }

    private fun isWritableDirectory(dir: File): Boolean {
        return try {
            if (!dir.exists() && !dir.mkdirs()) return false
            val probe = File(dir, ".probe-${System.nanoTime()}")
            probe.createNewFile().also { probe.delete() }
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        const val INBOX_NAME = "Node FS Inbox"
    }
}
