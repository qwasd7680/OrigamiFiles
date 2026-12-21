package com.origami.files.data

import androidx.annotation.StringRes
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

enum class PlaybackHistoryRetention(val days: Int, @StringRes val labelRes: Int) {
    DAYS_7(7, R.string.retention_7_days),
    DAYS_30(30, R.string.retention_30_days),
    DAYS_90(90, R.string.retention_90_days),
    FOREVER(0, R.string.retention_forever);

    val label: String get() = AppStrings.get(labelRes)

    companion object {
        fun fromDays(days: Int): PlaybackHistoryRetention = when {
            days <= 0 -> FOREVER
            days == 7 -> DAYS_7
            days == 90 -> DAYS_90
            else -> DAYS_30
        }
    }
}

data class PlaybackHistoryEntry(
    val mediaKey: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long,
    val isVideo: Boolean,
)

/**
 * Pure-Kotlin local playback history persistence (TSV with atomic temp-file writes).
 * Avoids `org.json.JSONObject` so all logic stays unit-testable on the JVM with
 * `unitTests.isReturnDefaultValues = true`.
 */
class PlaybackHistoryStore(private val storageFile: File) {

    companion object {
        const val MIN_DURATION_MS = 15_000L
        const val MIN_SAVE_POSITION_MS = 3_000L
        const val COMPLETION_TAIL_MS = 5_000L
        const val COMPLETION_RATIO = 0.95
        const val MAX_ENTRIES = 500
        private const val MS_PER_DAY = 86_400_000L

        fun mediaKeyFor(item: FileItem): String {
            return if (item.isRemoteSmb) {
                val scheme = (item.remoteProtocol ?: RemoteProtocol.SMB).uriScheme
                val conn = item.smbConnectionId?.takeIf { it.isNotBlank() } ?: item.remoteSource
                val rel = SmbPathUtils.normalize(item.smbRelativePath ?: item.path)
                "remote:$scheme:$conn:$rel"
            } else {
                "local:${StorageScanPruner.normalizePath(item.path)}"
            }
        }

        fun isCompletedPosition(positionMs: Long, durationMs: Long): Boolean {
            if (durationMs <= 0L) return false
            val tailThreshold = (durationMs - COMPLETION_TAIL_MS).coerceAtLeast(0L)
            return positionMs >= tailThreshold ||
                (positionMs.toDouble() / durationMs.toDouble()) >= COMPLETION_RATIO
        }

        fun shouldResume(savedPositionMs: Long, durationMs: Long): Boolean {
            return durationMs >= MIN_DURATION_MS &&
                savedPositionMs >= MIN_SAVE_POSITION_MS &&
                !isCompletedPosition(savedPositionMs, durationMs)
        }

        fun isExpired(updatedAtMs: Long, retentionDays: Int, nowMs: Long): Boolean {
            if (retentionDays <= 0) return false
            return (nowMs - updatedAtMs) > retentionDays.toLong() * MS_PER_DAY
        }

        internal fun escapeField(raw: String): String = buildString(raw.length) {
            for (ch in raw) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '\t' -> append("\\t")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> append(ch)
                }
            }
        }

        internal fun unescapeField(encoded: String): String = buildString(encoded.length) {
            var i = 0
            while (i < encoded.length) {
                val ch = encoded[i]
                if (ch == '\\' && i + 1 < encoded.length) {
                    when (encoded[i + 1]) {
                        '\\' -> append('\\')
                        't' -> append('\t')
                        'n' -> append('\n')
                        'r' -> append('\r')
                        else -> {
                            append('\\')
                            append(encoded[i + 1])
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

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val entries = LinkedHashMap<String, PlaybackHistoryEntry>()
    private var loaded = false

    private val _entryCount = MutableStateFlow(0)
    val entryCount: StateFlow<Int> = _entryCount.asStateFlow()

    fun loadResumePosition(
        mediaKey: String,
        retentionDays: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): Long? = synchronized(lock) {
        ensureLoadedLocked()
        if (pruneExpiredLocked(retentionDays, nowMs) > 0) {
            persistLocked()
            _entryCount.value = entries.size
        }
        val entry = entries[mediaKey] ?: return@synchronized null
        if (!shouldResume(entry.positionMs, entry.durationMs)) {
            entries.remove(mediaKey)
            persistLocked()
            _entryCount.value = entries.size
            return@synchronized null
        }
        entry.positionMs
    }

    fun recordProgress(
        mediaKey: String,
        title: String,
        positionMs: Long,
        durationMs: Long,
        isVideo: Boolean,
        retentionDays: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        ensureLoadedLocked()
        if (durationMs < MIN_DURATION_MS) return@synchronized
        var changed = pruneExpiredLocked(retentionDays, nowMs) > 0
        if (isCompletedPosition(positionMs, durationMs) || positionMs < MIN_SAVE_POSITION_MS) {
            if (entries.remove(mediaKey) != null) changed = true
        } else {
            entries[mediaKey] = PlaybackHistoryEntry(
                mediaKey = mediaKey,
                title = title,
                positionMs = positionMs.coerceIn(0L, durationMs),
                durationMs = durationMs,
                updatedAtMs = nowMs,
                isVideo = isVideo,
            )
            evictOverflowLocked()
            changed = true
        }
        if (changed) {
            persistLocked()
        }
        _entryCount.value = entries.size
    }

    fun markCompleted(mediaKey: String) = synchronized(lock) {
        ensureLoadedLocked()
        if (entries.remove(mediaKey) != null) {
            persistLocked()
            _entryCount.value = entries.size
        }
    }

    fun pruneExpired(
        retentionDays: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): Int = synchronized(lock) {
        ensureLoadedLocked()
        val removed = pruneExpiredLocked(retentionDays, nowMs)
        if (removed > 0) {
            persistLocked()
        }
        _entryCount.value = entries.size
        removed
    }

    fun listEntries(
        retentionDays: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): List<PlaybackHistoryEntry> = synchronized(lock) {
        ensureLoadedLocked()
        if (pruneExpiredLocked(retentionDays, nowMs) > 0) {
            persistLocked()
        }
        _entryCount.value = entries.size
        entries.values.sortedByDescending { it.updatedAtMs }
    }

    fun clearAll() = synchronized(lock) {
        entries.clear()
        loaded = true
        runCatching {
            if (storageFile.exists()) storageFile.delete()
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            if (tmp.exists()) tmp.delete()
        }
        _entryCount.value = 0
    }

    fun recordProgressAsync(
        mediaKey: String,
        title: String,
        positionMs: Long,
        durationMs: Long,
        isVideo: Boolean,
        retentionDays: Int,
    ) {
        val now = System.currentTimeMillis()
        ioScope.launch {
            runCatching {
                recordProgress(mediaKey, title, positionMs, durationMs, isVideo, retentionDays, now)
            }
        }
    }

    fun markCompletedAsync(mediaKey: String) {
        ioScope.launch {
            runCatching { markCompleted(mediaKey) }
        }
    }

    fun warmAndPruneAsync(retentionDays: Int) {
        ioScope.launch {
            runCatching { pruneExpired(retentionDays) }
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        entries.clear()
        if (!storageFile.exists()) {
            _entryCount.value = 0
            return
        }
        runCatching {
            storageFile.forEachLine(Charsets.UTF_8) { line ->
                if (line.isBlank()) return@forEachLine
                val parts = line.split('\t')
                if (parts.size < 6) return@forEachLine
                val key = unescapeField(parts[0])
                val title = unescapeField(parts[1])
                val posMs = parts[2].toLongOrNull() ?: return@forEachLine
                val durMs = parts[3].toLongOrNull() ?: return@forEachLine
                val updatedAt = parts[4].toLongOrNull() ?: return@forEachLine
                val isVideo = parts[5] == "1" || parts[5].equals("true", ignoreCase = true)
                if (key.isNotEmpty() && durMs > 0L) {
                    entries[key] = PlaybackHistoryEntry(
                        mediaKey = key,
                        title = title,
                        positionMs = posMs.coerceIn(0L, durMs),
                        durationMs = durMs,
                        updatedAtMs = updatedAt,
                        isVideo = isVideo,
                    )
                }
            }
        }
        _entryCount.value = entries.size
    }

    private fun pruneExpiredLocked(retentionDays: Int, nowMs: Long): Int {
        if (retentionDays <= 0) return 0
        val iter = entries.entries.iterator()
        var removed = 0
        while (iter.hasNext()) {
            val e = iter.next().value
            if (isExpired(e.updatedAtMs, retentionDays, nowMs)) {
                iter.remove()
                removed++
            }
        }
        return removed
    }

    private fun evictOverflowLocked() {
        if (entries.size <= MAX_ENTRIES) return
        val toRemove = entries.values
            .sortedBy { it.updatedAtMs }
            .take(entries.size - MAX_ENTRIES)
        for (e in toRemove) {
            entries.remove(e.mediaKey)
        }
    }

    private fun persistLocked() {
        runCatching {
            storageFile.parentFile?.mkdirs()
            val content = buildString {
                for (entry in entries.values) {
                    append(escapeField(entry.mediaKey))
                    append('\t')
                    append(escapeField(entry.title))
                    append('\t')
                    append(entry.positionMs)
                    append('\t')
                    append(entry.durationMs)
                    append('\t')
                    append(entry.updatedAtMs)
                    append('\t')
                    append(if (entry.isVideo) '1' else '0')
                    append('\n')
                }
            }
            val tmpFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmpFile.writeText(content, Charsets.UTF_8)
            if (!tmpFile.renameTo(storageFile)) {
                storageFile.writeText(content, Charsets.UTF_8)
                tmpFile.delete()
            }
        }
    }
}
