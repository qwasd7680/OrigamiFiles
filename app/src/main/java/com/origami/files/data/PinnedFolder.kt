package com.origami.files.data

import androidx.compose.runtime.Immutable

@Immutable
data class PinnedFolder(
    val path: String,
    val label: String,
    val connectionId: String? = null,
    val remotePath: String? = null,
) {
    val isRemote: Boolean get() = !connectionId.isNullOrBlank()
}

/**
 * Pure-Kotlin TSV codec and list helpers for customizable top-bar folder shortcuts
 * (no org.json dependency so all logic stays unit-testable on the JVM).
 */
object PinnedFolderStore {

    fun normalizeKey(path: String): String =
        if (SmbPathUtils.isRemoteUri(path)) path.trim().trimEnd('/')
        else StorageScanPruner.normalizePath(path)

    fun isPinned(list: List<PinnedFolder>, path: String): Boolean {
        val target = normalizeKey(path)
        return list.any { normalizeKey(it.path) == target }
    }

    fun toggle(list: List<PinnedFolder>, candidate: PinnedFolder): List<PinnedFolder> {
        val target = normalizeKey(candidate.path)
        return if (list.any { normalizeKey(it.path) == target }) {
            list.filterNot { normalizeKey(it.path) == target }
        } else {
            list + candidate.copy(path = target)
        }
    }

    fun add(list: List<PinnedFolder>, candidate: PinnedFolder): List<PinnedFolder> {
        val target = normalizeKey(candidate.path)
        if (target.isEmpty() || list.any { normalizeKey(it.path) == target }) return list
        return list + candidate.copy(path = target)
    }

    fun remove(list: List<PinnedFolder>, path: String): List<PinnedFolder> {
        val target = normalizeKey(path)
        return list.filterNot { normalizeKey(it.path) == target }
    }

    fun move(list: List<PinnedFolder>, index: Int, delta: Int): List<PinnedFolder> {
        if (index !in list.indices) return list
        val dest = (index + delta).coerceIn(0, list.lastIndex)
        if (dest == index) return list
        val mutable = list.toMutableList()
        val item = mutable.removeAt(index)
        mutable.add(dest, item)
        return mutable
    }

    fun encode(list: List<PinnedFolder>): String = buildString {
        for ((idx, item) in list.withIndex()) {
            if (idx > 0) append('\n')
            append(escape(item.path))
            append('\t')
            append(escape(item.label))
            append('\t')
            append(escape(item.connectionId.orEmpty()))
            append('\t')
            append(escape(item.remotePath.orEmpty()))
        }
    }

    fun decode(raw: String?): List<PinnedFolder> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = mutableListOf<PinnedFolder>()
        val seen = mutableSetOf<String>()
        for (line in raw.split('\n')) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 2) continue
            val path = unescape(parts[0]).trim()
            val label = unescape(parts[1]).trim()
            val connId = parts.getOrNull(2)?.let(::unescape)?.takeIf { it.isNotBlank() }
            val remotePath = parts.getOrNull(3)?.let(::unescape)?.takeIf { it.isNotBlank() }
            if (path.isEmpty() || label.isEmpty()) continue
            val key = normalizeKey(path)
            if (seen.add(key)) {
                out.add(PinnedFolder(path = key, label = label, connectionId = connId, remotePath = remotePath))
            }
        }
        return out
    }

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
