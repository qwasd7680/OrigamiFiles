package com.origami.files.data.archive

import com.origami.files.data.validLeaf

internal enum class Container { ZIP, SEVEN_Z, RAR, TAR, STREAM }
internal enum class Codec { NONE, GZIP, BZIP2, XZ, ZSTD, LZ4, LZMA }

/** Shared by file categorization, browsing, creation and extraction. Long suffixes win. */
internal enum class ArchiveFormat(
    val container: Container,
    val suffix: String,
    val mime: String,
    val codec: Codec = Codec.NONE,
    vararg val aliases: String,
) {
    ZIP(Container.ZIP, "zip", "application/zip", Codec.NONE, "jar", "aar", "war", "cbz"),
    SEVEN_Z(Container.SEVEN_Z, "7z", "application/x-7z-compressed", Codec.NONE, "cb7"),
    ZIP_PARTS(Container.ZIP, "zip.001", "application/zip"),
    SEVEN_Z_PARTS(Container.SEVEN_Z, "7z.001", "application/x-7z-compressed"),
    ZIP_DISKS(Container.ZIP, "z01", "application/zip"),
    RAR(Container.RAR, "rar", "application/vnd.rar", Codec.NONE, "cbr"),
    RAR_PARTS(Container.RAR, "rar.001", "application/vnd.rar"),
    TAR(Container.TAR, "tar", "application/x-tar", Codec.NONE, "cbt"),
    TAR_GZ(Container.TAR, "tar.gz", "application/gzip", Codec.GZIP, "tgz", "tar.gzip"),
    TAR_BZ2(Container.TAR, "tar.bz2", "application/x-bzip2", Codec.BZIP2, "tbz", "tbz2", "tar.bzip2"),
    TAR_XZ(Container.TAR, "tar.xz", "application/x-xz", Codec.XZ, "txz"),
    TAR_ZST(Container.TAR, "tar.zst", "application/zstd", Codec.ZSTD, "tzst", "tar.zstd"),
    TAR_LZ4(Container.TAR, "tar.lz4", "application/x-lz4", Codec.LZ4, "tlz4"),
    TAR_LZMA(Container.TAR, "tar.lzma", "application/x-lzma", Codec.LZMA),
    GZIP(Container.STREAM, "gz", "application/gzip", Codec.GZIP, "gzip"),
    BZIP2(Container.STREAM, "bz2", "application/x-bzip2", Codec.BZIP2, "bzip2"),
    XZ(Container.STREAM, "xz", "application/x-xz", Codec.XZ),
    ZSTD(Container.STREAM, "zst", "application/zstd", Codec.ZSTD, "zstd"),
    LZ4(Container.STREAM, "lz4", "application/x-lz4", Codec.LZ4),
    LZMA(Container.STREAM, "lzma", "application/x-lzma", Codec.LZMA);

    val label: String get() = when (container) {
        Container.SEVEN_Z -> "7z"
        Container.ZIP -> "ZIP"
        Container.RAR -> "RAR"
        else -> suffix.uppercase()
    }
    val split: Boolean get() = this == ZIP_PARTS || this == SEVEN_Z_PARTS || this == ZIP_DISKS || this == RAR_PARTS

    fun outputName(input: String): String {
        val name = input.trim()
        return if (fromName(name) == this) name else "$name.$suffix"
    }

    companion object {
        val writable = listOf(ZIP, SEVEN_Z, TAR, TAR_GZ, TAR_BZ2, TAR_XZ, TAR_ZST, TAR_LZ4)
        private val formats = entries.flatMap { format ->
            (listOf(format.suffix) + format.aliases).map { it to format }
        }.toMap() + (0..99).associate { "r" + it.toString().padStart(2, '0') to RAR }
        val extensions = formats.keys

        fun suffixOf(name: String): String {
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext == "001") {
                if (name.endsWith(".7z.001", ignoreCase = true)) return "7z.001"
                if (name.endsWith(".zip.001", ignoreCase = true)) return "zip.001"
                if (name.endsWith(".rar.001", ignoreCase = true)) return "rar.001"
            }
            val compound = "tar.$ext"
            return if (compound in formats && name.endsWith(".$compound", ignoreCase = true)) compound else ext
        }

        fun fromName(name: String): ArchiveFormat? = formats[suffixOf(name)]

        fun outputBaseName(name: String): String {
            rarPartName.matchEntire(name)?.groupValues?.get(1)?.takeIf(::validLeaf)?.let { return it }
            val suffix = suffixOf(name)
            val base = if (suffix.isEmpty()) name else name.dropLast(suffix.length + 1)
            return base.takeIf(::validLeaf) ?: "archive"
        }
    }
}
