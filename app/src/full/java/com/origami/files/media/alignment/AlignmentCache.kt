package com.origami.files.media.alignment

import com.origami.files.data.LyricLine
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Only offsets and indices are cached. Translations still come from the current source. */
internal class AlignmentCache(root: File, audioKey: String, private val lines: List<LyricLine>) {
    constructor(root: File, audio: File, lines: List<LyricLine>) : this(
        root, listOf(audio.absolutePath, audio.length(), audio.lastModified()).joinToString("\u0000"), lines
    )

    private val dir = File(root, "lyric-timings")
    private val file: File

    init {
        val identity = listOf("nla-v3-1", audioKey, lyricFingerprint(lines))
        val hash = MessageDigest.getInstance("SHA-256").digest(identity.joinToString("\u0000").toByteArray())
        file = File(dir, hash.joinToString("") { "%02x".format(it) })
    }

    fun read(): LyricAlignment? {
        if (!file.isFile) return null
        return runCatching {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val timed = input.readBoolean()
                val offset = input.readInt().takeUnless { it == Int.MIN_VALUE }
                val count = input.readInt().also { require(it in 1..lines.size) }
                var previous = -1
                val matches = List(count) {
                    val index = input.readInt().also { require(it in (previous + 1)..lines.lastIndex) }
                    previous = index
                    val trusted = input.readBoolean()
                    val size = input.readInt().also { require(it in 1..lines[index].text.length) }
                    fun array() = IntArray(size) { input.readInt() }
                    val ends = array()
                    require(ends.last() == lines[index].text.length && ends.first() > 0)
                    require((1 until size).all { ends[it] > ends[it - 1] })
                    AlignedLyricLine(index, ends, array(), array(), trusted)
                }
                LyricAlignment(matches, offset, timed)
            }
        }.getOrNull()
    }

    fun write(value: LyricAlignment) {
        dir.mkdirs()
        val part = File(dir, "writing.tmp")
        try {
            DataOutputStream(part.outputStream().buffered()).use { out ->
                out.writeBoolean(value.timed)
                out.writeInt(value.offsetMs ?: Int.MIN_VALUE)
                out.writeInt(value.lines.size)
                for (line in value.lines) {
                    out.writeInt(line.entryIndex)
                    out.writeBoolean(line.trusted)
                    out.writeInt(line.unitEnds.size)
                    line.unitEnds.forEach(out::writeInt)
                    line.startMs.forEach(out::writeInt)
                    line.endMs.forEach(out::writeInt)
                }
            }
            try {
                Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(500)?.forEach { it.delete() }
        } finally {
            part.delete()
        }
    }
}
