package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import java.io.File

/**
 * Persisted TSV index of recursively scanned media items and sidecars (lyrics / covers / subtitles)
 * grouped by normalized [MediaLibraryFolder.path] key. Pure Kotlin with no org.json dependency.
 */
object MediaLibraryIndexCodec {
    private const val FORMAT_VERSION_V1 = "v1"
    private const val FORMAT_VERSION_V2 = "v2"
    private const val FORMAT_VERSION_V3 = "v3"
    private const val FORMAT_VERSION_V4 = "v4"
    private const val FORMAT_VERSION = "v5"

    fun encode(indexByFolder: Map<String, List<FileItem>>): String = buildString {
        append(FORMAT_VERSION)
        append('\n')
        for ((folderKey, items) in indexByFolder) {
            val cleanKey = MediaLibraryFolderStore.normalizeKey(folderKey)
            if (cleanKey.isEmpty()) continue
            for (item in items) {
                if (item.isDirectory) continue
                append(escape(cleanKey))
                append('\t')
                append(escape(item.path))
                append('\t')
                append(escape(item.name))
                append('\t')
                append(item.sizeBytes)
                append('\t')
                append(item.lastModifiedMs)
                append('\t')
                append(item.category.name)
                append('\t')
                append(item.durationMs ?: -1L)
                append('\t')
                append(if (item.isRemoteSmb) '1' else '0')
                append('\t')
                append(item.remoteProtocol?.name.orEmpty())
                append('\t')
                append(escape(item.remoteSource))
                append('\t')
                append(escape(item.smbConnectionId.orEmpty()))
                append('\t')
                append(escape(item.smbRelativePath.orEmpty()))
                append('\t')
                append(escape(item.mediaTitle.orEmpty()))
                append('\t')
                append(escape(item.mediaArtist.orEmpty()))
                append('\t')
                append(escape(item.mediaAlbum.orEmpty()))
                append('\t')
                append(item.trackNumber ?: -1)
                append('\t')
                append(item.discNumber ?: -1)
                append('\t')
                append(item.year ?: -1)
                append('\t')
                append(escape(item.copyright.orEmpty()))
                append('\n')
            }
        }
    }

    fun decode(raw: String?): Map<String, List<FileItem>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val lines = raw.split('\n')
        val header = lines.firstOrNull()?.trim()
        if (header != FORMAT_VERSION && header != FORMAT_VERSION_V4 && header != FORMAT_VERSION_V3 &&
            header != FORMAT_VERSION_V2 && header != FORMAT_VERSION_V1
        ) return emptyMap()
        val out = linkedMapOf<String, MutableList<FileItem>>()
        val seenPerFolder = mutableMapOf<String, MutableSet<String>>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 12) continue
            val folderKey = MediaLibraryFolderStore.normalizeKey(unescape(parts[0]))
            val path = unescape(parts[1]).trim()
            val name = unescape(parts[2]).trim()
            if (folderKey.isEmpty() || path.isEmpty() || name.isEmpty()) continue
            val sizeBytes = parts[3].toLongOrNull() ?: 0L
            val lastModifiedMs = parts[4].toLongOrNull() ?: 0L
            val category = runCatching { FileCategory.valueOf(parts[5]) }.getOrNull() ?: FileCategory.OTHER
            val durationMs = parts[6].toLongOrNull()?.takeIf { it > 0L }
            val isRemote = parts[7] == "1"
            val protocol = parts[8].takeIf { it.isNotBlank() }?.let { RemoteProtocol.fromNameOrDefault(it) }
            val remoteSource = unescape(parts[9])
            val connId = unescape(parts[10]).takeIf { it.isNotBlank() }
            val relPath = unescape(parts[11]).takeIf { it.isNotBlank() }
            val mediaTitle = parts.getOrNull(12)?.let(::unescape)?.takeIf { it.isNotBlank() }
            val mediaArtist = parts.getOrNull(13)?.let(::unescape)?.takeIf { it.isNotBlank() }
            val mediaAlbum = parts.getOrNull(14)?.let(::unescape)?.takeIf { it.isNotBlank() }
            val trackNumber = parts.getOrNull(15)?.toIntOrNull()?.takeIf { it > 0 }
            val discNumber = parts.getOrNull(16)?.toIntOrNull()?.takeIf { it > 0 }
            val year = parts.getOrNull(17)?.toIntOrNull()?.takeIf { it in 1900..2099 }
            val copyright = parts.getOrNull(18)?.let(::unescape)?.takeIf { it.isNotBlank() }
            val seen = seenPerFolder.getOrPut(folderKey) { mutableSetOf() }
            if (!seen.add(path)) continue
            out.getOrPut(folderKey) { mutableListOf() }.add(
                FileItem(
                    path = path,
                    name = name,
                    isDirectory = false,
                    sizeBytes = sizeBytes,
                    lastModifiedMs = lastModifiedMs,
                    category = category,
                    durationMs = durationMs,
                    isRemoteSmb = isRemote,
                    remoteProtocol = protocol,
                    remoteSource = remoteSource,
                    smbConnectionId = connId,
                    smbRelativePath = relPath,
                    mediaTitle = mediaTitle,
                    mediaArtist = mediaArtist,
                    mediaAlbum = mediaAlbum,
                    trackNumber = trackNumber,
                    discNumber = discNumber,
                    year = year,
                    copyright = copyright,
                ),
            )
        }
        return out
    }

    /**
     * Keeps only playable media files plus sidecars (lyrics, covers, subtitles) so the cached index
     * stays compact while preserving full lyrics/cover/subtitle matching.
     */
    fun isIndexableFile(item: FileItem): Boolean {
        if (item.isDirectory || item.isVirtualZipEntry || item.isRootProtected) return false
        if (item.category == FileCategory.VIDEO || item.category == FileCategory.AUDIO) return true
        val ext = item.extension.lowercase()
        return ext in SIDE_CAR_EXTENSIONS
    }

    fun shouldSkipDirectoryName(name: String): Boolean {
        if (name.isBlank() || name.startsWith('.')) return true
        val lower = name.lowercase()
        return lower in SKIPPED_DIR_NAMES
    }

    private val SIDE_CAR_EXTENSIONS = setOf(
        "lrc", "yrc", "txt",
        "jpg", "jpeg", "png", "webp",
        "srt", "ass", "ssa", "vtt", "ttml",
        "nfo",
    )

    private val SKIPPED_DIR_NAMES = setOf(
        "@eadir", "#recycle", "lost+found", ".thumbnails", "android",
    )

    private fun escape(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '\t' -> append("\\t")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(ch)
            }
        }
    }

    private fun unescape(s: String): String = buildString(s.length) {
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> append('\\')
                    't' -> append('\t')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    else -> {
                        append('\\')
                        append(s[i + 1])
                    }
                }
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }
}

class MediaLibraryIndexStore(private val file: File) {
    private val lock = Any()

    fun load(): Map<String, List<FileItem>> = synchronized(lock) {
        if (!file.exists()) return emptyMap()
        runCatching { MediaLibraryIndexCodec.decode(file.readText(Charsets.UTF_8)) }.getOrDefault(emptyMap())
    }

    fun save(indexByFolder: Map<String, List<FileItem>>) = synchronized(lock) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(MediaLibraryIndexCodec.encode(indexByFolder), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(MediaLibraryIndexCodec.encode(indexByFolder), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
