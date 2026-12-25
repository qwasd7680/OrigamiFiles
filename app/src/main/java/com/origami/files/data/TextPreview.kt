package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

data class TextPreview(val text: String, val editable: Boolean)

fun InputStream.readTextPreview(limit: Int = 512 * 1024): TextPreview {
    val bytes = ByteArray(limit + 1)
    var count = 0
    while (count < bytes.size) {
        val n = read(bytes, count, bytes.size - count)
        if (n < 0) break
        count += n
    }
    val utf16 = count >= 2 && ((bytes[0] == (-1).toByte() && bytes[1] == (-2).toByte()) ||
        (bytes[0] == (-2).toByte() && bytes[1] == (-1).toByte()))
    if (utf16) {
        val suffix = if (count > limit) AppStrings.get(R.string.text_preview_truncated) else ""
        return TextPreview(String(bytes, 0, minOf(count, limit), Charsets.UTF_16) + suffix, false)
    }
    require((0 until count).none { bytes[it] == 0.toByte() }) { AppStrings.get(R.string.err_text_binary_edit) }
    if (count > limit) {
        return TextPreview(String(bytes, 0, limit, Charsets.UTF_8) + AppStrings.get(R.string.text_preview_truncated), false)
    }
    return try {
        TextPreview(bytes.decodeToString(0, count, throwOnInvalidSequence = true), true)
    } catch (invalid: java.nio.charset.CharacterCodingException) {
        val decoder = java.nio.charset.Charset.forName("GBK").newDecoder()
        TextPreview(decoder.decode(java.nio.ByteBuffer.wrap(bytes, 0, count)).toString(), false)
    }
}

/**
 * Reads a file as text even if it contains binary bytes or invalid UTF-8 sequences.
 * Returns editable = true only for clean UTF-8 text within [limit].
 */
fun InputStream.readForcedTextPreview(limit: Int = 512 * 1024, binaryLimit: Int = 64 * 1024): TextPreview {
    val bytes = ByteArray(limit + 1)
    var count = 0
    while (count < bytes.size) {
        val n = read(bytes, count, bytes.size - count)
        if (n < 0) break
        count += n
    }
    val hasNull = (0 until count).any { bytes[it] == 0.toByte() }
    if (!hasNull && count <= limit) {
        runCatching { bytes.decodeToString(0, count, throwOnInvalidSequence = true) }
            .onSuccess { return TextPreview(it, editable = true) }
    }
    if (!hasNull && count > limit) {
        return TextPreview(String(bytes, 0, limit, Charsets.UTF_8) + AppStrings.get(R.string.text_preview_truncated), editable = false)
    }
    val shown = minOf(count, binaryLimit)
    val suffix = AppStrings.get(
        if (count > binaryLimit) R.string.text_preview_binary_truncated else R.string.text_preview_binary_full,
    )
    return TextPreview(String(bytes, 0, shown, Charsets.UTF_8) + suffix, editable = false)
}

internal fun saveLocalText(file: File, original: String, text: String) {
    check(!Files.isSymbolicLink(file.toPath())) { AppStrings.get(R.string.err_text_symlink_edit) }
    val temp = File.createTempFile(".origami-", ".tmp", file.absoluteFile.parentFile)
    try {
        temp.writeText(text)
        val current = file.inputStream().use { it.readTextPreview(maxOf(512 * 1024, original.toByteArray().size)) }
        check(current.editable && current.text == original) { AppStrings.get(R.string.err_text_modified_externally) }
        try {
            Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            // Sibling rename never pre-deletes the original if replacement fails.
            check(temp.renameTo(file)) { AppStrings.get(R.string.err_write_failed) }
        }
    } finally {
        temp.delete()
    }
}
