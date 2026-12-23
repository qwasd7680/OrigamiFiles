package com.origami.files.data

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs

enum class VideoMetadataProvider(val label: String) {
    TMDB("TMDB"),
    BANGUMI("Bangumi"),
    TVMAZE("TVMaze"),
    LOCAL_NFO("NFO");

    companion object {
        fun fromName(raw: String?): VideoMetadataProvider =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TMDB
    }
}

@Immutable
data class ScrapedEpisodeInfo(
    val season: Int,
    val episode: Int,
    val title: String,
    val overview: String = "",
    val stillRef: String? = null,
    val airDate: String? = null,
    val runtimeMinutes: Int? = null,
    val rating: Double? = null,
) {
    val key: String get() = episodeMapKey(season, episode)

    companion object {
        fun episodeMapKey(season: Int, episode: Int): String = "S${season}E${episode}"
    }
}

@Immutable
data class ScrapedVideoMetadata(
    val targetKey: String,
    val provider: VideoMetadataProvider,
    val providerId: String,
    val mediaType: VideoMediaType,
    val title: String,
    val originalTitle: String = "",
    val year: Int? = null,
    val rating: Double? = null,
    val voteCount: Int? = null,
    val genres: List<String> = emptyList(),
    val overview: String = "",
    val posterRef: String? = null,
    val backdropRef: String? = null,
    val runtimeMinutes: Int? = null,
    val cast: List<String> = emptyList(),
    val seasonCount: Int? = null,
    val episodes: Map<String, ScrapedEpisodeInfo> = emptyMap(),
    val updatedAtMs: Long = 0L,
    val isManualMatch: Boolean = false,
) {
    fun episodeFor(season: Int, episode: Int): ScrapedEpisodeInfo? =
        episodes[ScrapedEpisodeInfo.episodeMapKey(season, episode)]
            ?: if (season != 1) episodes[ScrapedEpisodeInfo.episodeMapKey(1, episode)] else null
}

@Immutable
data class VideoScrapeCandidate(
    val provider: VideoMetadataProvider,
    val providerId: String,
    val mediaType: VideoMediaType,
    val title: String,
    val originalTitle: String = "",
    val year: Int? = null,
    val rating: Double? = null,
    val overview: String = "",
    val posterRef: String? = null,
    val backdropRef: String? = null,
    val score: Int = 0,
) {
    val uniqueId: String get() = "${provider.name}:${mediaType.name}:$providerId"
}

@Immutable
data class VideoScrapeConfig(
    val enabled: Boolean = true,
    val tmdbApiKey: String = "",
    val tmdbApiBaseUrl: String = "",
    val tmdbImageBaseUrl: String = "",
    val bangumiEnabled: Boolean = true,
    val tvmazeEnabled: Boolean = true,
    val localNfoEnabled: Boolean = true,
    val language: String = "auto",
) {
    companion object {
        const val DEFAULT_TMDB_API_BASE = "https://api.themoviedb.org/3"
        const val DEFAULT_TMDB_IMAGE_BASE = "https://image.tmdb.org/t/p"
    }

    val cleanTmdbKey: String get() = tmdbApiKey.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
    val hasTmdbKey: Boolean get() = cleanTmdbKey.isNotEmpty()
    val isBearerToken: Boolean get() = cleanTmdbKey.length > 45 || cleanTmdbKey.count { it == '.' } >= 2

    val effectiveApiBaseUrl: String
        get() = normalizeBaseUrl(tmdbApiBaseUrl, DEFAULT_TMDB_API_BASE)

    val effectiveImageBaseUrl: String
        get() = normalizeBaseUrl(tmdbImageBaseUrl, DEFAULT_TMDB_IMAGE_BASE)

    fun resolvedLanguageCode(): String {
        val pref = language.trim()
        if (pref.isNotEmpty() && !pref.equals("auto", ignoreCase = true)) return pref
        val loc = Locale.getDefault()
        return when (loc.language.lowercase()) {
            "zh" -> if (loc.country.uppercase() in setOf("TW", "HK", "MO")) "zh-TW" else "zh-CN"
            "ja" -> "ja-JP"
            else -> "en-US"
        }
    }

    private fun normalizeBaseUrl(raw: String, defaultUrl: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return defaultUrl
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return withScheme.trimEnd('/')
    }
}

/**
 * Pure-Kotlin video candidate relevance scorer for auto-matching and manual search ranking.
 */
object VideoMatchScorer {
    const val AUTO_MATCH_MIN_SCORE = 45

    private val SPLIT_REGEX = Regex("""[\s\-_:·,.;!?'"/\\()\[\]{}（）【】]+""")

    fun normalize(raw: String): String =
        raw.trim().lowercase().replace(SPLIT_REGEX, " ").trim()

    private fun compact(raw: String): String =
        normalize(raw).replace(" ", "")

    private fun tokenize(raw: String): Set<String> =
        normalize(raw).split(' ').filter { it.isNotBlank() }.toSet()

    fun scoreCandidate(
        targetTitle: String,
        targetYear: Int?,
        targetMediaType: VideoMediaType?,
        candidateTitle: String,
        candidateOriginalTitle: String = "",
        candidateYear: Int? = null,
        candidateMediaType: VideoMediaType,
        hasPoster: Boolean = false,
        hasOverview: Boolean = false,
        rating: Double? = null,
        preferProviderBonus: Int = 0,
    ): Int {
        val titleScore = maxOf(
            scoreTitlePair(targetTitle, candidateTitle),
            if (candidateOriginalTitle.isNotBlank()) scoreTitlePair(targetTitle, candidateOriginalTitle) else -30,
        )
        var score = titleScore

        if (targetYear != null && candidateYear != null) {
            val diff = abs(targetYear - candidateYear)
            score += when {
                diff == 0 -> 22
                diff == 1 -> 10
                diff <= 2 -> 0
                else -> -18
            }
        }
        if (targetMediaType != null) {
            score += if (targetMediaType == candidateMediaType) 12 else -8
        }
        if (hasPoster) score += 6
        if (hasOverview) score += 3
        if (rating != null && rating > 0.0) score += 2
        score += preferProviderBonus
        return score
    }

    private fun scoreTitlePair(target: String, candidate: String): Int {
        val tNorm = normalize(target)
        val cNorm = normalize(candidate)
        if (tNorm.isEmpty() || cNorm.isEmpty()) return -30
        val tComp = compact(target)
        val cComp = compact(candidate)
        return when {
            tNorm == cNorm || tComp == cComp -> 60
            cComp.contains(tComp) || tComp.contains(cComp) -> {
                val ratio = minOf(tComp.length, cComp.length).toFloat() / maxOf(tComp.length, cComp.length).coerceAtLeast(1)
                (30 + (ratio * 22f).toInt()).coerceAtMost(52)
            }
            else -> {
                val tTok = tokenize(target)
                val cTok = tokenize(candidate)
                val overlap = tTok.intersect(cTok).size
                val denom = maxOf(tTok.size, cTok.size).coerceAtLeast(1)
                if (overlap > 0) {
                    (34 * overlap) / denom
                } else {
                    // CJK character bigram overlap for Chinese/Japanese titles without spaces
                    val tChars = tComp.toSet()
                    val cChars = cComp.toSet()
                    val charOverlap = tChars.intersect(cChars).size
                    val charDenom = maxOf(tChars.size, cChars.size).coerceAtLeast(1)
                    if (tComp.length >= 2 && charOverlap * 2 >= charDenom) {
                        (26 * charOverlap) / charDenom
                    } else {
                        -25
                    }
                }
            }
        }
    }
}
