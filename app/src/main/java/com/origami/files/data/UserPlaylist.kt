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

object UserPlaylistCodec {
    private const val FORMAT_VERSION = "v1"

    fun encode(playlists: List<UserPlaylist>): String = buildString {
        append(FORMAT_VERSION).append('\n')
        for (pl in playlists) {
            val id = pl.id.trim().ifEmpty { continue }
            val name = pl.name.trim().ifEmpty { continue }
            append("P\t${TsvCodec.escape(id)}\t${TsvCodec.escape(name)}\t${pl.createdAtMs}\t${pl.updatedAtMs}\n")
            val seen = mutableSetOf<String>()
            for (path in pl.trackPaths) {
                val p = path.trim()
                if (p.isNotEmpty() && seen.add(p)) append("T\t${TsvCodec.escape(p)}\n")
            }
        }
    }

    fun decode(raw: String?): List<UserPlaylist> {
        if (raw.isNullOrBlank()) return emptyList()
        val lines = raw.split('\n')
        if (lines.firstOrNull()?.trim() != FORMAT_VERSION) return emptyList()
        val result = mutableListOf<UserPlaylist>()
        var id: String? = null
        var name = ""
        var created = 0L
        var updated = 0L
        var tracks = mutableListOf<String>()
        var seen = mutableSetOf<String>()
        fun flush() {
            val curId = id ?: return
            if (name.isNotBlank()) {
                result.add(
                    UserPlaylist(
                        id = curId,
                        name = name,
                        trackPaths = tracks.toList(),
                        createdAtMs = created,
                        updatedAtMs = updated,
                    ),
                )
            }
            id = null
            name = ""
            tracks = mutableListOf()
            seen = mutableSetOf()
        }
        for (i in 1 until lines.size) {
            val p = lines[i].takeIf { it.isNotBlank() }?.split('\t') ?: continue
            when (p.firstOrNull()) {
                "P" -> {
                    flush()
                    if (p.size >= 5) {
                        val pid = TsvCodec.unescape(p[1]).trim()
                        val pname = TsvCodec.unescape(p[2]).trim()
                        if (pid.isNotEmpty() && pname.isNotEmpty()) {
                            id = pid
                            name = pname
                            created = p[3].toLongOrNull() ?: 0L
                            updated = p[4].toLongOrNull() ?: created
                        }
                    }
                }
                "T" -> if (id != null && p.size >= 2) {
                    val path = TsvCodec.unescape(p[1]).trim()
                    if (path.isNotEmpty() && seen.add(path)) tracks.add(path)
                }
            }
        }
        flush()
        return result
    }

    fun newId(): String = UUID.randomUUID().toString()

    fun addTracks(
        list: List<UserPlaylist>,
        playlistId: String,
        paths: List<String>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<UserPlaylist> {
        val clean = paths.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { return list }
        return list.map { pl ->
            if (pl.id != playlistId) {
                pl
            } else {
                val merged = (pl.trackPaths + clean).distinct()
                if (merged.size == pl.trackPaths.size) pl else pl.copy(trackPaths = merged, updatedAtMs = nowMs)
            }
        }
    }

    fun removeTrack(
        list: List<UserPlaylist>,
        playlistId: String,
        path: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<UserPlaylist> = list.map { pl ->
        if (pl.id != playlistId) {
            pl
        } else {
            val filtered = pl.trackPaths.filterNot { it == path }
            if (filtered.size == pl.trackPaths.size) pl else pl.copy(trackPaths = filtered, updatedAtMs = nowMs)
        }
    }

    fun rename(
        list: List<UserPlaylist>,
        playlistId: String,
        newName: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<UserPlaylist> {
        val trimmed = newName.trim().ifEmpty { return list }
        return list.map { if (it.id == playlistId) it.copy(name = trimmed, updatedAtMs = nowMs) else it }
    }
}

class UserPlaylistStore(private val file: File) {
    private val lock = Any()

    fun load(): List<UserPlaylist> = synchronized(lock) {
        if (!file.exists()) {
            emptyList()
        } else {
            runCatching { UserPlaylistCodec.decode(file.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
        }
    }

    fun save(playlists: List<UserPlaylist>) = synchronized(lock) {
        runCatching { AtomicPersistence.writeTextAtomic(file, UserPlaylistCodec.encode(playlists)) }
    }
}
