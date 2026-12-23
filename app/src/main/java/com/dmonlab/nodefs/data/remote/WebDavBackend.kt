package com.dmonlab.nodefs.data.remote

import com.dmonlab.nodefs.data.FileClassifier
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.net.URI
import java.net.URLDecoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * WebDAV client for Nextcloud, ownCloud, NAS boxes and other DAV servers. Works with plain HTTP
 * (for local NAS) or HTTPS (default) and Basic authentication.
 */
class WebDavBackend(
    host: String,
    port: Int,
    useTls: Boolean,
    username: String,
    password: String,
) : RemoteBackend {
    private val scheme = if (useTls) "https" else "http"
    private val hostName = host.trim().removePrefix("[").removeSuffix("]")
    private val port = port
    private val authorization: String? =
        if (username.isNotEmpty() || password.isNotEmpty()) Credentials.basic(username, password, Charsets.UTF_8) else null

    private data class DavResponse(
        val href: String = "",
        val displayName: String? = null,
        val isCollection: Boolean = false,
        val size: Long = 0L,
        val modified: Long = 0L,
    )

    override fun list(path: String): List<RemoteItem> {
        val requestPath = normalizeRemotePath(path)
        val url = buildUrl(requestPath, collection = true)
        propfind(url).use { response ->
            if (response.code != 207 && response.code != 200) throw webDavError(response)
            val xml = response.body?.string().orEmpty()
            return parseResponses(xml, response.request.url, requestPath)
        }
    }

    private fun propfind(url: HttpUrl): Response = executeWithSafeRedirects(url) { currentUrl ->
        Request.Builder()
            .url(currentUrl)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
            .header("Depth", "1")
            .apply { authorization?.let { header("Authorization", it) } }
            .build()
    }

    private fun executeWithSafeRedirects(initialUrl: HttpUrl, buildRequest: (HttpUrl) -> Request): Response {
        var currentUrl = initialUrl
        var redirects = 0
        while (true) {
            val response = sharedClient.newCall(buildRequest(currentUrl)).execute()
            if (response.code !in REDIRECT_CODES) return response
            val location = response.header("Location")
            response.close()
            if (redirects >= MAX_REDIRECTS) {
                throw IOException("WebDAV server returned too many redirects.")
            }
            currentUrl = validateRedirectTarget(currentUrl, location)
            redirects++
        }
    }

    private fun parseResponses(xml: String, baseUrl: HttpUrl, requestPath: String): List<RemoteItem> {
        if (xml.isBlank()) return emptyList()
        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        parser.setInput(StringReader(xml))
        val items = mutableListOf<RemoteItem>()
        var current: DavResponse? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "response" -> current = DavResponse()
                    "collection" -> current?.let { current = it.copy(isCollection = true) }
                    "href" -> current?.let { current = it.copy(href = parser.nextText().trim()) }
                    "displayname" -> current?.let { current = it.copy(displayName = parser.nextText().trim()) }
                    "getcontentlength" -> current?.let {
                        val value = parser.nextText().trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                        current = it.copy(size = value)
                    }
                    "getlastmodified" -> current?.let {
                        current = it.copy(modified = parseHttpDate(parser.nextText().trim()))
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name == "response") {
                    current?.let { dav -> toRemoteItem(dav, baseUrl, requestPath)?.let(items::add) }
                    current = null
                }
            }
            event = parser.next()
        }
        return items
    }

    private fun toRemoteItem(dav: DavResponse, baseUrl: HttpUrl, requestPath: String): RemoteItem? {
        if (dav.href.isBlank()) return null
        val remotePath = hrefToRemotePath(dav.href, baseUrl) ?: return null
        if (remotePath == normalizeRemotePath(requestPath)) return null
        val name = dav.displayName?.takeIf { it.isNotBlank() }
            ?: remotePath.substringAfterLast('/').takeIf { it.isNotBlank() }
            ?: return null
        return RemoteItem(
            path = remotePath,
            name = name,
            isDirectory = dav.isCollection,
            size = if (dav.isCollection) 0L else dav.size,
            lastModified = dav.modified,
            kind = FileClassifier.kindFor(name, dav.isCollection),
        )
    }

    private fun hrefToRemotePath(href: String, baseUrl: HttpUrl): String? {
        val rawPath: String = when {
            href.startsWith("http://", ignoreCase = true) || href.startsWith("https://", ignoreCase = true) -> {
                runCatching { URI(href).rawPath }.getOrNull() ?: return null
            }
            href.startsWith("/") -> href.substringBefore('?').substringBefore('#')
            else -> {
                val resolved = baseUrl.resolve(href) ?: return null
                resolved.encodedPath
            }
        }
        val decoded = rawPath.split('/').joinToString("/") { segment ->
            runCatching { URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8") }.getOrDefault(segment)
        }
        return normalizeRemotePath(decoded)
    }

    override fun download(path: String, target: File) {
        val url = buildUrl(normalizeRemotePath(path), collection = false)
        target.parentFile?.mkdirs()
        try {
            executeWithSafeRedirects(url) { currentUrl ->
                Request.Builder()
                    .url(currentUrl)
                    .get()
                    .apply { authorization?.let { header("Authorization", it) } }
                    .build()
            }.use { response ->
                if (!response.isSuccessful) throw webDavError(response)
                val body = response.body ?: throw IOException("The WebDAV server returned an empty response.")
                body.byteStream().use { input -> target.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) } }
            }
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
    }

    private fun buildUrl(path: String, collection: Boolean): HttpUrl {
        val normalized = normalizeRemotePath(path)
        val segments = normalized.trim('/').split('/').filter { it.isNotEmpty() }
        val builder = HttpUrl.Builder().scheme(scheme).host(hostName).port(port)
        segments.forEach { builder.addPathSegment(it) }
        if (collection || segments.isEmpty()) builder.addPathSegment("")
        return builder.build()
    }

    private fun webDavError(response: Response): IOException = when (response.code) {
        401 -> IOException("Authentication required by the WebDAV server (HTTP 401).")
        403 -> IOException("Access denied by the WebDAV server (HTTP 403).")
        404 -> IOException("Remote folder not found on the WebDAV server (HTTP 404).")
        405, 501 -> IOException("This server doesn't support WebDAV PROPFIND (HTTP ${response.code}). Check the server address and path.")
        else -> IOException("WebDAV request failed (HTTP ${response.code} ${response.message}).")
    }

    private fun parseHttpDate(value: String): Long {
        if (value.isBlank()) return 0L
        return runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
            .recoverCatching { java.time.Instant.parse(value).toEpochMilli() }
            .getOrDefault(0L)
    }

    override fun close() {
        // Shared client; connections are pooled and evicted automatically.
    }

    companion object {
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private const val PROPFIND_BODY =
            """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/><d:displayname/><d:getcontenttype/></d:prop></d:propfind>"""
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val MAX_REDIRECTS = 3

        /**
         * Validates a WebDAV redirect target. Rejects cross-scheme, cross-host or cross-port
         * redirects so credentials are never leaked and HTTPS connections cannot be downgraded.
         */
        internal fun validateRedirectTarget(currentUrl: HttpUrl, location: String?): HttpUrl {
            if (location.isNullOrBlank()) throw IOException("WebDAV server returned a redirect without a location.")
            val next = currentUrl.resolve(location) ?: throw IOException("WebDAV server returned an invalid redirect.")
            if (!next.scheme.equals(currentUrl.scheme, ignoreCase = true) ||
                !next.host.equals(currentUrl.host, ignoreCase = true) ||
                next.port != currentUrl.port
            ) {
                throw IOException("WebDAV server redirected to a different origin. Use the final server address in the connection settings.")
            }
            return next
        }

        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(true)
                .build()
        }
    }
}
