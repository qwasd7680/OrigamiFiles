package com.origami.files.data.nearby

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal fun localSources(paths: List<String>): List<SendSource> {
    if (paths.size > MAX_SHARE_FILES) throw ShareFailure(ShareIssue.TOO_MANY)
    return paths.distinct().map { path ->
        val file = File(path)
        val length = file.length()
        val modified = file.lastModified()
        fun checkSource() {
            if (!file.isAbsolute || !Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) || !file.canRead() ||
                file.length() != length || file.lastModified() != modified
            ) throw ShareFailure(ShareIssue.INVALID_FILE)
        }
        checkSource()
        SendSource(SharedFile(file.name, length), verify = ::checkSource) {
            checkSource()
            Files.newInputStream(file.toPath(), NOFOLLOW_LINKS)
        }
    }
}
