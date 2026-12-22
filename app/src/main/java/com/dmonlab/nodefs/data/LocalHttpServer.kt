package com.dmonlab.nodefs.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Small dependency-free HTTP/WebDAV server for sharing a local folder on the LAN.
 * Supports GET/HEAD, PROPFIND (depth 0/1), OPTIONS and, when [readOnly] is false, PUT, DELETE
 * and MKCOL. Optional HTTP Basic authentication and path traversal protection are built in.
 */
class LocalHttpServer(
    private val root: File,
    port: Int = DEFAULT_PORT,
    private val username: String = "",
    private val password: String = "",
    private val readOnly: Boolean = true,
) : AutoCloseable {
    private val running = AtomicBoolean(false)
    private val socket = ServerSocket(port, 16, InetAddress.getByName("0.0.0.0"))
    private val workers = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "nodefs-local-http").apply { isDaemon = true }
    }
    private var acceptThread: Thread? = null

    val port: Int get() = socket.localPort

    fun start() {
        if (!running.compareAndSet(false, true)) return
        acceptThread = Thread({
            while (running.get()) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                workers.execute { serve(client) }
            }
        }, "nodefs-local-http-accept").apply {
            isDaemon = true
            start()
        }
    }

    override fun close() {
        running.set(false)
        runCatching { socket.close() }
        workers.shutdownNow()
    }

    private fun serve(client: Socket) {
        client.use { socket ->
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            val request = try {
                parseRequest(input)
            } catch (_: Throwable) {
                writeResponse(output, 400, "Bad Request", "text/plain", "Bad request".toByteArray())
                return
            } ?: return
            try {
                if (!authorized(request)) {
                    output.write(("HTTP/1.1 401 Unauthorized\r\n" +
                        "WWW-Authenticate: Basic realm=\"Node FS\"\r\n" +
                        "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray())
                    output.flush()
                    return
                }
                handle(request, input, output)
            } catch (_: Throwable) {
                runCatching { writeResponse(output, 500, "Internal Server Error", "text/plain", "Internal error".toByteArray()) }
            }
        }
    }

    private data class Request(
        val method: String,
        val rawPath: String,
        val headers: Map<String, String>,
    )

    private fun parseRequest(input: InputStream): Request? {
        val requestLine = readLine(input) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        val method = parts[0].uppercase(Locale.US)
        val target = parts[1].substringBefore('?')
        val headers = mutableMapOf<String, String>()
        var lineCount = 0
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            if (++lineCount > 100) throw IOException("Too many headers")
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase(Locale.US)] = line.substring(colon + 1).trim()
            }
        }
        return Request(method, target, headers)
    }

    private fun readLine(input: InputStream): String? {
        val buffer = StringBuilder()
        while (true) {
            val value = input.read()
            if (value == -1) return if (buffer.isEmpty()) null else buffer.toString()
            if (value == '\n'.code) {
                if (buffer.endsWith("\r")) buffer.deleteCharAt(buffer.length - 1)
                return buffer.toString()
            }
            if (buffer.length > 8192) throw IOException("Header too long")
            buffer.append(value.toChar())
        }
    }

    private fun authorized(request: Request): Boolean {
        if (username.isBlank() && password.isBlank()) return true
        val header = request.headers["authorization"] ?: return false
        if (!header.startsWith("Basic ", ignoreCase = true)) return false
        val decoded = runCatching { String(Base64.getDecoder().decode(header.substring(6).trim()), Charsets.UTF_8) }.getOrNull() ?: return false
        val expected = "$username:$password"
        return java.security.MessageDigest.isEqual(decoded.toByteArray(Charsets.UTF_8), expected.toByteArray(Charsets.UTF_8))
    }

    private fun handle(request: Request, input: InputStream, output: OutputStream) {
        val relative = runCatching { URLDecoder.decode(request.rawPath, "UTF-8") }.getOrNull()
            ?: return writeResponse(output, 400, "Bad Request", "text/plain", "Bad path".toByteArray())
        val target = resolve(relative) ?: return writeResponse(output, 403, "Forbidden", "text/plain", "Forbidden".toByteArray())
        if (!target.exists() && request.method != "PUT" && request.method != "MKCOL") {
            return writeResponse(output, 404, "Not Found", "text/plain", "Not found".toByteArray())
        }
        when (request.method) {
            "OPTIONS" -> {
                val allow = if (readOnly) "OPTIONS, GET, HEAD, PROPFIND" else "OPTIONS, GET, HEAD, PROPFIND, PUT, DELETE, MKCOL"
                writeResponse(output, 200, "OK", "text/plain", ByteArray(0), mapOf("DAV" to "1", "Allow" to allow))
            }
            "GET" -> serveGet(target, output, includeBody = true)
            "HEAD" -> serveGet(target, output, includeBody = false)
            "PROPFIND" -> servePropfind(target, request, output)
            "PUT" -> {
                if (readOnly) return writeResponse(output, 403, "Forbidden", "text/plain", "Read-only server".toByteArray())
                if (target.isDirectory) return writeResponse(output, 409, "Conflict", "text/plain", "Target is a folder".toByteArray())
                val length = request.headers["content-length"]?.toLongOrNull() ?: 0L
                val existed = target.exists()
                target.parentFile?.let { parent -> if (!parent.exists() && !parent.mkdirs()) return writeResponse(output, 500, "Internal Server Error", "text/plain", "Could not create folder".toByteArray()) }
                val temp = File(target.parentFile, ".${target.name}.${System.nanoTime()}.part")
                try {
                    FileOutputStream(temp).use { out -> copyLimited(input, out, length) }
                    FileOps.movePath(temp, target)
                } catch (error: Throwable) {
                    temp.delete()
                    throw error
                }
                writeResponse(output, if (existed) 204 else 201, if (existed) "No Content" else "Created", "text/plain", ByteArray(0))
            }
            "DELETE" -> {
                if (readOnly) return writeResponse(output, 403, "Forbidden", "text/plain", "Read-only server".toByteArray())
                if (target.canonicalFile == root.canonicalFile) return writeResponse(output, 403, "Forbidden", "text/plain", "Cannot delete the shared root".toByteArray())
                if (!FileOps.existsNoFollow(target)) return writeResponse(output, 404, "Not Found", "text/plain", "Not found".toByteArray())
                FileOps.deletePathRecursively(target)
                writeResponse(output, 204, "No Content", "text/plain", ByteArray(0))
            }
            "MKCOL" -> {
                if (readOnly) return writeResponse(output, 403, "Forbidden", "text/plain", "Read-only server".toByteArray())
                if (target.exists()) return writeResponse(output, 405, "Method Not Allowed", "text/plain", "Already exists".toByteArray())
                if (!target.mkdirs()) return writeResponse(output, 500, "Internal Server Error", "text/plain", "Could not create folder".toByteArray())
                writeResponse(output, 201, "Created", "text/plain", ByteArray(0))
            }
            else -> writeResponse(output, 405, "Method Not Allowed", "text/plain", "Method not allowed".toByteArray())
        }
    }

    private fun resolve(requestPath: String): File? {
        val decoded = requestPath.replace('\\', '/')
        val parts = decoded.split('/').filter { it.isNotEmpty() }
        if (parts.any { it == ".." || it == "." }) return null
        val rootCanonical = root.canonicalFile
        val target = if (parts.isEmpty()) rootCanonical else File(rootCanonical, parts.joinToString("/")).canonicalFile
        return if (target == rootCanonical || target.path.startsWith(rootCanonical.path + File.separator)) target else null
    }

    private fun serveGet(target: File, output: OutputStream, includeBody: Boolean) {
        if (target.isDirectory) {
            val html = directoryListing(target).toByteArray(Charsets.UTF_8)
            writeResponse(
                output,
                200,
                "OK",
                "text/html; charset=utf-8",
                if (includeBody) html else ByteArray(0),
                contentLengthOverride = html.size.toLong(),
            )
            return
        }
        val length = target.length()
        val mime = FileClassifier.mimeTypeFor(target.name)
        output.write(("HTTP/1.1 200 OK\r\n" +
            "Content-Type: $mime\r\n" +
            "Content-Length: $length\r\n" +
            "Connection: close\r\n\r\n").toByteArray())
        if (includeBody) {
            FileInputStream(target).use { input -> input.copyTo(output, 64 * 1024) }
        }
        output.flush()
    }

    private fun directoryListing(dir: File): String {
        val relative = dir.canonicalFile.relativeTo(root.canonicalFile).invariantSeparatorsPath
        val baseHref = if (relative.isEmpty()) "/" else "/" + relative.split('/').joinToString("/") { encode(it) } + "/"
        val children = dir.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }).orEmpty()
        return buildString {
            append("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'><title>Node FS share</title>")
            append("<h1>Node FS share · ").append(relative.ifEmpty { "/" }).append("</h1><ul>")
            if (relative.isNotEmpty()) append("<li><a href=\"../\">../</a></li>")
            children.forEach { child ->
                val name = if (child.isDirectory) child.name + "/" else child.name
                append("<li><a href=\"").append(baseHref).append(encode(child.name)).append(if (child.isDirectory) "/" else "").append("\">")
                    .append(name.replace("<", "&lt;").replace(">", "&gt;")).append("</a>")
                if (!child.isDirectory) append(" <small>").append(FileFormats.formatSize(child.length())).append("</small>")
                append("</li>")
            }
            append("</ul>")
        }
    }

    private fun servePropfind(target: File, request: Request, output: OutputStream) {
        val depth = request.headers["depth"]?.trim().takeIf { it == "0" } ?: "1"
        val responses = StringBuilder()
        appendPropfindResponse(responses, target)
        if (depth == "1" && target.isDirectory) {
            target.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })?.forEach { child ->
                appendPropfindResponse(responses, child)
            }
        }
        val xml = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<D:multistatus xmlns:D=\"DAV:\">")
            append(responses)
            append("</D:multistatus>")
        }.toByteArray(Charsets.UTF_8)
        writeResponse(output, 207, "Multi-Status", "application/xml; charset=utf-8", xml)
    }

    private fun appendPropfindResponse(builder: StringBuilder, file: File) {
        val relative = file.canonicalFile.relativeTo(root.canonicalFile).invariantSeparatorsPath
        val href = if (relative.isEmpty()) "/" else "/" + relative.split('/').joinToString("/") { encode(it) } + if (file.isDirectory) "/" else ""
        builder.append("<D:response><D:href>").append(href.replace("&", "&amp;").replace("<", "&lt;")).append("</D:href>")
        builder.append("<D:propstat><D:prop>")
        builder.append("<D:displayname>").append(file.name.ifEmpty { "/" }.replace("&", "&amp;").replace("<", "&lt;")).append("</D:displayname>")
        if (file.isDirectory) {
            builder.append("<D:resourcetype><D:collection/></D:resourcetype>")
        } else {
            builder.append("<D:resourcetype/>")
            builder.append("<D:getcontentlength>").append(file.length()).append("</D:getcontentlength>")
            builder.append("<D:getcontenttype>").append(FileClassifier.mimeTypeFor(file.name)).append("</D:getcontenttype>")
        }
        builder.append("<D:getlastmodified>").append(httpDate(file.lastModified())).append("</D:getlastmodified>")
        builder.append("</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>")
    }

    private fun writeResponse(
        output: OutputStream,
        code: Int,
        message: String,
        contentType: String,
        body: ByteArray,
        extraHeaders: Map<String, String> = emptyMap(),
        contentLengthOverride: Long? = null,
    ) {
        val length = contentLengthOverride ?: body.size.toLong()
        val builder = StringBuilder()
        builder.append("HTTP/1.1 ").append(code).append(' ').append(message).append("\r\n")
        builder.append("Content-Type: ").append(contentType).append("\r\n")
        builder.append("Content-Length: ").append(length).append("\r\n")
        builder.append("Connection: close\r\n")
        extraHeaders.forEach { (key, value) -> builder.append(key).append(": ").append(value).append("\r\n") }
        builder.append("\r\n")
        output.write(builder.toString().toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun copyLimited(input: InputStream, output: OutputStream, length: Long) {
        var remaining = length
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read <= 0) break
            output.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun httpDate(timestamp: Long): String {
        val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("GMT")
        val safe = if (timestamp > 0L) timestamp else System.currentTimeMillis()
        return format.format(Date(safe))
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        const val DEFAULT_PORT = 8080
    }
}
