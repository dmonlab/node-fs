package com.dmonlab.nodefs.data

import java.io.IOException

data class RasterImage(val width: Int, val height: Int, val argb: IntArray)

/** Decodes uncompressed and RLE true-colour TGA images (24/32-bit, top/bottom origin). */
object TgaDecoder {
    fun decode(bytes: ByteArray): RasterImage {
        if (bytes.size < 18) throw IOException("TGA file is too small.")
        fun u8(i: Int) = bytes[i].toInt() and 0xFF
        fun u16(i: Int) = u8(i) or (u8(i + 1) shl 8)
        val idLength = u8(0)
        val colorMapType = u8(1)
        val imageType = u8(2)
        val width = u16(12)
        val height = u16(14)
        val depth = u8(16)
        val descriptor = u8(17)
        if (colorMapType != 0) throw IOException("Colour-mapped TGA images aren't supported.")
        if (imageType != 2 && imageType != 10) throw IOException("Only true-colour TGA images are supported.")
        if (width <= 0 || height <= 0) throw IOException("Invalid TGA dimensions.")
        if (depth != 24 && depth != 32) throw IOException("Only 24-bit and 32-bit TGA images are supported.")
        val bytesPerPixel = depth / 8
        var offset = 18 + idLength
        val pixelCount = width * height
        val raw = ByteArray(pixelCount * bytesPerPixel)
        if (imageType == 2) {
            val needed = pixelCount * bytesPerPixel
            if (offset + needed > bytes.size) throw IOException("TGA pixel data is truncated.")
            System.arraycopy(bytes, offset, raw, 0, needed)
        } else {
            var pixel = 0
            while (pixel < pixelCount) {
                if (offset >= bytes.size) throw IOException("TGA pixel data is truncated.")
                val header = u8(offset++)
                val count = (header and 0x7F) + 1
                if (header and 0x80 != 0) {
                    if (offset + bytesPerPixel > bytes.size) throw IOException("TGA pixel data is truncated.")
                    val start = pixel
                    repeat(count) {
                        if (pixel < pixelCount) {
                            System.arraycopy(bytes, offset, raw, pixel * bytesPerPixel, bytesPerPixel)
                            pixel++
                        }
                    }
                    offset += bytesPerPixel
                    if (pixel - start != count && pixel < pixelCount) throw IOException("TGA RLE run overflows image.")
                } else {
                    val runBytes = count * bytesPerPixel
                    if (offset + runBytes > bytes.size) throw IOException("TGA pixel data is truncated.")
                    val copyBytes = minOf(runBytes, raw.size - pixel * bytesPerPixel)
                    System.arraycopy(bytes, offset, raw, pixel * bytesPerPixel, copyBytes)
                    offset += runBytes
                    pixel += count
                }
            }
        }
        val topOrigin = descriptor and 0x20 != 0
        val pixels = IntArray(pixelCount)
        for (index in 0 until pixelCount) {
            val sourceRow = index / width
            val row = if (topOrigin) sourceRow else height - 1 - sourceRow
            val column = index % width
            val at = index * bytesPerPixel
            val b = raw[at].toInt() and 0xFF
            val g = raw[at + 1].toInt() and 0xFF
            val r = raw[at + 2].toInt() and 0xFF
            val a = if (depth == 32) raw[at + 3].toInt() and 0xFF else 0xFF
            pixels[row * width + column] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return RasterImage(width, height, pixels)
    }
}
