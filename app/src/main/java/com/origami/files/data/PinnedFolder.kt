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

object PinnedFolderStore {
    fun normalizeKey(path: String): String =
        if (SmbPathUtils.isRemoteUri(path)) path.trimEnd('/') else StorageScanPruner.normalizePath(path)

    fun isPinned(list: List<PinnedFolder>, path: String): Boolean =
        normalizeKey(path).let { target -> list.any { normalizeKey(it.path) == target } }

    fun toggle(list: List<PinnedFolder>, candidate: PinnedFolder): List<PinnedFolder> =
        if (isPinned(list, candidate.path)) remove(list, candidate.path) else add(list, candidate)

    fun add(list: List<PinnedFolder>, candidate: PinnedFolder): List<PinnedFolder> {
        val target = normalizeKey(candidate.path)
        return if (target.isEmpty() || list.any { normalizeKey(it.path) == target }) {
            list
        } else {
            list + candidate.copy(path = target)
        }
    }

    fun remove(list: List<PinnedFolder>, path: String): List<PinnedFolder> =
        normalizeKey(path).let { target -> list.filterNot { normalizeKey(it.path) == target } }

    fun move(list: List<PinnedFolder>, index: Int, delta: Int): List<PinnedFolder> {
        if (index !in list.indices) return list
        val dest = (index + delta).coerceIn(0, list.lastIndex)
        if (dest == index) return list
        return list.toMutableList().apply { add(dest, removeAt(index)) }
    }

    fun encode(list: List<PinnedFolder>): String = list.joinToString("\n") {
        listOf(
            TsvCodec.escape(it.path),
            TsvCodec.escape(it.label),
            TsvCodec.escape(it.connectionId.orEmpty()),
            TsvCodec.escape(it.remotePath.orEmpty()),
        ).joinToString("\t")
    }

    fun decode(raw: String?): List<PinnedFolder> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = mutableSetOf<String>()
        return raw.split('\n').mapNotNull { line ->
            val p = line.takeIf { it.isNotBlank() }?.split('\t') ?: return@mapNotNull null
            if (p.size < 2) return@mapNotNull null
            val label = TsvCodec.unescape(p[1]).ifBlank { return@mapNotNull null }
            val key = normalizeKey(TsvCodec.unescape(p[0]))
                .takeIf { it.isNotEmpty() && seen.add(it) }
                ?: return@mapNotNull null
            PinnedFolder(
                path = key,
                label = label,
                connectionId = p.getOrNull(2)?.let(TsvCodec::unescape)?.takeIf { it.isNotBlank() },
                remotePath = p.getOrNull(3)?.let(TsvCodec::unescape)?.takeIf { it.isNotBlank() },
            )
        }
    }
}
