package com.origami.files.data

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
    require((0 until count).none { bytes[it] == 0.toByte() }) { "不支持将二进制内容作为文本编辑" }
    if (count > limit) {
        return TextPreview(String(bytes, 0, limit, Charsets.UTF_8) + "\n\n…（仅预览前段，无法编辑）", false)
    }
    return TextPreview(bytes.decodeToString(0, count, throwOnInvalidSequence = true), true)
}

internal fun saveLocalText(file: File, original: String, text: String) {
    check(!Files.isSymbolicLink(file.toPath())) { "不支持编辑符号链接" }
    val temp = File.createTempFile(".origami-", ".tmp", file.absoluteFile.parentFile)
    try {
        temp.writeText(text)
        val current = file.inputStream().use { it.readTextPreview(maxOf(512 * 1024, original.toByteArray().size)) }
        check(current.editable && current.text == original) { "文件已在其他位置修改，请重新打开" }
        Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    } finally {
        temp.delete()
    }
}
