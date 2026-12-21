package com.dmonlab.lattice.data.remote

import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.KeyFactory
import java.security.Provider
import java.security.Security

/**
 * Android ships a stripped built-in BouncyCastle provider named "BC" that lacks modern algorithms
 * such as X25519 and Ed25519. SSHJ (SFTP) asks the JCA for "X25519"/"Ed25519" from provider "BC"
 * and fails with `no such algorithm: X25519 for provider BC` on servers that negotiate Curve25519.
 * Replacing that in-process provider with the bundled full BouncyCastle provider fixes SSH key
 * exchange and Ed25519 host keys without affecting other apps or system services.
 */
object LatticeSecurity {
    private const val BOUNCY_CASTLE = "BC"

    @Synchronized
    fun installBouncyCastle() {
        val existing = Security.getProvider(BOUNCY_CASTLE)
        if (existing != null && supportsModernAlgorithms(existing)) return
        if (existing != null) Security.removeProvider(BOUNCY_CASTLE)
        Security.addProvider(BouncyCastleProvider())
    }

    private fun supportsModernAlgorithms(provider: Provider): Boolean =
        runCatching { KeyFactory.getInstance("X25519", provider) }.isSuccess
}
