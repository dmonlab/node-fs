package com.dmonlab.nodefs.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingUriPolicyTest {
    private val pkg = "com.dmonlab.nodefs"

    @Test
    fun acceptsContentUrisFromOtherProviders() {
        assertNull(IncomingUriPolicy.rejectionReason("content", "com.android.providers.downloads.documents", pkg))
        assertNull(IncomingUriPolicy.rejectionReason("CONTENT", "media", pkg))
        assertNull(IncomingUriPolicy.rejectionReason("content", "10@com.google.android.apps.photos.contentprovider", pkg))
    }

    @Test
    fun rejectsFileUris() {
        assertNotNull(IncomingUriPolicy.rejectionReason("file", null, pkg))
        assertNotNull(IncomingUriPolicy.rejectionReason("FILE", "", pkg))
    }

    @Test
    fun rejectsOtherOrMissingSchemes() {
        assertNotNull(IncomingUriPolicy.rejectionReason(null, "media", pkg))
        assertNotNull(IncomingUriPolicy.rejectionReason("http", "example.com", pkg))
        assertNotNull(IncomingUriPolicy.rejectionReason("android.resource", pkg, pkg))
    }

    @Test
    fun rejectsContentWithoutAuthority() {
        assertNotNull(IncomingUriPolicy.rejectionReason("content", null, pkg))
        assertNotNull(IncomingUriPolicy.rejectionReason("content", "  ", pkg))
    }

    @Test
    fun rejectsOwnProviders() {
        assertNotNull(IncomingUriPolicy.rejectionReason("content", "com.dmonlab.nodefs.fileprovider", pkg))
        assertNotNull(IncomingUriPolicy.rejectionReason("content", "COM.DMONLAB.NODEFS.FileProvider", pkg))
        assertNotNull(IncomingUriPolicy.rejectionReason("content", "0@com.dmonlab.nodefs.fileprovider", pkg))
        assertNotNull(IncomingUriPolicy.rejectionReason("content", "com.dmonlab.nodefs", pkg))
        // Debug builds use an applicationId suffix.
        assertNotNull(
            IncomingUriPolicy.rejectionReason("content", "com.dmonlab.nodefs.debug.fileprovider", "com.dmonlab.nodefs.debug"),
        )
    }

    @Test
    fun doesNotTreatSimilarPrefixAsOwnProvider() {
        assertNull(IncomingUriPolicy.rejectionReason("content", "com.dmonlab.nodefsextra.provider", pkg))
        assertEquals(null, IncomingUriPolicy.rejectionReason("content", "com.dmonlab.other", pkg))
    }
}
