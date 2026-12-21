package com.origami.files.data

import androidx.compose.runtime.Immutable
import java.io.File
import java.util.UUID

@Immutable
data class UserPlaylist(
    val id: String,
    val name: String,
    val trackPaths: List<String> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = createdAtMs,
)

/**
 * Pure-Kotlin line-based TSV codec for user-created playlists (no org.json dependency).
 * Format:
 * - Header: `v1`
 * - Playlist record: `P\t<id>\t<name>\t<createdAtMs>\t<updatedAtMs>`
 * - Track entry under current playlist: `T\t<trackPath>`
 */
object UserPlaylistCodec {
    private const val FORMAT_VERSION = "v1"

    fun encode(playlists: List<UserPlaylist>): String = buildString {
        append(FORMAT_VERSION)
        append('\n')
        for (playlist in playlists) {
            val cleanId = playlist.id.trim()
            val cleanName = playlist.name.trim()
            if (cleanId.isEmpty() || cleanName.isEmpty()) continue
            append("P\t")
            append(escape(cleanId))
            append('\t')
            append(escape(cleanName))
            append('\t')
            append(playlist.createdAtMs)
            append('\t')
            append(playlist.updatedAtMs)
            append('\n')
            val seen = mutableSetOf<String>()
            for (path in playlist.trackPaths) {
                val p = path.trim()
                if (p.isNotEmpty() && seen.add(p)) {
                    append("T\t")
                    append(escape(p))
                    append('\n')
                }
            }
        }
    }

    fun decode(raw: String?): List<UserPlaylist> {
        if (raw.isNullOrBlank()) return emptyList()
        val lines = raw.split('\n')
        val header = lines.firstOrNull()?.trim()
        if (header != FORMAT_VERSION) return emptyList()

        val result = mutableListOf<UserPlaylist>()
        var currentId: String? = null
        var currentName = ""
        var currentCreated = 0L
        var currentUpdated = 0L
        var currentTracks = mutableListOf<String>()
        var currentSeen = mutableSetOf<String>()

        fun flush() {
            val id = currentId ?: return
            if (currentName.isNotBlank()) {
                result.add(
                    UserPlaylist(
                        id = id,
                        name = currentName,
                        trackPaths = currentTracks.toList(),
                        createdAtMs = currentCreated,
                        updatedAtMs = currentUpdated,
                    ),
                )
            }
            currentId = null
            currentName = ""
            currentTracks = mutableListOf()
            currentSeen = mutableSetOf()
        }

        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isBlank()) continue
            val parts = line.split('\t')
            when (parts.firstOrNull()) {
                "P" -> {
                    flush()
                    if (parts.size >= 5) {
                        val id = unescape(parts[1]).trim()
                        val name = unescape(parts[2]).trim()
                        if (id.isNotEmpty() && name.isNotEmpty()) {
                            currentId = id
                            currentName = name
                            currentCreated = parts[3].toLongOrNull() ?: 0L
                            currentUpdated = parts[4].toLongOrNull() ?: currentCreated
                        }
                    }
                }
                "T" -> {
                    if (currentId != null && parts.size >= 2) {
                        val path = unescape(parts[1]).trim()
                        if (path.isNotEmpty() && currentSeen.add(path)) {
                            currentTracks.add(path)
                        }
                    }
                }
            }
        }
        flush()
        return result
    }

    fun newId(): String = UUID.randomUUID().toString()

    fun addTracks(list: List<UserPlaylist>, playlistId: String, paths: List<String>, nowMs: Long = System.currentTimeMillis()): List<UserPlaylist> {
        val clean = paths.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) return list
        return list.map { pl ->
            if (pl.id != playlistId) pl
            else {
                val merged = (pl.trackPaths + clean).distinct()
                if (merged.size == pl.trackPaths.size) pl else pl.copy(trackPaths = merged, updatedAtMs = nowMs)
            }
        }
    }

    fun removeTrack(list: List<UserPlaylist>, playlistId: String, path: String, nowMs: Long = System.currentTimeMillis()): List<UserPlaylist> =
        list.map { pl ->
            if (pl.id != playlistId) pl
            else {
                val updated = pl.trackPaths.filterNot { it == path }
                if (updated.size == pl.trackPaths.size) pl else pl.copy(trackPaths = updated, updatedAtMs = nowMs)
            }
        }

    fun rename(list: List<UserPlaylist>, playlistId: String, newName: String, nowMs: Long = System.currentTimeMillis()): List<UserPlaylist> {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return list
        return list.map { pl ->
            if (pl.id == playlistId) pl.copy(name = trimmed, updatedAtMs = nowMs) else pl
        }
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

class UserPlaylistStore(private val file: File) {
    private val lock = Any()

    fun load(): List<UserPlaylist> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        runCatching { UserPlaylistCodec.decode(file.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
    }

    fun save(playlists: List<UserPlaylist>) = synchronized(lock) {
        runCatching {
            file.parentFile?.mkdirs()
            val payload = UserPlaylistCodec.encode(playlists)
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
