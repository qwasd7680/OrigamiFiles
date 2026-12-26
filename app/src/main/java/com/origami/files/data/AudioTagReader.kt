package com.origami.files.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.core.graphics.get
import androidx.core.graphics.scale
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.Base64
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
        val start = offset.toInt()
        val end = start + minOf(data.size - start, length)
        return data.copyOfRange(start, end)
    }

    override fun close() = Unit
}

class LocalFileByteSource(file: File) : RandomAccessByteSource {
    private val raf = RandomAccessFile(file, "r")
    override val length: Long = raf.length()
    private val buf = ByteArray(64 * 1024)
    private var bufStart = -1L
    private var bufLen = 0

    override fun readAt(offset: Long, length: Int): ByteArray {
        if (offset < 0L || offset >= this.length || length <= 0) return ByteArray(0)
        val count = minOf(length.toLong(), this.length - offset).toInt()
        if (count <= buf.size) {
            if (bufStart < 0L || offset < bufStart || offset + count > bufStart + bufLen) {
                val load = minOf(buf.size.toLong(), this.length - offset).toInt()
                raf.seek(offset)
                var filled = 0
                while (filled < load) {
                    val r = raf.read(buf, filled, load - filled)
                    if (r <= 0) break
                    filled += r
                }
                bufStart = offset
                bufLen = filled
            }
            val start = (offset - bufStart).toInt()
            val avail = minOf(count, (bufLen - start).coerceAtLeast(0))
            return if (avail <= 0) ByteArray(0) else buf.copyOfRange(start, start + avail)
        }
        val out = ByteArray(count)
        raf.seek(offset)
        var filled = 0
        while (filled < count) {
            val r = raf.read(out, filled, count - filled)
            if (r <= 0) break
            filled += r
        }
        return if (filled == count) out else out.copyOf(filled)
    }

    override fun close() {
        runCatching { raf.close() }
    }
}

class RemoteRandomAccessByteSource(
    private val repository: RemoteFileRepository,
    private val connectionId: String,
    private val remotePath: String,
    knownLength: Long,
) : RandomAccessByteSource {
    private var handle: RemoteRandomAccessHandle? = null
    private var resolvedLength = knownLength
    private var probedLength = false
    private val cacheBuf = ByteArray(64 * 1024)
    private var cacheStart = -1L
    private var cacheLen = 0

    override val length: Long
        get() {
            if (resolvedLength <= 0L && !probedLength) {
                resolvedLength = ensureHandle().totalLength
                probedLength = true
            }
            return resolvedLength
        }

    private fun ensureHandle(): RemoteRandomAccessHandle {
        handle?.let { return it }
        return repository.openRandomAccessProbe(connectionId, remotePath, resolvedLength)
            .also { handle = it }
    }

    private fun readDirect(offset: Long, dest: ByteArray, length: Int): Int {
        var filled = 0
        val h = ensureHandle()
        while (filled < length) {
            val r = h.readAt(offset + filled, dest, filled, length - filled)
            if (r <= 0) break
            filled += r
        }
        return filled
    }

    override fun readAt(offset: Long, length: Int): ByteArray {
        if (offset < 0L || length <= 0) return ByteArray(0)
        val total = this.length
        if (total > 0L && offset >= total) return ByteArray(0)
        val clamped = if (total > 0L) minOf(length.toLong(), total - offset).toInt() else length
        if (clamped <= cacheBuf.size) {
            if (cacheStart < 0L || offset < cacheStart || offset + clamped > cacheStart + cacheLen) {
                val load = if (total > 0L) minOf(cacheBuf.size.toLong(), total - offset).toInt() else cacheBuf.size
                cacheLen = readDirect(offset, cacheBuf, load)
                cacheStart = offset
            }
            val start = (offset - cacheStart).toInt()
            val avail = minOf(clamped, (cacheLen - start).coerceAtLeast(0))
            return if (avail <= 0) ByteArray(0) else cacheBuf.copyOfRange(start, start + avail)
        }
        val buf = ByteArray(clamped)
        val filled = readDirect(offset, buf, clamped)
        return if (filled == clamped) buf else buf.copyOf(filled)
    }

    override fun close() {
        handle?.let { runCatching { it.close() } }
        handle = null
    }
}

/**
 * Pure-Kotlin lightweight audio tag reader supporting ID3v2.3/v2.4 (MP3/AIFF),
 * FLAC (VORBIS_COMMENT + PICTURE), MP4/M4A/ALAC (moov/udta/meta/ilst),
 * and OGG/Opus (OpusTags / Vorbis comment + METADATA_BLOCK_PICTURE).
 * Only reads metadata headers/atoms and skips audio payloads (zero full download on SMB).
 */
object AudioTagReader {

    private const val MAX_TAG_BYTES = 8 * 1024 * 1024

    /**
     * Parses common track/disc tag strings such as `"3"`, `"03"`, or `"3/12"` into a positive Int.
     */
    internal fun parseTrackOrDiscNumber(raw: String?): Int? {
        val cleaned = raw?.trim()?.substringBefore('/')?.trim() ?: return null
        if (cleaned.isEmpty()) return null
        val n = cleaned.toIntOrNull() ?: return null
        return n.takeIf { it > 0 }
    }

    private val YEAR_REGEX = Regex("(19|20)\\d{2}")

    internal fun parseYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        return YEAR_REGEX.find(raw)?.value?.toIntOrNull()
    }

    private fun parseMp4TrackOrDiscPayload(payload: ByteArray): Int? {
        if (payload.size >= 4) {
            val n = ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
            if (n > 0) return n
        }
        return runCatching { parseTrackOrDiscNumber(String(payload, Charsets.UTF_8)) }.getOrNull()
    }

    fun read(
        source: RandomAccessByteSource,
        includeArtworkAndLyrics: Boolean = true,
    ): AudioTagData {
        if (source.length in 0L..11L) return AudioTagData()
        val head = source.readAt(0L, 16)
        if (head.size < 12) return AudioTagData()

        return when {
            head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() ->
                parseId3v2(source, head, includeArtworkAndLyrics)
            head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() &&
                head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte() ->
                parseFlac(source, includeArtworkAndLyrics)
            head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
                head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte() ->
                parseMp4(source, includeArtworkAndLyrics)
            head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() &&
                head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte() ->
                parseOgg(source, includeArtworkAndLyrics)
            else -> AudioTagData()
        }
    }

    // ---- ID3v2.3 / ID3v2.4 ----

    private fun parseId3v2(
        source: RandomAccessByteSource,
        header: ByteArray,
        includeArtworkAndLyrics: Boolean,
    ): AudioTagData {
        val majorVersion = header[3].toInt() and 0xFF
        if (majorVersion !in 3..4) return AudioTagData()
        val flags = header[5].toInt() and 0xFF
        val tagSize = readSynchsafeInt(header, 6).coerceAtMost(MAX_TAG_BYTES)
        if (tagSize <= 0) return AudioTagData()

        // Fast streaming frame scan when we only need title/artist/album and tag contains large APIC artwork
        val globalUnsync = majorVersion == 3 && flags and 0x80 != 0
        if (!globalUnsync && !includeArtworkAndLyrics && tagSize > 64 * 1024) {
            return parseId3v2BasicStreaming(source, majorVersion, flags, tagSize)
        }

        val rawTag = source.readAt(10L, tagSize)
        val tagBytes = if (globalUnsync) removeUnsynchronisation(rawTag, 0, rawTag.size) else rawTag
        var pos = 0

        // Skip optional extended header
        if ((flags and 0x40) != 0 && tagBytes.size >= 4) {
            val extSize = if (majorVersion == 4) readSynchsafeInt(tagBytes, 0) else readBeInt(tagBytes, 0) + 4
            if (extSize !in 4..tagBytes.size) return AudioTagData()
            pos = extSize
        }

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var year: Int? = null
        var copyright: String? = null
        var durationMs: Long? = null
        var lyrics: String? = null
        var syncedLyrics: String? = null
        var artwork: ByteArray? = null

        while (pos + 10 <= tagBytes.size) {
            if (tagBytes[pos] == 0.toByte()) break // padding
            val frameId = String(tagBytes, pos, 4, Charsets.ISO_8859_1)
            val rawSize = if (majorVersion == 4) {
                readSynchsafeInt(tagBytes, pos + 4)
            } else {
                readBeInt(tagBytes, pos + 4)
            }
            val frameFlags2 = tagBytes[pos + 9].toInt() and 0xFF
            pos += 10
            if (rawSize <= 0 || rawSize > tagBytes.size - pos) break

            val isWanted = when (frameId) {
                "TIT2", "TPE1", "TPE2", "TALB", "TRCK", "TPOS", "TDRC", "TYER", "TCOP", "TLEN" -> true
                "USLT", "SYLT", "TXXX", "APIC" -> includeArtworkAndLyrics
                else -> false
            }
            if (!isWanted) {
                pos += rawSize
                continue
            }

            var payloadStart = pos
            var payloadLen = rawSize
            // ID3v2.4 data length indicator flag (bit 0)
            if (majorVersion == 4 && (frameFlags2 and 0x01) != 0 && payloadLen >= 4) {
                payloadStart += 4
                payloadLen -= 4
            }
            val frameData = if (majorVersion == 4 && (frameFlags2 and 0x02) != 0) {
                removeUnsynchronisation(tagBytes, payloadStart, payloadLen)
            } else {
                tagBytes.copyOfRange(payloadStart, payloadStart + payloadLen)
            }
            pos += rawSize

            when (frameId) {
                "TIT2" -> if (title == null) title = decodeId3TextFrame(frameData)?.takeIf { it.isNotBlank() }
                "TPE1", "TPE2" -> if (artist == null) artist = decodeId3TextFrame(frameData)?.takeIf { it.isNotBlank() }
                "TALB" -> if (album == null) album = decodeId3TextFrame(frameData)?.takeIf { it.isNotBlank() }
                "TRCK" -> if (trackNumber == null) trackNumber = parseTrackOrDiscNumber(decodeId3TextFrame(frameData))
                "TPOS" -> if (discNumber == null) discNumber = parseTrackOrDiscNumber(decodeId3TextFrame(frameData))
                "TDRC", "TYER" -> if (year == null) year = parseYear(decodeId3TextFrame(frameData))
                "TCOP" -> if (copyright == null) copyright = decodeId3TextFrame(frameData)?.takeIf { it.isNotBlank() }
                "TLEN" -> if (durationMs == null) durationMs = decodeId3TextFrame(frameData)?.toLongOrNull()?.takeIf { it > 0L }
                "USLT" -> if (lyrics == null) lyrics = parseUsltFrame(frameData)?.takeIf { it.isNotBlank() }
                "SYLT" -> if (syncedLyrics == null) syncedLyrics = parseSyltFrame(frameData)?.takeIf { it.isNotBlank() }
                "TXXX" -> {
                    val (desc, value) = parseTxxxFrame(frameData) ?: (null to null)
                    if (desc != null && !value.isNullOrBlank()) {
                        val key = desc.trim().uppercase()
                        if (key in setOf("LYRICS", "UNSYNCEDLYRICS", "LYRIC", "SYNCEDLYRICS") && lyrics == null) {
                            lyrics = value
                        }
                    }
                }
                "APIC" -> if (artwork == null) artwork = parseApicFrame(frameData)
            }
        }

        return AudioTagData(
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

    private fun parseId3v2BasicStreaming(
        source: RandomAccessByteSource,
        majorVersion: Int,
        flags: Int,
        tagSize: Int,
    ): AudioTagData {
        var pos = 10L
        val endPos = 10L + tagSize.toLong()
        if ((flags and 0x40) != 0) {
            val extHdr = source.readAt(pos, 4)
            if (extHdr.size < 4) return AudioTagData()
            val extSize = if (majorVersion == 4) readSynchsafeInt(extHdr, 0) else readBeInt(extHdr, 0) + 4
            pos += extSize.coerceAtLeast(0).toLong()
        }

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var year: Int? = null
        var copyright: String? = null
        var durationMs: Long? = null
        var frames = 0
        while (pos + 10L <= endPos && frames < 128) {
            frames++
            val hdr = source.readAt(pos, 10)
            if (hdr.size < 10 || hdr[0] == 0.toByte()) break
            val frameId = String(hdr, 0, 4, Charsets.ISO_8859_1)
            val rawSize = if (majorVersion == 4) readSynchsafeInt(hdr, 4) else readBeInt(hdr, 4)
            val frameFlags2 = hdr[9].toInt() and 0xFF
            pos += 10L
            if (rawSize <= 0 || rawSize > endPos - pos) break

            if (frameId in setOf("TIT2", "TPE1", "TPE2", "TALB", "TRCK", "TPOS", "TDRC", "TYER", "TCOP", "TLEN") && rawSize <= 16 * 1024) {
                val raw = source.readAt(pos, rawSize)
                var pStart = 0
                var pLen = raw.size
                if (majorVersion == 4 && (frameFlags2 and 0x01) != 0 && pLen >= 4) {
                    pStart += 4
                    pLen -= 4
                }
                val frameData = if (majorVersion == 4 && (frameFlags2 and 0x02) != 0) {
                    removeUnsynchronisation(raw, pStart, pLen)
                } else {
                    raw.copyOfRange(pStart, pStart + pLen)
                }
                when (frameId) {
                    "TIT2" -> if (title == null) title = decodeId3TextFrame(frameData)?.takeIf { it.isNotBlank() }
                    "TPE1", "TPE2" -> if (artist == null) artist = decodeId3TextFrame(frameData)?.takeIf { it.isNotBlank() }
                    "TALB" -> if (album == null) album = decodeId3TextFrame(frameData)?.takeIf { it.isNotBlank() }
                    "TRCK" -> if (trackNumber == null) trackNumber = parseTrackOrDiscNumber(decodeId3TextFrame(frameData))
                    "TPOS" -> if (discNumber == null) discNumber = parseTrackOrDiscNumber(decodeId3TextFrame(frameData))
                    "TDRC", "TYER" -> if (year == null) year = parseYear(decodeId3TextFrame(frameData))
                    "TCOP" -> if (copyright == null) copyright = decodeId3TextFrame(frameData)?.takeIf { it.isNotBlank() }
                    "TLEN" -> if (durationMs == null) durationMs = decodeId3TextFrame(frameData)?.toLongOrNull()?.takeIf { it > 0L }
                }
            }
            pos += rawSize.toLong()
        }
        return AudioTagData(
            title = title,
            artist = artist,
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            copyright = copyright,
            durationMs = durationMs,
        )
    }

    private fun decodeId3TextFrame(data: ByteArray): String? {
        if (data.size < 2) return null
        return decodeId3String(data[0].toInt() and 0xFF, data, 1, data.size - 1)
            .trimEnd('\u0000')
            .trim()
    }

    private fun parseUsltFrame(data: ByteArray): String? {
        if (data.size < 5) return null
        val enc = data[0].toInt() and 0xFF
        // Bytes 1..3 are ISO-639-2 language
        val descEnd = findId3Terminator(data, 4, enc)
        val textStart = descEnd + terminatorWidth(enc)
        if (textStart >= data.size) return null
        return decodeId3String(enc, data, textStart, data.size - textStart)
            .trimEnd('\u0000')
            .trim()
    }

    private fun parseSyltFrame(data: ByteArray): String? {
        if (data.size < 7) return null
        val enc = data[0].toInt() and 0xFF
        val tsFormat = data[4].toInt() and 0xFF // 2 = milliseconds
        if (tsFormat != 2) return null
        val descEnd = findId3Terminator(data, 6, enc)
        var p = descEnd + terminatorWidth(enc)
        val termWidth = terminatorWidth(enc)
        val sb = StringBuilder()
        while (p < data.size) {
            val end = findId3Terminator(data, p, enc)
            val tsOffset = end + termWidth
            if (tsOffset + 4 > data.size) break
            val text = decodeId3String(enc, data, p, end - p).replace("\r", "").replace("\n", " ").trim()
            val ms = readBeInt(data, tsOffset).toLong() and 0xFFFFFFFFL
            p = tsOffset + 4
            if (text.isNotEmpty()) {
                val min = ms / 60_000L
                val sec = (ms % 60_000L) / 1_000L
                val rem = ms % 1_000L
                sb.append('[')
                    .append(min.toString().padStart(2, '0'))
                    .append(':')
                    .append(sec.toString().padStart(2, '0'))
                    .append('.')
                    .append(rem.toString().padStart(3, '0'))
                    .append(']')
                    .appendLine(text)
            }
        }
        return sb.toString().trim().takeIf { it.isNotEmpty() }
    }

    private fun parseTxxxFrame(data: ByteArray): Pair<String, String>? {
        if (data.size < 3) return null
        val enc = data[0].toInt() and 0xFF
        val descEnd = findId3Terminator(data, 1, enc)
        val desc = decodeId3String(enc, data, 1, descEnd - 1).trim()
        val valStart = descEnd + terminatorWidth(enc)
        if (valStart >= data.size) return null
        val value = decodeId3String(enc, data, valStart, data.size - valStart).trimEnd('\u0000').trim()
        return desc to value
    }

    private fun parseApicFrame(data: ByteArray): ByteArray? {
        if (data.size < 6) return null
        val enc = data[0].toInt() and 0xFF
        var p = 1
        while (p < data.size && data[p] != 0.toByte()) p++
        p += 1 // skip null terminator of MIME type
        if (p >= data.size) return null
        p += 1 // skip picture type byte
        val descEnd = findId3Terminator(data, p, enc)
        val imgStart = descEnd + terminatorWidth(enc)
        if (imgStart >= data.size || data.size - imgStart < 16) return null
        return data.copyOfRange(imgStart, data.size)
    }

    private fun terminatorWidth(enc: Int): Int = if (enc == 1 || enc == 2) 2 else 1

    private fun findId3Terminator(data: ByteArray, start: Int, enc: Int): Int {
        if (enc == 1 || enc == 2) {
            var p = start
            while (p + 1 < data.size) {
                if (data[p] == 0.toByte() && data[p + 1] == 0.toByte()) return p
                p += 2
            }
            return data.size
        }
        var p = start
        while (p < data.size) {
            if (data[p] == 0.toByte()) return p
            p++
        }
        return data.size
    }

    private fun decodeId3String(enc: Int, data: ByteArray, offset: Int, length: Int): String {
        if (length <= 0 || offset >= data.size) return ""
        val safeLen = minOf(length, data.size - offset)
        return when (enc) {
            0 -> String(data, offset, safeLen, Charsets.ISO_8859_1)
            1 -> {
                if (safeLen >= 2 && data[offset] == 0xFF.toByte() && data[offset + 1] == 0xFE.toByte()) {
                    String(data, offset + 2, safeLen - 2, Charsets.UTF_16LE)
                } else if (safeLen >= 2 && data[offset] == 0xFE.toByte() && data[offset + 1] == 0xFF.toByte()) {
                    String(data, offset + 2, safeLen - 2, Charsets.UTF_16BE)
                } else {
                    String(data, offset, safeLen, Charsets.UTF_16)
                }
            }
            2 -> String(data, offset, safeLen, Charsets.UTF_16BE)
            3 -> String(data, offset, safeLen, Charsets.UTF_8)
            else -> String(data, offset, safeLen, Charsets.UTF_8)
        }
    }

    private fun removeUnsynchronisation(data: ByteArray, offset: Int, length: Int): ByteArray {
        val out = ByteArrayOutputStream(length)
        var i = offset
        val end = offset + length
        while (i < end) {
            val b = data[i++]
            out.write(b.toInt())
            if (b == 0xFF.toByte() && i < end && data[i] == 0x00.toByte()) {
                i++
            }
        }
        return out.toByteArray()
    }

    // ---- FLAC ----

    private fun parseFlac(source: RandomAccessByteSource, includeArtworkAndLyrics: Boolean): AudioTagData {
        var pos = 4L
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var year: Int? = null
        var copyright: String? = null
        var durationMs: Long? = null
        var lyrics: String? = null
        var artwork: ByteArray? = null

        var blocks = 0
        while (pos + 4L <= source.length && blocks < 64) {
            blocks++
            val hdr = source.readAt(pos, 4)
            if (hdr.size < 4) break
            val isLast = (hdr[0].toInt() and 0x80) != 0
            val type = hdr[0].toInt() and 0x7F
            val len = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            pos += 4L
            if (len < 0 || len > source.length - pos) break

            if (type == 0 && len >= 18 && durationMs == null) {
                val info = source.readAt(pos, 18)
                if (info.size >= 18) {
                    val sampleRate = ((info[10].toInt() and 0xFF) shl 12) or
                        ((info[11].toInt() and 0xFF) shl 4) or
                        ((info[12].toInt() and 0xF0) shr 4)
                    val totalSamples = ((info[13].toLong() and 0x0FL) shl 32) or
                        ((info[14].toLong() and 0xFFL) shl 24) or
                        ((info[15].toLong() and 0xFFL) shl 16) or
                        ((info[16].toLong() and 0xFFL) shl 8) or
                        (info[17].toLong() and 0xFFL)
                    if (sampleRate > 0 && totalSamples > 0L) {
                        durationMs = (totalSamples * 1000L) / sampleRate.toLong()
                    }
                }
            } else if (type == 4 && len <= MAX_TAG_BYTES) {
                val block = source.readAt(pos, len)
                val vc = parseVorbisComment(block, 0, includeArtworkAndLyrics)
                if (title == null) title = vc.title
                if (artist == null) artist = vc.artist
                if (album == null) album = vc.album
                if (trackNumber == null) trackNumber = vc.trackNumber
                if (discNumber == null) discNumber = vc.discNumber
                if (year == null) year = vc.year
                if (copyright == null) copyright = vc.copyright
                if (lyrics == null) lyrics = vc.lyrics
                if (artwork == null) artwork = vc.artworkBytes
                if (!includeArtworkAndLyrics) break
            } else if (includeArtworkAndLyrics && type == 6 && artwork == null && len <= MAX_TAG_BYTES) {
                val block = source.readAt(pos, len)
                artwork = parseFlacPictureBlock(block)
            }
            pos += len.toLong()
            if (isLast) break
        }

        return AudioTagData(
            title = title,
            artist = artist,
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            copyright = copyright,
            durationMs = durationMs,
            lyrics = lyrics,
            artworkBytes = artwork,
        )
    }

    private fun parseVorbisComment(
        data: ByteArray,
        startOffset: Int,
        includeArtworkAndLyrics: Boolean = true,
    ): AudioTagData {
        var pos = startOffset
        if (pos + 4 > data.size) return AudioTagData()
        val vendorLen = readLeInt(data, pos)
        pos += 4
        if (vendorLen < 0 || vendorLen > data.size - pos - 4) return AudioTagData()
        pos += vendorLen
        val count = readLeInt(data, pos)
        pos += 4
        if (count <= 0 || count > 4096) return AudioTagData()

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

        for (i in 0 until count) {
            if (pos + 4 > data.size) break
            val entryLen = readLeInt(data, pos)
            pos += 4
            if (entryLen <= 0 || entryLen > data.size - pos) break
            if (!includeArtworkAndLyrics && entryLen > 64 * 1024) {
                pos += entryLen
                continue
            }
            val entry = String(data, pos, entryLen, Charsets.UTF_8)
            pos += entryLen
            val eq = entry.indexOf('=')
            if (eq <= 0) continue
            val key = entry.substring(0, eq).trim().uppercase()
            val value = entry.substring(eq + 1).trim()
            if (value.isEmpty()) continue
            when (key) {
                "TITLE" -> if (title == null) title = value
                "ARTIST", "ALBUMARTIST" -> if (artist == null) artist = value
                "ALBUM" -> if (album == null) album = value
                "TRACKNUMBER" -> if (trackNumber == null) trackNumber = parseTrackOrDiscNumber(value)
                "DISCNUMBER" -> if (discNumber == null) discNumber = parseTrackOrDiscNumber(value)
                "DATE", "YEAR", "ORIGINALDATE" -> if (year == null) year = parseYear(value)
                "COPYRIGHT", "LICENSE" -> if (copyright == null) copyright = value
                "SYNCEDLYRICS" -> if (includeArtworkAndLyrics && syncedLyrics == null) syncedLyrics = value
                "LYRICS", "UNSYNCEDLYRICS", "LYRIC" -> if (includeArtworkAndLyrics && lyrics == null) lyrics = value
                "METADATA_BLOCK_PICTURE" -> if (includeArtworkAndLyrics && artwork == null) {
                    val decoded = runCatching { Base64.getDecoder().decode(value) }.getOrNull()
                    if (decoded != null) artwork = parseFlacPictureBlock(decoded)
                }
            }
        }
        return AudioTagData(
            title = title,
            artist = artist,
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            copyright = copyright,
            lyrics = syncedLyrics ?: lyrics,
            artworkBytes = artwork,
        )
    }

    private fun parseFlacPictureBlock(data: ByteArray): ByteArray? {
        if (data.size < 32) return null
        var p = 4 // skip pictureType
        val mimeLen = readBeInt(data, p); p += 4
        if (mimeLen < 0 || mimeLen > data.size - p - 4) return null
        p += mimeLen
        val descLen = readBeInt(data, p); p += 4
        if (descLen < 0 || descLen > data.size - p - 20) return null
        p += descLen
        p += 16 // width, height, depth, colors
        val imgLen = readBeInt(data, p); p += 4
        if (imgLen <= 16 || imgLen > data.size - p) return null
        return data.copyOfRange(p, p + imgLen)
    }

    // ---- MP4 / M4A / ALAC (ISO BMFF) ----

    private fun parseMp4DurationMs(source: RandomAccessByteSource, moov: Mp4Box): Long? {
        val mvhd = findBox(source, moov.dataStart, moov.end, "mvhd") ?: return null
        val len = (mvhd.end - mvhd.dataStart).coerceAtMost(64L).toInt()
        if (len < 20) return null
        val data = source.readAt(mvhd.dataStart, len)
        if (data.size < 20) return null
        val version = data[0].toInt() and 0xFF
        return if (version == 1 && data.size >= 32) {
            val timescale = readBeInt(data, 20).toLong() and 0xFFFFFFFFL
            val duration = readBeLong(data, 24)
            if (timescale > 0L && duration > 0L) (duration * 1000L) / timescale else null
        } else {
            val timescale = readBeInt(data, 12).toLong() and 0xFFFFFFFFL
            val duration = readBeInt(data, 16).toLong() and 0xFFFFFFFFL
            if (timescale > 0L && duration > 0L) (duration * 1000L) / timescale else null
        }
    }

    private fun parseMp4(source: RandomAccessByteSource, includeArtworkAndLyrics: Boolean): AudioTagData {
        val moov = findBox(source, 0L, source.length, "moov") ?: return AudioTagData()
        val durationMs = parseMp4DurationMs(source, moov)
        val udta = findBox(source, moov.dataStart, moov.end, "udta") ?: return AudioTagData(durationMs = durationMs)
        val meta = findBox(source, udta.dataStart, udta.end, "meta") ?: return AudioTagData(durationMs = durationMs)
        // `meta` is a FullBox (4-byte version+flags) before child boxes
        val ilst = findBox(source, meta.dataStart + 4L, meta.end, "ilst")
            ?: findBox(source, meta.dataStart, meta.end, "ilst")
            ?: return AudioTagData(durationMs = durationMs)

        val ilstLen = (ilst.end - ilst.dataStart).coerceAtMost(MAX_TAG_BYTES.toLong()).toInt()
        if (ilstLen <= 8) return AudioTagData(durationMs = durationMs)

        // Stream ilst child headers directly when skipping large embedded `covr` artwork
        if (!includeArtworkAndLyrics && ilstLen > 64 * 1024) {
            var pos = ilst.dataStart
            var title: String? = null
            var artist: String? = null
            var album: String? = null
            var trackNumber: Int? = null
            var discNumber: Int? = null
            var year: Int? = null
            var copyright: String? = null
            var steps = 0
            while (pos <= ilst.end - 8L && steps < 128) {
                steps++
                val hdr = source.readAt(pos, 8)
                if (hdr.size < 8) break
                val size = readBeInt(hdr, 0).toLong() and 0xFFFFFFFFL
                if (size < 8L || size > ilst.end - pos) break
                val atomType = String(hdr, 4, 4, Charsets.ISO_8859_1)
                if (atomType in setOf("\u00A9nam", "\u00A9ART", "aART", "\u00A9alb", "\u00A9day", "cprt", "trkn", "disk") && size <= 16 * 1024L) {
                    val body = source.readAt(pos + 8L, (size - 8L).toInt())
                    val payload = extractMp4DataAtom(body, 0, body.size)
                    if (payload != null && payload.isNotEmpty()) {
                        when (atomType) {
                            "\u00A9nam" -> if (title == null) title = String(payload, Charsets.UTF_8).trim()
                            "\u00A9ART", "aART" -> if (artist == null) artist = String(payload, Charsets.UTF_8).trim()
                            "\u00A9alb" -> if (album == null) album = String(payload, Charsets.UTF_8).trim()
                            "\u00A9day" -> if (year == null) year = parseYear(String(payload, Charsets.UTF_8))
                            "cprt" -> if (copyright == null) copyright = String(payload, Charsets.UTF_8).trim()
                            "trkn" -> if (trackNumber == null) trackNumber = parseMp4TrackOrDiscPayload(payload)
                            "disk" -> if (discNumber == null) discNumber = parseMp4TrackOrDiscPayload(payload)
                        }
                    }
                }
                pos += size
            }
            return AudioTagData(
                title = title?.takeIf { it.isNotBlank() },
                artist = artist?.takeIf { it.isNotBlank() },
                album = album?.takeIf { it.isNotBlank() },
                trackNumber = trackNumber,
                discNumber = discNumber,
                year = year,
                copyright = copyright?.takeIf { it.isNotBlank() },
                durationMs = durationMs,
            )
        }

        val buf = source.readAt(ilst.dataStart, ilstLen)

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var year: Int? = null
        var copyright: String? = null
        var lyrics: String? = null
        var artwork: ByteArray? = null

        var p = 0
        while (p + 8 <= buf.size) {
            val size = readBeInt(buf, p)
            if (size < 8 || size > buf.size - p) break
            val atomType = String(buf, p + 4, 4, Charsets.ISO_8859_1)
            val payload = extractMp4DataAtom(buf, p + 8, p + size)
            if (payload != null && payload.isNotEmpty()) {
                when (atomType) {
                    "\u00A9nam" -> if (title == null) title = String(payload, Charsets.UTF_8).trim()
                    "\u00A9ART", "aART" -> if (artist == null) artist = String(payload, Charsets.UTF_8).trim()
                    "\u00A9alb" -> if (album == null) album = String(payload, Charsets.UTF_8).trim()
                    "\u00A9day" -> if (year == null) year = parseYear(String(payload, Charsets.UTF_8))
                    "cprt" -> if (copyright == null) copyright = String(payload, Charsets.UTF_8).trim()
                    "trkn" -> if (trackNumber == null) trackNumber = parseMp4TrackOrDiscPayload(payload)
                    "disk" -> if (discNumber == null) discNumber = parseMp4TrackOrDiscPayload(payload)
                    "\u00A9lyr" -> if (includeArtworkAndLyrics && lyrics == null) lyrics = String(payload, Charsets.UTF_8).trim()
                    "covr" -> if (includeArtworkAndLyrics && artwork == null && payload.size > 16) artwork = payload
                }
            }
            p += size
        }

        return AudioTagData(
            title = title?.takeIf { it.isNotBlank() },
            artist = artist?.takeIf { it.isNotBlank() },
            album = album?.takeIf { it.isNotBlank() },
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            copyright = copyright?.takeIf { it.isNotBlank() },
            durationMs = durationMs,
            lyrics = lyrics?.takeIf { it.isNotBlank() },
            artworkBytes = artwork,
        )
    }

    private data class Mp4Box(val dataStart: Long, val end: Long)

    private fun findBox(source: RandomAccessByteSource, start: Long, end: Long, target: String): Mp4Box? {
        var pos = start
        var steps = 0
        while (pos <= end - 8L && steps < 256) {
            steps++
            val hdr = source.readAt(pos, 16)
            if (hdr.size < 8) break
            val size32 = readBeInt(hdr, 0).toLong() and 0xFFFFFFFFL
            val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
            val headerLen: Long
            val boxSize: Long
            when (size32) {
                0L -> {
                    headerLen = 8L
                    boxSize = end - pos
                }
                1L -> {
                    if (hdr.size < 16) break
                    headerLen = 16L
                    boxSize = readBeLong(hdr, 8)
                }
                else -> {
                    headerLen = 8L
                    boxSize = size32
                }
            }
            if (boxSize < headerLen || boxSize > end - pos) break
            if (type == target) {
                return Mp4Box(pos + headerLen, pos + boxSize)
            }
            pos += boxSize
        }
        return null
    }

    private fun extractMp4DataAtom(buf: ByteArray, start: Int, end: Int): ByteArray? {
        var p = start
        while (p + 8 <= end) {
            val size = readBeInt(buf, p)
            if (size < 8 || size > end - p) break
            val type = String(buf, p + 4, 4, Charsets.ISO_8859_1)
            if (type == "data" && size > 16) {
                return buf.copyOfRange(p + 16, p + size)
            }
            p += size
        }
        return null
    }

    // ---- OGG / Opus ----

    private fun parseOgg(source: RandomAccessByteSource, includeArtworkAndLyrics: Boolean): AudioTagData {
        // Read complete pages through the identification and comment packets only.
        val packetStream = ByteArrayOutputStream()
        var offset = 0L
        var packets = 0
        val limit = minOf(MAX_TAG_BYTES.toLong(), source.length.takeIf { it > 0 } ?: Long.MAX_VALUE)
        while (offset + 27 <= limit && packets < 2) {
            val header = source.readAt(offset, 27)
            if (header.size != 27 || String(header, 0, 4, Charsets.US_ASCII) != "OggS") break
            val count = header[26].toInt() and 255
            offset += 27
            val table = source.readAt(offset, count)
            if (table.size != count) break
            offset += count
            var bodyLength = 0
            for (segment in table) {
                val size = segment.toInt() and 255
                bodyLength += size
                if (size < 255 && ++packets == 2) break
            }
            if (bodyLength > limit - offset) break
            val body = source.readAt(offset, bodyLength)
            if (body.size != bodyLength) break
            packetStream.write(body)
            offset += bodyLength
        }
        val payload = packetStream.toByteArray()
        val opusIdx = indexOfBytes(payload, "OpusTags".toByteArray(Charsets.ISO_8859_1))
        if (opusIdx >= 0) {
            return parseVorbisComment(payload, opusIdx + 8, includeArtworkAndLyrics)
        }
        val vorbisMarker = byteArrayOf(0x03, 'v'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'b'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte())
        val vorbisIdx = indexOfBytes(payload, vorbisMarker)
        if (vorbisIdx >= 0) {
            return parseVorbisComment(payload, vorbisIdx + vorbisMarker.size, includeArtworkAndLyrics)
        }
        return AudioTagData()
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun readSynchsafeInt(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0x7F) shl 21) or
            ((b[o + 1].toInt() and 0x7F) shl 14) or
            ((b[o + 2].toInt() and 0x7F) shl 7) or
            (b[o + 3].toInt() and 0x7F)

    private fun readBeInt(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or
            ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or
            (b[o + 3].toInt() and 0xFF)

    private fun readBeLong(b: ByteArray, o: Int): Long =
        ((readBeInt(b, o).toLong() and 0xFFFFFFFFL) shl 32) or
            (readBeInt(b, o + 4).toLong() and 0xFFFFFFFFL)

    private fun readLeInt(b: ByteArray, o: Int): Int =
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

    /**
     * Lightweight header-only tag extraction (title / artist / album / duration) skipping artwork
     * and lyrics payloads for fast library indexing across local and remote shares.
     */
    suspend fun loadBasicTags(
        item: FileItem,
        remoteFiles: RemoteFiles,
        throwOnTransportError: Boolean = false,
    ): BasicAudioTags = withContext(Dispatchers.IO) {
        var tags = try {
            if (item.isRemoteSmb) {
                val connId = item.smbConnectionId
                val relPath = item.smbRelativePath
                if (connId != null && relPath != null) {
                    val repo = remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB]
                    RemoteRandomAccessByteSource(repo, connId, relPath, item.sizeBytes).use { src ->
                        AudioTagReader.read(src, includeArtworkAndLyrics = false)
                    }
                } else {
                    AudioTagData()
                }
            } else {
                val f = File(item.path)
                if (f.exists() && f.canRead()) {
                    LocalFileByteSource(f).use { src -> AudioTagReader.read(src, includeArtworkAndLyrics = false) }
                } else {
                    AudioTagData()
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (throwOnTransportError && (SmbRepository.isStaleTransportError(t) || SmbRepository.isConnectOrUnreachableError(t))) {
                throw t
            }
            AudioTagData()
        }

        var durationMs = tags.durationMs ?: item.durationMs
        if (!item.isRemoteSmb && (
                tags.title == null || tags.artist == null || tags.album == null ||
                    tags.trackNumber == null || tags.discNumber == null || durationMs == null
                )
        ) {
            runCatching {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(item.path)
                    tags = tags.copy(
                        title = tags.title ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotBlank() },
                        artist = tags.artist
                            ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()?.takeIf { it.isNotBlank() }
                            ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()?.takeIf { it.isNotBlank() },
                        album = tags.album ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()?.takeIf { it.isNotBlank() },
                        trackNumber = tags.trackNumber ?: AudioTagReader.parseTrackOrDiscNumber(
                            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
                        ),
                        discNumber = tags.discNumber ?: AudioTagReader.parseTrackOrDiscNumber(
                            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER),
                        ),
                        year = tags.year ?: AudioTagReader.parseYear(
                            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR),
                        ),
                    )
                    if (durationMs == null) {
                        durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0L }
                    }
                } finally {
                    runCatching { mmr.release() }
                }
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
            durationMs = durationMs,
        )
    }

    suspend fun loadForTrack(
        item: FileItem,
        library: AudioLibrary,
        remoteFiles: RemoteFiles,
    ): ResolvedAudioMetadata = withContext(Dispatchers.IO) {
        // 1. Read embedded tags (header/box only, fast even over SMB)
        var tags = catchingUnlessCancelled {
            if (item.isRemoteSmb) {
                val connId = item.smbConnectionId
                val relPath = item.smbRelativePath
                if (connId != null && relPath != null) {
                    val repo = remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB]
                    RemoteRandomAccessByteSource(repo, connId, relPath, item.sizeBytes).use { src ->
                        AudioTagReader.read(src)
                    }
                } else {
                    AudioTagData()
                }
            } else {
                val f = File(item.path)
                if (f.exists() && f.canRead()) {
                    LocalFileByteSource(f).use { src -> AudioTagReader.read(src) }
                } else {
                    AudioTagData()
                }
            }
        }.getOrDefault(AudioTagData())

        // 2. Local MediaMetadataRetriever fallback for artwork / basic tags
        if (!item.isRemoteSmb && (tags.artworkBytes == null || tags.title == null || tags.artist == null)) {
            catchingUnlessCancelled {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(item.path)
                    tags = tags.copy(
                        title = tags.title ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() },
                        artist = tags.artist ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() },
                        album = tags.album ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() },
                        artworkBytes = tags.artworkBytes ?: mmr.embeddedPicture,
                    )
                } finally {
                    catchingUnlessCancelled { mmr.release() }
                }
            }
        }

        // 3. Load same-folder sidecar lyrics (if present)
        val sidecarLyricFile = library.lyricsFor(item)
        val sidecarLyricsText = sidecarLyricFile?.let { lf ->
            catchingUnlessCancelled {
                val bytes = if (lf.isRemoteSmb) {
                    val connId = lf.smbConnectionId ?: return@catchingUnlessCancelled null
                    val relPath = lf.smbRelativePath ?: return@catchingUnlessCancelled null
                    val repo = remoteFiles[lf.remoteProtocol ?: RemoteProtocol.SMB]
                    repo.readFileBytesInMemory(
                        connectionId = connId,
                        remotePath = relPath,
                        version = "${lf.sizeBytes}:${lf.lastModifiedMs}",
                        maxBytes = 1024 * 1024,
                        priority = SmbReadPriority.HIGH,
                    ).getOrNull()
                } else {
                    val f = File(lf.path)
                    if (f.exists() && f.length() <= 1024 * 1024) f.readBytes() else null
                }
                bytes?.let(LyricsParser::decodeLyricsBytes)
            }.getOrNull()
        }

        val sidecarParsed = sidecarLyricsText?.let { LyricsParser.parse(it, sourceLabel = AppStrings.get(R.string.audio_source_sidecar_lyrics, sidecarLyricFile.name)) }
        val embeddedParsed = tags.lyrics?.let { LyricsParser.parse(it, sourceLabel = AppStrings.get(R.string.audio_source_embedded_lyrics)) }

        val bestLyrics = when {
            sidecarParsed != null && sidecarParsed.hasWordTiming -> sidecarParsed
            embeddedParsed != null && embeddedParsed.hasWordTiming -> embeddedParsed
            sidecarParsed != null && sidecarParsed.isSynced -> sidecarParsed
            embeddedParsed != null && embeddedParsed.isSynced -> embeddedParsed
            sidecarParsed != null && sidecarParsed.lines.isNotEmpty() -> sidecarParsed
            embeddedParsed != null && embeddedParsed.lines.isNotEmpty() -> embeddedParsed
            else -> ParsedLyrics(emptyList(), isSynced = false, sourceLabel = "")
        }

        // 4. Resolve album cover (embedded first, then same-folder cover)
        var artworkBytes = tags.artworkBytes
        var artworkSource: String? = if (artworkBytes != null) AppStrings.get(R.string.audio_source_embedded_cover) else null
        if (artworkBytes == null) {
            val coverFile = library.coverFor(item)
            if (coverFile != null) {
                artworkBytes = catchingUnlessCancelled {
                    if (coverFile.isRemoteSmb) {
                        val connId = coverFile.smbConnectionId ?: return@catchingUnlessCancelled null
                        val relPath = coverFile.smbRelativePath ?: return@catchingUnlessCancelled null
                        val repo = remoteFiles[coverFile.remoteProtocol ?: RemoteProtocol.SMB]
                        repo.readFileBytesInMemory(
                            connectionId = connId,
                            remotePath = relPath,
                            version = "${coverFile.sizeBytes}:${coverFile.lastModifiedMs}",
                            maxBytes = 8 * 1024 * 1024,
                            priority = SmbReadPriority.HIGH,
                        ).getOrNull()
                    } else {
                        val f = File(coverFile.path)
                        if (f.exists() && f.length() <= 8 * 1024 * 1024) f.readBytes() else null
                    }
                }.getOrNull()
                if (artworkBytes != null) {
                    artworkSource = AppStrings.get(R.string.audio_source_sidecar_cover, coverFile.name)
                }
            }
        }

        val bitmap = artworkBytes?.let { decodeSampledBitmap(it, maxDim = 720) }
        val palette = bitmap?.let(AlbumPaletteExtractor::fromBitmap)
        val ambientArgb = palette?.accentArgb ?: bitmap?.let(::extractAmbientColor)

        ResolvedAudioMetadata(
            title = tags.title ?: item.name.substringBeforeLast('.'),
            artist = tags.artist,
            album = tags.album,
            artworkBitmap = bitmap,
            ambientColorArgb = ambientArgb,
            albumPalette = palette,
            artworkSourceLabel = artworkSource,
            lyrics = bestLyrics,
        )
    }

    fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int = 720): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    fun extractAmbientColor(bitmap: Bitmap): Int? = runCatching {
        val small = bitmap.scale(16, 16, true)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var weightSum = 0L
        val hsv = FloatArray(3)
        for (y in 0 until small.height) {
            for (x in 0 until small.width) {
                val px = small[x, y]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                android.graphics.Color.RGBToHSV(r, g, b, hsv)
                // Prefer colorful, mid-brightness pixels for rich ambient tint
                val satWeight = (1 + (hsv[1] * 6f).toInt()).toLong()
                val valWeight = if (hsv[2] in 0.15f..0.92f) 2L else 1L
                val w = satWeight * valWeight
                rSum += r * w
                gSum += g * w
                bSum += b * w
                weightSum += w
            }
        }
        if (small !== bitmap) small.recycle()
        if (weightSum <= 0L) return@runCatching null
        val r = (rSum / weightSum).toInt().coerceIn(0, 255)
        val g = (gSum / weightSum).toInt().coerceIn(0, 255)
        val b = (bSum / weightSum).toInt().coerceIn(0, 255)
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }.getOrNull()
}
