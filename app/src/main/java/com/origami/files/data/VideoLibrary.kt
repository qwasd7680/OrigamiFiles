package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import java.io.File

/** A fixed snapshot of the open folder. Never mix accounts or virtual paths into a playlist. */
data class VideoLibrary(val videos: List<FileItem>, val captions: List<FileItem>) {
    fun subtitlesFor(video: FileItem): List<FileItem> {
        val stem = video.name.substringBeforeLast('.')
        return captions.filter { caption ->
            val base = caption.name.substringBeforeLast('.')
            if (!base.startsWith(stem, ignoreCase = true)) return@filter false
            val tag = base.drop(stem.length)
            tag.isEmpty() || (tag.first() in "._- " &&
                tag.getOrNull(1)?.isDigit() != true &&
                videos.none { other ->
                    val name = other.name.substringBeforeLast('.')
                    name.length > stem.length && base.startsWith(name, ignoreCase = true)
                })
        }
    }

    companion object {
        val extensions = setOf("srt", "vtt", "ssa", "ass", "ttml")

        fun from(item: FileItem, siblings: List<FileItem>): VideoLibrary {
            val directory = item.parentKey()
            val files = siblings.asSequence().filter {
                !it.isDirectory && !it.isRootProtected && !it.isVirtualZipEntry &&
                    it.isRemoteSmb == item.isRemoteSmb && it.smbConnectionId == item.smbConnectionId &&
                    it.remoteProtocol == item.remoteProtocol && it.remoteSource == item.remoteSource &&
                    it.parentKey() == directory
            }.distinctBy { it.path }.toList()
            val videos = files.filter { it.category == FileCategory.VIDEO }
            return VideoLibrary(
                if (videos.any { it.path == item.path }) videos else listOf(item) + videos,
                files.filter { it.extension in extensions },
            )
        }

        private fun FileItem.parentKey(): String? = if (isRemoteSmb) {
            smbRelativePath?.let(SmbPathUtils::parentPath)
        } else File(path).parent
    }
}

internal fun subtitleLanguage(name: String): String? {
    val tags = name.substringBeforeLast('.').lowercase().split('.', '-', '_', ' ').asReversed()
    for (tag in tags) {
        when (tag) {
            "zh", "zho", "chi", "chs", "简体", "简中", "hans", "中文", "sc" -> return "zh-Hans"
            "cht", "繁体", "繁中", "hant", "tc" -> return "zh-Hant"
            "eng", "en", "英文" -> return "en"
            "ja", "jpn", "日文" -> return "ja"
            "kor", "ko" -> return "ko"
            "fra", "fre", "fr" -> return "fr"
            "deu", "ger", "de" -> return "de"
            "spa", "es" -> return "es"
        }
    }
    return null
}
