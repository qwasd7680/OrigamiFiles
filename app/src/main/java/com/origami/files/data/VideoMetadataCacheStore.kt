package com.origami.files.data

import java.io.File
import java.util.Base64

class VideoMetadataCacheStore(private val dir: File) {
    private val lock = Any()
    private val missesFile = File(dir, "_misses.tsv")
    private var missIndex: MutableMap<String, Long>? = null

    companion object {
        private const val MISS_TTL_MS = 24L * 60L * 60L * 1000L
        private const val MAX_CACHE_ENTRIES = 500
    }

    private fun fileFor(targetKey: String): File =
        File(dir, "${AtomicPersistence.sha256Hex(targetKey.toByteArray(Charsets.UTF_8)).take(32)}.json")

    fun loadAll(): Map<String, ScrapedVideoMetadata> = synchronized(lock) {
        if (!dir.isDirectory) return emptyMap()
        buildMap {
            dir.listFiles()?.forEach { file ->
                if (!file.isFile || !file.name.endsWith(".json")) return@forEach
                runCatching { ScrapedVideoMetadataCodec.decode(file.readText(Charsets.UTF_8)) }
                    .getOrNull()
                    ?.let { put(it.targetKey, it) }
            }
        }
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
                val target = fileFor(meta.targetKey)
                AtomicPersistence.writeTextAtomic(target, ScrapedVideoMetadataCodec.encode(meta))
                target.setLastModified(nowMs)
            }
            if (index.remove(meta.targetKey) != null) changed = true
        }
        if (matches.isNotEmpty()) pruneLruUnlocked()
        if (changed) saveMissesUnlocked(index, nowMs)
    }

    private fun pruneLruUnlocked() {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
        if (files.size <= MAX_CACHE_ENTRIES) return
        files.sortBy { it.lastModified() }
        for (i in 0 until (files.size - MAX_CACHE_ENTRIES)) runCatching { files[i].delete() }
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
        misses(nowMs)[targetKey]?.let { (nowMs - it) in 0L..MISS_TTL_MS } == true
    }

    fun clearMisses() = synchronized(lock) {
        missIndex = linkedMapOf()
        runCatching { missesFile.delete() }
    }

    fun clearAll() = synchronized(lock) {
        missIndex = linkedMapOf()
        runCatching { dir.listFiles()?.forEach { it.delete() } }
    }

    private fun misses(nowMs: Long): MutableMap<String, Long> = missIndex ?: runCatching {
        linkedMapOf<String, Long>().also { out ->
            if (missesFile.exists()) missesFile.forEachLine(Charsets.UTF_8) { line ->
                val tab = line.lastIndexOf('\t').takeIf { it > 0 } ?: return@forEachLine
                val raw = line.substring(0, tab)
                val key = if (raw.startsWith("v2:")) {
                    runCatching { Base64.getDecoder().decode(raw.drop(3)).decodeToString() }.getOrNull()
                        ?: return@forEachLine
                } else {
                    raw
                }
                val ts = line.substring(tab + 1).toLongOrNull() ?: return@forEachLine
                if (nowMs - ts <= MISS_TTL_MS) out[key] = ts
            }
        }
    }.getOrDefault(linkedMapOf()).also { missIndex = it }

    private fun saveMissesUnlocked(misses: MutableMap<String, Long>, nowMs: Long) {
        misses.entries.removeAll { nowMs - it.value > MISS_TTL_MS }
        val text = misses.entries.joinToString("\n") { (k, v) ->
            "v2:${Base64.getEncoder().encodeToString(k.toByteArray())}\t$v"
        }
        runCatching { AtomicPersistence.writeTextAtomic(missesFile, text) }
    }
}
