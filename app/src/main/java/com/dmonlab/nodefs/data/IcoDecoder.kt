package com.dmonlab.nodefs.data

import java.io.IOException

/** Decodes Windows ICO/CUR icons: PNG-compressed entries and uncompressed DIB entries. */
object IcoDecoder {
    private val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private data class DirEntry(
        val width: Int,
        val height: Int,
        val bitCount: Int,
        val bytesInRes: Int,
        val imageOffset: Int,
    )

    fun decode(bytes: ByteArray): ImageDecodeResult {
        if (bytes.size < 6) throw IOException("ICO file is too small.")
        fun u8(i: Int) = bytes[i].toInt() and 0xFF
        fun u16(i: Int) = u8(i) or (u8(i + 1) shl 8)
        fun u32(i: Int): Long = u16(i).toLong() or (u16(i + 2).toLong() shl 16)
        val reserved = u16(0)
        val type = u16(2)
        if (reserved != 0 || (type != 1 && type != 2)) throw IOException("Not a valid ICO or CUR file.")
        val count = u16(4)
        if (count <= 0 || 6 + count * 16 > bytes.size) throw IOException("ICO directory is truncated.")
        val entries = (0 until count).mapNotNull { index ->
            val base = 6 + index * 16
            val width = u8(base).let { if (it == 0) 256 else it }
            val height = u8(base + 1).let { if (it == 0) 256 else it }
            val bitCount = u16(base + 6)
            val size = u32(base + 8)
            val offset = u32(base + 12)
            if (size <= 0L || offset < 0L || offset + size > bytes.size) return@mapNotNull null
            DirEntry(width, height, bitCount, size.toInt(), offset.toInt())
        }
        if (entries.isEmpty()) throw IOException("ICO contains no readable images.")
        val best = entries.maxWithOrNull(
            compareBy<DirEntry> { it.width.toLong() * it.height.toLong() }
                .thenBy { it.bitCount }
                .thenBy { if (isPng(bytes, it.imageOffset)) 1 else 0 },
        ) ?: throw IOException("ICO contains no readable images.")
        val payload = bytes.copyOfRange(best.imageOffset, best.imageOffset + best.bytesInRes)
        if (isPng(payload, 0)) return ImageDecodeResult.Encoded(payload, "image/png")
        return ImageDecodeResult.Raster(decodeDib(payload, best.width, best.height))
    }

    private fun isPng(bytes: ByteArray, offset: Int): Boolean {
        if (offset < 0 || offset + pngSignature.size > bytes.size) return false
        for (i in pngSignature.indices) if (bytes[offset + i] != pngSignature[i]) return false
        return true
    }

    private fun decodeDib(dib: ByteArray, fallbackWidth: Int, fallbackHeight: Int): RasterImage {
        if (dib.size < 40) throw IOException("ICO bitmap header is truncated.")
        fun i32(i: Int) = (dib[i].toInt() and 0xFF) or
            ((dib[i + 1].toInt() and 0xFF) shl 8) or
            ((dib[i + 2].toInt() and 0xFF) shl 16) or
            ((dib[i + 3].toInt() and 0xFF) shl 24)
        fun u16(i: Int) = (dib[i].toInt() and 0xFF) or ((dib[i + 1].toInt() and 0xFF) shl 8)
        val headerSize = i32(0)
        if (headerSize < 40 || headerSize > dib.size) throw IOException("Unsupported ICO bitmap header.")
        val width = i32(4)
        val doubleHeight = i32(8)
        val topDown = doubleHeight < 0
        val height = if (topDown) -doubleHeight else doubleHeight / 2
        val bitCount = u16(14)
        val compression = i32(16)
        val clrUsed = i32(32)
        if (width <= 0 || height <= 0) throw IOException("Invalid ICO image dimensions.")
        if (width != fallbackWidth && fallbackWidth > 0 && width > 512) throw IOException("Invalid ICO image width.")
        if (width > 2048 || height > 2048) throw IOException("ICO image is too large to decode.")
        if (bitCount !in setOf(1, 4, 8, 24, 32)) throw IOException("Unsupported ICO colour depth: $bitCount-bit.")
        if (compression != 0 && compression != 3) throw IOException("Compressed ICO bitmaps aren't supported.")

        var maskBytes = 0
        if (compression == 3) maskBytes = if (headerSize >= 52) 0 else 12
        val paletteStart = headerSize + maskBytes
        val paletteCount = if (bitCount <= 8) {
            if (clrUsed in 1..(1 shl bitCount)) clrUsed else (1 shl bitCount)
        } else 0
        val paletteBytes = paletteCount * 4
        val xorOffset = paletteStart + paletteBytes
        val rowStride = ((width * bitCount + 31) / 32) * 4
        val xorBytes = rowStride * height
        if (xorOffset + xorBytes > dib.size) throw IOException("ICO pixel data is truncated.")
        val maskRowStride = ((width + 31) / 32) * 4
        val maskOffset = xorOffset + xorBytes
        val hasMask = maskOffset + maskRowStride * height <= dib.size

        val colors = IntArray(paletteCount)
        for (i in 0 until paletteCount) {
            val at = paletteStart + i * 4
            val b = dib[at].toInt() and 0xFF
            val g = dib[at + 1].toInt() and 0xFF
            val r = dib[at + 2].toInt() and 0xFF
            colors[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        var hasAlpha = false
        if (bitCount == 32) {
            for (row in 0 until height) {
                val rowStart = xorOffset + row * rowStride
                for (col in 0 until width) {
                    if ((dib[rowStart + col * 4 + 3].toInt() and 0xFF) != 0) {
                        hasAlpha = true
                        break
                    }
                }
                if (hasAlpha) break
            }
        }

        val pixels = IntArray(width * height)
        for (row in 0 until height) {
            val destRow = if (topDown) row else height - 1 - row
            val rowStart = xorOffset + row * rowStride
            val maskRow = maskOffset + row * maskRowStride
            for (col in 0 until width) {
                val transparentByMask = if (hasMask && bitCount != 32 || !hasAlpha && hasMask) {
                    val maskByte = dib[maskRow + col / 8].toInt() and 0xFF
                    (maskByte and (0x80 ushr (col % 8))) != 0
                } else false
                val value: Int = when (bitCount) {
                    1 -> {
                        val byte = dib[rowStart + col / 8].toInt() and 0xFF
                        val index = (byte ushr (7 - col % 8)) and 1
                        colors.getOrElse(index) { 0xFF000000.toInt() }
                    }
                    4 -> {
                        val byte = dib[rowStart + col / 2].toInt() and 0xFF
                        val index = if (col % 2 == 0) byte ushr 4 else byte and 0x0F
                        colors.getOrElse(index) { 0xFF000000.toInt() }
                    }
                    8 -> colors.getOrElse(dib[rowStart + col].toInt() and 0xFF) { 0xFF000000.toInt() }
                    24 -> {
                        val at = rowStart + col * 3
                        val b = dib[at].toInt() and 0xFF
                        val g = dib[at + 1].toInt() and 0xFF
                        val r = dib[at + 2].toInt() and 0xFF
                        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    else -> {
                        val at = rowStart + col * 4
                        val b = dib[at].toInt() and 0xFF
                        val g = dib[at + 1].toInt() and 0xFF
                        val r = dib[at + 2].toInt() and 0xFF
                        val a = if (hasAlpha) dib[at + 3].toInt() and 0xFF else 0xFF
                        (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                pixels[destRow * width + col] = if (transparentByMask) value and 0x00FFFFFF else value
            }
        }
        return RasterImage(width, height, pixels)
    }
}
