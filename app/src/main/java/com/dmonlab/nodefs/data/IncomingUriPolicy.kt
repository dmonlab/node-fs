package com.dmonlab.nodefs.data

import java.util.Locale

/**
 * Decides which URIs handed to Node FS by other apps (VIEW / SEND / SEND_MULTIPLE) may be read.
 *
 * Node FS's activity is exported and runs with All files access, so it must not act as a
 * confused deputy that copies arbitrary paths into public storage on behalf of a caller:
 * - `file://` URIs are refused outright. Since Android 7 apps can't legitimately share them, and
 *   honoring them would let any app read anything Node FS can read (including its own private
 *   data) by asking it to "open" the path.
 * - `content://` URIs served by Node FS's own providers are refused too, because the app can open
 *   its own non-exported FileProvider without any grant.
 *
 * Kept free of Android types so it can be unit tested on the JVM.
 */
internal object IncomingUriPolicy {
    /** Returns null when the URI may be opened through the ContentResolver, otherwise a reason. */
    fun rejectionReason(scheme: String?, authority: String?, ownPackage: String): String? {
        when (scheme?.lowercase(Locale.ROOT)) {
            "content" -> Unit
            "file" -> return "Files must be shared through another app's share sheet, not as a file path."
            else -> return "This kind of link can't be opened as a file."
        }
        // Authorities may carry a user prefix for cross-profile URIs, e.g. content://10@authority/...
        val host = authority?.substringAfterLast('@')?.trim()?.lowercase(Locale.ROOT)
        if (host.isNullOrEmpty()) return "The shared link is missing its provider."
        val own = ownPackage.trim().lowercase(Locale.ROOT)
        if (own.isNotEmpty() && (host == own || host.startsWith("$own."))) {
            return "Node FS can't import its own private files."
        }
        return null
    }
}
