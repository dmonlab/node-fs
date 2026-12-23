package com.dmonlab.nodefs.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

/** Common audio tag fields read from MP3 (ID3v2/ID3v1), FLAC (Vorbis comments) and WAV (RIFF INFO). */
data class AudioMetadata(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val track: String = "",
    val year: String = "",
    val genre: String = "",
    val codec: String = "",
) {
    val isEmpty: Boolean
        get() = title.isBlank() && artist.isBlank() && album.isBlank() && track.isBlank() && year.isBlank() && genre.isBlank()

    fun isEditable(): Boolean = codec == "MP3" || codec == "FLAC"
}

object AudioMetadataStore {
    fun read(file: File): AudioMetadata {
        if (!file.isFile) throw IOException("File not found: ${file.name}")
        if (file.length() < 4) return AudioMetadata()
        val prefix = readPrefix(file, 12)
        return when {
            prefix.size >= 4 && prefix.copyOfRange(0, 4).contentEquals("fLaC".toByteArray(Charsets.US_ASCII)) -> readFlac(file)
            prefix.size >= 12 && prefix.copyOfRange(0, 4).contentEquals("RIFF".toByteArray(Charsets.US_ASCII)) &&
                prefix.copyOfRange(8, 12).contentEquals("WAVE".toByteArray(Charsets.US_ASCII)) -> readWav(file)
            else -> readId3(file)
        }
    }

    /** Rewrites metadata atomically, preserving the audio payload and unrelated tags. */
    fun write(file: File, metadata: AudioMetadata): File {
        val prefix = readPrefix(file, 12)
        val isFlac = prefix.size >= 4 && prefix.copyOfRange(0, 4).contentEquals("fLaC".toByteArray(Charsets.US_ASCII))
        val isWav = prefix.size >= 12 && prefix.copyOfRange(0, 4).contentEquals("RIFF".toByteArray(Charsets.US_ASCII)) &&
            prefix.copyOfRange(8, 12).contentEquals("WAVE".toByteArray(Charsets.US_ASCII))
        return when {
            isFlac -> rewriteAtomically(file) { temp -> writeFlac(file, temp, metadata) }
            isWav -> throw IOException("Editing tags in WAV files isn't supported yet.")
            else -> rewriteAtomically(file) { temp -> writeId3(file, temp, metadata) }
        }
    }

    fun supportsEditing(fileName: String): Boolean = FileClassifier.extensionOf(fileName) in setOf("mp3", "flac")

    // ---- ID3 (MP3) ---------------------------------------------------------------------------

    private fun readId3(file: File): AudioMetadata {
        var title = ""
        var artist = ""
        var album = ""
        var track = ""
        var year = ""
        var genre = ""
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            if (length >= 10) {
                val header = ByteArray(10)
                raf.seek(0)
                raf.readFully(header)
                if (header.copyOfRange(0, 3).contentEquals("ID3".toByteArray(Charsets.US_ASCII))) {
                    val major = header[3].toInt() and 0xFF
                    val flags = header[5].toInt() and 0xFF
                    val size = syncSafe(header, 6)
                    val tagEnd = (10L + size).coerceAtMost(length)
                    var pos = 10L
                    if (flags and 0x40 != 0) {
                        val ext = ByteArray(4)
                        if (pos + 4 <= tagEnd) {
                            raf.seek(pos)
                            raf.readFully(ext)
                            val extSize = if (major >= 4) syncSafe(ext, 0) else be32(ext, 0)
                            pos += if (major >= 4) extSize.coerceAtLeast(4).toLong() else extSize.toLong() + 4L
                        }
                    }
                    val idLength = if (major == 2) 3 else 4
                    val headerLength = if (major == 2) 6 else 10
                    while (pos + headerLength <= tagEnd) {
                        val frameHeader = ByteArray(headerLength)
                        raf.seek(pos)
                        raf.readFully(frameHeader)
                        if (frameHeader[0].toInt() == 0) break
                        val id = String(frameHeader, 0, idLength, Charsets.ISO_8859_1)
                        if (!id.all { it.isLetterOrDigit() }) break
                        val frameSize = when (major) {
                            2 -> ((frameHeader[3].toInt() and 0xFF) shl 16) or
                                ((frameHeader[4].toInt() and 0xFF) shl 8) or
                                (frameHeader[5].toInt() and 0xFF)
                            4 -> syncSafe(frameHeader, 4)
                            else -> be32(frameHeader, 4)
                        }
                        if (frameSize <= 0 || pos + headerLength + frameSize > tagEnd) break
                        pos += headerLength
                        val text = when (id) {
                            "TIT2", "TT2" -> "title"
                            "TPE1", "TP1" -> "artist"
                            "TALB", "TAL" -> "album"
                            "TRCK", "TRK" -> "track"
                            "TYER", "TDRC", "TYE" -> "year"
                            "TCON", "TCO" -> "genre"
                            else -> null
                        }
                        if (text != null) {
                            val frame = ByteArray(frameSize)
                            raf.seek(pos)
                            raf.readFully(frame)
                            var value = decodeTextFrame(frame)
                            if (text == "genre") value = normalizeGenre(value)
                            if (value.isNotBlank()) {
                                when (text) {
                                    "title" -> if (title.isBlank()) title = value
                                    "artist" -> if (artist.isBlank()) artist = value
                                    "album" -> if (album.isBlank()) album = value
                                    "track" -> if (track.isBlank()) track = value
                                    "year" -> if (year.isBlank()) year = value
                                    "genre" -> if (genre.isBlank()) genre = value
                                }
                            }
                        }
                        pos += frameSize
                    }
                }
            }
            if (length >= 128) {
                val v1 = ByteArray(128)
                raf.seek(length - 128)
                raf.readFully(v1)
                if (v1.copyOfRange(0, 3).contentEquals("TAG".toByteArray(Charsets.US_ASCII))) {
                    fun field(start: Int, size: Int): String =
                        String(v1, start, size, Charsets.ISO_8859_1).trimEnd('\u0000', ' ')
                    if (title.isBlank()) title = field(3, 30)
                    if (artist.isBlank()) artist = field(33, 30)
                    if (album.isBlank()) album = field(63, 30)
                    if (year.isBlank()) year = field(93, 4)
                    val comment = v1.copyOfRange(97, 127)
                    if (track.isBlank() && comment[28].toInt() == 0 && comment[29].toInt() != 0) {
                        track = (comment[29].toInt() and 0xFF).toString()
                    }
                    if (genre.isBlank()) {
                        val index = v1[127].toInt() and 0xFF
                        if (index != 255) genre = id3v1Genre(index)
                    }
                }
            }
        }
        return AudioMetadata(title, artist, album, track, year, genre, codec = "MP3")
    }

    private fun writeId3(source: File, target: File, metadata: AudioMetadata) {
        val managedFrames = buildList {
            add(textFrame("TIT2", metadata.title))
            add(textFrame("TPE1", metadata.artist))
            add(textFrame("TALB", metadata.album))
            add(textFrame("TRCK", metadata.track))
            add(textFrame("TYER", metadata.year))
            add(textFrame("TCON", metadata.genre))
        }.filter { it.isNotEmpty() }
        val preservedFrames = runCatching { readExistingUnmanagedId3Frames(source) }.getOrDefault(emptyList())
        val frames = managedFrames + preservedFrames
        val payloadSize = frames.sumOf { it.size }
        val audioStart: Long
        val audioEnd: Long
        FileInputStream(source).use { raw ->
            val buffered = BufferedInputStream(raw)
            val prefix = readPrefix(source, 10)
            audioStart = if (prefix.size >= 10 && prefix.copyOfRange(0, 3).contentEquals("ID3".toByteArray(Charsets.US_ASCII))) {
                val size = syncSafe(prefix, 6)
                val footer = if ((prefix[5].toInt() and 0x10) != 0) 10L else 0L
                (10L + size + footer).coerceAtMost(source.length())
            } else 0L
            val length = source.length()
            audioEnd = if (length - audioStart >= 128 && hasId3v1Tail(source, length)) length - 128 else length
            BufferedOutputStream(FileOutputStream(target)).use { output ->
                if (frames.isNotEmpty() && payloadSize > 0) {
                    val header = ByteArray(10)
                    "ID3".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
                    header[3] = 3
                    header[4] = 0
                    header[5] = 0
                    val size = payloadSize
                    header[6] = ((size shr 21) and 0x7F).toByte()
                    header[7] = ((size shr 14) and 0x7F).toByte()
                    header[8] = ((size shr 7) and 0x7F).toByte()
                    header[9] = (size and 0x7F).toByte()
                    output.write(header)
                    frames.forEach { output.write(it) }
                }
                var skip = audioStart
                while (skip > 0) {
                    val skipped = buffered.skip(skip)
                    if (skipped <= 0) break
                    skip -= skipped
                }
                var remaining = (audioEnd - audioStart).coerceAtLeast(0L)
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (remaining > 0) {
                    val read = buffered.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    remaining -= read
                }
            }
        }
    }

    /**
     * Copies non-managed ID3v2.3/2.4 frames (such as APIC cover art, COMM comments, USLT lyrics,
     * TXXX custom tags) from [source] normalized into ID3v2.3 frame headers so editing basic text
     * tags never discards embedded artwork or extra metadata.
     */
    private fun readExistingUnmanagedId3Frames(source: File): List<ByteArray> {
        val preserved = mutableListOf<ByteArray>()
        var preservedBytes = 0L
        RandomAccessFile(source, "r").use { raf ->
            val length = raf.length()
            if (length < 10) return emptyList()
            val header = ByteArray(10)
            raf.seek(0)
            raf.readFully(header)
            if (!header.copyOfRange(0, 3).contentEquals("ID3".toByteArray(Charsets.US_ASCII))) return emptyList()
            val major = header[3].toInt() and 0xFF
            val flags = header[5].toInt() and 0xFF
            // Only copy v2.3/v2.4 frames without tag-wide unsynchronisation.
            if (major != 3 && major != 4) return emptyList()
            if (flags and 0x80 != 0) return emptyList()
            val tagSize = syncSafe(header, 6)
            val tagEnd = (10L + tagSize).coerceAtMost(length)
            var pos = 10L
            if (flags and 0x40 != 0) {
                if (pos + 4 <= tagEnd) {
                    val ext = ByteArray(4)
                    raf.seek(pos)
                    raf.readFully(ext)
                    val extSize = if (major >= 4) syncSafe(ext, 0) else be32(ext, 0)
                    pos += if (major >= 4) extSize.coerceAtLeast(4).toLong() else extSize.toLong() + 4L
                }
            }
            while (pos + 10L <= tagEnd) {
                val frameHeader = ByteArray(10)
                raf.seek(pos)
                raf.readFully(frameHeader)
                if (frameHeader[0].toInt() == 0) break
                val id = String(frameHeader, 0, 4, Charsets.ISO_8859_1)
                if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) break
                val frameSize = if (major == 4) syncSafe(frameHeader, 4) else be32(frameHeader, 4)
                if (frameSize <= 0 || pos + 10L + frameSize > tagEnd) break
                pos += 10L
                val v4FormatFlags = if (major == 4) frameHeader[9].toInt() and 0x0F else 0
                if (id !in MANAGED_ID3_FRAMES && v4FormatFlags == 0 && preservedBytes + 10L + frameSize <= MAX_PRESERVED_ID3_BYTES) {
                    val frame = ByteArray(10 + frameSize)
                    frameHeader.copyInto(frame, destinationOffset = 0, startIndex = 0, endIndex = 4)
                    frame[4] = ((frameSize shr 24) and 0xFF).toByte()
                    frame[5] = ((frameSize shr 16) and 0xFF).toByte()
                    frame[6] = ((frameSize shr 8) and 0xFF).toByte()
                    frame[7] = (frameSize and 0xFF).toByte()
                    if (major == 3) {
                        frame[8] = frameHeader[8]
                        frame[9] = frameHeader[9]
                    }
                    raf.seek(pos)
                    raf.readFully(frame, 10, frameSize)
                    preserved.add(frame)
                    preservedBytes += frame.size
                }
                pos += frameSize
            }
        }
        return preserved
    }

    private fun textFrame(id: String, value: String): ByteArray {
        if (value.isBlank()) return ByteArray(0)
        val text = value.trim().toByteArray(Charsets.UTF_16LE)
        val payload = ByteArray(1 + 2 + text.size + 2)
        payload[0] = 1 // UTF-16 with BOM
        payload[1] = 0xFF.toByte()
        payload[2] = 0xFE.toByte()
        text.copyInto(payload, 3)
        val frame = ByteArray(10 + payload.size)
        id.toByteArray(Charsets.US_ASCII).copyInto(frame, 0)
        val size = payload.size
        frame[4] = ((size shr 24) and 0xFF).toByte()
        frame[5] = ((size shr 16) and 0xFF).toByte()
        frame[6] = ((size shr 8) and 0xFF).toByte()
        frame[7] = (size and 0xFF).toByte()
        payload.copyInto(frame, 10)
        return frame
    }

    private fun decodeTextFrame(frame: ByteArray): String {
        if (frame.isEmpty()) return ""
        val encoding = frame[0].toInt() and 0xFF
        val payload = frame.copyOfRange(1, frame.size)
        val decoded = when (encoding) {
            0 -> String(payload, Charsets.ISO_8859_1)
            1 -> if (payload.size >= 2 && payload[0] == 0xFF.toByte() && payload[1] == 0xFE.toByte()) {
                String(payload, 2, payload.size - 2, Charsets.UTF_16LE)
            } else if (payload.size >= 2 && payload[0] == 0xFE.toByte() && payload[1] == 0xFF.toByte()) {
                String(payload, 2, payload.size - 2, Charsets.UTF_16BE)
            } else {
                String(payload, Charsets.UTF_16)
            }
            2 -> String(payload, Charsets.UTF_16BE)
            3 -> String(payload, Charsets.UTF_8)
            else -> String(payload, Charsets.ISO_8859_1)
        }
        return decoded.split('\u0000').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
    }

    private fun normalizeGenre(value: String): String {
        val numeric = Regex("""^\((\d+)\)(.*)$""").matchEntire(value.trim())
        if (numeric != null) {
            val rest = numeric.groupValues[2].trim()
            if (rest.isNotEmpty()) return rest
            numeric.groupValues[1].toIntOrNull()?.let { return id3v1Genre(it) }
        }
        val plain = value.trim().toIntOrNull()
        if (plain != null && value.trim().all { it.isDigit() }) return id3v1Genre(plain)
        return value
    }

    private fun id3v1Genre(index: Int): String = genres.getOrElse(index) { index.toString() }

    // ---- FLAC --------------------------------------------------------------------------------

    private fun readFlac(file: File): AudioMetadata {
        var title = ""
        var artist = ""
        var album = ""
        var track = ""
        var year = ""
        var genre = ""
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            var pos = 4L
            while (pos + 4 <= length) {
                raf.seek(pos)
                val header = ByteArray(4)
                raf.readFully(header)
                val last = header[0].toInt() and 0x80 != 0
                val type = header[0].toInt() and 0x7F
                val blockLength = ((header[1].toInt() and 0xFF) shl 16) or
                    ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
                if (blockLength < 0 || pos + 4 + blockLength > length) break
                if (type == 4) {
                    val block = ByteArray(blockLength)
                    raf.readFully(block)
                    val comments = parseVorbisComments(block)
                    fun values(key: String): String = comments.filter { it.first == key }.joinToString(", ") { it.second }.trim()
                    title = values("TITLE")
                    artist = values("ARTIST")
                    album = values("ALBUM")
                    track = values("TRACKNUMBER")
                    year = values("DATE").ifBlank { values("YEAR") }
                    genre = values("GENRE")
                    break
                }
                pos += 4 + blockLength
                if (last) break
            }
        }
        return AudioMetadata(title, artist, album, track, year, genre, codec = "FLAC")
    }

    private fun parseVorbisComments(block: ByteArray): List<Pair<String, String>> {
        if (block.size < 8) return emptyList()
        var pos = 0
        val vendorLength = le32(block, pos).toInt().coerceAtLeast(0)
        pos += 4
        if (pos + vendorLength > block.size) return emptyList()
        pos += vendorLength
        if (pos + 4 > block.size) return emptyList()
        val count = le32(block, pos).toInt().coerceAtLeast(0)
        pos += 4
        val result = mutableListOf<Pair<String, String>>()
        repeat(count) {
            if (pos + 4 > block.size) return result
            val length = le32(block, pos).toInt().coerceAtLeast(0)
            pos += 4
            if (length < 0 || pos + length > block.size) return result
            val comment = String(block, pos, length, Charsets.UTF_8)
            pos += length
            val eq = comment.indexOf('=')
            if (eq > 0) {
                result.add(comment.substring(0, eq).uppercase(Locale.ROOT) to comment.substring(eq + 1).trim())
            }
        }
        return result
    }

    private fun writeFlac(source: File, target: File, metadata: AudioMetadata) {
        val blocks = mutableListOf<Pair<Int, ByteArray>>()
        var audioOffset: Long
        RandomAccessFile(source, "r").use { raf ->
            val length = raf.length()
            var pos = 4L
            while (pos + 4 <= length) {
                raf.seek(pos)
                val header = ByteArray(4)
                raf.readFully(header)
                val last = header[0].toInt() and 0x80 != 0
                val type = header[0].toInt() and 0x7F
                val blockLength = ((header[1].toInt() and 0xFF) shl 16) or
                    ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
                if (blockLength < 0 || pos + 4 + blockLength > length) throw IOException("This FLAC file's metadata is truncated.")
                val data = ByteArray(blockLength)
                raf.readFully(data)
                blocks.add(type to data)
                pos += 4 + blockLength
                if (last) break
            }
            audioOffset = pos
        }
        val existing = blocks.firstOrNull { it.first == 4 }?.second
        val existingComments = existing?.let(::parseVorbisComments).orEmpty()
        val vendor = existing?.let { block ->
            val vendorLength = le32(block, 0).toInt().coerceAtLeast(0)
            if (4 + vendorLength <= block.size) String(block, 4, vendorLength, Charsets.UTF_8) else null
        } ?: "Node FS"
        val managed = linkedMapOf(
            "TITLE" to metadata.title.trim(),
            "ARTIST" to metadata.artist.trim(),
            "ALBUM" to metadata.album.trim(),
            "TRACKNUMBER" to metadata.track.trim(),
            "DATE" to metadata.year.trim(),
            "GENRE" to metadata.genre.trim(),
        )
        val comments = mutableListOf<String>()
        managed.forEach { (key, value) -> if (value.isNotEmpty()) comments.add("$key=$value") }
        existingComments.filter { it.first !in managed }.forEach { (key, value) -> comments.add("$key=$value") }
        val commentBlock = buildFlacCommentBlock(vendor, comments)
        val rewritten = mutableListOf<Pair<Int, ByteArray>>()
        var inserted = false
        for ((type, data) in blocks) {
            if (type == 4) {
                if (!inserted) {
                    rewritten.add(4 to commentBlock)
                    inserted = true
                }
            } else {
                rewritten.add(type to data)
            }
        }
        if (!inserted) {
            val insertAt = if (rewritten.firstOrNull()?.first == 0) 1 else 0
            rewritten.add(insertAt, 4 to commentBlock)
        }
        BufferedOutputStream(FileOutputStream(target)).use { output ->
            output.write("fLaC".toByteArray(Charsets.US_ASCII))
            rewritten.forEachIndexed { index, (type, data) ->
                val last = index == rewritten.lastIndex
                val header = byteArrayOf(
                    ((if (last) 0x80 else 0) or type).toByte(),
                    ((data.size shr 16) and 0xFF).toByte(),
                    ((data.size shr 8) and 0xFF).toByte(),
                    (data.size and 0xFF).toByte(),
                )
                output.write(header)
                output.write(data)
            }
            FileInputStream(source).use { input ->
                var skip = audioOffset
                while (skip > 0) {
                    val skipped = input.skip(skip)
                    if (skipped <= 0) break
                    skip -= skipped
                }
                input.copyTo(output, DEFAULT_BUFFER_SIZE)
            }
        }
    }

    private fun buildFlacCommentBlock(vendor: String, comments: List<String>): ByteArray {
        val vendorBytes = vendor.toByteArray(Charsets.UTF_8)
        val out = java.io.ByteArrayOutputStream()
        fun writeLe32(value: Int) {
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
            out.write((value shr 16) and 0xFF)
            out.write((value shr 24) and 0xFF)
        }
        writeLe32(vendorBytes.size)
        out.write(vendorBytes)
        writeLe32(comments.size)
        comments.forEach { comment ->
            val bytes = comment.toByteArray(Charsets.UTF_8)
            writeLe32(bytes.size)
            out.write(bytes)
        }
        return out.toByteArray()
    }

    // ---- WAV ---------------------------------------------------------------------------------

    private fun readWav(file: File): AudioMetadata {
        var title = ""
        var artist = ""
        var album = ""
        var track = ""
        var year = ""
        var genre = ""
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            var pos = 12L
            while (pos + 8 <= length) {
                raf.seek(pos)
                val header = ByteArray(8)
                raf.readFully(header)
                val id = String(header, 0, 4, Charsets.US_ASCII)
                val size = le32(header, 4)
                val dataStart = pos + 8
                if (dataStart + size > length) break
                if (id == "LIST" && size >= 4 && size <= 1024 * 1024) {
                    val data = ByteArray(size.toInt())
                    raf.seek(dataStart)
                    raf.readFully(data)
                    if (data.copyOfRange(0, 4).contentEquals("INFO".toByteArray(Charsets.US_ASCII))) {
                        var sub = 4
                        while (sub + 8 <= data.size) {
                            val subId = String(data, sub, 4, Charsets.US_ASCII)
                            val subSize = le32(data, sub + 4).toInt().coerceAtLeast(0)
                            val valueStart = sub + 8
                            if (subSize < 0 || valueStart + subSize > data.size) break
                            val value = String(data, valueStart, subSize, Charsets.ISO_8859_1).trim('\u0000', ' ')
                            when (subId) {
                                "INAM" -> title = value
                                "IART" -> artist = value
                                "IPRD" -> album = value
                                "ITRK" -> track = value
                                "ICRD" -> year = value
                                "IGNR" -> genre = value
                            }
                            sub = valueStart + subSize + (subSize and 1)
                        }
                    }
                }
                if (id == "data") break
                pos = dataStart + size + (size and 1L)
            }
        }
        return AudioMetadata(title, artist, album, track, year, genre, codec = "WAV")
    }

    // ---- Shared helpers ----------------------------------------------------------------------

    private fun rewriteAtomically(source: File, block: (File) -> Unit): File {
        val parent = source.parentFile ?: throw IOException("Invalid audio file location.")
        val temp = File(parent, ".${source.name}.${System.nanoTime()}.part")
        try {
            block(temp)
            try {
                Files.move(temp.toPath(), source.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), source.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
        return source
    }

    private fun readPrefix(file: File, count: Int): ByteArray {
        val length = file.length().coerceAtMost(count.toLong()).toInt()
        val bytes = ByteArray(length)
        if (length > 0) RandomAccessFile(file, "r").use { it.readFully(bytes) }
        return bytes
    }

    private fun hasId3v1Tail(file: File, length: Long): Boolean {
        if (length < 128) return false
        val tag = ByteArray(3)
        RandomAccessFile(file, "r").use {
            it.seek(length - 128)
            it.readFully(tag)
        }
        return tag.contentEquals("TAG".toByteArray(Charsets.US_ASCII))
    }

    private fun syncSafe(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)

    private fun be32(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun le32(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)

    private val MANAGED_ID3_FRAMES = setOf("TIT2", "TPE1", "TALB", "TRCK", "TYER", "TDRC", "TCON")
    private const val MAX_PRESERVED_ID3_BYTES = 32L * 1024L * 1024L

    private val genres = listOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop", "Jazz", "Metal",
        "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno", "Industrial",
        "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk",
        "Fusion", "Trance", "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise",
        "Alt. Rock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic",
        "Darkwave", "Techno-Industrial", "Electronic", "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta",
        "Top 40", "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret", "New Wave", "Psychedelic", "Rave", "Showtunes",
        "Trailer", "Lo-Fi", "Tribal", "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock",
    )
}
