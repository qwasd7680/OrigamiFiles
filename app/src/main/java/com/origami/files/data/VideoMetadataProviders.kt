package com.origami.files.data

import com.origami.files.BuildConfig
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject

internal data class VideoSearchResult(val candidates: List<VideoScrapeCandidate>, val complete: Boolean)

internal class VideoMetadataProviders(private val httpClient: OkHttpClient = defaultHttpClient()) {
    companion object {
        private val USER_AGENT = "OrigamiFiles/${BuildConfig.VERSION_NAME} (https://github.com/qwasd7680/OrigamiFiles)"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MAX_SEASONS_PER_FETCH = 5

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).followRedirects(true).build()
    }

    suspend fun testTmdbConnection(config: VideoScrapeConfig): Result<Unit> = withContext(Dispatchers.IO) {
        if (!config.hasTmdbKey) return@withContext Result.failure(IllegalArgumentException("TMDB API Key is empty"))
        runCatching {
            val request = buildTmdbRequest(config, buildTmdbUrl(config, "/configuration", emptyMap()))
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException(
                    when (resp.code) {
                        401 -> "HTTP 401: Invalid TMDB API Key or Read Access Token"
                        404 -> "HTTP 404: Check TMDB API base URL"
                        else -> "HTTP ${resp.code}"
                    },
                )
            }
        }
    }

    suspend fun searchCandidates(
        query: String,
        year: Int? = null,
        mediaTypeFilter: VideoMediaType? = null,
        isAnimeHint: Boolean = false,
        config: VideoScrapeConfig,
    ): List<VideoScrapeCandidate> = withContext(Dispatchers.IO) {
        search(query, year, mediaTypeFilter, mediaTypeFilter, isAnimeHint, config).candidates
    }

    suspend fun search(
        query: String,
        year: Int?,
        mediaTypeFilter: VideoMediaType?,
        preferredType: VideoMediaType?,
        isAnimeHint: Boolean,
        config: VideoScrapeConfig,
    ): VideoSearchResult = coroutineScope {
        val clean = query.trim().ifEmpty { return@coroutineScope VideoSearchResult(emptyList(), true) }
        val tasks = buildList<suspend () -> List<VideoScrapeCandidate>> {
            if (config.hasTmdbKey) add { searchTmdb(clean, year, mediaTypeFilter, preferredType, config) }
            if (config.bangumiEnabled) add { searchBangumi(clean, year, preferredType, isAnimeHint) }
            if (config.tvmazeEnabled && mediaTypeFilter != VideoMediaType.MOVIE) {
                add { searchTvMaze(clean, year, preferredType) }
            }
        }
        val results = tasks.map { task ->
            async { try { task() } catch (c: CancellationException) { throw c } catch (_: Exception) { null } }
        }.awaitAll()
        val ranked = results.filterNotNull().flatten()
            .filter { mediaTypeFilter == null || it.mediaType == mediaTypeFilter }
            .distinctBy { it.uniqueId }.sortedByDescending { it.score }.take(24)
        VideoSearchResult(ranked, complete = results.none { it == null })
    }

    suspend fun fetchFullDetails(
        targetKey: String,
        candidate: VideoScrapeCandidate,
        neededSeasons: List<Int>,
        config: VideoScrapeConfig,
        isManualMatch: Boolean,
    ): ScrapedVideoMetadata? = withContext(Dispatchers.IO) {
        when (candidate.provider) {
            VideoMetadataProvider.TMDB -> fetchTmdbDetails(targetKey, candidate, neededSeasons, config, isManualMatch)
            VideoMetadataProvider.BANGUMI -> fetchBangumiDetails(targetKey, candidate, isManualMatch)
            VideoMetadataProvider.TVMAZE -> fetchTvMazeDetails(targetKey, candidate, isManualMatch)
            VideoMetadataProvider.LOCAL_NFO -> fallbackFromCandidate(targetKey, candidate, isManualMatch)
        }
    }

    private suspend fun searchTmdb(
        query: String,
        year: Int?,
        filter: VideoMediaType?,
        preferred: VideoMediaType?,
        config: VideoScrapeConfig,
    ): List<VideoScrapeCandidate> {
        val path = when (filter) {
            VideoMediaType.MOVIE -> "/search/movie"
            VideoMediaType.TV -> "/search/tv"
            null -> "/search/multi"
        }
        val params = linkedMapOf(
            "query" to query,
            "language" to config.resolvedLanguageCode(),
            "include_adult" to "false",
        )
        if (year != null && filter != null) {
            params[if (filter == VideoMediaType.MOVIE) "year" else "first_air_date_year"] = year.toString()
        }
        suspend fun run() = VideoScrapeJsonParsers.parseTmdbSearch(
            json = requestBody(buildTmdbRequest(config, buildTmdbUrl(config, path, params))),
            forcedMediaType = filter,
            imageBaseUrl = config.effectiveImageBaseUrl,
            targetTitle = query,
            targetYear = year,
            targetMediaType = preferred,
        )
        return run().ifEmpty {
            if (year != null && filter != null) {
                params.remove("year")
                params.remove("first_air_date_year")
                run()
            } else {
                emptyList()
            }
        }
    }

    private suspend fun fetchTmdbDetails(
        targetKey: String,
        candidate: VideoScrapeCandidate,
        neededSeasons: List<Int>,
        config: VideoScrapeConfig,
        isManualMatch: Boolean,
    ): ScrapedVideoMetadata? {
        if (!config.hasTmdbKey) return null
        val lang = config.resolvedLanguageCode()
        val path = "/${if (candidate.mediaType == VideoMediaType.TV) "tv" else "movie"}/${candidate.providerId}"
        val detailUrl = buildTmdbUrl(config, path, mapOf("language" to lang, "append_to_response" to "credits"))
        val base = executeGet(buildTmdbRequest(config, detailUrl))
            ?.let {
                VideoScrapeJsonParsers.parseTmdbDetail(
                    json = it,
                    targetKey = targetKey,
                    mediaType = candidate.mediaType,
                    imageBaseUrl = config.effectiveImageBaseUrl,
                    isManualMatch = isManualMatch,
                )
            }
            ?: fallbackFromCandidate(targetKey, candidate, isManualMatch)
        if (candidate.mediaType != VideoMediaType.TV) return base
        val episodes = coroutineScope {
            neededSeasons.distinct().take(MAX_SEASONS_PER_FETCH).ifEmpty { listOf(1) }.map { s ->
                async {
                    val seasonUrl = buildTmdbUrl(
                        config,
                        "/tv/${candidate.providerId}/season/$s",
                        mapOf("language" to lang),
                    )
                    executeGet(buildTmdbRequest(config, seasonUrl))
                        ?.let { VideoScrapeJsonParsers.parseTmdbSeasonEpisodes(it, config.effectiveImageBaseUrl) }
                        .orEmpty()
                }
            }.awaitAll().flatten().associateBy { it.key }
        }
        return base.copy(episodes = episodes)
    }

    private fun buildTmdbUrl(config: VideoScrapeConfig, endpointPath: String, params: Map<String, String>): String {
        val base = config.effectiveApiBaseUrl.trimEnd('/')
        val path = if (endpointPath.startsWith('/')) endpointPath else "/$endpointPath"
        val all = LinkedHashMap(params).apply {
            if (!config.isBearerToken && config.hasTmdbKey) put("api_key", config.cleanTmdbKey)
        }
        return if (all.isEmpty()) {
            "$base$path"
        } else {
            "$base$path?" + all.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
        }
    }

    private fun buildTmdbRequest(config: VideoScrapeConfig, url: String): Request =
        reqBuilder(url).apply {
            if (config.isBearerToken && config.hasTmdbKey) header("Authorization", "Bearer ${config.cleanTmdbKey}")
        }.build()

    private suspend fun searchBangumi(
        query: String,
        year: Int?,
        preferred: VideoMediaType?,
        isAnimeHint: Boolean,
    ): List<VideoScrapeCandidate> {
        val payload = """{"keyword":${JSONObject.quote(query)},"filter":{"type":[2,6]}}"""
        val v0Req = reqBuilder("https://api.bgm.tv/v0/search/subjects?limit=10")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val v0Body = executeGet(v0Req)
        val v0Hits = v0Body?.let {
            VideoScrapeJsonParsers.parseBangumiSearchV0(it, query, year, preferred, isAnimeHint)
        }.orEmpty()
        if (v0Hits.isNotEmpty()) return v0Hits
        val legacyUrl = "https://api.bgm.tv/search/subject/${enc(query).replace("+", "%20")}" +
            "?type=2&responseGroup=large&max_results=10"
        val legacy = VideoScrapeJsonParsers.parseBangumiSearchLegacy(
            json = requestBody(reqBuilder(legacyUrl).build(), emptyOnNotFound = true),
            targetTitle = query,
            targetYear = year,
            targetMediaType = preferred,
            isAnimeHint = isAnimeHint,
        )
        if (v0Body == null && legacy.isEmpty()) throw IOException("Bangumi search unavailable")
        return legacy
    }

    private suspend fun fetchBangumiDetails(
        targetKey: String,
        candidate: VideoScrapeCandidate,
        isManualMatch: Boolean,
    ): ScrapedVideoMetadata = coroutineScope {
        val detail = async {
            executeGet(reqBuilder("https://api.bgm.tv/v0/subjects/${candidate.providerId}").build())?.let {
                VideoScrapeJsonParsers.parseBangumiSubjectDetail(it, targetKey, candidate.mediaType, isManualMatch)
            }
        }
        val eps = async {
            val url = "https://api.bgm.tv/v0/episodes?subject_id=${candidate.providerId}&limit=100&offset=0"
            executeGet(reqBuilder(url).build())?.let(VideoScrapeJsonParsers::parseBangumiEpisodes).orEmpty()
        }
        (detail.await() ?: fallbackFromCandidate(targetKey, candidate, isManualMatch))
            .copy(episodes = eps.await().associateBy { it.key })
    }

    private suspend fun searchTvMaze(
        query: String,
        year: Int?,
        preferred: VideoMediaType?,
    ): List<VideoScrapeCandidate> {
        val body = requestBody(reqBuilder("https://api.tvmaze.com/search/shows?q=${enc(query)}").build())
        return VideoScrapeJsonParsers.parseTvMazeSearch(body, query, year, preferred)
    }

    private suspend fun fetchTvMazeDetails(
        targetKey: String,
        candidate: VideoScrapeCandidate,
        isManualMatch: Boolean,
    ): ScrapedVideoMetadata = coroutineScope {
        val show = async {
            executeGet(reqBuilder("https://api.tvmaze.com/shows/${candidate.providerId}").build())?.let {
                VideoScrapeJsonParsers.parseTvMazeShowDetail(it, targetKey, isManualMatch)
            }
        }
        val eps = async {
            executeGet(reqBuilder("https://api.tvmaze.com/shows/${candidate.providerId}/episodes").build())
                ?.let(VideoScrapeJsonParsers::parseTvMazeEpisodes)
                .orEmpty()
        }
        val base = show.await() ?: fallbackFromCandidate(targetKey, candidate, isManualMatch)
        val epMap = eps.await().associateBy { it.key }
        val seasons = epMap.values.map { it.season }.filter { it > 0 }.distinct().size.takeIf { it > 0 }
        base.copy(seasonCount = seasons ?: base.seasonCount, episodes = epMap)
    }

    private fun fallbackFromCandidate(targetKey: String, c: VideoScrapeCandidate, isManualMatch: Boolean) =
        ScrapedVideoMetadata(
            targetKey = targetKey,
            provider = c.provider,
            providerId = c.providerId,
            mediaType = c.mediaType,
            title = c.title,
            originalTitle = c.originalTitle,
            year = c.year,
            rating = c.rating,
            overview = c.overview,
            posterRef = c.posterRef,
            backdropRef = c.backdropRef,
            updatedAtMs = System.currentTimeMillis(),
            isManualMatch = isManualMatch,
        )

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun reqBuilder(url: String) = Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .header("User-Agent", USER_AGENT)
    private suspend fun executeGet(request: Request): String? = try { requestBody(request) } catch (_: IOException) { null }

    private suspend fun requestBody(
        request: Request,
        emptyOnNotFound: Boolean = false,
    ): String = suspendCancellableCoroutine { cont ->
        val call = httpClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWith(Result.failure(e))
            override fun onResponse(call: Call, response: Response) {
                cont.resumeWith(runCatching {
                    response.use {
                        if (emptyOnNotFound && it.code == 404) return@runCatching """{"results":0,"list":[]}"""
                        if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                        it.body?.string()?.takeIf(String::isNotBlank) ?: throw IOException("Empty response")
                    }
                })
            }
        })
    }
}
