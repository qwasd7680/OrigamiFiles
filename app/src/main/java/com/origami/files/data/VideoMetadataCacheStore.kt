package com.origami.files.data

import java.io.File
import java.security.MessageDigest

/**
 * Persistent disk cache for scraped video metadata + short-lived negative miss registry
 * so cold launches render posters instantaneously and unmatchable clips don't hammer APIs.
 */
class VideoMetadataCacheStore(private val dir: File) {
    private val lock = Any()
    private val missesFile = File(dir, "_misses.tsv")

    private var missIndex: MutableMap<String, Long>? = null

    companion object {
        private const val MISS_TTL_MS = 24L * 60L * 60L * 1000L

        private fun hashKey(raw: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            return md.digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(32)
        }
    }

    private fun fileFor(targetKey: String): File = File(dir, "${hashKey(targetKey)}.json")

    fun loadAll(): Map<String, ScrapedVideoMetadata> = synchronized(lock) {
        if (!dir.exists() || !dir.isDirectory) return emptyMap()
        val out = linkedMapOf<String, ScrapedVideoMetadata>()
        dir.listFiles()?.forEach { file ->
            if (!file.isFile || !file.name.endsWith(".json")) return@forEach
            val decoded = runCatching { ScrapedVideoMetadataCodec.decode(file.readText(Charsets.UTF_8)) }.getOrNull()
            if (decoded != null) {
                out[decoded.targetKey] = decoded
            }
        }
        out
    }

    fun save(meta: ScrapedVideoMetadata) = saveBatch(listOf(meta), emptyList())

    fun saveBatch(
        matches: Collection<ScrapedVideoMetadata>,
        missed: Collection<String>,
        nowMs: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        if (matches.isEmpty() && missed.isEmpty()) return@synchronized
        val index = misses(nowMs)
        var changed = false
        for (key in missed) {
            index[key] = nowMs
            changed = true
        }
        for (meta in matches) {
            runCatching {
                dir.mkdirs()
                val target = fileFor(meta.targetKey)
                val tmp = File(dir, "${target.name}.tmp")
                tmp.writeText(ScrapedVideoMetadataCodec.encode(meta), Charsets.UTF_8)
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            }
            if (index.remove(meta.targetKey) != null) changed = true
        }
        if (changed) saveMissesUnlocked(index, nowMs)
    }

    fun remove(targetKey: String) = synchronized(lock) {
        runCatching { fileFor(targetKey).delete() }
        val now = System.currentTimeMillis()
        val index = misses(now)
        if (index.remove(targetKey) != null) saveMissesUnlocked(index, now)
    }

    fun recordMiss(targetKey: String, nowMs: Long = System.currentTimeMillis()) =
        saveBatch(emptyList(), listOf(targetKey), nowMs)

    fun isRecentlyMissed(targetKey: String, nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        val ts = misses(nowMs)[targetKey] ?: return false
        (nowMs - ts) in 0L..MISS_TTL_MS
    }

    fun clearMisses() = synchronized(lock) {
        missIndex = linkedMapOf()
        runCatching { missesFile.delete() }
    }

    fun clearAll() = synchronized(lock) {
        missIndex = linkedMapOf()
        runCatching {
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun misses(nowMs: Long): MutableMap<String, Long> {
        missIndex?.let { return it }
        return runCatching {
            val out = linkedMapOf<String, Long>()
            if (missesFile.exists()) missesFile.forEachLine(Charsets.UTF_8) { line ->
                val tab = line.lastIndexOf('\t')
                if (tab <= 0) return@forEachLine
                val raw = line.substring(0, tab)
                    val key = if (raw.startsWith("v2:")) {
                        runCatching { java.util.Base64.getDecoder().decode(raw.drop(3)).decodeToString() }
                            .getOrNull() ?: return@forEachLine
                    } else raw
                val ts = line.substring(tab + 1).toLongOrNull() ?: return@forEachLine
                if (nowMs - ts <= MISS_TTL_MS) out[key] = ts
            }
            out
        }.getOrDefault(linkedMapOf()).also { missIndex = it }
    }

    private fun saveMissesUnlocked(misses: MutableMap<String, Long>, nowMs: Long) {
        misses.entries.removeAll { nowMs - it.value > MISS_TTL_MS }
        runCatching {
            dir.mkdirs()
            val text = misses.entries.joinToString("\n") { (k, v) ->
                "v2:${java.util.Base64.getEncoder().encodeToString(k.toByteArray())}\t$v"
            }
            val tmp = File(dir, "_misses.tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(missesFile)) {
                missesFile.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
