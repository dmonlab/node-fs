package com.dmonlab.nodefs.data

import java.io.IOException

data class RasterImage(val width: Int, val height: Int, val argb: IntArray)

/**
 * Decodes uncompressed and RLE TGA images: 16/24/32-bit true-colour and 8/16-bit grayscale,
 * top/bottom origin and left/right scan order.
 */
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
        val grayscale = imageType == 3 || imageType == 11
        val rle = imageType == 10 || imageType == 11
        val uncompressed = imageType == 2 || imageType == 3
        if (!rle && !uncompressed) throw IOException("Unsupported TGA image type: $imageType.")
        if (width <= 0 || height <= 0) throw IOException("Invalid TGA dimensions.")
        if (width.toLong() * height.toLong() > MAX_PIXELS) throw IOException("TGA image is too large to decode.")
        val bytesPerPixel = when {
            grayscale && depth == 8 -> 1
            grayscale && depth == 16 -> 2
            !grayscale && depth == 16 -> 2
            !grayscale && depth == 24 -> 3
            !grayscale && depth == 32 -> 4
            else -> throw IOException("Unsupported TGA bit depth: $depth-bit.")
        }
        var offset = 18 + idLength
        if (offset > bytes.size) throw IOException("TGA header is truncated.")
        val pixelCount = width * height
        val raw = ByteArray(pixelCount * bytesPerPixel)
        if (uncompressed) {
            val needed = pixelCount * bytesPerPixel
            if (offset + needed > bytes.size) throw IOException("TGA pixel data is truncated.")
            System.arraycopy(bytes, offset, raw, 0, needed)
        } else {
            var pixel = 0
            while (pixel < pixelCount) {
                if (offset >= bytes.size) throw IOException("TGA pixel data is truncated.")
                val header = u8(offset++)
                val count = (header and 0x7F) + 1
                if (pixel + count > pixelCount) throw IOException("TGA RLE run overflows the image.")
                if (header and 0x80 != 0) {
                    if (offset + bytesPerPixel > bytes.size) throw IOException("TGA pixel data is truncated.")
                    var at = pixel * bytesPerPixel
                    repeat(count) {
                        System.arraycopy(bytes, offset, raw, at, bytesPerPixel)
                        at += bytesPerPixel
                    }
                    offset += bytesPerPixel
                    pixel += count
                } else {
                    val runBytes = count * bytesPerPixel
                    if (offset + runBytes > bytes.size) throw IOException("TGA pixel data is truncated.")
                    System.arraycopy(bytes, offset, raw, pixel * bytesPerPixel, runBytes)
                    offset += runBytes
                    pixel += count
                }
            }
        }
        val topOrigin = descriptor and 0x20 != 0
        val rightToLeft = descriptor and 0x10 != 0
        val alphaBits = descriptor and 0x0F
        val pixels = IntArray(pixelCount)
        for (index in 0 until pixelCount) {
            val sourceRow = index / width
            val row = if (topOrigin) sourceRow else height - 1 - sourceRow
            val sourceColumn = index % width
            val column = if (rightToLeft) width - 1 - sourceColumn else sourceColumn
            val at = index * bytesPerPixel
            val color: Int = if (grayscale) {
                if (bytesPerPixel == 1) {
                    val gray = raw[at].toInt() and 0xFF
                    (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
                } else {
                    val gray = raw[at].toInt() and 0xFF
                    val alpha = raw[at + 1].toInt() and 0xFF
                    (alpha shl 24) or (gray shl 16) or (gray shl 8) or gray
                }
            } else if (bytesPerPixel == 2) {
                val value = (raw[at].toInt() and 0xFF) or ((raw[at + 1].toInt() and 0xFF) shl 8)
                val b = ((value shr 0) and 0x1F) * 255 / 31
                val g = ((value shr 5) and 0x1F) * 255 / 31
                val r = ((value shr 10) and 0x1F) * 255 / 31
                val a = if (alphaBits > 0) {
                    if (value and 0x8000 != 0) 255 else 0
                } else 255
                (a shl 24) or (r shl 16) or (g shl 8) or b
            } else {
                val b = raw[at].toInt() and 0xFF
                val g = raw[at + 1].toInt() and 0xFF
                val r = raw[at + 2].toInt() and 0xFF
                val a = if (bytesPerPixel == 4) raw[at + 3].toInt() and 0xFF else 0xFF
                (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            pixels[row * width + column] = color
        }
        return RasterImage(width, height, pixels)
    }

    private const val MAX_PIXELS = 64L * 1024L * 1024L
}
