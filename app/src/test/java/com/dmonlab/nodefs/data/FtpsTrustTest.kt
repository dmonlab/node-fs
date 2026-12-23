package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.remote.FtpBackend
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.net.ssl.X509TrustManager

class FtpsTrustTest {
    @Test
    fun ftpsClientUsesPlatformTrustAnchorsAndHostnameVerification() {
        val client = FtpBackend.secureClient()
        val trustManager = client.trustManager
        assertTrue(trustManager is X509TrustManager)
        // Commons Net's default (date-only) trust manager accepts any issuer and reports none;
        // the platform trust manager is backed by the system CA store.
        assertTrue((trustManager as X509TrustManager).acceptedIssuers.isNotEmpty())
        assertNotNull(client.hostnameVerifier)
    }
}
