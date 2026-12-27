package com.origami.files.data

import androidx.annotation.StringRes
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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

class PlaybackHistoryStore(private val storageFile: File) {
    companion object {
        const val MIN_DURATION_MS = 15_000L
        const val MIN_SAVE_POSITION_MS = 3_000L
        const val COMPLETION_TAIL_MS = 5_000L
        const val COMPLETION_RATIO = 0.95
        const val MAX_ENTRIES = 500
        private const val MS_PER_DAY = 86_400_000L

        fun mediaKeyFor(item: FileItem): String = if (item.isRemoteSmb) {
            val scheme = (item.remoteProtocol ?: RemoteProtocol.SMB).uriScheme
            val conn = item.smbConnectionId?.takeIf { it.isNotBlank() } ?: item.remoteSource
            "remote:$scheme:$conn:${SmbPathUtils.normalize(item.smbRelativePath ?: item.path)}"
        } else "local:${StorageScanPruner.normalizePath(item.path)}"

        fun isCompletedPosition(positionMs: Long, durationMs: Long): Boolean =
            durationMs > 0L && (positionMs >= (durationMs - COMPLETION_TAIL_MS).coerceAtLeast(0L) ||
                positionMs.toDouble() / durationMs.toDouble() >= COMPLETION_RATIO)

        fun shouldResume(savedPositionMs: Long, durationMs: Long): Boolean =
            durationMs >= MIN_DURATION_MS &&
                savedPositionMs >= MIN_SAVE_POSITION_MS &&
                !isCompletedPosition(savedPositionMs, durationMs)

        fun isExpired(updatedAtMs: Long, retentionDays: Int, nowMs: Long): Boolean =
            retentionDays > 0 && (nowMs - updatedAtMs) > retentionDays.toLong() * MS_PER_DAY

        internal fun escapeField(raw: String): String = TsvCodec.escape(raw)
        internal fun unescapeField(encoded: String): String = TsvCodec.unescape(encoded)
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
        var dirty = pruneExpiredLocked(retentionDays, nowMs) > 0
        val entry = entries[mediaKey]
        val pos = if (entry != null && shouldResume(entry.positionMs, entry.durationMs)) {
            entry.positionMs
        } else {
            if (entry != null) {
                entries.remove(mediaKey)
                dirty = true
            }
            null
        }
        if (dirty) persistLocked()
        _entryCount.value = entries.size
        pos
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
            if (entries.size > MAX_ENTRIES) {
                entries.values
                    .sortedBy { it.updatedAtMs }
                    .take(entries.size - MAX_ENTRIES)
                    .forEach { entries.remove(it.mediaKey) }
            }
            changed = true
        }
        if (changed) persistLocked()
        _entryCount.value = entries.size
    }

    fun markCompleted(mediaKey: String) = synchronized(lock) {
        ensureLoadedLocked()
        if (entries.remove(mediaKey) != null) {
            persistLocked()
            _entryCount.value = entries.size
        }
    }

    fun pruneExpired(retentionDays: Int, nowMs: Long = System.currentTimeMillis()): Int = synchronized(lock) {
        ensureLoadedLocked()
        val removed = pruneExpiredLocked(retentionDays, nowMs)
        if (removed > 0) persistLocked()
        _entryCount.value = entries.size
        removed
    }

    fun listEntries(
        retentionDays: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): List<PlaybackHistoryEntry> = synchronized(lock) {
        ensureLoadedLocked()
        if (pruneExpiredLocked(retentionDays, nowMs) > 0) persistLocked()
        _entryCount.value = entries.size
        entries.values.sortedByDescending { it.updatedAtMs }
    }

    fun clearAll() = synchronized(lock) {
        entries.clear()
        loaded = true
        runCatching {
            storageFile.delete()
            File(storageFile.parentFile, "${storageFile.name}.tmp").delete()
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
        ioScope.launch { runCatching { markCompleted(mediaKey) } }
    }

    fun warmAndPruneAsync(retentionDays: Int) {
        ioScope.launch { runCatching { pruneExpired(retentionDays) } }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        entries.clear()
        if (storageFile.exists()) runCatching {
            storageFile.forEachLine(Charsets.UTF_8) { line ->
                val p = line.takeIf { it.isNotBlank() }?.split('\t') ?: return@forEachLine
                if (p.size < 6) return@forEachLine
                val key = TsvCodec.unescape(p[0])
                val dur = p[3].toLongOrNull()?.takeIf { it > 0L } ?: return@forEachLine
                val pos = p[2].toLongOrNull() ?: return@forEachLine
                val upd = p[4].toLongOrNull() ?: return@forEachLine
                if (key.isNotEmpty()) {
                    entries[key] = PlaybackHistoryEntry(
                        mediaKey = key,
                        title = TsvCodec.unescape(p[1]),
                        positionMs = pos.coerceIn(0L, dur),
                        durationMs = dur,
                        updatedAtMs = upd,
                        isVideo = p[5] == "1" || p[5].equals("true", true),
                    )
                }
            }
        }
        _entryCount.value = entries.size
    }

    private fun pruneExpiredLocked(retentionDays: Int, nowMs: Long): Int {
        if (retentionDays <= 0) return 0
        val before = entries.size
        entries.entries.removeAll { isExpired(it.value.updatedAtMs, retentionDays, nowMs) }
        return before - entries.size
    }

    private fun persistLocked() {
        val content = entries.values.joinToString("\n", postfix = if (entries.isEmpty()) "" else "\n") { e ->
            listOf(
                TsvCodec.escape(e.mediaKey),
                TsvCodec.escape(e.title),
                e.positionMs,
                e.durationMs,
                e.updatedAtMs,
                if (e.isVideo) '1' else '0',
            ).joinToString("\t")
        }
        runCatching { AtomicPersistence.writeTextAtomic(storageFile, content) }
    }
}
