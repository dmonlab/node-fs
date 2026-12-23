package com.dmonlab.nodefs.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class TextEditingTest {
    @Test
    fun detectsNormalizesAndAppliesLineEndings() {
        assertEquals(LineEnding.LF, TextEditing.detectLineEnding("a\nb"))
        assertEquals(LineEnding.CRLF, TextEditing.detectLineEnding("a\r\nb\rc"))
        assertEquals(LineEnding.CR, TextEditing.detectLineEnding("a\rb\nc"))
        assertEquals(LineEnding.LF, TextEditing.detectLineEnding("single line"))

        val mixed = "one\r\ntwo\rthree\nfour"
        assertEquals("one\ntwo\nthree\nfour", TextEditing.normalizeLineEndings(mixed))
        assertEquals("one\r\ntwo\r\nthree\r\nfour", TextEditing.applyLineEnding(mixed, LineEnding.CRLF))
        assertEquals("one\rtwo\rthree\rfour", TextEditing.applyLineEnding(mixed, LineEnding.CR))
        assertEquals("one\ntwo\nthree\nfour", TextEditing.applyLineEnding(mixed, LineEnding.LF))
    }

    @Test
    fun findsMatchesWithCaseAndWholeWordOptions() {
        val text = "Cat catalog CAT scatter cat"
        assertEquals(listOf(0, 4, 12, 17, 24), TextEditing.findMatches(text, "cat").map { it.start })
        assertEquals(listOf(4, 17, 24), TextEditing.findMatches(text, "cat", matchCase = true).map { it.start })
        assertEquals(listOf(0, 12, 24), TextEditing.findMatches(text, "cat", wholeWord = true).map { it.start })
        assertEquals(listOf(0), TextEditing.findMatches(text, "Cat", matchCase = true, wholeWord = true).map { it.start })
        assertTrue(TextEditing.findMatches(text, "").isEmpty())
        assertTrue(TextEditing.findMatches(text, "missing").isEmpty())
    }

    @Test
    fun replacesRangesAndAllMatches() {
        val text = "one two one TWO one"
        val match = TextEditing.findMatches(text, "one", matchCase = true)[1]
        assertEquals("one two 1 TWO one", TextEditing.replaceRange(text, match, "1"))
        val (replaced, count) = TextEditing.replaceAll(text, "one", "1", matchCase = true)
        assertEquals("1 two 1 TWO 1", replaced)
        assertEquals(3, count)
        val (noChange, zero) = TextEditing.replaceAll(text, "missing", "x")
        assertEquals(text, noChange)
        assertEquals(0, zero)
    }
}

class AudioMetadataTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun mp3TagsRoundTripPreserveAudioAndStripOldTags() {
        val file = temp.newFile("song.mp3")
        val audio = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte(), 1, 2, 3, 4, 5)
        file.writeBytes(audio)

        val empty = AudioMetadataStore.read(file)
        assertEquals("MP3", empty.codec)
        assertTrue(empty.isEmpty)

        val metadata = AudioMetadata(
            title = "Café Song",
            artist = "Ada & Bob",
            album = "Node Sessions",
            track = "3",
            year = "2026",
            genre = "Rock",
            codec = "MP3",
        )
        AudioMetadataStore.write(file, metadata)
        val bytes = file.readBytes()
        assertEquals("ID3", String(bytes, 0, 3, Charsets.US_ASCII))
        assertTrue("Audio payload should be preserved", bytes.takeLast(audio.size).toByteArray().contentEquals(audio))
        val read = AudioMetadataStore.read(file)
        assertEquals(metadata, read)

        val updated = metadata.copy(title = "New Title")
        AudioMetadataStore.write(file, updated)
        assertEquals(updated, AudioMetadataStore.read(file))
        assertEquals(audio.size + 10 + tagPayloadSize(updated), file.length().toInt())

        AudioMetadataStore.write(file, AudioMetadata(codec = "MP3"))
        assertFalse(file.readBytes().copyOfRange(0, 3).contentEquals("ID3".toByteArray(Charsets.US_ASCII)))
        assertTrue(AudioMetadataStore.read(file).isEmpty)
        assertTrue(file.readBytes().contentEquals(audio))
    }

    @Test
    fun mp3ReadsId3v1FallbackAndWriteRemovesIt() {
        val file = temp.newFile("old.mp3")
        val audio = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte())
        val tail = ByteArray(128)
        "TAG".toByteArray(Charsets.US_ASCII).copyInto(tail, 0)
        "Old Title".toByteArray(Charsets.ISO_8859_1).copyInto(tail, 3, endIndex = 9)
        "Old Artist".toByteArray(Charsets.ISO_8859_1).copyInto(tail, 33, endIndex = 10)
        "Old Album".toByteArray(Charsets.ISO_8859_1).copyInto(tail, 63, endIndex = 9)
        "1999".toByteArray(Charsets.ISO_8859_1).copyInto(tail, 93)
        tail[126] = 7
        tail[127] = 17
        file.writeBytes(audio + tail)

        val read = AudioMetadataStore.read(file)
        assertEquals("Old Title", read.title)
        assertEquals("Old Artist", read.artist)
        assertEquals("Old Album", read.album)
        assertEquals("1999", read.year)
        assertEquals("Rock", read.genre)

        AudioMetadataStore.write(file, AudioMetadata(title = "Fresh", codec = "MP3"))
        assertFalse(String(file.readBytes().takeLast(128).toByteArray(), Charsets.ISO_8859_1).startsWith("TAG"))
        assertEquals("Fresh", AudioMetadataStore.read(file).title)
    }

    @Test
    fun mp3WritePreservesCoverArtAndUnknownId3Frames() {
        val file = temp.newFile("artwork.mp3")
        val audio = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte(), 42, 43, 44)
        val apicPayload = byteArrayOf(0) + "image/png\u0000".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(3, 0, 0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)
        val commPayload = byteArrayOf(0) + "eng\u0000keep this comment".toByteArray(Charsets.ISO_8859_1)
        val tit2Payload = byteArrayOf(0) + "Original Title".toByteArray(Charsets.ISO_8859_1)

        fun v23Frame(id: String, payload: ByteArray): ByteArray {
            val frame = ByteArray(10 + payload.size)
            id.toByteArray(Charsets.US_ASCII).copyInto(frame, 0)
            frame[4] = ((payload.size shr 24) and 0xFF).toByte()
            frame[5] = ((payload.size shr 16) and 0xFF).toByte()
            frame[6] = ((payload.size shr 8) and 0xFF).toByte()
            frame[7] = (payload.size and 0xFF).toByte()
            payload.copyInto(frame, 10)
            return frame
        }

        val body = v23Frame("TIT2", tit2Payload) + v23Frame("APIC", apicPayload) + v23Frame("COMM", commPayload)
        val header = ByteArray(10).apply {
            "ID3".toByteArray(Charsets.US_ASCII).copyInto(this, 0)
            this[3] = 3
            this[6] = ((body.size shr 21) and 0x7F).toByte()
            this[7] = ((body.size shr 14) and 0x7F).toByte()
            this[8] = ((body.size shr 7) and 0x7F).toByte()
            this[9] = (body.size and 0x7F).toByte()
        }
        file.writeBytes(header + body + audio)

        assertEquals("Original Title", AudioMetadataStore.read(file).title)

        AudioMetadataStore.write(file, AudioMetadata(title = "Updated Title", artist = "New Artist", codec = "MP3"))
        val reread = AudioMetadataStore.read(file)
        assertEquals("Updated Title", reread.title)
        assertEquals("New Artist", reread.artist)

        val written = file.readBytes()
        val rawText = String(written, Charsets.ISO_8859_1)
        assertTrue("APIC cover art frame should be preserved", rawText.contains("APIC"))
        assertTrue("APIC payload should be preserved", rawText.contains("image/png"))
        assertTrue("COMM frame should be preserved", rawText.contains("keep this comment"))
        assertTrue("Audio payload should be preserved", written.takeLast(audio.size).toByteArray().contentEquals(audio))
    }

    @Test
    fun flacVorbisCommentsRoundTripAndPreserveOtherBlocks() {
        val file = temp.newFile("track.flac")
        val streamInfo = ByteArray(34) { 0x11 }
        val picture = ByteArray(12) { 0x22 }
        val vendor = "Original"
        val initialComments = listOf("TITLE=Old Title", "COMMENT=keep me")
        val vorbis = buildVorbis(vendor, initialComments)
        val audio = byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x69, 0x18, 9, 8, 7, 6)
        val original = buildFlac(listOf(0 to streamInfo, 6 to picture, 4 to vorbis), audio)
        file.writeBytes(original)

        val read = AudioMetadataStore.read(file)
        assertEquals("FLAC", read.codec)
        assertEquals("Old Title", read.title)

        val updated = AudioMetadata(
            title = "New Title",
            artist = "Artist",
            album = "Album",
            track = "2/10",
            year = "2026",
            genre = "Jazz",
            codec = "FLAC",
        )
        AudioMetadataStore.write(file, updated)
        val written = file.readBytes()
        assertTrue(String(written, Charsets.ISO_8859_1).contains("COMMENT=keep me"))
        assertTrue(written.takeLast(audio.size).toByteArray().contentEquals(audio))
        // Streaminfo and picture blocks are still present.
        assertTrue(written.toList().windowed(4).any { it.all { b -> b == 0x11.toByte() } })
        assertTrue(written.toList().windowed(4).any { it.all { b -> b == 0x22.toByte() } })
        assertEquals(updated, AudioMetadataStore.read(file))
    }

    @Test
    fun wavReadsRiffInfoButIsReadOnly() {
        val file = temp.newFile("clip.wav")
        val info = java.io.ByteArrayOutputStream().apply {
            write("INFO".toByteArray(Charsets.US_ASCII))
            fun sub(id: String, text: String) {
                val bytes = (text + "\u0000").toByteArray(Charsets.ISO_8859_1)
                write(id.toByteArray(Charsets.US_ASCII))
                write(le32(bytes.size))
                write(bytes)
                if (bytes.size % 2 == 1) write(0)
            }
            sub("INAM", "Wave Song")
            sub("IART", "Wave Artist")
            sub("IPRD", "Wave Album")
            sub("ITRK", "4")
            sub("ICRD", "2020")
            sub("IGNR", "Ambient")
        }.toByteArray()
        val data = byteArrayOf(1, 2, 3, 4)
        val body = java.io.ByteArrayOutputStream().apply {
            write("WAVE".toByteArray(Charsets.US_ASCII))
            write("LIST".toByteArray(Charsets.US_ASCII))
            write(le32(info.size))
            write(info)
            write("data".toByteArray(Charsets.US_ASCII))
            write(le32(data.size))
            write(data)
        }.toByteArray()
        file.writeBytes("RIFF".toByteArray(Charsets.US_ASCII) + le32(body.size) + body)

        val read = AudioMetadataStore.read(file)
        assertEquals("WAV", read.codec)
        assertEquals("Wave Song", read.title)
        assertEquals("Wave Artist", read.artist)
        assertEquals("Wave Album", read.album)
        assertEquals("4", read.track)
        assertEquals("2020", read.year)
        assertEquals("Ambient", read.genre)
        assertFalse(AudioMetadataStore.supportsEditing("clip.wav"))
        assertTrue(AudioMetadataStore.supportsEditing("clip.mp3"))
        assertTrue(AudioMetadataStore.supportsEditing("clip.flac"))
        try {
            AudioMetadataStore.write(file, read.copy(title = "Nope"))
            org.junit.Assert.fail("Expected WAV tag editing to be rejected")
        } catch (_: IOException) {
            // expected
        }
    }

    private fun tagPayloadSize(metadata: AudioMetadata): Int {
        val file = temp.newFile("size-probe.mp3")
        file.writeBytes(ByteArray(4))
        AudioMetadataStore.write(file, metadata)
        // subtract audio length (4) and the 10-byte ID3 header
        return file.length().toInt() - 4 - 10
    }

    private fun buildVorbis(vendor: String, comments: List<String>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(le32(vendor.length))
        out.write(vendor.toByteArray())
        out.write(le32(comments.size))
        comments.forEach { comment ->
            val bytes = comment.toByteArray()
            out.write(le32(bytes.size))
            out.write(bytes)
        }
        return out.toByteArray()
    }

    private fun buildFlac(blocks: List<Pair<Int, ByteArray>>, audio: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        blocks.forEachIndexed { index, (type, data) ->
            val last = index == blocks.lastIndex
            out.write((if (last) 0x80 else 0) or type)
            out.write((data.size shr 16) and 0xFF)
            out.write((data.size shr 8) and 0xFF)
            out.write(data.size and 0xFF)
            out.write(data)
        }
        out.write(audio)
        return out.toByteArray()
    }

    private fun le32(value: Int) = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 24) and 0xFF).toByte(),
    )
}
