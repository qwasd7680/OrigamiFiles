package com.origami.files.data

import com.origami.files.BuildConfig
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import okhttp3.OkHttpClient
import okhttp3.Request

internal data class LrcShareCatalogSnapshot(
    val fetchedAtMs: Long,
    val sessionToken: String,
    val normalizedText: String,
) {
    fun isFresh(nowMs: Long): Boolean = sessionToken.isNotBlank() && nowMs - fetchedAtMs in 0L until CATALOG_TTL_MS

    companion object {
        const val CATALOG_TTL_MS = 23L * 60L * 60L * 1000L
    }
}

internal data class LrcShareSongSummary(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
)

internal data class LrcShareLyricBundle(
    val wordLyrics: String?,
    val syncedLyrics: String?,
    val durationSec: Int?,
    val hasTranslation: Boolean,
)

internal object LrcShareProtocol {
    const val BASE_URL = "https://api.lrcshare.com"
    const val HEADER_API_KEY = "X-API-Key"
    const val HEADER_SESSION = "X-LrcShare-Session"
    const val SENTINEL_TIMESTAMP_MIN_MS = 24_000_000L

    private val WHITESPACE_RUN = Regex("""[\s\u00A0]+""")
    private val PAREN_SEGMENT = Regex("""[\[(（【]([^\]）】)]+)[\])）】]""")
    private val ENHANCED_WORD_TAG = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")
    private val LRC_LENGTH_TAG = Regex(
        """\[length:\s*(\d{1,3}):(\d{1,2})(?:[.:]\d{1,3})?\s*]""",
        RegexOption.IGNORE_CASE,
    )
    private val LRC_TIME_LINE = Regex("""^\[(\d{1,3}:\d{2}(?:[.:]\d{1,3})?)]""")
    private val ARTIST_SPLIT = Regex("""\s*(?:/|;|、|,|\s+&\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*""", RegexOption.IGNORE_CASE)

    fun normalizeCatalogText(raw: String): String = raw.lowercase(Locale.ROOT).replace(WHITESPACE_RUN, " ")

    fun extractTitleCandidates(rawTitle: String): List<String> {
        val rawTrim = rawTitle.trim()
        return buildSet {
            LyricsMatchScorer.cleanTrackTitle(rawTitle).trim().takeIf { it.isNotEmpty() }?.let(::add)
            rawTrim.takeIf { it.isNotEmpty() }?.let(::add)
            PAREN_SEGMENT.replace(rawTrim, " ")
                .replace(WHITESPACE_RUN, " ")
                .trim()
                .takeIf { it.length >= 2 }
                ?.let(::add)
            PAREN_SEGMENT.findAll(rawTrim).forEach { m ->
                m.groupValues[1].trim().takeIf { it.length >= 2 }?.let(::add)
            }
        }.toList()
    }

    fun findMatchingTitleInCatalog(catalogText: String, targetTitle: String): String? =
        if (catalogText.isBlank()) null else extractTitleCandidates(targetTitle).firstOrNull {
            val probe = normalizeCatalogText(it).trim()
            probe.isNotEmpty() && catalogText.contains(probe)
        }

    fun catalogContainsArtist(catalogText: String, targetArtist: String?): String? {
        val raw = targetArtist?.trim()?.takeIf { it.isNotBlank() } ?: return null
        normalizeCatalogText(raw).trim().takeIf { it.isNotEmpty() && catalogText.contains(it) }?.let { return raw }
        return raw.split(ARTIST_SPLIT).map { it.trim() }.firstOrNull {
            val norm = normalizeCatalogText(it).trim()
            norm.length >= 2 && catalogText.contains(norm)
        }
    }

    fun manualQueryMatchesCatalog(catalogText: String, query: String): Boolean {
        if (catalogText.isBlank()) return false
        val norm = normalizeCatalogText(query).trim().ifEmpty { return false }
        if (catalogText.contains(norm)) return true
        return norm.split(' ').any { tok ->
            tok.isNotBlank() && (tok.length >= 2 || tok.any { it.code > 0x2E80 }) && catalogText.contains(tok)
        }
    }

    private fun parseEnvelopeData(body: String): Map<*, *>? {
        if (!body.trimStart().startsWith("{")) return null
        val root = runCatching { SimpleJson.parse(body) as? Map<*, *> }.getOrNull() ?: return null
        return if ((root["code"] as? Number)?.toInt() == 200) root["data"] as? Map<*, *> else null
    }

    fun parseCatalogResponse(body: String, fetchedAtMs: Long): LrcShareCatalogSnapshot? {
        val data = parseEnvelopeData(body) ?: return null
        val token = (data["session_token"] as? String).orEmpty().trim().ifEmpty { return null }
        return LrcShareCatalogSnapshot(fetchedAtMs, token, normalizeCatalogText((data["text"] as? String).orEmpty()))
    }

    fun parseSearchResponse(body: String): List<LrcShareSongSummary> {
        val items = parseEnvelopeData(body)?.get("items") as? List<*> ?: return emptyList()
        return items.mapNotNull { raw ->
            val obj = raw as? Map<*, *> ?: return@mapNotNull null
            val id = (obj["id"] as? String).orEmpty().trim().ifEmpty { return@mapNotNull null }
            val title = (obj["title"] as? String).orEmpty().trim().ifEmpty { return@mapNotNull null }
            val artists = (obj["artists"] as? List<*>)?.mapNotNull {
                ((it as? Map<*, *>)?.get("name") as? String)?.trim()?.takeIf { n -> n.isNotEmpty() }
            }?.joinToString(" / ").orEmpty()
            val album = ((obj["album"] as? Map<*, *>)?.get("name") as? String)?.trim().orEmpty()
            LrcShareSongSummary(id, title, artists, album)
        }
    }

    fun parseLyricResponse(body: String): LrcShareLyricBundle? {
        val versions = parseEnvelopeData(body)?.get("lyric_versions") as? List<*> ?: return null
        var ttmlText: String? = null
        var ttmlLangs = 0
        var enhancedLrc: String? = null
        var primaryLrc: String? = null
        var maxLangs = 0

        for (raw in versions) {
            val v = raw as? Map<*, *> ?: continue
            val isPrimary = v["is_primary"] as? Boolean ?: false
            val langCount = (v["langs"] as? List<*>)?.size ?: 0
            if (langCount > maxLangs) maxLangs = langCount
            when ((v["format"] as? String).orEmpty().lowercase(Locale.ROOT)) {
                "ttml" -> (v["ttml_text"] as? String)
                    ?.takeIf { it.isNotBlank() && TtmlLyrics.hasTimedParagraph(it) }
                    ?.let {
                        if (ttmlText == null || isPrimary || langCount > ttmlLangs) {
                            ttmlText = it
                            ttmlLangs = langCount
                        }
                    }
                "enhanced" -> (v["lrc"] as? String)
                    ?.takeIf { it.isNotBlank() && ENHANCED_WORD_TAG.containsMatchIn(it) }
                    ?.let {
                        if (enhancedLrc == null || isPrimary) enhancedLrc = it
                    }
                "lrc", "line" -> (v["lrc"] as? String)?.takeIf { it.isNotBlank() }?.let {
                    if (isPrimary || primaryLrc == null) primaryLrc = it
                }
            }
        }
        val chosenWord = ttmlText ?: enhancedLrc
        val chosenSynced = primaryLrc ?: enhancedLrc
        if (chosenWord == null && chosenSynced == null) return null
        val hasTrans = (ttmlText != null && TtmlLyrics.hasTranslationTrack(ttmlText)) || maxLangs > 1 ||
            (chosenSynced != null && hasPairedTranslationTimestamps(chosenSynced))
        return LrcShareLyricBundle(
            wordLyrics = chosenWord,
            syncedLyrics = chosenSynced,
            durationSec = chosenSynced?.let(::extractLrcLengthSeconds),
            hasTranslation = hasTrans,
        )
    }

    fun extractLrcLengthSeconds(lrc: String): Int? {
        val m = LRC_LENGTH_TAG.find(lrc) ?: return null
        val mins = m.groupValues[1].toIntOrNull() ?: return null
        val secs = m.groupValues[2].toIntOrNull() ?: return null
        return (mins * 60 + secs).takeIf { it > 0 }
    }

    private fun hasPairedTranslationTimestamps(lrc: String): Boolean {
        var prevTs: String? = null
        var pairs = 0
        for (line in lrc.lineSequence()) {
            val ts = LRC_TIME_LINE.find(line.trim())?.groupValues?.get(1) ?: continue
            if (ts == prevTs && ++pairs >= 2) return true
            prevTs = ts
        }
        return false
    }

    fun stripOutOfBoundsAttributionLines(parsed: ParsedLyrics): ParsedLyrics =
        if (!parsed.isSynced || parsed.lines.none { (it.timeMs ?: 0L) >= SENTINEL_TIMESTAMP_MIN_MS }) parsed
        else parsed.copy(lines = parsed.lines.filter { (it.timeMs ?: 0L) < SENTINEL_TIMESTAMP_MIN_MS })
}

internal class LrcShareClient(
    private val httpClient: OkHttpClient,
    private val cacheDir: File,
    private val apiKey: String = DEFAULT_API_KEY,
    private val baseUrl: String = LrcShareProtocol.BASE_URL,
) {
    companion object {
        private const val DEFAULT_API_KEY = "ls_0ed1b354fe67dc269e455ceed1cf6551"
        private const val CATALOG_CACHE_FILE = "lrcshare_catalog.cache"
        private const val MAX_DETAIL_FETCHES = 3
        private const val BACKOFF_429_MS = 15_000L
        private const val BACKOFF_403_MS = 10L * 60L * 1000L
        private val USER_AGENT = "OrigamiFiles/${BuildConfig.VERSION_NAME} (https://github.com/qwasd7680/OrigamiFiles)"
    }

    private val catalogLock = Any()
    @Volatile private var memoryCatalog: LrcShareCatalogSnapshot? = null
    @Volatile private var cooldownUntilMs = 0L

    fun search(
        query: String,
        targetTitle: String,
        targetArtist: String?,
        targetAlbum: String?,
        targetDurationSec: Int?,
        isManualSearch: Boolean,
    ): List<OnlineLyricCandidate> {
        if (apiKey.isBlank() || System.currentTimeMillis() < cooldownUntilMs) return emptyList()
        val catalog = ensureCatalog(false) ?: return emptyList()
        val songs = if (!isManualSearch) {
            val matchedTitle = LrcShareProtocol.findMatchingTitleInCatalog(catalog.normalizedText, targetTitle)
                ?: return emptyList()
            val matchedArtist = LrcShareProtocol.catalogContainsArtist(catalog.normalizedText, targetArtist)
            val artistParam = if (!matchedArtist.isNullOrBlank()) {
                "&artist=${URLEncoder.encode(matchedArtist.trim(), "UTF-8")}"
            } else {
                ""
            }
            val titleParam = "title=${URLEncoder.encode(matchedTitle.trim(), "UTF-8")}"
            searchSongs(titleParam + artistParam).ifEmpty {
                if (matchedArtist != null) searchSongs(titleParam) else emptyList()
            }
        } else {
            if (!LrcShareProtocol.manualQueryMatchesCatalog(catalog.normalizedText, query)) return emptyList()
            searchSongs("keyword=${URLEncoder.encode(query.trim(), "UTF-8")}")
        }
        if (songs.isEmpty()) return emptyList()

        val topHits = songs.sortedByDescending {
            LyricsMatchScorer.scoreCandidate(
                targetTitle, targetArtist, targetAlbum, targetDurationSec,
                it.title, it.artist, it.album, null, true, false,
            )
        }.take(MAX_DETAIL_FETCHES)

        return buildList {
            for (song in topHits) {
                if (System.currentTimeMillis() < cooldownUntilMs) break
                val body = executeWithSession("$baseUrl/v1/lyric/${URLEncoder.encode(song.id, "UTF-8")}") ?: continue
                val bundle = LrcShareProtocol.parseLyricResponse(body) ?: continue
                val hasWord = !bundle.wordLyrics.isNullOrBlank()
                val score = LyricsMatchScorer.scoreCandidate(
                    targetTitle, targetArtist, targetAlbum, targetDurationSec,
                    song.title, song.artist, song.album, bundle.durationSec,
                    hasWord || !bundle.syncedLyrics.isNullOrBlank(), bundle.hasTranslation, hasWord,
                ) + if (hasWord) 3 else 0
                add(
                    OnlineLyricCandidate(
                        id = "lrcshare_${song.id}",
                        provider = OnlineLyricProvider.LRCSHARE,
                        title = song.title,
                        artist = song.artist,
                        album = song.album,
                        durationSec = bundle.durationSec,
                        syncedLyrics = bundle.syncedLyrics,
                        wordLyrics = bundle.wordLyrics,
                        score = score,
                    ),
                )
            }
        }
    }

    private fun searchSongs(params: String): List<LrcShareSongSummary> =
        executeWithSession("$baseUrl/v1/search?type=song&limit=6&$params")
            ?.let(LrcShareProtocol::parseSearchResponse)
            .orEmpty()

    private fun executeWithSession(url: String): String? {
        val first = rawGet(url, (ensureCatalog(false) ?: return null).sessionToken)
        val resp = if (first.first == 419) {
            rawGet(url, (ensureCatalog(true) ?: return null).sessionToken)
        } else {
            first
        }
        return handleStatus(resp)
    }

    private fun handleStatus(resp: Pair<Int, String>): String? = when (resp.first) {
        200 -> resp.second
        429 -> {
            cooldownUntilMs = System.currentTimeMillis() + BACKOFF_429_MS
            null
        }
        403 -> {
            cooldownUntilMs = System.currentTimeMillis() + BACKOFF_403_MS
            null
        }
        else -> null
    }

    private fun ensureCatalog(forceRefresh: Boolean): LrcShareCatalogSnapshot? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) memoryCatalog?.takeIf { it.isFresh(now) }?.let { return it }
        synchronized(catalogLock) {
            val syncedNow = System.currentTimeMillis()
            if (!forceRefresh) {
                memoryCatalog?.takeIf { it.isFresh(syncedNow) }?.let { return it }
                loadDiskCatalog()?.takeIf { it.isFresh(syncedNow) }?.let {
                    memoryCatalog = it
                    return it
                }
            }
            if (syncedNow < cooldownUntilMs) return null
            val body = handleStatus(rawGet("$baseUrl/v1/catalog", null)) ?: return null
            return LrcShareProtocol.parseCatalogResponse(body, syncedNow)?.also {
                memoryCatalog = it
                runCatching {
                    AtomicPersistence.writeTextAtomic(
                        catalogFile(),
                        "${it.fetchedAtMs}\n${it.sessionToken}\n${it.normalizedText}",
                    )
                }
            }
        }
    }

    private fun rawGet(url: String, sessionToken: String?): Pair<Int, String> {
        val b = Request.Builder().url(url)
            .header(LrcShareProtocol.HEADER_API_KEY, apiKey)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
        if (!sessionToken.isNullOrBlank()) b.header(LrcShareProtocol.HEADER_SESSION, sessionToken)
        return runCatching {
            httpClient.newCall(b.build()).execute().use { it.code to it.body?.string().orEmpty() }
        }.getOrDefault(-1 to "")
    }

    private fun catalogFile(): File = File(cacheDir, CATALOG_CACHE_FILE)

    private fun loadDiskCatalog(): LrcShareCatalogSnapshot? = runCatching {
        val content = catalogFile().takeIf { it.isFile }?.readText(Charsets.UTF_8) ?: return null
        val nl1 = content.indexOf('\n').takeIf { it > 0 } ?: return null
        val nl2 = content.indexOf('\n', nl1 + 1).takeIf { it > nl1 } ?: return null
        val fetched = content.substring(0, nl1).trim().toLongOrNull()?.takeIf { it > 0L } ?: return null
        val token = content.substring(nl1 + 1, nl2).trim().ifEmpty { return null }
        LrcShareCatalogSnapshot(fetched, token, content.substring(nl2 + 1))
    }.getOrNull()
}
