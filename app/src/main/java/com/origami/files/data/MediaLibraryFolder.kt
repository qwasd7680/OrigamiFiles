package com.origami.files.data

import androidx.compose.runtime.Immutable
import com.origami.files.ui.theme.FileCategory

enum class MediaFolderKind {
    BOTH,
    VIDEO,
    MUSIC;

    companion object {
        fun fromNameOrDefault(raw: String?): MediaFolderKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BOTH
    }
}

@Immutable
data class MediaLibraryFolder(
    val path: String,
    val label: String,
    val kind: MediaFolderKind = MediaFolderKind.BOTH,
    val connectionId: String? = null,
    val remotePath: String? = null,
    val protocol: RemoteProtocol? = null,
) {
    val isRemote: Boolean get() = !connectionId.isNullOrBlank()

    fun matchesVideo(): Boolean = kind == MediaFolderKind.BOTH || kind == MediaFolderKind.VIDEO
    fun matchesMusic(): Boolean = kind == MediaFolderKind.BOTH || kind == MediaFolderKind.MUSIC
}

/**
 * Pure-Kotlin TSV codec and helpers for user-configured local and remote media folders
 * in Origami Player mode (no org.json dependency so all logic stays unit-testable on the JVM).
 */
object MediaLibraryFolderStore {

    fun normalizeKey(path: String): String =
        if (SmbPathUtils.isRemoteUri(path)) path.trim().trimEnd('/')
        else StorageScanPruner.normalizePath(path)

    fun addOrUpdate(list: List<MediaLibraryFolder>, candidate: MediaLibraryFolder): List<MediaLibraryFolder> {
        val key = normalizeKey(candidate.path)
        if (key.isEmpty()) return list
        val normalized = candidate.copy(path = key)
        val idx = list.indexOfFirst { normalizeKey(it.path) == key }
        return if (idx >= 0) {
            list.toMutableList().apply { set(idx, normalized) }
        } else {
            list + normalized
        }
    }

    fun remove(list: List<MediaLibraryFolder>, path: String): List<MediaLibraryFolder> {
        val key = normalizeKey(path)
        return list.filterNot { normalizeKey(it.path) == key }
    }

    fun updateKind(list: List<MediaLibraryFolder>, path: String, kind: MediaFolderKind): List<MediaLibraryFolder> {
        val key = normalizeKey(path)
        return list.map { if (normalizeKey(it.path) == key) it.copy(kind = kind) else it }
    }

    fun encode(list: List<MediaLibraryFolder>): String = buildString {
        for ((idx, item) in list.withIndex()) {
            if (idx > 0) append('\n')
            append(escape(item.path))
            append('\t')
            append(escape(item.label))
            append('\t')
            append(item.kind.name)
            append('\t')
            append(escape(item.connectionId.orEmpty()))
            append('\t')
            append(escape(item.remotePath.orEmpty()))
            append('\t')
            append(item.protocol?.name.orEmpty())
        }
    }

    fun decode(raw: String?): List<MediaLibraryFolder> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = mutableListOf<MediaLibraryFolder>()
        val seen = mutableSetOf<String>()
        for (line in raw.split('\n')) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 2) continue
            val path = unescape(parts[0]).trim()
            val label = unescape(parts[1]).trim()
            val kind = MediaFolderKind.fromNameOrDefault(parts.getOrNull(2))
            val connId = parts.getOrNull(3)?.let(::unescape)?.takeIf { it.isNotBlank() }
            val remotePath = parts.getOrNull(4)?.let(::unescape)?.takeIf { it.isNotBlank() }
            val protocol = parts.getOrNull(5)?.takeIf { it.isNotBlank() }?.let { RemoteProtocol.fromNameOrDefault(it) }
            if (path.isEmpty() || label.isEmpty()) continue
            val key = normalizeKey(path)
            if (seen.add(key)) {
                out.add(
                    MediaLibraryFolder(
                        path = key,
                        label = label,
                        kind = kind,
                        connectionId = connId,
                        remotePath = remotePath,
                        protocol = protocol,
                    ),
                )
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

/**
 * Pure-Kotlin media noise filter & history-entry resolver used by Origami Player mode.
 */
object PlayerMediaRules {
    const val MIN_LOCAL_AUDIO_DURATION_MS = 15_000L
    const val MIN_LOCAL_AUDIO_BYTES = 120L * 1024L // ~120 KB fallback when duration is unknown

    private val JUNK_PATH_SEGMENTS = listOf(
        "/notifications/",
        "/ringtones/",
        "/alarms/",
        "/ui/",
        "/tencent/micromsg/",
        "/android/data/com.tencent.mm/",
        "/voice2/",
        "/whatsapp voice notes/",
        "/telegram audio/",
        "/callrecordings/",
        "/sound_recorder/",
    )

    fun isLikelyJunkLocalAudio(item: FileItem): Boolean {
        if (item.isRemoteSmb || item.isDirectory || item.category != FileCategory.AUDIO) return false
        val lowerPath = item.path.replace('\\', '/').lowercase()
        if (JUNK_PATH_SEGMENTS.any { lowerPath.contains(it) }) return true
        val dur = item.durationMs
        if (dur != null && dur in 1L until MIN_LOCAL_AUDIO_DURATION_MS) return true
        if (dur == null && item.sizeBytes in 1L until MIN_LOCAL_AUDIO_BYTES) return true
        return false
    }

    /**
     * Reconstructs a playable [FileItem] from a persisted [PlaybackHistoryEntry] for both
     * local (`local:/path`) and remote (`remote:<scheme>:<connId>:<relPath>`) entries.
     */
    fun toFileItemOrNull(
        entry: PlaybackHistoryEntry,
        remoteConfigs: Map<String, SmbConnectionConfig>,
    ): FileItem? {
        val category = if (entry.isVideo) FileCategory.VIDEO else FileCategory.AUDIO
        if (entry.mediaKey.startsWith("local:")) {
            val path = entry.mediaKey.removePrefix("local:")
            if (path.isBlank()) return null
            val name = entry.title.ifBlank { path.substringAfterLast('/') }
            return FileItem(
                path = path,
                name = name,
                isDirectory = false,
                sizeBytes = 0L,
                lastModifiedMs = entry.updatedAtMs,
                category = category,
                durationMs = entry.durationMs.takeIf { it > 0L },
            )
        }
        if (entry.mediaKey.startsWith("remote:")) {
            // Format: remote:<scheme>:<connId>:<relPath>
            val rest = entry.mediaKey.removePrefix("remote:")
            val firstColon = rest.indexOf(':')
            if (firstColon <= 0) return null
            val scheme = rest.substring(0, firstColon)
            val afterScheme = rest.substring(firstColon + 1)
            val secondColon = afterScheme.indexOf(':')
            if (secondColon <= 0) return null
            val connId = afterScheme.substring(0, secondColon)
            val relPath = SmbPathUtils.normalize(afterScheme.substring(secondColon + 1))
            val cfg = remoteConfigs[connId] ?: return null
            val protocol = when (scheme.lowercase()) {
                "ftp" -> RemoteProtocol.FTP
                "sftp" -> RemoteProtocol.SFTP
                "webdav", "webdavs" -> RemoteProtocol.WEBDAV
                else -> cfg.protocol
            }
            val name = entry.title.ifBlank { relPath.substringAfterLast('/') }
            return FileItem(
                path = SmbPathUtils.displayUri(protocol, connId, relPath),
                name = name,
                isDirectory = false,
                sizeBytes = 0L,
                lastModifiedMs = entry.updatedAtMs,
                category = category,
                durationMs = entry.durationMs.takeIf { it > 0L },
                isRemoteSmb = true,
                remoteProtocol = protocol,
                remoteSource = cfg.cacheSource,
                smbConnectionId = connId,
                smbRelativePath = relPath,
            )
        }
        return null
    }
}
