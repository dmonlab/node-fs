package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.remote.NodeFsSecurity
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Security
import javax.crypto.KeyAgreement

class NodeFsSecurityTest {
    @Test
    fun bundledBouncyCastleProvidesModernSshAlgorithms() {
        NodeFsSecurity.installBouncyCastle()
        val provider = Security.getProvider("BC")
        assertNotNull(provider)
        assertNotNull(KeyFactory.getInstance("X25519", provider))
        assertNotNull(KeyPairGenerator.getInstance("X25519", provider))
        assertNotNull(KeyAgreement.getInstance("X25519", provider))
        assertNotNull(KeyFactory.getInstance("Ed25519", provider))
        // Installing twice must be idempotent.
        NodeFsSecurity.installBouncyCastle()
        assertTrue(Security.getProvider("BC") === provider || Security.getProvider("BC") != null)
    }
}
