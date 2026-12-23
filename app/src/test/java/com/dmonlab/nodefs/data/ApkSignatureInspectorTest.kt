package com.dmonlab.nodefs.data

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkSignatureInspectorTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun readsV1JarSignatures() {
        val cert = newCertificate()
        val cms = pkcs7(cert)
        val apk = temp.newFile("v1.apk")
        ZipOutputStream(apk.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.write(byteArrayOf(1, 2, 3))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("META-INF/CERT.RSA"))
            zip.write(cms)
            zip.closeEntry()
        }
        val signatures = ApkSignatureInspector.inspect(apk)
        assertEquals(1, signatures.size)
        assertEquals("v1 (JAR)", signatures[0].scheme)
        assertTrue(signatures[0].subject.contains("CN=Node FS Test"))
        assertEquals(fingerprint(cert), signatures[0].sha256)
    }

    @Test
    fun readsV2AndV3SigningBlocks() {
        val cert = newCertificate()
        val v2File = temp.newFile("v2.apk").apply { writeBytes(buildApk(0x7109871a, cert.encoded, v3 = false)) }
        val v2 = ApkSignatureInspector.inspect(v2File)
        assertEquals(1, v2.size)
        assertEquals("v2", v2[0].scheme)
        assertTrue(v2[0].subject.contains("CN=Node FS Test"))
        assertEquals(fingerprint(cert), v2[0].sha256)
        assertTrue(v2[0].validTo > v2[0].validFrom)

        val v3File = temp.newFile("v3.apk").apply { writeBytes(buildApk(0xf05368c0L.toInt(), cert.encoded, v3 = true)) }
        val v3 = ApkSignatureInspector.inspect(v3File)
        assertEquals(1, v3.size)
        assertEquals("v3", v3[0].scheme)
        assertEquals(fingerprint(cert), v3[0].sha256)
    }

    @Test
    fun skipsOversizedV1SignatureEntriesSafely() {
        val apk = temp.newFile("oversized-v1.apk")
        ZipOutputStream(apk.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("META-INF/HUGE.RSA"))
            val chunk = ByteArray(64 * 1024)
            repeat(20) { zip.write(chunk) } // 1.28 MiB > 1 MiB limit
            zip.closeEntry()
        }
        assertTrue(ApkSignatureInspector.inspect(apk).isEmpty())
    }

    @Test
    fun unsignedFileReturnsNoSignatures() {
        val file = temp.newFile("unsigned.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("readme.txt"))
            zip.write("hello".toByteArray())
            zip.closeEntry()
        }
        assertTrue(ApkSignatureInspector.inspect(file).isEmpty())
    }

    private fun newCertificate(): X509Certificate {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val subject = X500Name("CN=Node FS Test, O=dmonlab")
        val now = System.currentTimeMillis()
        val builder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger.valueOf(42),
            Date(now - 86_400_000L),
            Date(now + 365L * 86_400_000L),
            subject,
            keys.public,
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keys.private)
        return JcaX509CertificateConverter().getCertificate(builder.build(signer))
    }

    private fun pkcs7(cert: X509Certificate): ByteArray {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(keys.private)
        val generator = CMSSignedDataGenerator()
        generator.addSignerInfoGenerator(
            JcaSignerInfoGeneratorBuilder(JcaDigestCalculatorProviderBuilder().build()).build(signer, cert),
        )
        generator.addCertificates(JcaCertStore(listOf(JcaX509CertificateHolder(cert))))
        return generator.generate(CMSProcessableByteArray("manifest".toByteArray()), true).encoded
    }

    private fun fingerprint(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            .joinToString(":") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }

    private fun buildApk(schemeId: Int, certDer: ByteArray, v3: Boolean): ByteArray {
        val certsSequence = u32(certDer.size) + certDer
        val signedData = u32(0) + u32(certsSequence.size) + certsSequence
        val signer = ByteArrayOutputStream().apply {
            write(u32(signedData.size))
            write(signedData)
            if (v3) {
                write(u32(24))
                write(u32(36))
            }
            write(u32(0)) // signatures
            write(u32(0)) // public key
        }.toByteArray()
        val signersSequence = u32(signer.size) + signer
        val value = u32(signersSequence.size) + signersSequence
        val pairSize = 4L + value.size
        val body = u64(pairSize) + u32(schemeId) + value
        val sizeField = body.size.toLong() + 24L
        val block = u64(sizeField) + body + u64(sizeField) + "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
        val eocd = u32(0x06054b50) + ByteArray(8) + u32(0) + u32(block.size) + ByteArray(2)
        return block + eocd
    }

    private fun u32(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 24) and 0xFF).toByte(),
    )

    private fun u64(value: Long): ByteArray = u32(value.toInt()) + u32((value ushr 32).toInt())
}
