package com.dmonlab.nodefs.data

import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Baseline TIFF reader (II/MM, strips, uncompressed/PackBits/LZW, 8/16-bit and packed palette or
 * grayscale data, RGB/RGBA, horizontal predictor and the eight EXIF orientations).
 */
object TiffDecoder {
    private data class IfdEntry(val tag: Int, val type: Int, val count: Int, val valueOffset: Int, val inline: Boolean)

    private class Reader(val bytes: ByteArray, val little: Boolean) {
        fun u8(i: Int): Int = bytes[i].toInt() and 0xFF
        fun u16(i: Int): Int = if (little) u8(i) or (u8(i + 1) shl 8) else (u8(i) shl 8) or u8(i + 1)
        fun u32(i: Int): Long = if (little) {
            u16(i).toLong() or (u16(i + 2).toLong() shl 16)
        } else {
            (u16(i).toLong() shl 16) or u16(i + 2).toLong()
        }
    }

    fun decode(bytes: ByteArray): RasterImage {
        if (bytes.size < 8) throw IOException("TIFF file is too small.")
        val little = when {
            bytes[0] == 'I'.code.toByte() && bytes[1] == 'I'.code.toByte() -> true
            bytes[0] == 'M'.code.toByte() && bytes[1] == 'M'.code.toByte() -> false
            else -> throw IOException("Not a TIFF file.")
        }
        val reader = Reader(bytes, little)
        if (reader.u16(2) != 42) throw IOException("Unsupported TIFF variant.")
        val ifdOffset = reader.u32(4)
        if (ifdOffset < 8 || ifdOffset + 2 > bytes.size) throw IOException("TIFF directory is missing.")
        val ifd = ifdOffset.toInt()
        val entryCount = reader.u16(ifd)
        if (entryCount <= 0 || ifd + 2 + entryCount * 12 > bytes.size) throw IOException("TIFF directory is truncated.")
        val tags = mutableMapOf<Int, IfdEntry>()
        for (index in 0 until entryCount) {
            val base = ifd + 2 + index * 12
            val tag = reader.u16(base)
            val type = reader.u16(base + 2)
            val count = reader.u32(base + 4).toInt().coerceAtLeast(0)
            val typeSize = typeSize(type)
            if (typeSize == 0) continue
            val total = count.toLong() * typeSize
            val valueOffset = if (total <= 4) base + 8 else reader.u32(base + 8).takeIf { it <= Int.MAX_VALUE }?.toInt() ?: continue
            tags[tag] = IfdEntry(tag, type, count, valueOffset, total <= 4)
        }

        fun ints(tag: Int): LongArray? {
            val entry = tags[tag] ?: return null
            val elemSize = typeSize(entry.type)
            if (elemSize <= 0 || entry.count < 0 || entry.count > MAX_TAG_VALUES) return null
            val totalBytes = entry.count.toLong() * elemSize.toLong()
            if (entry.valueOffset < 0 || entry.valueOffset.toLong() + totalBytes > bytes.size.toLong()) return null
            val result = LongArray(entry.count)
            for (i in 0 until entry.count) {
                val at = entry.valueOffset + i * elemSize
                result[i] = when (entry.type) {
                    1 -> reader.u8(at).toLong()
                    3 -> reader.u16(at).toLong()
                    4 -> reader.u32(at)
                    6 -> bytes[at].toLong()
                    8 -> reader.u16(at).toShort().toLong()
                    9 -> reader.u32(at).let { if (it > Int.MAX_VALUE) it - 0x1_0000_0000L else it }
                    else -> return null
                }
            }
            return result
        }

        fun int(tag: Int, default: Int? = null): Int? = ints(tag)?.firstOrNull()?.toInt() ?: default

        val width = int(256) ?: throw IOException("TIFF width is missing.")
        val height = int(257) ?: throw IOException("TIFF height is missing.")
        if (width <= 0 || height <= 0) throw IOException("Invalid TIFF dimensions.")
        if (width.toLong() * height.toLong() > MAX_PIXELS) throw IOException("TIFF image is too large to decode.")
        val samplesPerPixel = int(277, 1)?.coerceAtLeast(1) ?: 1
        if (samplesPerPixel > MAX_SAMPLES_PER_PIXEL) throw IOException("Unsupported TIFF sample count: $samplesPerPixel.")
        val bitsArray = ints(258) ?: longArrayOf(1)
        val bits = bitsArray.firstOrNull()?.toInt()?.takeIf { it > 0 } ?: throw IOException("Invalid TIFF bit depth.")
        if (bitsArray.any { it.toInt() != bits }) throw IOException("Mixed TIFF sample depths aren't supported.")
        if (bits !in setOf(1, 4, 8, 16)) throw IOException("Unsupported TIFF bit depth: $bits-bit.")
        val compression = int(259, 1) ?: 1
        if (compression !in setOf(1, 5, 32773)) throw IOException("Unsupported TIFF compression: $compression.")
        val photometric = int(262, if (samplesPerPixel >= 3) 2 else 1) ?: 1
        val planar = int(284, 1) ?: 1
        if (planar != 1) throw IOException("Planar TIFF files aren't supported.")
        val predictor = int(317, 1) ?: 1
        if (predictor !in setOf(1, 2)) throw IOException("Unsupported TIFF predictor: $predictor.")
        if (predictor == 2 && bits < 8) throw IOException("The TIFF predictor requires 8-bit or 16-bit samples.")
        val rowsPerStrip = (int(278, height) ?: height).coerceIn(1, height)
        val stripOffsets = ints(273) ?: throw IOException("TIFF strip offsets are missing.")
        val stripByteCounts = ints(279)
        val colorMap = ints(320)
        val orientation = int(274, 1) ?: 1

        val rowBytesLong = (width.toLong() * samplesPerPixel.toLong() * bits.toLong() + 7L) / 8L
        if (rowBytesLong <= 0L || rowBytesLong > MAX_STRIP_BYTES) throw IOException("TIFF row is too large to decode.")
        val rowBytes = rowBytesLong.toInt()
        val pixels = IntArray(width * height)
        var nextRow = 0
        for (stripIndex in stripOffsets.indices) {
            if (nextRow >= height) break
            val offset = stripOffsets[stripIndex]
            if (offset < 0 || offset > bytes.size) throw IOException("TIFF strip offset is invalid.")
            val available = if (stripByteCounts != null && stripIndex < stripByteCounts.size) {
                stripByteCounts[stripIndex].coerceAtMost((bytes.size - offset).coerceAtLeast(0L)).toInt()
            } else {
                val nextOffset = stripOffsets.getOrNull(stripIndex + 1) ?: bytes.size.toLong()
                (nextOffset - offset).coerceAtLeast(0L).coerceAtMost((bytes.size - offset).toLong()).toInt()
            }
            val rowsThisStrip = minOf(rowsPerStrip, height - nextRow)
            val expected = rowsThisStrip.toLong() * rowBytes
            if (expected > MAX_STRIP_BYTES) throw IOException("TIFF strip is too large to decode.")
            val strip = decompressStrip(bytes, offset.toInt(), available, compression, expected.toInt())
            if (strip.size < expected.toInt()) throw IOException("TIFF strip data is truncated.")
            if (predictor == 2) applyHorizontalPredictor(strip, rowBytes, rowsThisStrip, width, samplesPerPixel, bits, reader.little)
            decodeStrip(
                strip = strip,
                rowBytes = rowBytes,
                width = width,
                rows = rowsThisStrip,
                destStartRow = nextRow,
                height = height,
                bits = bits,
                samplesPerPixel = samplesPerPixel,
                photometric = photometric,
                colorMap = colorMap,
                pixels = pixels,
                little = little,
            )
            nextRow += rowsThisStrip
        }
        if (nextRow < height) throw IOException("TIFF image data is incomplete.")
        val raster = RasterImage(width, height, pixels)
        return applyOrientation(raster, orientation)
    }

    private fun typeSize(type: Int): Int = when (type) {
        1, 2, 6, 7 -> 1
        3, 8 -> 2
        4, 9, 11, 13 -> 4
        5, 10, 12 -> 8
        else -> 0
    }

    private fun decompressStrip(
        bytes: ByteArray,
        offset: Int,
        length: Int,
        compression: Int,
        expected: Int,
    ): ByteArray = when (compression) {
        1 -> bytes.copyOfRange(offset, offset + minOf(length, expected))
        32773 -> unpackBits(bytes, offset, length, expected)
        5 -> decodeLzw(bytes, offset, length, expected)
        else -> throw IOException("Unsupported TIFF compression: $compression.")
    }

    private fun unpackBits(bytes: ByteArray, offset: Int, length: Int, expected: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(expected, length * 64).coerceAtLeast(0))
        var i = offset
        val end = offset + length
        while (i < end && out.size() < expected) {
            val header = bytes[i++].toInt() and 0xFF
            when {
                header <= 127 -> {
                    val count = header + 1
                    val available = minOf(count, end - i)
                    out.write(bytes, i, available)
                    i += available
                }
                header >= 129 -> {
                    if (i >= end) break
                    val value = bytes[i++]
                    val count = 257 - header
                    val room = minOf(count, expected - out.size())
                    repeat(room) { out.write(value.toInt()) }
                }
            }
        }
        return out.toByteArray()
    }

    private fun decodeLzw(bytes: ByteArray, offset: Int, length: Int, expected: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(expected, length * 64).coerceAtLeast(0))
        var bitPosition = 0L
        val totalBits = length.toLong() * 8L
        fun readCode(size: Int): Int {
            if (bitPosition + size > totalBits) return -1
            var value = 0
            repeat(size) {
                val byte = bytes[offset + (bitPosition / 8).toInt()].toInt() and 0xFF
                val bit = (byte ushr (7 - (bitPosition % 8).toInt())) and 1
                value = (value shl 1) or bit
                bitPosition++
            }
            return value
        }

        val dictionary = HashMap<Int, ByteArray>(512)
        var codeSize = 9
        var nextCode = 258
        var previous: ByteArray? = null
        while (out.size() < expected) {
            val code = readCode(codeSize)
            if (code < 0) break
            if (code == 256) {
                dictionary.clear()
                codeSize = 9
                nextCode = 258
                previous = null
                continue
            }
            if (code == 257) break
            val entry: ByteArray = when {
                code < 256 -> byteArrayOf(code.toByte())
                code < nextCode -> dictionary[code] ?: throw IOException("Corrupt TIFF LZW data.")
                code == nextCode && previous != null -> previous + previous[0]
                else -> throw IOException("Corrupt TIFF LZW data.")
            }
            val room = expected - out.size()
            out.write(entry, 0, minOf(entry.size, room))
            val prev = previous
            if (prev != null && nextCode < 4096) {
                dictionary[nextCode] = prev + entry[0]
                nextCode++
                if (nextCode == (1 shl codeSize) - 1 && codeSize < 12) codeSize++
            }
            previous = entry
        }
        return out.toByteArray()
    }

    private fun applyHorizontalPredictor(
        strip: ByteArray,
        rowBytes: Int,
        rows: Int,
        width: Int,
        samplesPerPixel: Int,
        bits: Int,
        little: Boolean,
    ) {
        if (bits == 8) {
            for (row in 0 until rows) {
                val start = row * rowBytes
                for (i in samplesPerPixel until rowBytes) {
                    val at = start + i
                    val previous = strip[at - samplesPerPixel].toInt() and 0xFF
                    strip[at] = ((strip[at].toInt() and 0xFF) + previous).toByte()
                }
            }
        } else if (bits == 16) {
            fun read16(at: Int): Int = if (little) {
                (strip[at].toInt() and 0xFF) or ((strip[at + 1].toInt() and 0xFF) shl 8)
            } else {
                ((strip[at].toInt() and 0xFF) shl 8) or (strip[at + 1].toInt() and 0xFF)
            }
            fun write16(at: Int, value: Int) {
                if (little) {
                    strip[at] = (value and 0xFF).toByte()
                    strip[at + 1] = ((value ushr 8) and 0xFF).toByte()
                } else {
                    strip[at] = ((value ushr 8) and 0xFF).toByte()
                    strip[at + 1] = (value and 0xFF).toByte()
                }
            }
            val samplesPerRow = width * samplesPerPixel
            for (row in 0 until rows) {
                val start = row * rowBytes
                for (sample in samplesPerPixel until samplesPerRow) {
                    val at = start + sample * 2
                    val previous = read16(at - samplesPerPixel * 2)
                    val current = read16(at)
                    write16(at, (current + previous) and 0xFFFF)
                }
            }
        }
    }

    private fun decodeStrip(
        strip: ByteArray,
        rowBytes: Int,
        width: Int,
        rows: Int,
        destStartRow: Int,
        height: Int,
        bits: Int,
        samplesPerPixel: Int,
        photometric: Int,
        colorMap: LongArray?,
        pixels: IntArray,
        little: Boolean,
    ) {
        val maxSample = (1 shl bits) - 1
        val paletteSize = colorMap?.size?.div(3) ?: 0
        for (row in 0 until rows) {
            val destRow = destStartRow + row
            if (destRow >= height) break
            val rowStart = row * rowBytes
            var bitPosition = rowStart.toLong() * 8L
            fun readSample(): Int {
                if (bits == 8) {
                    val at = rowStart + (bitPosition - rowStart.toLong() * 8L).toInt() / 8
                    bitPosition += 8
                    return strip[at].toInt() and 0xFF
                }
                if (bits == 16) {
                    val at = rowStart + ((bitPosition - rowStart.toLong() * 8L) / 8L).toInt()
                    bitPosition += 16
                    return if (little) {
                        (strip[at].toInt() and 0xFF) or ((strip[at + 1].toInt() and 0xFF) shl 8)
                    } else {
                        ((strip[at].toInt() and 0xFF) shl 8) or (strip[at + 1].toInt() and 0xFF)
                    }
                }
                var value = 0
                repeat(bits) {
                    val at = (bitPosition / 8).toInt()
                    val byte = strip[at].toInt() and 0xFF
                    val bit = (byte ushr (7 - (bitPosition % 8).toInt())) and 1
                    value = (value shl 1) or bit
                    bitPosition++
                }
                return value
            }

            for (col in 0 until width) {
                val first = readSample()
                var r: Int
                var g: Int
                var b: Int
                var a = 255
                when (photometric) {
                    0 -> {
                        val gray = 255 - scale(first, maxSample)
                        r = gray; g = gray; b = gray
                        if (samplesPerPixel >= 2) a = scale(readSample(), maxSample)
                    }
                    1 -> {
                        val gray = scale(first, maxSample)
                        r = gray; g = gray; b = gray
                        if (samplesPerPixel >= 2) a = scale(readSample(), maxSample)
                    }
                    2 -> {
                        r = scale(first, maxSample)
                        g = scale(readSample(), maxSample)
                        b = scale(readSample(), maxSample)
                        if (samplesPerPixel >= 4) a = scale(readSample(), maxSample)
                        if (samplesPerPixel > 4) repeat(samplesPerPixel - 4) { readSample() }
                    }
                    3 -> {
                        val index = first.coerceIn(0, (paletteSize - 1).coerceAtLeast(0))
                        r = if (paletteSize > index) (colorMap!![index] shr 8).toInt().coerceIn(0, 255) else 0
                        g = if (paletteSize > index) (colorMap!![paletteSize + index] shr 8).toInt().coerceIn(0, 255) else 0
                        b = if (paletteSize > index) (colorMap!![paletteSize * 2 + index] shr 8).toInt().coerceIn(0, 255) else 0
                        if (samplesPerPixel > 1) a = scale(readSample(), maxSample)
                    }
                    5 -> {
                        val c = scale(first, maxSample)
                        val m = scale(readSample(), maxSample)
                        val y = scale(readSample(), maxSample)
                        val k = scale(readSample(), maxSample)
                        r = ((255 - c) * (255 - k)) / 255
                        g = ((255 - m) * (255 - k)) / 255
                        b = ((255 - y) * (255 - k)) / 255
                        if (samplesPerPixel > 4) repeat(samplesPerPixel - 4) { readSample() }
                    }
                    else -> throw IOException("Unsupported TIFF photometric interpretation: $photometric.")
                }
                pixels[destRow * width + col] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun scale(value: Int, maxSample: Int): Int = when (maxSample) {
        255 -> value
        65535 -> (value * 255 + 32767) / 65535
        else -> value * 255 / maxSample
    }

    private fun applyOrientation(image: RasterImage, orientation: Int): RasterImage {
        if (orientation == 1) return image
        val w = image.width
        val h = image.height
        val swap = orientation in setOf(5, 6, 7, 8)
        val outWidth = if (swap) h else w
        val outHeight = if (swap) w else h
        val out = IntArray(image.argb.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val (dx, dy) = when (orientation) {
                    2 -> (w - 1 - x) to y
                    3 -> (w - 1 - x) to (h - 1 - y)
                    4 -> x to (h - 1 - y)
                    5 -> y to x
                    6 -> (h - 1 - y) to x
                    7 -> (h - 1 - y) to (w - 1 - x)
                    8 -> y to (w - 1 - x)
                    else -> x to y
                }
                out[dy * outWidth + dx] = image.argb[y * w + x]
            }
        }
        return RasterImage(outWidth, outHeight, out)
    }

    private const val MAX_PIXELS = 25L * 1024L * 1024L
    private const val MAX_STRIP_BYTES = 64L * 1024L * 1024L
    private const val MAX_SAMPLES_PER_PIXEL = 16
    private const val MAX_TAG_VALUES = 1_000_000
}
