package com.origami.files.data

object ScrapedVideoMetadataCodec {
    fun encode(meta: ScrapedVideoMetadata): String = buildString {
        append('{')
        field("targetKey", meta.targetKey, first = true)
        field("provider", meta.provider.name)
        field("providerId", meta.providerId)
        field("mediaType", meta.mediaType.name)
        field("title", meta.title)
        field("originalTitle", meta.originalTitle)
        meta.year?.let { num("year", it) }
        meta.rating?.let { num("rating", it) }
        meta.voteCount?.let { num("voteCount", it) }
        strArray("genres", meta.genres)
        field("overview", meta.overview)
        meta.posterRef?.let { field("posterRef", it) }
        meta.backdropRef?.let { field("backdropRef", it) }
        meta.runtimeMinutes?.let { num("runtimeMinutes", it) }
        strArray("cast", meta.cast)
        meta.seasonCount?.let { num("seasonCount", it) }
        num("updatedAtMs", meta.updatedAtMs)
        append(",\"isManualMatch\":").append(meta.isManualMatch).append(",\"episodes\":[")
        meta.episodes.values.forEachIndexed { i, ep ->
            if (i > 0) append(',')
            append('{')
            num("season", ep.season, first = true)
            num("episode", ep.episode)
            field("title", ep.title)
            field("overview", ep.overview)
            ep.stillRef?.let { field("stillRef", it) }
            ep.airDate?.let { field("airDate", it) }
            ep.runtimeMinutes?.let { num("runtimeMinutes", it) }
            ep.rating?.let { num("rating", it) }
            append('}')
        }
        append("]}")
    }

    fun decode(raw: String): ScrapedVideoMetadata? {
        val obj = runCatching { SimpleJson.parse(raw) as? Map<*, *> }.getOrNull() ?: return null
        val targetKey = (obj["targetKey"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val title = (obj["title"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val episodes = (obj["episodes"] as? List<*>)?.mapNotNull { entry ->
            val e = entry as? Map<*, *> ?: return@mapNotNull null
            ScrapedEpisodeInfo(
                season = (e["season"] as? Number)?.toInt() ?: return@mapNotNull null,
                episode = (e["episode"] as? Number)?.toInt() ?: return@mapNotNull null,
                title = (e["title"] as? String).orEmpty(),
                overview = (e["overview"] as? String).orEmpty(),
                stillRef = (e["stillRef"] as? String)?.takeIf { it.isNotBlank() },
                airDate = (e["airDate"] as? String)?.takeIf { it.isNotBlank() },
                runtimeMinutes = (e["runtimeMinutes"] as? Number)?.toInt()?.takeIf { it > 0 },
                rating = (e["rating"] as? Number)?.toDouble()?.takeIf { it > 0.0 },
            )
        }?.associateByTo(linkedMapOf()) { it.key }.orEmpty()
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

    private fun StringBuilder.field(name: String, value: String, first: Boolean = false) {
        if (!first) append(',')
        jsonStr(name)
        append(':')
        jsonStr(value)
    }

    private fun StringBuilder.num(name: String, value: Number, first: Boolean = false) {
        if (!first) append(',')
        jsonStr(name)
        append(':')
        append(value)
    }

    private fun StringBuilder.strArray(name: String, values: List<String>) {
        append(',')
        jsonStr(name)
        append(":[")
        values.forEachIndexed { i, item ->
            if (i > 0) append(',')
            jsonStr(item)
        }
        append(']')
    }

    private fun StringBuilder.jsonStr(s: String) {
        append('"')
        for (ch in s) when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
        }
        append('"')
    }
}
