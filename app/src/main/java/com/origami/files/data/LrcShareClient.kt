package com.origami.files.data

import com.origami.files.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.Locale

internal data class LrcShareCatalogSnapshot(
    val fetchedAtMs: Long,
    val sessionToken: String,
    val normalizedText: String,
) {
    fun isFresh(nowMs: Long): Boolean =
        sessionToken.isNotBlank() && nowMs - fetchedAtMs in 0L until CATALOG_TTL_MS

    companion object {
        const val CATALOG_TTL_MS = 23L * 60L * 60L * 1000L // Refresh slightly before 24h session expiry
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

/**
 * Pure-Kotlin parsing & Catalog-First negative pre-filter helpers for the LrcShare V3 API
 * (`https://api.lrcshare.com`, `X2ISPANDA/lrcshare-v3`).
 */
internal object LrcShareProtocol {
    const val BASE_URL = "https://api.lrcshare.com"
    const val HEADER_API_KEY = "X-API-Key"
    const val HEADER_SESSION = "X-LrcShare-Session"

    // LrcShare appends out-of-bounds sentinel attribution timestamps (`[419:19.999]` / `06:59:19.999`
    // = 25,159,999 ms) meant for taggers, not player display.
    const val SENTINEL_TIMESTAMP_MIN_MS = 24_000_000L

    private val WHITESPACE_RUN = Regex("""[\s\u00A0]+""")
    private val PAREN_SEGMENT = Regex("""[\[(（【]([^\]）】)]+)[\])）】]""")
    private val ENHANCED_WORD_TAG = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")
    private val LRC_LENGTH_TAG = Regex("""\[length:\s*(\d{1,3}):(\d{1,2})(?:[.:]\d{1,3})?\s*]""", RegexOption.IGNORE_CASE)
    private val LRC_TIME_LINE = Regex("""^\[(\d{1,3}:\d{2}(?:[.:]\d{1,3})?)]""")
    private val ARTIST_SPLIT = Regex("""\s*(?:/|;|、|,|\s+&\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*""", RegexOption.IGNORE_CASE)

    fun normalizeCatalogText(raw: String): String =
        raw.lowercase(Locale.ROOT).replace(WHITESPACE_RUN, " ")

    fun extractTitleCandidates(rawTitle: String): List<String> {
        val cleaned = LyricsMatchScorer.cleanTrackTitle(rawTitle).trim()
        val rawTrim = rawTitle.trim()
        val out = linkedSetOf<String>()
        if (cleaned.isNotEmpty()) out.add(cleaned)
        if (rawTrim.isNotEmpty()) out.add(rawTrim)

        val baseWithoutParens = PAREN_SEGMENT.replace(rawTrim, " ")
            .replace(WHITESPACE_RUN, " ")
            .trim()
        if (baseWithoutParens.length >= 2) out.add(baseWithoutParens)

        for (m in PAREN_SEGMENT.findAll(rawTrim)) {
            val inner = m.groupValues[1].trim()
            if (inner.length >= 2) out.add(inner)
        }
        return out.toList()
    }

    /**
     * Local negative pre-filter for automatic track matching against the 24h `/v1/catalog` snapshot.
     * Returns the first title variant present in the catalog, or `null` if the song cannot exist
     * in LrcShare (saving a wasted `/v1/search` request).
     */
    fun findMatchingTitleInCatalog(catalogText: String, targetTitle: String): String? {
        if (catalogText.isBlank()) return null
        for (candidate in extractTitleCandidates(targetTitle)) {
            val probe = normalizeCatalogText(candidate).trim()
            if (probe.isEmpty()) continue
            if (catalogText.contains(probe)) return candidate
        }
        return null
    }

    fun catalogContainsArtist(catalogText: String, targetArtist: String?): String? {
        val raw = targetArtist?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val normFull = normalizeCatalogText(raw).trim()
        if (normFull.isNotEmpty() && catalogText.contains(normFull)) return raw
        for (part in raw.split(ARTIST_SPLIT)) {
            val clean = part.trim()
            val norm = normalizeCatalogText(clean).trim()
            if (norm.length >= 2 && catalogText.contains(norm)) return clean
        }
        return null
    }

    /**
     * Local negative pre-filter for manual user keyword search.
     * Matches if the full query OR any meaningful whitespace token exists in `/v1/catalog`.
     */
    fun manualQueryMatchesCatalog(catalogText: String, query: String): Boolean {
        if (catalogText.isBlank()) return false
        val norm = normalizeCatalogText(query).trim()
        if (norm.isEmpty()) return false
        if (catalogText.contains(norm)) return true
        val tokens = norm.split(' ').filter { it.isNotBlank() }
        return tokens.any { tok ->
            val meaningful = tok.length >= 2 || tok.any { ch -> ch.code > 0x2E80 }
            meaningful && catalogText.contains(tok)
        }
    }

    private fun parseJsonEnvelopeData(body: String): Map<*, *>? {
        if (!body.trimStart().startsWith("{")) return null
        val root = runCatching { SimpleJson.parse(body) as? Map<*, *> }.getOrNull() ?: return null
        val code = (root["code"] as? Number)?.toInt() ?: -1
        if (code != 200) return null
        return root["data"] as? Map<*, *>
    }

    fun parseCatalogResponse(body: String, fetchedAtMs: Long): LrcShareCatalogSnapshot? {
        val data = parseJsonEnvelopeData(body) ?: return null
        val token = (data["session_token"] as? String).orEmpty().trim()
        val rawText = (data["text"] as? String).orEmpty()
        if (token.isEmpty()) return null
        return LrcShareCatalogSnapshot(
            fetchedAtMs = fetchedAtMs,
            sessionToken = token,
            normalizedText = normalizeCatalogText(rawText),
        )
    }

    fun parseSearchResponse(body: String): List<LrcShareSongSummary> {
        val data = parseJsonEnvelopeData(body) ?: return emptyList()
        val items = data["items"] as? List<*> ?: return emptyList()
        val out = mutableListOf<LrcShareSongSummary>()
        for (raw in items) {
            val obj = raw as? Map<*, *> ?: continue
            val id = (obj["id"] as? String).orEmpty().trim()
            val title = (obj["title"] as? String).orEmpty().trim()
            if (id.isEmpty() || title.isEmpty()) continue
            val artistsList = obj["artists"] as? List<*>
            val artists = buildList {
                artistsList?.forEach { rawArtist ->
                    val name = ((rawArtist as? Map<*, *>)?.get("name") as? String)?.trim()
                    if (!name.isNullOrEmpty()) add(name)
                }
            }.joinToString(" / ")
            val album = ((obj["album"] as? Map<*, *>)?.get("name") as? String)?.trim().orEmpty()
            out.add(LrcShareSongSummary(id = id, title = title, artist = artists, album = album))
        }
        return out
    }

    fun parseLyricResponse(body: String): LrcShareLyricBundle? {
        val data = parseJsonEnvelopeData(body) ?: return null
        val versions = data["lyric_versions"] as? List<*> ?: return null

        var ttmlText: String? = null
        var ttmlLangCount = 0
        var enhancedLrc: String? = null
        var primaryLrc: String? = null
        var fallbackLrc: String? = null
        var maxLangCount = 0

        for (raw in versions) {
            val v = raw as? Map<*, *> ?: continue
            val fmt = (v["format"] as? String).orEmpty().lowercase(Locale.ROOT)
            val isPrimary = v["is_primary"] as? Boolean ?: false
            val langCount = (v["langs"] as? List<*>)?.size ?: 0
            if (langCount > maxLangCount) maxLangCount = langCount

            when (fmt) {
                "ttml" -> {
                    val rawTtml = (v["ttml_text"] as? String)?.takeIf { it.isNotBlank() }
                    if (rawTtml != null && TtmlLyrics.hasTimedParagraph(rawTtml)) {
                        if (ttmlText == null || isPrimary || langCount > ttmlLangCount) {
                            ttmlText = rawTtml
                            ttmlLangCount = langCount
                        }
                    }
                }
                "enhanced" -> {
                    val rawLrc = (v["lrc"] as? String)?.takeIf { it.isNotBlank() && ENHANCED_WORD_TAG.containsMatchIn(it) }
                    if (rawLrc != null && (enhancedLrc == null || isPrimary)) {
                        enhancedLrc = rawLrc
                    }
                }
                "lrc", "line" -> {
                    val rawLrc = (v["lrc"] as? String)?.takeIf { it.isNotBlank() }
                    if (rawLrc != null) {
                        if (isPrimary || primaryLrc == null) primaryLrc = rawLrc
                        if (fallbackLrc == null) fallbackLrc = rawLrc
                    }
                }
            }
        }

        val chosenWord = ttmlText ?: enhancedLrc
        val chosenSynced = primaryLrc ?: fallbackLrc ?: enhancedLrc
        if (chosenWord == null && chosenSynced == null) return null

        val durationSec = chosenSynced?.let(::extractLrcLengthSeconds)
        val hasTrans = (ttmlText != null && TtmlLyrics.hasTranslationTrack(ttmlText)) ||
            maxLangCount > 1 ||
            (chosenSynced != null && hasPairedTranslationTimestamps(chosenSynced))

        return LrcShareLyricBundle(
            wordLyrics = chosenWord,
            syncedLyrics = chosenSynced,
            durationSec = durationSec,
            hasTranslation = hasTrans,
        )
    }

    fun extractLrcLengthSeconds(lrc: String): Int? {
        val m = LRC_LENGTH_TAG.find(lrc) ?: return null
        val mins = m.groupValues[1].toIntOrNull() ?: return null
        val secs = m.groupValues[2].toIntOrNull() ?: return null
        val total = mins * 60 + secs
        return total.takeIf { it > 0 }
    }

    private fun hasPairedTranslationTimestamps(lrc: String): Boolean {
        var prevTs: String? = null
        var pairs = 0
        for (line in lrc.lineSequence()) {
            val m = LRC_TIME_LINE.find(line.trim()) ?: continue
            val ts = m.groupValues[1]
            if (ts == prevTs) {
                pairs++
                if (pairs >= 2) return true
            }
            prevTs = ts
        }
        return false
    }

    fun stripOutOfBoundsAttributionLines(parsed: ParsedLyrics): ParsedLyrics {
        if (!parsed.isSynced || parsed.lines.none { (it.timeMs ?: 0L) >= SENTINEL_TIMESTAMP_MIN_MS }) {
            return parsed
        }
        return parsed.copy(lines = parsed.lines.filter { (it.timeMs ?: 0L) < SENTINEL_TIMESTAMP_MIN_MS })
    }
}

/**
 * Stateful Catalog-First client for LrcShare (`api.lrcshare.com`):
 * - Caches `/v1/catalog` (`text` + 24h `session_token`) on disk & in memory.
 * - Filters out non-existent tracks locally with 0 search HTTP requests.
 * - Transparently refreshes expired sessions on HTTP 419 and backs off on 403/429.
 * - Never appends cache-busting query params so Cloudflare edge cache works optimally.
 */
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
    @Volatile
    private var memoryCatalog: LrcShareCatalogSnapshot? = null
    @Volatile
    private var cooldownUntilMs: Long = 0L

    fun search(
        query: String,
        targetTitle: String,
        targetArtist: String?,
        targetAlbum: String?,
        targetDurationSec: Int?,
        isManualSearch: Boolean,
    ): List<OnlineLyricCandidate> {
        if (apiKey.isBlank()) return emptyList()
        val now = System.currentTimeMillis()
        if (now < cooldownUntilMs) return emptyList()

        val catalog = ensureCatalog(forceRefresh = false) ?: return emptyList()

        // 1. Local Catalog-First negative pre-filter (zero network requests on misses!)
        val songs = if (!isManualSearch) {
            val matchedTitle = LrcShareProtocol.findMatchingTitleInCatalog(catalog.normalizedText, targetTitle)
                ?: return emptyList()
            val matchedArtist = LrcShareProtocol.catalogContainsArtist(catalog.normalizedText, targetArtist)
            val structured = searchSongsStructured(matchedTitle, matchedArtist)
            if (structured.isEmpty() && matchedArtist != null) {
                // Retry with title only in case tag artist differs from LrcShare credited artist
                searchSongsStructured(matchedTitle, null)
            } else {
                structured
            }
        } else {
            if (!LrcShareProtocol.manualQueryMatchesCatalog(catalog.normalizedText, query)) {
                return emptyList()
            }
            searchSongsKeyword(query)
        }

        if (songs.isEmpty()) return emptyList()

        // 2. Pre-rank lightweight summaries locally and fetch full lyrics sequentially (max 3)
        val topHits = songs.sortedByDescending { s ->
            LyricsMatchScorer.scoreCandidate(
                targetTitle = targetTitle,
                targetArtist = targetArtist,
                targetAlbum = targetAlbum,
                targetDurationSec = targetDurationSec,
                candidateTitle = s.title,
                candidateArtist = s.artist,
                candidateAlbum = s.album,
                candidateDurationSec = null,
                hasSynced = true,
                hasTranslation = false,
            )
        }.take(MAX_DETAIL_FETCHES)

        val candidates = mutableListOf<OnlineLyricCandidate>()
        for (song in topHits) {
            if (System.currentTimeMillis() < cooldownUntilMs) break
            val bundle = fetchLyricsForSong(song.id) ?: continue
            val hasWord = !bundle.wordLyrics.isNullOrBlank()
            val hasSynced = hasWord || !bundle.syncedLyrics.isNullOrBlank()
            val score = LyricsMatchScorer.scoreCandidate(
                targetTitle = targetTitle,
                targetArtist = targetArtist,
                targetAlbum = targetAlbum,
                targetDurationSec = targetDurationSec,
                candidateTitle = song.title,
                candidateArtist = song.artist,
                candidateAlbum = song.album,
                candidateDurationSec = bundle.durationSec,
                hasSynced = hasSynced,
                hasTranslation = bundle.hasTranslation,
                hasWordTiming = hasWord,
            ) + if (hasWord) 3 else 0

            candidates.add(
                OnlineLyricCandidate(
                    id = "lrcshare_${song.id}",
                    provider = OnlineLyricProvider.LRCSHARE,
                    title = song.title,
                    artist = song.artist,
                    album = song.album,
                    durationSec = bundle.durationSec,
                    syncedLyrics = bundle.syncedLyrics,
                    plainLyrics = null,
                    translationLyrics = null,
                    wordLyrics = bundle.wordLyrics,
                    romanLyrics = null,
                    score = score,
                ),
            )
        }
        return candidates
    }

    private fun searchSongsStructured(title: String, artist: String?): List<LrcShareSongSummary> {
        val sb = StringBuilder("$baseUrl/v1/search?type=song&limit=6&title=")
        sb.append(URLEncoder.encode(title.trim(), "UTF-8"))
        if (!artist.isNullOrBlank()) {
            sb.append("&artist=").append(URLEncoder.encode(artist.trim(), "UTF-8"))
        }
        val body = executeWithSession(sb.toString()) ?: return emptyList()
        return LrcShareProtocol.parseSearchResponse(body)
    }

    private fun searchSongsKeyword(keyword: String): List<LrcShareSongSummary> {
        val encoded = URLEncoder.encode(keyword.trim(), "UTF-8")
        val url = "$baseUrl/v1/search?type=song&limit=6&keyword=$encoded"
        val body = executeWithSession(url) ?: return emptyList()
        return LrcShareProtocol.parseSearchResponse(body)
    }

    private fun fetchLyricsForSong(songId: String): LrcShareLyricBundle? {
        val encodedId = URLEncoder.encode(songId, "UTF-8")
        val body = executeWithSession("$baseUrl/v1/lyric/$encodedId") ?: return null
        return LrcShareProtocol.parseLyricResponse(body)
    }

    private fun executeWithSession(url: String): String? {
        val catalog = ensureCatalog(forceRefresh = false) ?: return null
        val first = rawGet(url, catalog.sessionToken)
        if (first.code == 419) {
            val refreshed = ensureCatalog(forceRefresh = true) ?: return null
            val retry = rawGet(url, refreshed.sessionToken)
            return handleStatusAndBody(retry)
        }
        return handleStatusAndBody(first)
    }

    private fun handleStatusAndBody(resp: RawHttpResponse): String? {
        when (resp.code) {
            200 -> return resp.body
            429 -> cooldownUntilMs = System.currentTimeMillis() + BACKOFF_429_MS
            403 -> cooldownUntilMs = System.currentTimeMillis() + BACKOFF_403_MS
        }
        return null
    }

    private fun ensureCatalog(forceRefresh: Boolean): LrcShareCatalogSnapshot? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            memoryCatalog?.takeIf { it.isFresh(now) }?.let { return it }
        }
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
            val resp = rawGet("$baseUrl/v1/catalog", sessionToken = null)
            val body = handleStatusAndBody(resp) ?: return null
            val parsed = LrcShareProtocol.parseCatalogResponse(body, syncedNow) ?: return null
            memoryCatalog = parsed
            saveDiskCatalog(parsed)
            return parsed
        }
    }

    private data class RawHttpResponse(val code: Int, val body: String)

    private fun rawGet(url: String, sessionToken: String?): RawHttpResponse {
        val builder = Request.Builder()
            .url(url)
            .header(LrcShareProtocol.HEADER_API_KEY, apiKey)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
        if (!sessionToken.isNullOrBlank()) {
            builder.header(LrcShareProtocol.HEADER_SESSION, sessionToken)
        }
        return runCatching {
            httpClient.newCall(builder.build()).execute().use { resp ->
                RawHttpResponse(resp.code, resp.body?.string().orEmpty())
            }
        }.getOrDefault(RawHttpResponse(-1, ""))
    }

    private fun catalogFile(): File = File(cacheDir, CATALOG_CACHE_FILE)

    private fun loadDiskCatalog(): LrcShareCatalogSnapshot? = runCatching {
        val f = catalogFile()
        if (!f.isFile) return null
        val content = f.readText(Charsets.UTF_8)
        val nl1 = content.indexOf('\n')
        if (nl1 <= 0) return null
        val nl2 = content.indexOf('\n', nl1 + 1)
        if (nl2 <= nl1) return null
        val fetched = content.substring(0, nl1).trim().toLongOrNull() ?: return null
        val token = content.substring(nl1 + 1, nl2).trim()
        val text = content.substring(nl2 + 1)
        if (fetched <= 0L || token.isEmpty()) return null
        LrcShareCatalogSnapshot(fetched, token, text)
    }.getOrNull()

    private fun saveDiskCatalog(snapshot: LrcShareCatalogSnapshot) {
        runCatching {
            cacheDir.mkdirs()
            val payload = "${snapshot.fetchedAtMs}\n${snapshot.sessionToken}\n${snapshot.normalizedText}"
            val tmp = File(cacheDir, "$CATALOG_CACHE_FILE.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            val dst = catalogFile()
            if (!tmp.renameTo(dst)) {
                dst.writeText(payload, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
