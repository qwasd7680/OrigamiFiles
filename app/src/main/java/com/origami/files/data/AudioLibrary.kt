package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import java.io.File

/**
 * Snapshot of audio tracks, sidecar lyric files, and cover art images in the same directory.
 * Never mixes different remote accounts/protocols or virtual paths.
 */
data class AudioLibrary(
    val tracks: List<FileItem>,
    val lyricFiles: List<FileItem>,
    val coverFiles: List<FileItem>,
) {
    fun lyricsFor(track: FileItem): FileItem? {
        val stem = track.name.substringBeforeLast('.')
        val trackDir = track.parentKey()
        val matched = lyricFiles.filter { lrc ->
            if (lrc.parentKey() != trackDir) return@filter false
            val base = lrc.name.substringBeforeLast('.')
            if (!base.startsWith(stem, ignoreCase = true)) return@filter false
            val suffix = base.drop(stem.length)
            suffix.isEmpty() || (
                suffix.first() in "._- " &&
                    suffix.getOrNull(1)?.isDigit() != true &&
                    tracks.none { other ->
                        other.parentKey() == trackDir &&
                            other.name.substringBeforeLast('.').let { otherStem ->
                                otherStem.length > stem.length && base.startsWith(otherStem, ignoreCase = true)
                            }
                    }
                )
        }
        if (matched.isEmpty()) return null
        return matched.sortedWith(
            compareBy<FileItem>(
                {
                    when (it.extension.lowercase()) {
                        "ttml" -> 0
                        "yrc" -> 1
                        "lrc" -> 2
                        else -> 3
                    }
                },
                { if (it.name.substringBeforeLast('.').equals(stem, ignoreCase = true)) 0 else 1 },
                { it.name.length },
            ),
        ).first()
    }

    fun coverFor(track: FileItem): FileItem? {
        val trackDir = track.parentKey()
        val dirCovers = coverFiles.filter { it.parentKey() == trackDir }
        if (dirCovers.isEmpty()) return null
        val stem = track.name.substringBeforeLast('.')

        // Priority 1: Exact track-matched image (e.g. SongName.jpg / SongName.png)
        dirCovers.firstOrNull {
            it.name.substringBeforeLast('.').equals(stem, ignoreCase = true)
        }?.let { return it }

        // Priority 2: Standard folder album cover names
        val rankedCover = dirCovers
            .mapNotNull { file ->
                val base = file.name.substringBeforeLast('.').lowercase()
                val rank = STANDARD_COVER_NAMES.indexOf(base)
                if (rank >= 0) rank to file else null
            }
            .minByOrNull { it.first }
            ?.second
        if (rankedCover != null) return rankedCover

        // Priority 3: Folder contains a single image (common in ripped album directories)
        if (dirCovers.size == 1) return dirCovers.first()
        return null
    }

    companion object {
        val LYRIC_EXTENSIONS = setOf("ttml", "yrc", "lrc", "txt")
        val COVER_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private val STANDARD_COVER_NAMES = listOf(
            "cover", "folder", "front", "album", "artwork", "albumart", "jacket", "cd", "disc", "thumb",
        )

        fun from(item: FileItem, siblings: List<FileItem>): AudioLibrary {
            val directory = item.parentKey()
            val files = siblings.asSequence().filter {
                !it.isDirectory && !it.isRootProtected && !it.isVirtualZipEntry &&
                    it.isRemoteSmb == item.isRemoteSmb && it.smbConnectionId == item.smbConnectionId &&
                    it.remoteProtocol == item.remoteProtocol && it.remoteSource == item.remoteSource &&
                    it.parentKey() == directory
            }.distinctBy { it.path }.toList()
            val tracks = files.filter { it.category == FileCategory.AUDIO }
            return AudioLibrary(
                tracks = if (tracks.any { it.path == item.path }) tracks else listOf(item) + tracks,
                lyricFiles = files.filter { it.extension in LYRIC_EXTENSIONS },
                coverFiles = files.filter { it.extension in COVER_EXTENSIONS },
            )
        }

        fun fromQueue(item: FileItem, queueTracks: List<FileItem>, sidecars: List<FileItem> = emptyList()): AudioLibrary {
            val audioTracks = queueTracks.asSequence()
                .filter { !it.isDirectory && !it.isRootProtected && !it.isVirtualZipEntry && it.category == FileCategory.AUDIO }
                .distinctBy { it.path }
                .toList()
            val finalTracks = if (audioTracks.any { it.path == item.path }) audioTracks else listOf(item) + audioTracks
            val nonDirSidecars = sidecars.asSequence()
                .filter { !it.isDirectory && !it.isRootProtected && !it.isVirtualZipEntry }
                .distinctBy { it.path }
                .toList()
            return AudioLibrary(
                tracks = finalTracks,
                lyricFiles = nonDirSidecars.filter { it.extension in LYRIC_EXTENSIONS },
                coverFiles = nonDirSidecars.filter { it.extension in COVER_EXTENSIONS },
            )
        }

        internal fun FileItem.parentKey(): String? = if (isRemoteSmb) {
            "${smbConnectionId.orEmpty()}|${remoteProtocol?.name.orEmpty()}|${smbRelativePath?.let(SmbPathUtils::parentPath).orEmpty()}"
        } else {
            File(path).parent
        }
    }
}
