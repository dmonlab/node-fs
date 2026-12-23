package com.dmonlab.nodefs.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class ImageDecodersTest {
    // ---- TGA ---------------------------------------------------------------------------------

    @Test
    fun tgaTrueColourRespectsTopAndBottomOrigin() {
        val red = byteArrayOf(0, 0, 255.toByte())
        val blue = byteArrayOf(255.toByte(), 0, 0)
        val header = tgaHeader(width = 1, height = 2, depth = 24, descriptor = 0, type = 2)
        val bottomOrigin = TgaDecoder.decode(header + red + blue)
        assertEquals(1, bottomOrigin.width)
        assertEquals(2, bottomOrigin.height)
        assertEquals(0xFF0000FF.toInt(), bottomOrigin.argb[0])
        assertEquals(0xFFFF0000.toInt(), bottomOrigin.argb[1])

        val topHeader = tgaHeader(width = 1, height = 2, depth = 24, descriptor = 0x20, type = 2)
        val topOrigin = TgaDecoder.decode(topHeader + red + blue)
        assertEquals(0xFFFF0000.toInt(), topOrigin.argb[0])
        assertEquals(0xFF0000FF.toInt(), topOrigin.argb[1])
    }

    @Test
    fun tgaDecodesRleAndGrayscale() {
        // One RLE run of two BGRA pixels.
        val rleHeader = tgaHeader(width = 2, height = 1, depth = 32, descriptor = 0x28, type = 10)
        val rle = TgaDecoder.decode(rleHeader + byteArrayOf(0x81.toByte(), 1, 2, 3, 4))
        assertEquals(0x04030201, rle.argb[0])
        assertEquals(0x04030201, rle.argb[1])

        val grayHeader = tgaHeader(width = 2, height = 1, depth = 8, descriptor = 0x20, type = 3)
        val gray = TgaDecoder.decode(grayHeader + byteArrayOf(10, 200.toByte()))
        assertEquals(0xFF0A0A0A.toInt(), gray.argb[0])
        assertEquals(0xFFC8C8C8.toInt(), gray.argb[1])
    }

    @Test
    fun tgaRejectsTruncatedAndOverflowingRle() {
        val truncated = tgaHeader(width = 2, height = 2, depth = 24, descriptor = 0x20, type = 2) + ByteArray(4)
        try {
            TgaDecoder.decode(truncated)
            fail("Expected truncated TGA to fail")
        } catch (_: IOException) {
            // expected
        }
        val overflow = tgaHeader(width = 2, height = 1, depth = 24, descriptor = 0x20, type = 10) +
            byteArrayOf(0x85.toByte(), 1, 2, 3)
        try {
            TgaDecoder.decode(overflow)
            fail("Expected overflowing RLE to fail")
        } catch (_: IOException) {
            // expected
        }
    }

    // ---- ICO ---------------------------------------------------------------------------------

    @Test
    fun icoDecodes32BitDibWithBottomUpRows() {
        val dib = ByteArrayOutputStream()
        val p = dib
        p.write(le32(40))
        p.write(le32(2))
        p.write(le32(4)) // height * 2
        p.write(le16(1))
        p.write(le16(32))
        p.write(le32(0))
        p.write(le32(0))
        p.write(ByteArray(16))
        // Bottom row: blue opaque, transparent black; top row: red opaque, green opaque.
        p.write(byteArrayOf(255.toByte(), 0, 0, 255.toByte(), 0, 0, 0, 0))
        p.write(byteArrayOf(0, 0, 255.toByte(), 255.toByte(), 0, 255.toByte(), 0, 255.toByte()))
        p.write(ByteArray(8)) // AND mask padding
        val ico = icoFile(dib.toByteArray(), width = 2, height = 2, bitCount = 32)
        val decoded = IcoDecoder.decode(ico) as ImageDecodeResult.Raster
        assertEquals(2, decoded.image.width)
        assertEquals(2, decoded.image.height)
        assertEquals(0xFFFF0000.toInt(), decoded.image.argb[0])
        assertEquals(0xFF00FF00.toInt(), decoded.image.argb[1])
        assertEquals(0xFF0000FF.toInt(), decoded.image.argb[2])
        assertEquals(0x00000000, decoded.image.argb[3])
    }

    @Test
    fun icoUsesPngCompressedEntryWhenPresent() {
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4,
        )
        val bytes = ByteArrayOutputStream().apply {
            write(le16(0))
            write(le16(1))
            write(le16(1))
            write(16)
            write(16)
            write(0)
            write(0)
            write(le16(1))
            write(le16(32))
            write(le32(png.size))
            write(le32(22))
            write(png)
        }.toByteArray()
        val decoded = IcoDecoder.decode(bytes) as ImageDecodeResult.Encoded
        assertEquals("image/png", decoded.mime)
        assertArrayEquals(png, decoded.bytes)
    }

    @Test
    fun ico24BitUsesAndMaskForTransparency() {
        val dib = ByteArrayOutputStream()
        dib.write(le32(40))
        dib.write(le32(2))
        dib.write(le32(2)) // height * 2 for a single row
        dib.write(le16(1))
        dib.write(le16(24))
        dib.write(le32(0))
        dib.write(le32(0))
        dib.write(ByteArray(16))
        // BGR pixels: blue, white; 2 bytes row padding.
        dib.write(byteArrayOf(255.toByte(), 0, 0, 255.toByte(), 255.toByte(), 255.toByte(), 0, 0))
        dib.write(byteArrayOf(0x80.toByte(), 0, 0, 0)) // first pixel masked transparent
        val ico = icoFile(dib.toByteArray(), width = 2, height = 1, bitCount = 24)
        val decoded = IcoDecoder.decode(ico) as ImageDecodeResult.Raster
        assertEquals(0x000000FF, decoded.image.argb[0])
        assertEquals(0xFFFFFFFF.toInt(), decoded.image.argb[1])
    }

    // ---- Raw / routing -----------------------------------------------------------------------

    @Test
    fun rawPreviewExtractorPicksLargestJpeg() {
        val small = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 0xFF.toByte(), 0xD9.toByte())
        val large = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 3, 4, 5, 6, 0xFF.toByte(), 0xD9.toByte())
        val bytes = byteArrayOf(9, 9) + small + byteArrayOf(7) + large + byteArrayOf(8)
        assertArrayEquals(large, RawPreviewExtractor.extractJpeg(bytes))
        assertTrue(ImageFormatSupport.usesCustomDecoder("photo.TGA"))
        assertTrue(ImageFormatSupport.usesCustomDecoder("raw.CR2"))
        val raster = ImageFormatSupport.decode(
            "icon.tga",
            tgaHeader(width = 1, height = 1, depth = 24, descriptor = 0x20, type = 2) + byteArrayOf(10, 20, 30),
        ) as ImageDecodeResult.Raster
        assertEquals(0xFF1E140A.toInt(), raster.image.argb[0])
    }

    // ---- TIFF --------------------------------------------------------------------------------

    @Test
    fun tiffUncompressedRgbLittleEndian() {
        val data = byteArrayOf(255.toByte(), 0, 0, 0, 255.toByte(), 0)
        val bytes = buildTiff(little = true, width = 2, height = 1, bits = listOf(8, 8, 8), samples = 3, photometric = 2, strip = data)
        val image = TiffDecoder.decode(bytes)
        assertEquals(2, image.width)
        assertEquals(1, image.height)
        assertEquals(0xFFFF0000.toInt(), image.argb[0])
        assertEquals(0xFF00FF00.toInt(), image.argb[1])
    }

    @Test
    fun tiffBigEndianGrayscaleAndOrientation() {
        val gray = buildTiff(little = false, width = 2, height = 1, bits = listOf(8), samples = 1, photometric = 1, strip = byteArrayOf(0, 128.toByte()))
        val decoded = TiffDecoder.decode(gray)
        assertEquals(0xFF000000.toInt(), decoded.argb[0])
        assertEquals(0xFF808080.toInt(), decoded.argb[1])

        val rotated = buildTiff(
            little = true,
            width = 2,
            height = 1,
            bits = listOf(8),
            samples = 1,
            photometric = 1,
            strip = byteArrayOf(10, 20),
            orientation = 6,
        )
        val out = TiffDecoder.decode(rotated)
        assertEquals(1, out.width)
        assertEquals(2, out.height)
        assertEquals(0xFF0A0A0A.toInt(), out.argb[0])
        assertEquals(0xFF141414.toInt(), out.argb[1])
    }

    @Test
    fun tiffPackBitsPredictorAndLzw() {
        val packBits = buildTiff(
            little = true,
            width = 5,
            height = 1,
            bits = listOf(8),
            samples = 1,
            photometric = 1,
            compression = 32773,
            strip = byteArrayOf(0xFE.toByte(), 10, 0x01, 20, 30),
        )
        val unpacked = TiffDecoder.decode(packBits)
        assertEquals(listOf(10, 10, 10, 20, 30), unpacked.argb.map { it and 0xFF })

        val predictor = buildTiff(
            little = true,
            width = 2,
            height = 1,
            bits = listOf(8, 8, 8),
            samples = 3,
            photometric = 2,
            predictor = 2,
            strip = byteArrayOf(10, 20, 30, 5, 6, 7),
        )
        val predicted = TiffDecoder.decode(predictor)
        assertEquals((0xFF shl 24) or (10 shl 16) or (20 shl 8) or 30, predicted.argb[0])
        assertEquals((0xFF shl 24) or (15 shl 16) or (26 shl 8) or 37, predicted.argb[1])

        val lzwData = packNineBitCodes(listOf(256, 1, 2, 3, 4, 5, 6, 257))
        val lzw = buildTiff(
            little = true,
            width = 2,
            height = 1,
            bits = listOf(8, 8, 8),
            samples = 3,
            photometric = 2,
            compression = 5,
            strip = lzwData,
        )
        val decoded = TiffDecoder.decode(lzw)
        assertEquals(2, decoded.width)
        assertEquals((0xFF shl 24) or (1 shl 16) or (2 shl 8) or 3, decoded.argb[0])
        assertEquals((0xFF shl 24) or (4 shl 16) or (5 shl 8) or 6, decoded.argb[1])
    }

    @Test
    fun tiffRejectsExcessiveSamplesAndBoundsLzwOutput() {
        val excessiveSamples = buildTiff(
            little = true,
            width = 1,
            height = 1,
            bits = listOf(8),
            samples = 100,
            photometric = 2,
            strip = byteArrayOf(1, 2, 3),
        )
        try {
            TiffDecoder.decode(excessiveSamples)
            fail("Expected excessive samplesPerPixel to be rejected")
        } catch (_: IOException) {
            // expected
        }

        // LZW stream emitting more bytes than expected (2 bytes needed for 2x1 grayscale) stops safely at expected size.
        val longLzw = packNineBitCodes(listOf(256, 10, 20, 30, 40, 50, 60, 70, 80, 257))
        val bounded = buildTiff(
            little = true,
            width = 2,
            height = 1,
            bits = listOf(8),
            samples = 1,
            photometric = 1,
            compression = 5,
            strip = longLzw,
        )
        val image = TiffDecoder.decode(bounded)
        assertEquals(2, image.width)
        assertEquals(0xFF0A0A0A.toInt(), image.argb[0])
        assertEquals(0xFF141414.toInt(), image.argb[1])
    }

    // ---- Builders ----------------------------------------------------------------------------

    private fun tgaHeader(width: Int, height: Int, depth: Int, descriptor: Int, type: Int): ByteArray {
        val header = ByteArray(18)
        header[2] = type.toByte()
        header[12] = (width and 0xFF).toByte()
        header[13] = ((width shr 8) and 0xFF).toByte()
        header[14] = (height and 0xFF).toByte()
        header[15] = ((height shr 8) and 0xFF).toByte()
        header[16] = depth.toByte()
        header[17] = descriptor.toByte()
        return header
    }

    private fun icoFile(dib: ByteArray, width: Int, height: Int, bitCount: Int): ByteArray {
        return ByteArrayOutputStream().apply {
            write(le16(0))
            write(le16(1))
            write(le16(1))
            write(width.coerceAtMost(255))
            write(height.coerceAtMost(255))
            write(0)
            write(0)
            write(le16(1))
            write(le16(bitCount))
            write(le32(dib.size))
            write(le32(22))
            write(dib)
        }.toByteArray()
    }

    private fun buildTiff(
        little: Boolean,
        width: Int,
        height: Int,
        bits: List<Int>,
        samples: Int,
        photometric: Int,
        strip: ByteArray,
        compression: Int = 1,
        predictor: Int? = null,
        orientation: Int? = null,
    ): ByteArray {
        data class Spec(val tag: Int, val type: Int, val values: List<Long>, val data: ByteArray? = null)
        val entries = mutableListOf(
            Spec(256, 4, listOf(width.toLong())),
            Spec(257, 4, listOf(height.toLong())),
            Spec(258, 3, bits.map { it.toLong() }),
            Spec(259, 3, listOf(compression.toLong())),
            Spec(262, 3, listOf(photometric.toLong())),
            Spec(273, 4, listOf(0L)), // strip offset patched later
            Spec(277, 3, listOf(samples.toLong())),
            Spec(278, 4, listOf(height.toLong())),
            Spec(279, 4, listOf(strip.size.toLong())),
            Spec(284, 3, listOf(1L)),
        )
        if (predictor != null) entries.add(Spec(317, 3, listOf(predictor.toLong())))
        if (orientation != null) entries.add(Spec(274, 3, listOf(orientation.toLong())))
        entries.sortBy { it.tag }

        fun valueBytes(spec: Spec): ByteArray {
            if (spec.data != null) return spec.data
            val out = ByteArrayOutputStream()
            spec.values.forEach { value ->
                when (spec.type) {
                    3 -> out.write(if (little) le16(value.toInt()) else be16(value.toInt()))
                    4 -> out.write(if (little) le32(value.toInt()) else be32(value.toInt()))
                }
            }
            return out.toByteArray()
        }

        val extra = ByteArrayOutputStream()
        val ifdStart = 8
        val ifdSize = 2 + entries.size * 12 + 4
        val extraStart = ifdStart + ifdSize
        val valueOffsets = mutableMapOf<Int, Int>()
        entries.forEach { spec ->
            val bytes = valueBytes(spec)
            if (bytes.size > 4) {
                valueOffsets[spec.tag] = extraStart + extra.size()
                extra.write(bytes)
            }
        }
        val stripOffset = extraStart + extra.size()
        extra.write(strip)

        val out = ByteArrayOutputStream()
        out.write(if (little) byteArrayOf('I'.code.toByte(), 'I'.code.toByte()) else byteArrayOf('M'.code.toByte(), 'M'.code.toByte()))
        out.write(if (little) le16(42) else be16(42))
        out.write(if (little) le32(ifdStart) else be32(ifdStart))
        out.write(if (little) le16(entries.size) else be16(entries.size))
        entries.forEach { spec ->
            out.write(if (little) le16(spec.tag) else be16(spec.tag))
            out.write(if (little) le16(spec.type) else be16(spec.type))
            out.write(if (little) le32(spec.values.size.coerceAtLeast(if (spec.data != null) 1 else 0)) else be32(spec.values.size.coerceAtLeast(if (spec.data != null) 1 else 0)))
            val bytes = if (spec.tag == 273) valueBytes(Spec(273, 4, listOf(stripOffset.toLong()))) else valueBytes(spec)
            if (bytes.size <= 4) {
                out.write(bytes)
                repeat(4 - bytes.size) { out.write(0) }
            } else {
                val offset = valueOffsets[spec.tag] ?: 0
                out.write(if (little) le32(offset) else be32(offset))
            }
        }
        out.write(ByteArray(4)) // next IFD offset
        out.write(extra.toByteArray())
        return out.toByteArray()
    }

    private fun packNineBitCodes(codes: List<Int>): ByteArray {
        val out = ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        codes.forEach { code ->
            buffer = (buffer shl 9) or code
            bits += 9
            while (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        if (bits > 0) out.write((buffer shl (8 - bits)) and 0xFF)
        return out.toByteArray()
    }

    private fun le16(value: Int) = byteArrayOf((value and 0xFF).toByte(), ((value shr 8) and 0xFF).toByte())
    private fun le32(value: Int) = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 24) and 0xFF).toByte(),
    )
    private fun be16(value: Int) = byteArrayOf(((value shr 8) and 0xFF).toByte(), (value and 0xFF).toByte())
    private fun be32(value: Int) = byteArrayOf(
        ((value shr 24) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )
}
