package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class AudioLibraryAndTagReaderTest {

    private fun localItem(path: String): FileItem {
        val name = path.substringAfterLast('/')
        return FileItem(
            path = path,
            name = name,
            isDirectory = false,
            sizeBytes = 1024L,
            lastModifiedMs = 1L,
            category = FileCategory.fromFileName(name, false),
        )
    }

    @Test
    fun audioLibraryMatchesSameFolderLyricsAndCoverArt() {
        val song = localItem("/music/album/01 Track.m4a")
        val song2 = localItem("/music/album/02 Other.alac")
        val lrc = localItem("/music/album/01 Track.lrc")
        val txt = localItem("/music/album/01 Track.txt")
        val cover = localItem("/music/album/cover.jpg")
        val song2Cover = localItem("/music/album/02 Other.png")

        assertEquals(FileCategory.AUDIO, song2.category)

        val lib = AudioLibrary.from(song, listOf(song, song2, lrc, txt, cover, song2Cover))
        assertEquals(2, lib.tracks.size)
        assertEquals(lrc.path, lib.lyricsFor(song)?.path)
        assertEquals(cover.path, lib.coverFor(song)?.path)
        assertEquals(song2Cover.path, lib.coverFor(song2)?.path)
    }

    @Test
    fun parsesSyntheticId3v2TitleArtistLyricsAndCover() {
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(24) { 0x42 }

        fun id3Frame(id: String, payload: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(id.toByteArray(Charsets.ISO_8859_1))
            out.write(beInt(payload.size))
            out.write(byteArrayOf(0, 0))
            out.write(payload)
            return out.toByteArray()
        }

        val tit2 = id3Frame("TIT2", byteArrayOf(3) + "Starlight".toByteArray(Charsets.UTF_8))
        val tpe1 = id3Frame("TPE1", byteArrayOf(3) + "Origami Band".toByteArray(Charsets.UTF_8))
        val uslt = id3Frame(
            "USLT",
            byteArrayOf(3) + "zho".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0) + "[00:01.00]闪耀星光".toByteArray(Charsets.UTF_8),
        )
        val apic = id3Frame(
            "APIC",
            byteArrayOf(0) + "image/jpeg".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0, 3, 0) + fakeJpeg,
        )

        val body = tit2 + tpe1 + uslt + apic
        val tag = ByteArrayOutputStream().apply {
            write("ID3".toByteArray(Charsets.ISO_8859_1))
            write(byteArrayOf(3, 0, 0)) // ID3v2.3
            write(synchsafeInt(body.size))
            write(body)
        }.toByteArray()

        val parsed = AudioTagReader.read(ByteArrayByteSource(tag))
        assertEquals("Starlight", parsed.title)
        assertEquals("Origami Band", parsed.artist)
        assertEquals("[00:01.00]闪耀星光", parsed.lyrics)
        assertNotNull(parsed.artworkBytes)
        assertArrayEquals(fakeJpeg, parsed.artworkBytes)
    }

    @Test
    fun parsesSyntheticFlacVorbisCommentAndPicture() {
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47) + ByteArray(24) { 0x11 }
        val comments = listOf("TITLE=Lossless Sky", "ARTIST=FLAC Artist", "LYRICS=[00:03.00]FLAC lyric")
        val vcPayload = ByteArrayOutputStream().apply {
            val vendor = "origami".toByteArray(Charsets.UTF_8)
            write(leInt(vendor.size))
            write(vendor)
            write(leInt(comments.size))
            comments.forEach { c ->
                val b = c.toByteArray(Charsets.UTF_8)
                write(leInt(b.size))
                write(b)
            }
        }.toByteArray()

        val picPayload = ByteArrayOutputStream().apply {
            val mime = "image/png".toByteArray(Charsets.ISO_8859_1)
            write(beInt(3)) // front cover
            write(beInt(mime.size))
            write(mime)
            write(beInt(0)) // desc len
            write(beInt(100))
            write(beInt(100))
            write(beInt(24))
            write(beInt(0))
            write(beInt(fakePng.size))
            write(fakePng)
        }.toByteArray()

        val flac = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.ISO_8859_1))
            write(byteArrayOf(4)) // VORBIS_COMMENT, not last
            write(be24(vcPayload.size))
            write(vcPayload)
            write(byteArrayOf((0x80 or 6).toByte())) // PICTURE, last block
            write(be24(picPayload.size))
            write(picPayload)
        }.toByteArray()

        val parsed = AudioTagReader.read(ByteArrayByteSource(flac))
        assertEquals("Lossless Sky", parsed.title)
        assertEquals("FLAC Artist", parsed.artist)
        assertEquals("[00:03.00]FLAC lyric", parsed.lyrics)
        assertArrayEquals(fakePng, parsed.artworkBytes)
    }

    @Test
    fun parsesSyntheticMp4AlacAtomsSkippingMdat() {
        val fakeCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xDB.toByte()) + ByteArray(20) { 0x55 }

        fun box(type: String, payload: ByteArray): ByteArray =
            beInt(8 + payload.size) + type.toByteArray(Charsets.ISO_8859_1) + payload

        fun dataAtom(payload: ByteArray): ByteArray =
            box("data", ByteArray(8) + payload)

        val ftyp = box("ftyp", "M4A ".toByteArray(Charsets.ISO_8859_1))
        val mdat = box("mdat", ByteArray(4096) { 0x7F }) // audio payload skipped completely
        val ilst = box(
            "ilst",
            box("\u00A9nam", dataAtom("ALAC Track".toByteArray(Charsets.UTF_8))) +
                box("\u00A9ART", dataAtom("Apple Lossless".toByteArray(Charsets.UTF_8))) +
                box("\u00A9lyr", dataAtom("[00:08.00]ALAC embedded lyric".toByteArray(Charsets.UTF_8))) +
                box("covr", dataAtom(fakeCover)),
        )
        val meta = box("meta", ByteArray(4) + ilst)
        val udta = box("udta", meta)
        val moov = box("moov", udta)
        val fileBytes = ftyp + mdat + moov

        val parsed = AudioTagReader.read(ByteArrayByteSource(fileBytes))
        assertEquals("ALAC Track", parsed.title)
        assertEquals("Apple Lossless", parsed.artist)
        assertEquals("[00:08.00]ALAC embedded lyric", parsed.lyrics)
        assertTrue(parsed.artworkBytes != null)
        assertArrayEquals(fakeCover, parsed.artworkBytes)
    }

    private fun beInt(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte(),
    )

    private fun be24(v: Int): ByteArray = byteArrayOf(
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte(),
    )

    private fun leInt(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 24) and 0xFF).toByte(),
    )

    private fun synchsafeInt(v: Int): ByteArray = byteArrayOf(
        ((v ushr 21) and 0x7F).toByte(),
        ((v ushr 14) and 0x7F).toByte(),
        ((v ushr 7) and 0x7F).toByte(),
        (v and 0x7F).toByte(),
    )

    @Test fun boundedTagReadsAndGlobalId3v23Unsynchronization() {
        val source = ByteArrayByteSource(byteArrayOf(4, 5, 6))
        assertArrayEquals(byteArrayOf(5, 6), source.readAt(1, Int.MAX_VALUE))
        val tag = "ID3".toByteArray() + byteArrayOf(3, 0, -128, 0, 0, 0, 15) +
            "TIT2".toByteArray() + byteArrayOf(0, 0, 0, 4, 0, 0, 0, 65, -1, 0, -32)
        assertEquals("Aÿà", AudioTagReader.read(ByteArrayByteSource(tag)).title)
    }

    @Test fun oggMetadataCanContinueAcrossPagesBeyondInitialWindow() {
        fun intLe(n: Int) = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(n).array()
        fun page(bytes: ByteArray, complete: Boolean): ByteArray {
            val lengths = ByteArray(bytes.size / 255) { -1 } +
                if (complete) byteArrayOf((bytes.size % 255).toByte()) else byteArrayOf()
            return "OggS".toByteArray() + ByteArray(22) + byteArrayOf(lengths.size.toByte()) + lengths + bytes
        }
        val comment = "COMMENT=".toByteArray() + ByteArray(300_000) { 65 }
        val title = "TITLE=Test".toByteArray()
        val packet = "OpusTags".toByteArray() + intLe(0) + intLe(2) + intLe(comment.size) + comment + intLe(title.size) + title
        val out = java.io.ByteArrayOutputStream()
        out.write(page("OpusHead".toByteArray(), true))
        var pos = 0
        while (pos < packet.size) {
            val end = (pos + 255 * 200).coerceAtMost(packet.size)
            out.write(page(packet.copyOfRange(pos, end), end == packet.size))
            pos = end
        }
        for (art in listOf(false, true)) assertEquals("Test", AudioTagReader.read(ByteArrayByteSource(out.toByteArray()), art).title)
    }

}
