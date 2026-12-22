package com.dmonlab.nodefs.data

import java.io.IOException

/** Reads the largest embedded JPEG preview (SOI…EOI) from camera RAW files that carry one. */
object RawPreviewExtractor {
    private const val MAX_PREVIEW_BYTES = 16 * 1024 * 1024

    fun extractJpeg(bytes: ByteArray): ByteArray? {
        if (bytes.size < 4) return null
        var best: ByteArray? = null
        var i = 0
        while (i + 2 < bytes.size) {
            if (bytes[i] == 0xFF.toByte() && bytes[i + 1] == 0xD8.toByte() && bytes[i + 2] == 0xFF.toByte()) {
                val end = findJpegEnd(bytes, i + 3)
                if (end > i) {
                    val length = end - i + 1
                    if (length in 4..MAX_PREVIEW_BYTES && (best == null || length > best.size)) {
                        best = bytes.copyOfRange(i, end + 1)
                    }
                    i = end + 1
                    continue
                }
            }
            i++
        }
        return best
    }

    private fun findJpegEnd(bytes: ByteArray, start: Int): Int {
        var i = start
        while (i + 1 < bytes.size) {
            if (bytes[i] == 0xFF.toByte() && bytes[i + 1] == 0xD9.toByte()) return i + 1
            // Bound work for malformed files: a preview can't be larger than the cap.
            if (i - start > MAX_PREVIEW_BYTES) return -1
            i++
        }
        return -1
    }
}

sealed interface ImageDecodeResult {
    data class Raster(val image: RasterImage) : ImageDecodeResult
    data class Encoded(val bytes: ByteArray, val mime: String) : ImageDecodeResult
}

/** Routes formats that Android's platform image codec doesn't handle to the bundled decoders. */
object ImageFormatSupport {
    private val rawExt = setOf("dng", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf", "pef", "srw")
    private val customExt = setOf("tga", "ico", "cur", "tif", "tiff") + rawExt

    fun usesCustomDecoder(fileName: String): Boolean = FileClassifier.extensionOf(fileName) in customExt

    fun decode(fileName: String, bytes: ByteArray): ImageDecodeResult? {
        return when (val ext = FileClassifier.extensionOf(fileName)) {
            "tga" -> ImageDecodeResult.Raster(TgaDecoder.decode(bytes))
            "ico", "cur" -> IcoDecoder.decode(bytes)
            "tif", "tiff" -> ImageDecodeResult.Raster(TiffDecoder.decode(bytes))
            "dng" -> runCatching { ImageDecodeResult.Raster(TiffDecoder.decode(bytes)) }.getOrNull()
                ?: RawPreviewExtractor.extractJpeg(bytes)?.let { ImageDecodeResult.Encoded(it, "image/jpeg") }
            in rawExt -> RawPreviewExtractor.extractJpeg(bytes)?.let { ImageDecodeResult.Encoded(it, "image/jpeg") }
                ?: throw IOException("No embedded preview was found in this ${ext.uppercase()} file.")
            else -> null
        }
    }
}
