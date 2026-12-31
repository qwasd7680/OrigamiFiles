package com.origami.files.ui.screens

import com.origami.files.data.FileItem
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.StorageScanPruner
import java.net.URI
import java.net.URISyntaxException

internal data class BrowserPathTarget(
    val path: String,
    val file: FileItem? = null,
    val siblings: List<FileItem> = emptyList(),
)

internal fun BrowserState.editablePath(primaryRoot: String): String = when {
    inSmbMode -> "/" + smbPath.trim('/')
    inZipMode -> "/" + zipInnerPrefix.trim('/')
    else -> currentPath.ifBlank { primaryRoot }
}

/** Absolute paths in a server or an archive are rooted in that source. */
internal fun BrowserState.resolveTypedPath(input: String, primaryRoot: String): String? {
    var path = input.trim()
    if (path.isEmpty() || path.any(Char::isISOControl)) return null
    val base = editablePath(primaryRoot)
    if (inSmbMode || inZipMode) {
        if (activeSmbConfig != null) {
            val root = SmbPathUtils.displayUri(activeSmbConfig.protocol, activeSmbConfig.id, "")
            if (path.startsWith(root)) path = "/" + path.removePrefix(root)
            path = path.replace('\\', '/')
        }
        if (activeZipPath != null && "!/" in path) {
            val archive = "$activeZipPath!/"
            if (!path.startsWith(archive)) return null
            path = "/" + path.removePrefix(archive)
        }
        if ("://" in path) return null
        val parts = mutableListOf<String>()
        val combined = if (path.startsWith('/')) path else "$base/$path"
        for (segment in combined.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
                else -> parts.add(segment)
            }
        }
        return parts.joinToString("/")
    }

    if (path.startsWith("file:", ignoreCase = true)) {
        val uri = try {
            URI(path.replace(" ", "%20"))
        } catch (_: URISyntaxException) {
            return null
        }
        if (uri.authority != null || uri.query != null || uri.fragment != null) return null
        path = uri.path?.takeIf { it.startsWith('/') && it.none(Char::isISOControl) } ?: return null
    } else if ("://" in path) {
        return null
    }
    val absolute = when {
        path == "~" -> primaryRoot
        path.startsWith("~/") -> primaryRoot + path.drop(1)
        path.startsWith('/') -> path
        else -> "$base/$path"
    }
    return StorageScanPruner.normalizePath(absolute)
}
