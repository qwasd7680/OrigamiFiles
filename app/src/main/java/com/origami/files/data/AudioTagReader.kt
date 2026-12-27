package com.origami.files.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import androidx.core.graphics.get
import androidx.core.graphics.scale
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AudioTagData(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val copyright: String? = null,
    val durationMs: Long? = null,
    val lyrics: String? = null,
    val artworkBytes: ByteArray? = null,
)

data class ResolvedAudioMetadata(
    val title: String,
    val artist: String?,
    val album: String?,
    val artworkBitmap: Bitmap?,
    val ambientColorArgb: Int?,
    val albumPalette: AlbumPalette? = null,
    val artworkSourceLabel: String?,
    val lyrics: ParsedLyrics,
)

interface RandomAccessByteSource : Closeable {
    val length: Long
    fun readAt(offset: Long, length: Int): ByteArray
}

class ByteArrayByteSource(private val data: ByteArray) : RandomAccessByteSource {
    override val length: Long get() = data.size.toLong()
    override fun readAt(offset: Long, length: Int): ByteArray {
        if (offset < 0L || offset >= data.size || length <= 0) return ByteArray(0)
        val s = offset.toInt()
        return data.copyOfRange(s, s + minOf(data.size - s, length))
    }
    override fun close() = Unit
}

abstract class BufferedByteSource : RandomAccessByteSource {
    private val buf = ByteArray(64 * 1024)
    private var bufStart = -1L
    private var bufLen = 0
    protected abstract fun readDirect(offset: Long, dest: ByteArray, length: Int): Int

    protected fun readBuffered(offset: Long, length: Int, total: Long): ByteArray {
        if (offset < 0L || length <= 0 || (total >= 0L && offset >= total)) return ByteArray(0)
        val count = if (total >= 0L) minOf(length.toLong(), total - offset).toInt() else length
        if (count <= buf.size) {
            if (bufStart < 0L || offset < bufStart || offset + count > bufStart + bufLen) {
                val load = if (total >= 0L) minOf(buf.size.toLong(), total - offset).toInt() else buf.size
                bufLen = readDirect(offset, buf, load)
                bufStart = offset
            }
            val start = (offset - bufStart).toInt()
            val avail = minOf(count, (bufLen - start).coerceAtLeast(0))
            return if (avail <= 0) ByteArray(0) else buf.copyOfRange(start, start + avail)
        }
        val out = ByteArray(count)
        val filled = readDirect(offset, out, count)
        return if (filled == count) out else out.copyOf(filled)
    }
}

class LocalFileByteSource(file: File) : BufferedByteSource() {
    private val raf = RandomAccessFile(file, "r")
    override val length: Long = raf.length()

    override fun readDirect(offset: Long, dest: ByteArray, length: Int): Int {
        raf.seek(offset)
        var filled = 0
        while (filled < length) {
            val r = raf.read(dest, filled, length - filled)
            if (r <= 0) break
            filled += r
        }
        return filled
    }

    override fun readAt(offset: Long, length: Int): ByteArray = readBuffered(offset, length, this.length)

    override fun close() {
        runCatching { raf.close() }
    }
}

class RemoteRandomAccessByteSource(
    private val repository: RemoteFileRepository,
    private val connectionId: String,
    private val remotePath: String,
    knownLength: Long,
) : BufferedByteSource() {
    private var handle: RemoteRandomAccessHandle? = null
    private var resolvedLength = knownLength
    private var probedLength = false

    override val length: Long
        get() {
            if (resolvedLength <= 0L && !probedLength) {
                resolvedLength = ensureHandle().totalLength
                probedLength = true
            }
            return resolvedLength
        }

    private fun ensureHandle(): RemoteRandomAccessHandle =
        handle ?: repository.openRandomAccessProbe(connectionId, remotePath, resolvedLength).also { handle = it }

    override fun readDirect(offset: Long, dest: ByteArray, length: Int): Int {
        val h = ensureHandle()
        var filled = 0
        while (filled < length) {
            val r = h.readAt(offset + filled, dest, filled, length - filled)
            if (r <= 0) break
            filled += r
        }
        return filled
    }

    override fun readAt(offset: Long, length: Int): ByteArray =
        this.length.let { readBuffered(offset, length, if (it > 0L) it else -1L) }

    override fun close() {
        handle?.let { runCatching { it.close() } }
        handle = null
    }
}

object AudioTagReader {
    private const val MAX_TAG_BYTES = 8 * 1024 * 1024
    private const val STREAM_THRESHOLD = 64 * 1024
    private const val MAX_STREAM_FRAME_BYTES = 16 * 1024
    private val YEAR_REGEX = Regex("(19|20)\\d{2}")
    private val ID3_BASIC_FRAMES = setOf("TIT2", "TPE1", "TPE2", "TALB", "TRCK", "TPOS", "TDRC", "TYER", "TCOP", "TLEN")
    private val ID3_EXTRA_FRAMES = setOf("USLT", "SYLT", "TXXX", "APIC")
    private val ID3_LYRIC_DESCS = setOf("LYRICS", "UNSYNCEDLYRICS", "LYRIC", "SYNCEDLYRICS")
    private val MP4_BASIC_ATOMS = setOf("\u00A9nam", "\u00A9ART", "aART", "\u00A9alb", "\u00A9day", "cprt", "trkn", "disk")
    private val OPUS_MARKER = "OpusTags".toByteArray(Charsets.ISO_8859_1)
    private val VORBIS_MARKER = byteArrayOf(
        0x03,
        'v'.code.toByte(),
        'o'.code.toByte(),
        'r'.code.toByte(),
        'b'.code.toByte(),
        'i'.code.toByte(),
        's'.code.toByte(),
    )

    private class TagAcc(var durationMs: Long? = null) {
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var year: Int? = null
        var copyright: String? = null
        var lyrics: String? = null
        var syncedLyrics: String? = null
        var artwork: ByteArray? = null

        fun build() = AudioTagData(
            title = title,
            artist = artist,
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            copyright = copyright,
            durationMs = durationMs,
            lyrics = syncedLyrics ?: lyrics,
            artworkBytes = artwork,
        )
    }

    internal fun parseTrackOrDiscNumber(raw: String?): Int? =
        raw?.trim()?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    internal fun parseYear(raw: String?): Int? =
        raw?.takeIf { it.isNotBlank() }?.let { YEAR_REGEX.find(it)?.value?.toIntOrNull() }

    private fun parseMp4TrackOrDisc(p: ByteArray): Int? =
        (if (p.size >= 4) (((p[2].toInt() and 0xFF) shl 8) or (p[3].toInt() and 0xFF)).takeIf { it > 0 } else null)
            ?: runCatching { parseTrackOrDiscNumber(String(p, Charsets.UTF_8)) }.getOrNull()

    fun read(source: RandomAccessByteSource, includeArtworkAndLyrics: Boolean = true): AudioTagData {
        if (source.length in 0L..11L) return AudioTagData()
        val head = source.readAt(0L, 16)
        if (head.size < 12) return AudioTagData()
        return when {
            matchesAt(head, 0, "ID3") -> parseId3v2(source, head, includeArtworkAndLyrics)
            matchesAt(head, 0, "fLaC") -> parseFlac(source, includeArtworkAndLyrics)
            matchesAt(head, 4, "ftyp") -> parseMp4(source, includeArtworkAndLyrics)
            matchesAt(head, 0, "OggS") -> parseOgg(source, includeArtworkAndLyrics)
            else -> AudioTagData()
        }
    }

    private fun matchesAt(buf: ByteArray, off: Int, ascii: String): Boolean {
        if (off + ascii.length > buf.size) return false
        for (i in ascii.indices) if (buf[off + i] != ascii[i].code.toByte()) return false
        return true
    }

    // ---- ID3v2.3 / ID3v2.4 (unified buffered + streaming scan) ----

    private fun parseId3v2(source: RandomAccessByteSource, header: ByteArray, includeExtra: Boolean): AudioTagData {
        val major = header[3].toInt() and 0xFF
        if (major !in 3..4) return AudioTagData()
        val flags = header[5].toInt() and 0xFF
        val tagSize = readSynchsafeInt(header, 6).coerceAtMost(MAX_TAG_BYTES)
        if (tagSize <= 0) return AudioTagData()

        val globalUnsync = major == 3 && (flags and 0x80) != 0
        val streaming = !globalUnsync && !includeExtra && tagSize > STREAM_THRESHOLD
        val tagBytes = if (streaming) {
            null
        } else {
            source.readAt(10L, tagSize).let { if (globalUnsync) removeUnsync(it, 0, it.size) else it }
        }
        val endPos = tagBytes?.size?.toLong() ?: (10L + tagSize.toLong())
        var pos = if (tagBytes != null) 0L else 10L
        if ((flags and 0x40) != 0) {
            val ext = tagBytes?.takeIf { it.size >= 4 }
                ?: source.readAt(pos, 4).takeIf { it.size >= 4 }
                ?: return AudioTagData()
            val extSize = if (major == 4) readSynchsafeInt(ext, 0) else readBeInt(ext, 0) + 4
            if (tagBytes != null && extSize !in 4..tagBytes.size) return AudioTagData()
            pos += extSize.coerceAtLeast(0).toLong()
        }

        val acc = TagAcc()
        var frames = 0
        while (pos + 10L <= endPos && (!streaming || frames < 128)) {
            frames++
            val hdr = tagBytes ?: source.readAt(pos, 10)
            val off = if (tagBytes != null) pos.toInt() else 0
            if (hdr.size < off + 10 || hdr[off] == 0.toByte()) break
            val frameId = String(hdr, off, 4, Charsets.ISO_8859_1)
            val rawSize = if (major == 4) readSynchsafeInt(hdr, off + 4) else readBeInt(hdr, off + 4)
            val ff2 = hdr[off + 9].toInt() and 0xFF
            pos += 10L
            if (rawSize <= 0 || rawSize > endPos - pos) break
            val isBasic = frameId in ID3_BASIC_FRAMES && (!streaming || rawSize <= MAX_STREAM_FRAME_BYTES)
            val isExtra = includeExtra && frameId in ID3_EXTRA_FRAMES
            if (isBasic || isExtra) {
                val rawBuf = tagBytes ?: source.readAt(pos, rawSize)
                val base = if (tagBytes != null) pos.toInt() else 0
                val dli = if (major == 4 && (ff2 and 0x01) != 0 && rawSize >= 4) 4 else 0
                val pStart = base + dli
                val pLen = (if (tagBytes != null) rawSize else rawBuf.size) - dli
                val data = when {
                    pLen <= 0 || pStart + pLen > rawBuf.size -> ByteArray(0)
                    major == 4 && (ff2 and 0x02) != 0 -> removeUnsync(rawBuf, pStart, pLen)
                    else -> rawBuf.copyOfRange(pStart, pStart + pLen)
                }
                applyId3Frame(frameId, data, acc)
            }
            pos += rawSize.toLong()
        }
        return acc.build()
    }

    private fun applyId3Frame(id: String, data: ByteArray, acc: TagAcc) {
        when (id) {
            "TIT2" -> acc.title = acc.title ?: decodeId3Text(data)?.takeIf { it.isNotBlank() }
            "TPE1", "TPE2" -> acc.artist = acc.artist ?: decodeId3Text(data)?.takeIf { it.isNotBlank() }
            "TALB" -> acc.album = acc.album ?: decodeId3Text(data)?.takeIf { it.isNotBlank() }
            "TRCK" -> acc.trackNumber = acc.trackNumber ?: parseTrackOrDiscNumber(decodeId3Text(data))
            "TPOS" -> acc.discNumber = acc.discNumber ?: parseTrackOrDiscNumber(decodeId3Text(data))
            "TDRC", "TYER" -> acc.year = acc.year ?: parseYear(decodeId3Text(data))
            "TCOP" -> acc.copyright = acc.copyright ?: decodeId3Text(data)?.takeIf { it.isNotBlank() }
            "TLEN" -> acc.durationMs = acc.durationMs ?: decodeId3Text(data)?.toLongOrNull()?.takeIf { it > 0L }
            "USLT" -> acc.lyrics = acc.lyrics ?: parseUsltFrame(data)?.takeIf { it.isNotBlank() }
            "SYLT" -> acc.syncedLyrics = acc.syncedLyrics ?: parseSyltFrame(data)?.takeIf { it.isNotBlank() }
            "TXXX" -> parseTxxxFrame(data)?.let { (d, v) ->
                if (acc.lyrics == null && v.isNotBlank() && d.trim().uppercase() in ID3_LYRIC_DESCS) acc.lyrics = v
            }
            "APIC" -> acc.artwork = acc.artwork ?: parseApicFrame(data)
        }
    }

    private fun decodeId3Text(d: ByteArray): String? =
        if (d.size < 2) null else decodeId3String(d[0].toInt() and 0xFF, d, 1, d.size - 1).trimEnd('\u0000').trim()

    private fun parseUsltFrame(d: ByteArray): String? {
        if (d.size < 5) return null
        val enc = d[0].toInt() and 0xFF
        val start = findId3Term(d, 4, enc) + termWidth(enc)
        return if (start >= d.size) null else decodeId3String(enc, d, start, d.size - start).trimEnd('\u0000').trim()
    }

    private fun parseSyltFrame(d: ByteArray): String? {
        if (d.size < 7 || (d[4].toInt() and 0xFF) != 2) return null
        val enc = d[0].toInt() and 0xFF
        val tw = termWidth(enc)
        var p = findId3Term(d, 6, enc) + tw
        val sb = StringBuilder()
        while (p < d.size) {
            val end = findId3Term(d, p, enc)
            val tsOff = end + tw
            if (tsOff + 4 > d.size) break
            val text = decodeId3String(enc, d, p, end - p).replace("\r", "").replace("\n", " ").trim()
            val ms = readBeInt(d, tsOff).toLong() and 0xFFFFFFFFL
            p = tsOff + 4
            if (text.isNotEmpty()) {
                sb.append('[')
                    .append((ms / 60_000L).toString().padStart(2, '0'))
                    .append(':')
                    .append(((ms % 60_000L) / 1_000L).toString().padStart(2, '0'))
                    .append('.')
                    .append((ms % 1_000L).toString().padStart(3, '0'))
                    .append(']')
                    .appendLine(text)
            }
        }
        return sb.toString().trim().takeIf { it.isNotEmpty() }
    }

    private fun parseTxxxFrame(d: ByteArray): Pair<String, String>? {
        if (d.size < 3) return null
        val enc = d[0].toInt() and 0xFF
        val descEnd = findId3Term(d, 1, enc)
        val vs = descEnd + termWidth(enc)
        if (vs >= d.size) return null
        val desc = decodeId3String(enc, d, 1, descEnd - 1).trim()
        val value = decodeId3String(enc, d, vs, d.size - vs).trimEnd('\u0000').trim()
        return desc to value
    }

    private fun parseApicFrame(d: ByteArray): ByteArray? {
        if (d.size < 6) return null
        val enc = d[0].toInt() and 0xFF
        var p = 1
        while (p < d.size && d[p] != 0.toByte()) p++
        p += 2
        if (p >= d.size) return null
        val img = findId3Term(d, p, enc) + termWidth(enc)
        return if (img >= d.size || d.size - img < 16) null else d.copyOfRange(img, d.size)
    }

    private fun termWidth(enc: Int) = if (enc == 1 || enc == 2) 2 else 1

    private fun findId3Term(d: ByteArray, start: Int, enc: Int): Int {
        var p = start
        if (enc == 1 || enc == 2) {
            while (p + 1 < d.size) {
                if (d[p] == 0.toByte() && d[p + 1] == 0.toByte()) return p
                p += 2
            }
        } else {
            while (p < d.size) {
                if (d[p] == 0.toByte()) return p
                p++
            }
        }
        return d.size
    }

    private fun decodeId3String(enc: Int, d: ByteArray, off: Int, len: Int): String {
        if (len <= 0 || off >= d.size) return ""
        val n = minOf(len, d.size - off)
        return when (enc) {
            0 -> String(d, off, n, Charsets.ISO_8859_1)
            1 -> when {
                n >= 2 && d[off] == 0xFF.toByte() && d[off + 1] == 0xFE.toByte() -> {
                    String(d, off + 2, n - 2, Charsets.UTF_16LE)
                }
                n >= 2 && d[off] == 0xFE.toByte() && d[off + 1] == 0xFF.toByte() -> {
                    String(d, off + 2, n - 2, Charsets.UTF_16BE)
                }
                else -> String(d, off, n, Charsets.UTF_16)
            }
            2 -> String(d, off, n, Charsets.UTF_16BE)
            else -> String(d, off, n, Charsets.UTF_8)
        }
    }

    private fun removeUnsync(d: ByteArray, off: Int, len: Int): ByteArray {
        val out = ByteArrayOutputStream(len)
        var i = off
        val end = off + len
        while (i < end) {
            val b = d[i++]
            out.write(b.toInt())
            if (b == 0xFF.toByte() && i < end && d[i] == 0x00.toByte()) i++
        }
        return out.toByteArray()
    }

    // ---- FLAC ----

    private fun parseFlac(source: RandomAccessByteSource, includeExtra: Boolean): AudioTagData {
        var pos = 4L
        val acc = TagAcc()
        var blocks = 0
        while (pos + 4L <= source.length && blocks++ < 64) {
            val hdr = source.readAt(pos, 4)
            if (hdr.size < 4) break
            val isLast = (hdr[0].toInt() and 0x80) != 0
            val type = hdr[0].toInt() and 0x7F
            val len = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            pos += 4L
            if (len < 0 || len > source.length - pos) break
            when {
                type == 0 && len >= 18 && acc.durationMs == null -> {
                    source.readAt(pos, 18).takeIf { it.size >= 18 }?.let { info ->
                        val sr = ((info[10].toInt() and 0xFF) shl 12) or
                            ((info[11].toInt() and 0xFF) shl 4) or
                            ((info[12].toInt() and 0xF0) shr 4)
                        val total = ((info[13].toLong() and 0x0FL) shl 32) or
                            ((info[14].toLong() and 0xFFL) shl 24) or
                            ((info[15].toLong() and 0xFFL) shl 16) or
                            ((info[16].toLong() and 0xFFL) shl 8) or
                            (info[17].toLong() and 0xFFL)
                        if (sr > 0 && total > 0L) acc.durationMs = (total * 1000L) / sr.toLong()
                    }
                }
                type == 4 && len <= MAX_TAG_BYTES -> {
                    val vc = parseVorbisComment(source.readAt(pos, len), 0, includeExtra)
                    acc.title = acc.title ?: vc.title
                    acc.artist = acc.artist ?: vc.artist
                    acc.album = acc.album ?: vc.album
                    acc.trackNumber = acc.trackNumber ?: vc.trackNumber
                    acc.discNumber = acc.discNumber ?: vc.discNumber
                    acc.year = acc.year ?: vc.year
                    acc.copyright = acc.copyright ?: vc.copyright
                    acc.lyrics = acc.lyrics ?: vc.lyrics
                    acc.artwork = acc.artwork ?: vc.artworkBytes
                    if (!includeExtra) break
                }
                includeExtra && type == 6 && acc.artwork == null && len <= MAX_TAG_BYTES -> {
                    acc.artwork = parseFlacPictureBlock(source.readAt(pos, len))
                }
            }
            pos += len.toLong()
            if (isLast) break
        }
        return acc.build()
    }

    private fun parseVorbisComment(d: ByteArray, startOffset: Int, includeExtra: Boolean): AudioTagData {
        var pos = startOffset
        if (pos + 4 > d.size) return AudioTagData()
        val vendorLen = readLeInt(d, pos)
        pos += 4
        if (vendorLen < 0 || vendorLen > d.size - pos - 4) return AudioTagData()
        pos += vendorLen
        val count = readLeInt(d, pos)
        pos += 4
        if (count <= 0 || count > 4096) return AudioTagData()
        val acc = TagAcc()
        for (i in 0 until count) {
            if (pos + 4 > d.size) break
            val entryLen = readLeInt(d, pos)
            pos += 4
            if (entryLen <= 0 || entryLen > d.size - pos) break
            if (!includeExtra && entryLen > STREAM_THRESHOLD) {
                pos += entryLen
                continue
            }
            val entry = String(d, pos, entryLen, Charsets.UTF_8)
            pos += entryLen
            val eq = entry.indexOf('=')
            if (eq <= 0) continue
            val k = entry.substring(0, eq).trim().uppercase()
            val v = entry.substring(eq + 1).trim()
            if (v.isEmpty()) continue
            when (k) {
                "TITLE" -> acc.title = acc.title ?: v
                "ARTIST", "ALBUMARTIST" -> acc.artist = acc.artist ?: v
                "ALBUM" -> acc.album = acc.album ?: v
                "TRACKNUMBER" -> acc.trackNumber = acc.trackNumber ?: parseTrackOrDiscNumber(v)
                "DISCNUMBER" -> acc.discNumber = acc.discNumber ?: parseTrackOrDiscNumber(v)
                "DATE", "YEAR", "ORIGINALDATE" -> acc.year = acc.year ?: parseYear(v)
                "COPYRIGHT", "LICENSE" -> acc.copyright = acc.copyright ?: v
                "SYNCEDLYRICS" -> if (includeExtra && acc.syncedLyrics == null) acc.syncedLyrics = v
                "LYRICS", "UNSYNCEDLYRICS", "LYRIC" -> if (includeExtra && acc.lyrics == null) acc.lyrics = v
                "METADATA_BLOCK_PICTURE" -> if (includeExtra && acc.artwork == null) {
                    runCatching { Base64.getDecoder().decode(v) }
                        .getOrNull()
                        ?.let { acc.artwork = parseFlacPictureBlock(it) }
                }
            }
        }
        return acc.build()
    }

    private fun parseFlacPictureBlock(d: ByteArray): ByteArray? {
        if (d.size < 32) return null
        var p = 4
        val mimeLen = readBeInt(d, p)
        p += 4
        if (mimeLen < 0 || mimeLen > d.size - p - 4) return null
        p += mimeLen
        val descLen = readBeInt(d, p)
        p += 4
        if (descLen < 0 || descLen > d.size - p - 20) return null
        p += descLen + 16
        val imgLen = readBeInt(d, p)
        p += 4
        return if (imgLen <= 16 || imgLen > d.size - p) null else d.copyOfRange(p, p + imgLen)
    }

    // ---- MP4 / M4A / ALAC (unified buffered + streaming ilst) ----

    private data class Mp4Box(val dataStart: Long, val end: Long)

    private fun parseMp4DurationMs(src: RandomAccessByteSource, moov: Mp4Box): Long? {
        val mvhd = findBox(src, moov.dataStart, moov.end, "mvhd") ?: return null
        val len = (mvhd.end - mvhd.dataStart).coerceAtMost(64L).toInt().takeIf { it >= 20 } ?: return null
        val d = src.readAt(mvhd.dataStart, len).takeIf { it.size >= 20 } ?: return null
        val v1 = (d[0].toInt() and 0xFF) == 1 && d.size >= 32
        val ts = readBeInt(d, if (v1) 20 else 12).toLong() and 0xFFFFFFFFL
        val dur = if (v1) readBeLong(d, 24) else readBeInt(d, 16).toLong() and 0xFFFFFFFFL
        return if (ts > 0L && dur > 0L) (dur * 1000L) / ts else null
    }

    private fun parseMp4(src: RandomAccessByteSource, includeExtra: Boolean): AudioTagData {
        val moov = findBox(src, 0L, src.length, "moov") ?: return AudioTagData()
        val acc = TagAcc(parseMp4DurationMs(src, moov))
        val udta = findBox(src, moov.dataStart, moov.end, "udta") ?: return acc.build()
        val meta = findBox(src, udta.dataStart, udta.end, "meta") ?: return acc.build()
        val ilst = findBox(src, meta.dataStart + 4L, meta.end, "ilst")
            ?: findBox(src, meta.dataStart, meta.end, "ilst")
            ?: return acc.build()
        val ilstLen = (ilst.end - ilst.dataStart).coerceAtMost(MAX_TAG_BYTES.toLong()).toInt()
        if (ilstLen <= 8) return acc.build()

        val streaming = !includeExtra && ilstLen > STREAM_THRESHOLD
        val buf = if (streaming) null else src.readAt(ilst.dataStart, ilstLen)
        val endPos = buf?.size?.toLong() ?: ilst.end
        var pos = if (buf != null) 0L else ilst.dataStart
        var steps = 0
        while (pos <= endPos - 8L && (!streaming || steps++ < 128)) {
            val hdr = buf ?: src.readAt(pos, 8)
            val off = if (buf != null) pos.toInt() else 0
            if (hdr.size < off + 8) break
            val size = readBeInt(hdr, off).toLong() and 0xFFFFFFFFL
            if (size < 8L || size > endPos - pos) break
            val type = String(hdr, off + 4, 4, Charsets.ISO_8859_1)
            if (!streaming || (type in MP4_BASIC_ATOMS && size <= MAX_STREAM_FRAME_BYTES)) {
                val p = if (buf != null) {
                    extractMp4DataAtom(buf, off + 8, off + size.toInt())
                } else {
                    src.readAt(pos + 8L, (size - 8L).toInt()).let { extractMp4DataAtom(it, 0, it.size) }
                }
                if (p != null && p.isNotEmpty()) when (type) {
                    "\u00A9nam" -> acc.title = acc.title ?: String(p, Charsets.UTF_8).trim().takeIf { it.isNotBlank() }
                    "\u00A9ART", "aART" -> {
                        acc.artist = acc.artist ?: String(p, Charsets.UTF_8).trim().takeIf { it.isNotBlank() }
                    }
                    "\u00A9alb" -> acc.album = acc.album ?: String(p, Charsets.UTF_8).trim().takeIf { it.isNotBlank() }
                    "\u00A9day" -> acc.year = acc.year ?: parseYear(String(p, Charsets.UTF_8))
                    "cprt" -> {
                        acc.copyright = acc.copyright ?: String(p, Charsets.UTF_8).trim().takeIf { it.isNotBlank() }
                    }
                    "trkn" -> acc.trackNumber = acc.trackNumber ?: parseMp4TrackOrDisc(p)
                    "disk" -> acc.discNumber = acc.discNumber ?: parseMp4TrackOrDisc(p)
                    "\u00A9lyr" -> if (includeExtra && acc.lyrics == null) {
                        acc.lyrics = String(p, Charsets.UTF_8).trim().takeIf { it.isNotBlank() }
                    }
                    "covr" -> if (includeExtra && acc.artwork == null && p.size > 16) acc.artwork = p
                }
            }
            pos += size
        }
        return acc.build()
    }

    private fun findBox(src: RandomAccessByteSource, start: Long, end: Long, target: String): Mp4Box? {
        var pos = start
        var steps = 0
        while (pos <= end - 8L && steps++ < 256) {
            val h = src.readAt(pos, 16)
            if (h.size < 8) break
            val sz32 = readBeInt(h, 0).toLong() and 0xFFFFFFFFL
            val (hLen, boxSz) = when (sz32) {
                0L -> 8L to (end - pos)
                1L -> {
                    if (h.size < 16) break
                    16L to readBeLong(h, 8)
                }
                else -> 8L to sz32
            }
            if (boxSz < hLen || boxSz > end - pos) break
            if (matchesAt(h, 4, target)) return Mp4Box(pos + hLen, pos + boxSz)
            pos += boxSz
        }
        return null
    }

    private fun extractMp4DataAtom(buf: ByteArray, start: Int, end: Int): ByteArray? {
        var p = start
        while (p + 8 <= end) {
            val sz = readBeInt(buf, p)
            if (sz < 8 || sz > end - p) break
            if (matchesAt(buf, p + 4, "data") && sz > 16) return buf.copyOfRange(p + 16, p + sz)
            p += sz
        }
        return null
    }

    // ---- OGG / Opus ----

    private fun parseOgg(src: RandomAccessByteSource, includeExtra: Boolean): AudioTagData {
        val out = ByteArrayOutputStream()
        var offset = 0L
        var packets = 0
        val limit = minOf(MAX_TAG_BYTES.toLong(), src.length.takeIf { it > 0 } ?: Long.MAX_VALUE)
        while (offset + 27 <= limit && packets < 2) {
            val h = src.readAt(offset, 27)
            if (h.size != 27 || !matchesAt(h, 0, "OggS")) break
            val count = h[26].toInt() and 0xFF
            offset += 27
            val tbl = src.readAt(offset, count)
            if (tbl.size != count) break
            offset += count
            var bodyLen = 0
            for (seg in tbl) {
                val sz = seg.toInt() and 0xFF
                bodyLen += sz
                if (sz < 255 && ++packets == 2) break
            }
            if (bodyLen > limit - offset) break
            val body = src.readAt(offset, bodyLen)
            if (body.size != bodyLen) break
            out.write(body)
            offset += bodyLen
        }
        val payload = out.toByteArray()
        indexOfBytes(payload, OPUS_MARKER).takeIf { it >= 0 }?.let {
            return parseVorbisComment(payload, it + OPUS_MARKER.size, includeExtra)
        }
        return indexOfBytes(payload, VORBIS_MARKER).takeIf { it >= 0 }?.let {
            parseVorbisComment(payload, it + VORBIS_MARKER.size, includeExtra)
        } ?: AudioTagData()
    }

    private fun indexOfBytes(hay: ByteArray, ndl: ByteArray): Int {
        outer@ for (i in 0..(hay.size - ndl.size)) {
            for (j in ndl.indices) {
                if (hay[i + j] != ndl[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun readSynchsafeInt(b: ByteArray, o: Int) =
        ((b[o].toInt() and 0x7F) shl 21) or
            ((b[o + 1].toInt() and 0x7F) shl 14) or
            ((b[o + 2].toInt() and 0x7F) shl 7) or
            (b[o + 3].toInt() and 0x7F)

    private fun readBeInt(b: ByteArray, o: Int) =
        ((b[o].toInt() and 0xFF) shl 24) or
            ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or
            (b[o + 3].toInt() and 0xFF)

    private fun readBeLong(b: ByteArray, o: Int) =
        ((readBeInt(b, o).toLong() and 0xFFFFFFFFL) shl 32) or
            (readBeInt(b, o + 4).toLong() and 0xFFFFFFFFL)

    private fun readLeInt(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)
}

data class BasicAudioTags(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val copyright: String? = null,
    val durationMs: Long? = null,
)

object AudioMetadataLoader {
    private fun readEmbeddedTags(
        item: FileItem,
        remoteFiles: RemoteFiles,
        includeExtra: Boolean,
        throwOnTransportError: Boolean,
    ): AudioTagData = try {
        if (item.isRemoteSmb) {
            val connId = item.smbConnectionId
            val relPath = item.smbRelativePath
            if (connId != null && relPath != null) {
                val repo = remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB]
                RemoteRandomAccessByteSource(repo, connId, relPath, item.sizeBytes).use {
                    AudioTagReader.read(it, includeExtra)
                }
            } else {
                AudioTagData()
            }
        } else {
            File(item.path)
                .takeIf { it.exists() && it.canRead() }
                ?.let { f -> LocalFileByteSource(f).use { AudioTagReader.read(it, includeExtra) } }
                ?: AudioTagData()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        if (throwOnTransportError && (SmbRepository.isStaleTransportError(t) || SmbRepository.isConnectOrUnreachableError(t))) {
            throw t
        }
        AudioTagData()
    }

    private suspend fun readSidecarBytes(item: FileItem, remoteFiles: RemoteFiles, maxBytes: Int): ByteArray? =
        catchingUnlessCancelled {
            if (item.isRemoteSmb) {
                remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB].readFileBytesInMemory(
                    item.smbConnectionId ?: return@catchingUnlessCancelled null,
                    item.smbRelativePath ?: return@catchingUnlessCancelled null,
                    "${item.sizeBytes}:${item.lastModifiedMs}",
                    maxBytes,
                    SmbReadPriority.HIGH,
                ).getOrNull()
            } else {
                File(item.path).takeIf { it.exists() && it.length() <= maxBytes }?.readBytes()
            }
        }.getOrNull()

    private fun applyMmrFallback(item: FileItem, tags: AudioTagData, includeArtwork: Boolean): Pair<AudioTagData, Long?> {
        var out = tags
        var dur = tags.durationMs ?: item.durationMs
        catchingUnlessCancelled {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(item.path)
                val albumArtist = if (!includeArtwork) {
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
                val trackNo = if (includeArtwork) {
                    out.trackNumber
                } else {
                    out.trackNumber ?: AudioTagReader.parseTrackOrDiscNumber(
                        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
                    )
                }
                val discNo = if (includeArtwork) {
                    out.discNumber
                } else {
                    out.discNumber ?: AudioTagReader.parseTrackOrDiscNumber(
                        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER),
                    )
                }
                val year = if (includeArtwork) {
                    out.year
                } else {
                    out.year ?: AudioTagReader.parseYear(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR))
                }
                out = out.copy(
                    title = out.title
                        ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotBlank() },
                    artist = out.artist
                        ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()?.takeIf { it.isNotBlank() }
                        ?: albumArtist,
                    album = out.album
                        ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()?.takeIf { it.isNotBlank() },
                    trackNumber = trackNo,
                    discNumber = discNo,
                    year = year,
                    artworkBytes = if (includeArtwork) out.artworkBytes ?: mmr.embeddedPicture else out.artworkBytes,
                )
                if (!includeArtwork && dur == null) {
                    dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()
                        ?.takeIf { it > 0L }
                }
            } finally {
                runCatching { mmr.release() }
            }
        }
        return out to dur
    }

    suspend fun loadBasicTags(
        item: FileItem,
        remoteFiles: RemoteFiles,
        throwOnTransportError: Boolean = false,
    ): BasicAudioTags = withContext(Dispatchers.IO) {
        var tags = readEmbeddedTags(item, remoteFiles, false, throwOnTransportError)
        var dur = tags.durationMs ?: item.durationMs
        val needsMmr = !item.isRemoteSmb && (
            tags.title == null ||
                tags.artist == null ||
                tags.album == null ||
                tags.trackNumber == null ||
                tags.discNumber == null ||
                dur == null
            )
        if (needsMmr) {
            applyMmrFallback(item, tags, false).let {
                tags = it.first
                dur = it.second
            }
        }
        BasicAudioTags(
            title = tags.title,
            artist = tags.artist,
            album = tags.album,
            trackNumber = tags.trackNumber,
            discNumber = tags.discNumber,
            year = tags.year,
            copyright = tags.copyright,
            durationMs = dur,
        )
    }

    suspend fun loadForTrack(
        item: FileItem,
        library: AudioLibrary,
        remoteFiles: RemoteFiles,
    ): ResolvedAudioMetadata = withContext(Dispatchers.IO) {
        var tags = readEmbeddedTags(item, remoteFiles, true, false)
        if (!item.isRemoteSmb && (tags.artworkBytes == null || tags.title == null || tags.artist == null)) {
            tags = applyMmrFallback(item, tags, true).first
        }
        val sidecar = library.lyricsFor(item)?.let { lf ->
            readSidecarBytes(lf, remoteFiles, 1024 * 1024)
                ?.let(LyricsParser::decodeLyricsBytes)
                ?.let { LyricsParser.parse(it, AppStrings.get(R.string.audio_source_sidecar_lyrics, lf.name)) }
        }
        val embedded = tags.lyrics?.let { LyricsParser.parse(it, AppStrings.get(R.string.audio_source_embedded_lyrics)) }
        val lyrics = when {
            sidecar?.hasWordTiming == true -> sidecar
            embedded?.hasWordTiming == true -> embedded
            sidecar?.isSynced == true -> sidecar
            embedded?.isSynced == true -> embedded
            sidecar?.lines?.isNotEmpty() == true -> sidecar
            embedded?.lines?.isNotEmpty() == true -> embedded
            else -> ParsedLyrics(emptyList(), false, "")
        }
        var art = tags.artworkBytes
        var src: String? = if (art != null) AppStrings.get(R.string.audio_source_embedded_cover) else null
        if (art == null) library.coverFor(item)?.let { c ->
            readSidecarBytes(c, remoteFiles, 8 * 1024 * 1024)?.let {
                art = it
                src = AppStrings.get(R.string.audio_source_sidecar_cover, c.name)
            }
        }
        val bmp = art?.let { decodeSampledBitmap(it, 720) }
        val pal = bmp?.let(AlbumPaletteExtractor::fromBitmap)
        ResolvedAudioMetadata(
            title = tags.title ?: item.name.substringBeforeLast('.'),
            artist = tags.artist,
            album = tags.album,
            artworkBitmap = bmp,
            ambientColorArgb = pal?.accentArgb ?: bmp?.let(::extractAmbientColor),
            albumPalette = pal,
            artworkSourceLabel = src,
            lyrics = lyrics,
        )
    }

    fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int = 720): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    fun extractAmbientColor(bitmap: Bitmap): Int? = runCatching {
        val small = bitmap.scale(16, 16, true)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var wSum = 0L
        val hsv = FloatArray(3)
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val px = small[x, y]
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            Color.RGBToHSV(r, g, b, hsv)
            val w = (1 + (hsv[1] * 6f).toInt()).toLong() * if (hsv[2] in 0.15f..0.92f) 2L else 1L
            rSum += r * w
            gSum += g * w
            bSum += b * w
            wSum += w
        }
        if (small !== bitmap) small.recycle()
        if (wSum <= 0L) {
            null
        } else {
            (0xFF shl 24) or
                ((rSum / wSum).toInt().coerceIn(0, 255) shl 16) or
                ((gSum / wSum).toInt().coerceIn(0, 255) shl 8) or
                (bSum / wSum).toInt().coerceIn(0, 255)
        }
    }.getOrNull()
}
