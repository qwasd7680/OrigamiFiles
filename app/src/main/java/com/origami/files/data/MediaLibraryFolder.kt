package com.origami.files.data

import androidx.compose.runtime.Immutable
import com.origami.files.ui.theme.FileCategory

enum class MediaFolderKind {
    BOTH, VIDEO, MUSIC;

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

object MediaLibraryFolderStore {
    fun normalizeKey(path: String): String =
        if (SmbPathUtils.isRemoteUri(path)) path.trimEnd('/') else StorageScanPruner.normalizePath(path)

    fun addOrUpdate(list: List<MediaLibraryFolder>, candidate: MediaLibraryFolder): List<MediaLibraryFolder> {
        val key = normalizeKey(candidate.path).ifEmpty { return list }
        val normalized = candidate.copy(path = key)
        val idx = list.indexOfFirst { normalizeKey(it.path) == key }
        return if (idx >= 0) list.toMutableList().apply { set(idx, normalized) } else list + normalized
    }

    fun remove(list: List<MediaLibraryFolder>, path: String): List<MediaLibraryFolder> =
        normalizeKey(path).let { key -> list.filterNot { normalizeKey(it.path) == key } }

    fun updateKind(list: List<MediaLibraryFolder>, path: String, kind: MediaFolderKind): List<MediaLibraryFolder> =
        normalizeKey(path).let { key -> list.map { if (normalizeKey(it.path) == key) it.copy(kind = kind) else it } }

    fun encode(list: List<MediaLibraryFolder>): String = list.joinToString("\n") {
        listOf(
            TsvCodec.escape(it.path),
            TsvCodec.escape(it.label),
            it.kind.name,
            TsvCodec.escape(it.connectionId.orEmpty()),
            TsvCodec.escape(it.remotePath.orEmpty()),
            it.protocol?.name.orEmpty(),
        ).joinToString("\t")
    }

    fun decode(raw: String?): List<MediaLibraryFolder> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = mutableSetOf<String>()
        return raw.split('\n').mapNotNull { line ->
            val p = line.takeIf { it.isNotBlank() }?.split('\t') ?: return@mapNotNull null
            if (p.size < 2) return@mapNotNull null
            val label = TsvCodec.unescape(p[1]).ifBlank { return@mapNotNull null }
            val key = normalizeKey(TsvCodec.unescape(p[0]))
                .takeIf { it.isNotEmpty() && seen.add(it) }
                ?: return@mapNotNull null
            MediaLibraryFolder(
                path = key,
                label = label,
                kind = MediaFolderKind.fromNameOrDefault(p.getOrNull(2)),
                connectionId = p.getOrNull(3)?.let(TsvCodec::unescape)?.takeIf { it.isNotBlank() },
                remotePath = p.getOrNull(4)?.let(TsvCodec::unescape)?.takeIf { it.isNotBlank() },
                protocol = p.getOrNull(5)?.takeIf { it.isNotBlank() }?.let(RemoteProtocol::fromNameOrDefault),
            )
        }
    }
}

object PlayerMediaRules {
    const val MIN_LOCAL_AUDIO_DURATION_MS = 15_000L
    const val MIN_LOCAL_AUDIO_BYTES = 120L * 1024L
    private val JUNK_PATH_SEGMENTS = listOf(
        "/notifications/", "/ringtones/", "/alarms/", "/ui/", "/tencent/micromsg/",
        "/android/data/com.tencent.mm/", "/voice2/", "/whatsapp voice notes/",
        "/telegram audio/", "/callrecordings/", "/sound_recorder/",
    )

    fun isLikelyJunkLocalAudio(item: FileItem): Boolean {
        if (item.isRemoteSmb || item.isDirectory || item.category != FileCategory.AUDIO) return false
        val lower = item.path.replace('\\', '/').lowercase()
        if (JUNK_PATH_SEGMENTS.any { it in lower }) return true
        val dur = item.durationMs
        return (dur != null && dur in 1L until MIN_LOCAL_AUDIO_DURATION_MS) ||
            (dur == null && item.sizeBytes in 1L until MIN_LOCAL_AUDIO_BYTES)
    }

    fun toFileItemOrNull(entry: PlaybackHistoryEntry, remoteConfigs: Map<String, SmbConnectionConfig>): FileItem? {
        val category = if (entry.isVideo) FileCategory.VIDEO else FileCategory.AUDIO
        if (entry.mediaKey.startsWith("local:")) {
            val path = entry.mediaKey.removePrefix("local:").ifBlank { return null }
            return FileItem(
                path = path,
                name = entry.title.ifBlank { path.substringAfterLast('/') },
                isDirectory = false,
                sizeBytes = 0L,
                lastModifiedMs = entry.updatedAtMs,
                category = category,
                durationMs = entry.durationMs.takeIf { it > 0L },
            )
        }
        if (entry.mediaKey.startsWith("remote:")) {
            val parts = entry.mediaKey.removePrefix("remote:").split(':', limit = 3)
            if (parts.size < 3 || parts[0].isEmpty() || parts[1].isEmpty()) return null
            val connId = parts[1]
            val cfg = remoteConfigs[connId] ?: return null
            val relPath = SmbPathUtils.normalize(parts[2])
            val protocol = when (parts[0].lowercase()) {
                "ftp" -> RemoteProtocol.FTP
                "sftp" -> RemoteProtocol.SFTP
                "webdav", "webdavs" -> RemoteProtocol.WEBDAV
                else -> cfg.protocol
            }
            return FileItem(
                path = SmbPathUtils.displayUri(protocol, connId, relPath),
                name = entry.title.ifBlank { relPath.substringAfterLast('/') },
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
