package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import java.io.File

object MediaLibraryIndexCodec {
    private val SUPPORTED_VERSIONS = setOf("v1", "v2", "v3", "v4", "v5")
    private const val FORMAT_VERSION = "v5"
    private val SIDE_CAR_EXTENSIONS = setOf(
        "lrc", "yrc", "txt", "jpg", "jpeg", "png", "webp", "srt", "ass", "ssa", "vtt", "ttml", "nfo",
    )
    private val SKIPPED_DIR_NAMES = setOf("@eadir", "#recycle", "lost+found", ".thumbnails", "android")

    fun encode(indexByFolder: Map<String, List<FileItem>>): String = buildString {
        append(FORMAT_VERSION).append('\n')
        for ((folderKey, items) in indexByFolder) {
            val cleanKey = MediaLibraryFolderStore.normalizeKey(folderKey).ifEmpty { continue }
            for (item in items) {
                if (item.isDirectory) continue
                append(TsvCodec.escape(cleanKey)).append('\t')
                    .append(TsvCodec.escape(item.path)).append('\t')
                    .append(TsvCodec.escape(item.name)).append('\t')
                    .append(item.sizeBytes).append('\t')
                    .append(item.lastModifiedMs).append('\t')
                    .append(item.category.name).append('\t')
                    .append(item.durationMs ?: -1L).append('\t')
                    .append(if (item.isRemoteSmb) '1' else '0').append('\t')
                    .append(item.remoteProtocol?.name.orEmpty()).append('\t')
                    .append(TsvCodec.escape(item.remoteSource)).append('\t')
                    .append(TsvCodec.escape(item.smbConnectionId.orEmpty())).append('\t')
                    .append(TsvCodec.escape(item.smbRelativePath.orEmpty())).append('\t')
                    .append(TsvCodec.escape(item.mediaTitle.orEmpty())).append('\t')
                    .append(TsvCodec.escape(item.mediaArtist.orEmpty())).append('\t')
                    .append(TsvCodec.escape(item.mediaAlbum.orEmpty())).append('\t')
                    .append(item.trackNumber ?: -1).append('\t')
                    .append(item.discNumber ?: -1).append('\t')
                    .append(item.year ?: -1).append('\t')
                    .append(TsvCodec.escape(item.copyright.orEmpty())).append('\n')
            }
        }
    }

    fun decode(raw: String?): Map<String, List<FileItem>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val lines = raw.split('\n')
        if (lines.firstOrNull()?.trim() !in SUPPORTED_VERSIONS) return emptyMap()
        val out = linkedMapOf<String, MutableList<FileItem>>()
        val seenPerFolder = mutableMapOf<String, MutableSet<String>>()
        for (i in 1 until lines.size) {
            val p = lines[i].takeIf { it.isNotBlank() }?.split('\t') ?: continue
            if (p.size < 12) continue
            val folderKey = MediaLibraryFolderStore.normalizeKey(TsvCodec.unescape(p[0])).ifEmpty { continue }
            val path = TsvCodec.unescape(p[1]).ifBlank { continue }
            val name = TsvCodec.unescape(p[2]).ifBlank { continue }
            if (!seenPerFolder.getOrPut(folderKey) { mutableSetOf() }.add(path)) continue
            out.getOrPut(folderKey) { mutableListOf() }.add(
                FileItem(
                    path = path,
                    name = name,
                    isDirectory = false,
                    sizeBytes = p[3].toLongOrNull() ?: 0L,
                    lastModifiedMs = p[4].toLongOrNull() ?: 0L,
                    category = runCatching { FileCategory.valueOf(p[5]) }.getOrNull() ?: FileCategory.OTHER,
                    durationMs = p[6].toLongOrNull()?.takeIf { it > 0L },
                    isRemoteSmb = p[7] == "1",
                    remoteProtocol = p[8].takeIf { it.isNotBlank() }?.let(RemoteProtocol::fromNameOrDefault),
                    remoteSource = TsvCodec.unescape(p[9]),
                    smbConnectionId = TsvCodec.unescape(p[10]).takeIf { it.isNotBlank() },
                    smbRelativePath = TsvCodec.unescape(p[11]).takeIf { it.isNotBlank() },
                    mediaTitle = p.getOrNull(12)?.let(TsvCodec::unescape)?.takeIf { it.isNotBlank() },
                    mediaArtist = p.getOrNull(13)?.let(TsvCodec::unescape)?.takeIf { it.isNotBlank() },
                    mediaAlbum = p.getOrNull(14)?.let(TsvCodec::unescape)?.takeIf { it.isNotBlank() },
                    trackNumber = p.getOrNull(15)?.toIntOrNull()?.takeIf { it > 0 },
                    discNumber = p.getOrNull(16)?.toIntOrNull()?.takeIf { it > 0 },
                    year = p.getOrNull(17)?.toIntOrNull()?.takeIf { it in 1900..2099 },
                    copyright = p.getOrNull(18)?.let(TsvCodec::unescape)?.takeIf { it.isNotBlank() },
                ),
            )
        }
        return out
    }

    fun isIndexableFile(item: FileItem): Boolean =
        !item.isDirectory && !item.isVirtualZipEntry && !item.isRootProtected &&
            (item.category == FileCategory.VIDEO ||
                item.category == FileCategory.AUDIO ||
                item.extension.lowercase() in SIDE_CAR_EXTENSIONS)

    fun shouldSkipDirectoryName(name: String): Boolean =
        name.isBlank() || name.startsWith('.') || name.lowercase() in SKIPPED_DIR_NAMES
}

class MediaLibraryIndexStore(private val file: File) {
    private val lock = Any()

    fun load(): Map<String, List<FileItem>> = synchronized(lock) {
        if (!file.exists()) {
            emptyMap()
        } else {
            runCatching {
                MediaLibraryIndexCodec.decode(file.readText(Charsets.UTF_8))
            }.getOrDefault(emptyMap())
        }
    }

    fun save(indexByFolder: Map<String, List<FileItem>>) = synchronized(lock) {
        runCatching { AtomicPersistence.writeTextAtomic(file, MediaLibraryIndexCodec.encode(indexByFolder)) }
    }
}
