package com.dmonlab.nodefs.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Password-based file encryption using PBKDF2-HMAC-SHA256 and AES-256-GCM.
 *
 * Container layout: 8-byte magic "NFSENC01", 4-byte iteration count, 16-byte salt, 12-byte IV,
 * followed by the authenticated ciphertext. Writes are atomic (sibling temp file then rename).
 */
object FileCipher {
    const val EXTENSION = "nfsenc"
    private val MAGIC = "NFSENC01".toByteArray(Charsets.US_ASCII)
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val ITERATIONS = 210_000
    private const val HEADER_BYTES = 8 + 4 + SALT_BYTES + IV_BYTES

    fun isEncryptedName(name: String): Boolean =
        FileClassifier.extensionOf(name) == EXTENSION

    fun encryptedName(name: String): String = "$name.$EXTENSION"

    fun decryptedName(name: String): String {
        val lower = name.lowercase(Locale.US)
        if (!lower.endsWith(".$EXTENSION")) return "$name.decrypted"
        val base = name.dropLast(EXTENSION.length + 1)
        return base.ifBlank { "decrypted" }
    }

    fun isEncrypted(file: File): Boolean {
        if (!file.isFile || file.length() < HEADER_BYTES) return false
        val prefix = ByteArray(MAGIC.size)
        return runCatching {
            FileInputStream(file).use { input ->
                if (input.read(prefix) != prefix.size) return@use false
                prefix.contentEquals(MAGIC)
            }
        }.getOrDefault(false)
    }

    fun encrypt(source: File, target: File, password: CharArray) {
        if (!source.isFile) throw IOException("Source file not found: ${source.name}")
        if (password.isEmpty()) throw IOException("Enter a password.")
        if (target.exists()) throw IOException("A file named ${target.name} already exists.")
        val parent = target.parentFile ?: throw IOException("Invalid destination folder.")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not create destination folder.")
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(password, salt, ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        }
        val temp = File(parent, ".${target.name}.${System.nanoTime()}.part")
        try {
            BufferedOutputStream(FileOutputStream(temp)).use { output ->
                output.write(MAGIC)
                output.write(intToBytes(ITERATIONS))
                output.write(salt)
                output.write(iv)
                BufferedInputStream(FileInputStream(source)).use { input ->
                    transformStream(input, output, cipher)
                }
            }
            moveIntoPlace(temp, target)
        } catch (error: Throwable) {
            temp.delete()
            throw error
        } finally {
            password.fill('\u0000')
            key.fill(0)
        }
    }

    fun decrypt(source: File, target: File, password: CharArray) {
        if (!source.isFile) throw IOException("Encrypted file not found: ${source.name}")
        if (password.isEmpty()) throw IOException("Enter the password.")
        if (target.exists()) throw IOException("A file named ${target.name} already exists.")
        val parent = target.parentFile ?: throw IOException("Invalid destination folder.")
        if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not create destination folder.")
        val temp = File(parent, ".${target.name}.${System.nanoTime()}.part")
        var key: ByteArray? = null
        try {
            BufferedInputStream(FileInputStream(source)).use { input ->
                val header = ByteArray(HEADER_BYTES)
                readFully(input, header)
                if (!header.copyOfRange(0, 8).contentEquals(MAGIC)) {
                    throw IOException("${source.name} isn't a Node FS encrypted file.")
                }
                val iterations = bytesToInt(header, 8)
                if (iterations !in 10_000..2_000_000) throw IOException("This encrypted file has an invalid header.")
                val salt = header.copyOfRange(12, 12 + SALT_BYTES)
                val iv = header.copyOfRange(12 + SALT_BYTES, HEADER_BYTES)
                val derived = deriveKey(password, salt, iterations)
                key = derived
                val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, SecretKeySpec(derived, "AES"), GCMParameterSpec(128, iv))
                }
                BufferedOutputStream(FileOutputStream(temp)).use { output ->
                    transformStream(input, output, cipher)
                }
            }
            moveIntoPlace(temp, target)
        } catch (error: AEADBadTagException) {
            temp.delete()
            throw IOException("Wrong password, or this encrypted file is damaged.", error)
        } catch (error: Throwable) {
            temp.delete()
            if (error is IOException && error.message?.contains("Wrong password") == true) throw error
            if (error is javax.crypto.BadPaddingException) {
                throw IOException("Wrong password, or this encrypted file is damaged.", error)
            }
            throw error
        } finally {
            password.fill('\u0000')
            key?.fill(0)
        }
    }

    private fun transformStream(input: BufferedInputStream, output: BufferedOutputStream, cipher: Cipher) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            val chunk = cipher.update(buffer, 0, read)
            if (chunk != null && chunk.isNotEmpty()) output.write(chunk)
        }
        val tail = cipher.doFinal()
        if (tail != null && tail.isNotEmpty()) output.write(tail)
        output.flush()
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun readFully(input: BufferedInputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) throw IOException("This encrypted file is truncated.")
            offset += read
        }
    }

    private fun intToBytes(value: Int): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )

    private fun bytesToInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun moveIntoPlace(temp: File, target: File) {
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
