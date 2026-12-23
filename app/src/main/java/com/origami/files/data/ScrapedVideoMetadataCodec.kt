package com.origami.files.data


/**
 * Pure-Kotlin JSON codec for persisting [ScrapedVideoMetadata] to disk (no org.json stub issues in JVM tests).
 */
object ScrapedVideoMetadataCodec {

    fun encode(meta: ScrapedVideoMetadata): String = buildString {
        append('{')
        appendField("targetKey", meta.targetKey, first = true)
        appendField("provider", meta.provider.name)
        appendField("providerId", meta.providerId)
        appendField("mediaType", meta.mediaType.name)
        appendField("title", meta.title)
        appendField("originalTitle", meta.originalTitle)
        meta.year?.let { appendNumField("year", it) }
        meta.rating?.let { appendNumField("rating", it) }
        meta.voteCount?.let { appendNumField("voteCount", it) }
        appendStringArrayField("genres", meta.genres)
        appendField("overview", meta.overview)
        meta.posterRef?.let { appendField("posterRef", it) }
        meta.backdropRef?.let { appendField("backdropRef", it) }
        meta.runtimeMinutes?.let { appendNumField("runtimeMinutes", it) }
        appendStringArrayField("cast", meta.cast)
        meta.seasonCount?.let { appendNumField("seasonCount", it) }
        appendNumField("updatedAtMs", meta.updatedAtMs)
        append(",\"isManualMatch\":")
        append(if (meta.isManualMatch) "true" else "false")
        append(",\"episodes\":[")
        meta.episodes.values.forEachIndexed { idx, ep ->
            if (idx > 0) append(',')
            append('{')
            appendNumField("season", ep.season, first = true)
            appendNumField("episode", ep.episode)
            appendField("title", ep.title)
            appendField("overview", ep.overview)
            ep.stillRef?.let { appendField("stillRef", it) }
            ep.airDate?.let { appendField("airDate", it) }
            ep.runtimeMinutes?.let { appendNumField("runtimeMinutes", it) }
            ep.rating?.let { appendNumField("rating", it) }
            append('}')
        }
        append("]}")
    }

    fun decode(raw: String): ScrapedVideoMetadata? {
        val obj = runCatching { SimpleJson.parse(raw) as? Map<*, *> }.getOrNull() ?: return null
        val targetKey = (obj["targetKey"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val title = (obj["title"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val episodes = linkedMapOf<String, ScrapedEpisodeInfo>()
        (obj["episodes"] as? List<*>)?.forEach { entry ->
            val e = entry as? Map<*, *> ?: return@forEach
            val s = (e["season"] as? Number)?.toInt() ?: return@forEach
            val ep = (e["episode"] as? Number)?.toInt() ?: return@forEach
            val info = ScrapedEpisodeInfo(
                season = s,
                episode = ep,
                title = (e["title"] as? String).orEmpty(),
                overview = (e["overview"] as? String).orEmpty(),
                stillRef = (e["stillRef"] as? String)?.takeIf { it.isNotBlank() },
                airDate = (e["airDate"] as? String)?.takeIf { it.isNotBlank() },
                runtimeMinutes = (e["runtimeMinutes"] as? Number)?.toInt()?.takeIf { it > 0 },
                rating = (e["rating"] as? Number)?.toDouble()?.takeIf { it > 0.0 },
            )
            episodes[info.key] = info
        }
        return ScrapedVideoMetadata(
            targetKey = targetKey,
            provider = VideoMetadataProvider.fromName(obj["provider"] as? String),
            providerId = (obj["providerId"] as? String).orEmpty(),
            mediaType = VideoMediaType.fromName(obj["mediaType"] as? String),
            title = title,
            originalTitle = (obj["originalTitle"] as? String).orEmpty(),
            year = (obj["year"] as? Number)?.toInt()?.takeIf { it in 1900..2099 },
            rating = (obj["rating"] as? Number)?.toDouble()?.takeIf { it > 0.0 },
            voteCount = (obj["voteCount"] as? Number)?.toInt()?.takeIf { it > 0 },
            genres = (obj["genres"] as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            overview = (obj["overview"] as? String).orEmpty(),
            posterRef = (obj["posterRef"] as? String)?.takeIf { it.isNotBlank() },
            backdropRef = (obj["backdropRef"] as? String)?.takeIf { it.isNotBlank() },
            runtimeMinutes = (obj["runtimeMinutes"] as? Number)?.toInt()?.takeIf { it > 0 },
            cast = (obj["cast"] as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            seasonCount = (obj["seasonCount"] as? Number)?.toInt()?.takeIf { it > 0 },
            episodes = episodes,
            updatedAtMs = (obj["updatedAtMs"] as? Number)?.toLong() ?: 0L,
            isManualMatch = obj["isManualMatch"] as? Boolean ?: false,
        )
    }

    private fun StringBuilder.appendField(name: String, value: String, first: Boolean = false) {
        if (!first) append(',')
        appendJsonString(name)
        append(':')
        appendJsonString(value)
    }

    private fun StringBuilder.appendNumField(name: String, value: Number, first: Boolean = false) {
        if (!first) append(',')
        appendJsonString(name)
        append(':')
        append(value.toString())
    }

    private fun StringBuilder.appendStringArrayField(name: String, values: List<String>) {
        append(',')
        appendJsonString(name)
        append(":[")
        values.forEachIndexed { i, item ->
            if (i > 0) append(',')
            appendJsonString(item)
        }
        append(']')
    }

    private fun StringBuilder.appendJsonString(s: String) {
        append('"')
        for (ch in s) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append("\\u%04x".format(ch.code))
                } else {
                    append(ch)
                }
            }
        }
        append('"')
    }
}
