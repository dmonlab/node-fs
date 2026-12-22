package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.model.ApkSignatureInfo
import org.bouncycastle.cms.CMSSignedData
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Pure-JVM APK signature inspector. Reads JAR (v1) signature blocks plus the APK Signing Block
 * (v2/v3/v3.1) directly, and reports the signing certificate details for each scheme.
 */
object ApkSignatureInspector {
    private const val V2_BLOCK_ID = 0x7109871a
    private val V3_BLOCK_ID: Int = 0xf05368c0L.toInt()
    private const val V3_1_BLOCK_ID = 0x1b93ad61
    private val SIGNING_MAGIC = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)

    fun inspect(file: File): List<ApkSignatureInfo> {
        if (!file.isFile) return emptyList()
        val result = mutableListOf<ApkSignatureInfo>()
        runCatching { inspectV1(file) }.getOrDefault(emptyList()).let(result::addAll)
        runCatching { inspectSigningBlock(file) }.getOrDefault(emptyList()).let(result::addAll)
        return result.distinctBy { it.scheme to it.sha256 }
    }

    private fun inspectV1(file: File): List<ApkSignatureInfo> {
        val result = mutableListOf<ApkSignatureInfo>()
        ZipFile(file).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val upper = entry.name.uppercase(Locale.US)
                if (!upper.startsWith("META-INF/")) continue
                if (!(upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC"))) continue
                if (entry.size > 1024 * 1024) continue
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                val certificates = runCatching { certificatesFromPkcs7(bytes) }.getOrDefault(emptyList())
                certificates.forEach { cert -> result.add(describe("v1 (JAR)", cert)) }
            }
        }
        return result
    }

    private fun certificatesFromPkcs7(bytes: ByteArray): List<X509Certificate> {
        val cms = CMSSignedData(bytes)
        val factory = CertificateFactory.getInstance("X.509")
        return cms.certificates.getMatches(null).mapNotNull { holder ->
            runCatching { factory.generateCertificate(ByteArrayInputStream(holder.encoded)) as X509Certificate }.getOrNull()
        }
    }

    private fun inspectSigningBlock(file: File): List<ApkSignatureInfo> {
        val bytes = file.readBytes()
        if (bytes.size < 32) return emptyList()
        var eocd = -1
        val minEocd = maxOf(0, bytes.size - 22 - 0xFFFF)
        for (i in bytes.size - 22 downTo minEocd) {
            if (u32(bytes, i) == 0x06054b50L) {
                eocd = i
                break
            }
        }
        if (eocd < 0) return emptyList()
        val cdOffsetLong = u32(bytes, eocd + 16)
        if (cdOffsetLong < 24 || cdOffsetLong > bytes.size) return emptyList()
        val cdOffset = cdOffsetLong.toInt()
        for (i in 0 until SIGNING_MAGIC.size) {
            if (cdOffset - SIGNING_MAGIC.size + i !in bytes.indices) return emptyList()
            if (bytes[cdOffset - SIGNING_MAGIC.size + i] != SIGNING_MAGIC[i]) return emptyList()
        }
        val footerSize = u64(bytes, cdOffset - 24)
        if (footerSize < 24 || footerSize > cdOffset.toLong() || footerSize > Int.MAX_VALUE - 8) return emptyList()
        val blockStart = cdOffset - 8 - footerSize.toInt()
        if (blockStart < 0) return emptyList()
        val pairs = mutableListOf<Pair<Int, ByteArray>>()
        var pos = blockStart + 8
        val pairsEnd = cdOffset - 24
        while (pos + 12 <= pairsEnd) {
            val pairSize = u64(bytes, pos)
            if (pairSize < 4L || pairSize > (pairsEnd - pos - 8).toLong()) break
            val id = u32(bytes, pos + 8).toInt()
            val valueStart = pos + 12
            val valueLength = (pairSize - 4).toInt()
            pairs.add(id to bytes.copyOfRange(valueStart, valueStart + valueLength))
            pos += 8 + pairSize.toInt()
        }
        val result = mutableListOf<ApkSignatureInfo>()
        pairs.forEach { (id, value) ->
            val scheme = when (id) {
                V2_BLOCK_ID -> "v2"
                V3_BLOCK_ID -> "v3"
                V3_1_BLOCK_ID -> "v3.1"
                else -> return@forEach
            }
            val certificates = runCatching { certificatesFromSigningBlock(value, v3 = id != V2_BLOCK_ID) }.getOrDefault(emptyList())
            certificates.forEach { cert -> result.add(describe(scheme, cert)) }
        }
        return result
    }

    private fun certificatesFromSigningBlock(value: ByteArray, v3: Boolean): List<X509Certificate> {
        val result = mutableListOf<X509Certificate>()
        val signers = ByteReader(value)
        val signersLength = signers.readU32()
        val signersEnd = (signers.pos + signersLength).coerceAtMost(value.size)
        while (signers.pos + 4 <= signersEnd) {
            val signerLength = signers.readU32()
            val signerEnd = (signers.pos + signerLength).coerceAtMost(signersEnd)
            if (signerLength <= 0) break
            val signedDataLength = signers.readU32()
            val signedData = signers.readBytes(signedDataLength)
            if (v3) {
                signers.readU32() // minSdk
                signers.readU32() // maxSdk
            }
            val signaturesLength = signers.readU32()
            signers.skip(signaturesLength)
            val publicKeyLength = signers.readU32()
            signers.skip(publicKeyLength)
            result.addAll(runCatching { certificatesFromSignedData(signedData) }.getOrDefault(emptyList()))
            signers.pos = signerEnd
        }
        return result
    }

    private fun certificatesFromSignedData(signedData: ByteArray): List<X509Certificate> {
        val reader = ByteReader(signedData)
        val digestsLength = reader.readU32()
        reader.skip(digestsLength)
        val certificatesLength = reader.readU32()
        val certificatesEnd = (reader.pos + certificatesLength).coerceAtMost(signedData.size)
        val factory = CertificateFactory.getInstance("X.509")
        val result = mutableListOf<X509Certificate>()
        while (reader.pos + 4 <= certificatesEnd) {
            val length = reader.readU32()
            if (length <= 0 || reader.pos + length > certificatesEnd) break
            val der = reader.readBytes(length)
            runCatching { factory.generateCertificate(ByteArrayInputStream(der)) as X509Certificate }
                .getOrNull()
                ?.let(result::add)
        }
        return result
    }

    private fun describe(scheme: String, certificate: X509Certificate): ApkSignatureInfo {
        val digest = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
        val fingerprint = digest.joinToString(":") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }
        return ApkSignatureInfo(
            scheme = scheme,
            subject = certificate.subjectX500Principal.name,
            issuer = certificate.issuerX500Principal.name,
            sha256 = fingerprint,
            validFrom = certificate.notBefore.time,
            validTo = certificate.notAfter.time,
        )
    }

    private fun u32(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)

    private fun u64(bytes: ByteArray, offset: Int): Long =
        u32(bytes, offset) or (u32(bytes, offset + 4) shl 32)

    private class ByteReader(private val bytes: ByteArray) {
        var pos = 0

        fun readU32(): Int {
            if (pos + 4 > bytes.size) throw IllegalStateException("Truncated APK signing data.")
            val value = u32(bytes, pos)
            pos += 4
            return value.toInt()
        }

        fun readBytes(length: Int): ByteArray {
            if (length < 0 || pos + length > bytes.size) throw IllegalStateException("Truncated APK signing data.")
            val out = bytes.copyOfRange(pos, pos + length)
            pos += length
            return out
        }

        fun skip(length: Int) {
            if (length < 0 || pos + length > bytes.size) throw IllegalStateException("Truncated APK signing data.")
            pos += length
        }
    }
}
