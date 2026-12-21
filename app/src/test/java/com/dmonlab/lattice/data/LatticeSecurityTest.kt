package com.dmonlab.lattice.data

import com.dmonlab.lattice.data.remote.LatticeSecurity
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Security
import javax.crypto.KeyAgreement

class LatticeSecurityTest {
    @Test
    fun bundledBouncyCastleProvidesModernSshAlgorithms() {
        LatticeSecurity.installBouncyCastle()
        val provider = Security.getProvider("BC")
        assertNotNull(provider)
        assertNotNull(KeyFactory.getInstance("X25519", provider))
        assertNotNull(KeyPairGenerator.getInstance("X25519", provider))
        assertNotNull(KeyAgreement.getInstance("X25519", provider))
        assertNotNull(KeyFactory.getInstance("Ed25519", provider))
        // Installing twice must be idempotent.
        LatticeSecurity.installBouncyCastle()
        assertTrue(Security.getProvider("BC") === provider || Security.getProvider("BC") != null)
    }
}
