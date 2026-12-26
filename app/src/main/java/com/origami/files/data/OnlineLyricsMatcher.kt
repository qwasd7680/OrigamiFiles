package com.origami.files.data

import android.content.Context
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.math.abs

enum class OnlineLyricProvider(val label: String) {
    AMLL("AMLL"),
    LRCSHARE("LrcShare"),
    NETEASE("网易云音乐"),
    LRCLIB("LRCLIB");

    companion object {
        fun fromName(raw: String?): OnlineLyricProvider =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LRCLIB
    }
}

data class OnlineLyricCandidate(
    val id: String,
    val provider: OnlineLyricProvider,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSec: Int? = null,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    val translationLyrics: String? = null,
    val wordLyrics: String? = null,
    val romanLyrics: String? = null,
    val score: Int = 0,
) {
    val hasSynced: Boolean get() = hasWordTiming || !syncedLyrics.isNullOrBlank()
    val hasWordTiming: Boolean get() = !wordLyrics.isNullOrBlank()
    val hasTranslation: Boolean get() = !translationLyrics.isNullOrBlank() ||
        wordLyrics?.let { TtmlLyrics.hasTranslationTrack(it) } == true
    val hasAnyLyrics: Boolean get() = hasWordTiming || hasSynced || !plainLyrics.isNullOrBlank()

    fun toParsedLyrics(): ParsedLyrics {
        val raw = wordLyrics?.takeIf { it.isNotBlank() }
            ?: syncedLyrics?.takeIf { it.isNotBlank() }
            ?: plainLyrics.orEmpty()
        val label = AppStrings.get(R.string.audio_source_online_lyrics, provider.label)
        val base = LyricsParser.parse(raw, sourceLabel = label)
        var effectiveBase = if (base.lines.isEmpty() && !syncedLyrics.isNullOrBlank() && raw != syncedLyrics) {
            LyricsParser.parse(syncedLyrics, sourceLabel = label)
        } else {
            base
        }
        val tRaw = translationLyrics?.takeIf { it.isNotBlank() }
        if (tRaw != null) {
            val transParsed = LyricsParser.parse(tRaw, sourceLabel = label)
            if (effectiveBase.isSynced && transParsed.isSynced && transParsed.lines.isNotEmpty()) {
                effectiveBase = OnlineLyricsMatcher.mergeTranslationLines(effectiveBase, transParsed)
            }
        }
        val rRaw = romanLyrics?.takeIf { it.isNotBlank() }
        if (rRaw != null) {
            val romanParsed = LyricsParser.parse(rRaw, sourceLabel = label)
            if (effectiveBase.isSynced && romanParsed.isSynced && romanParsed.lines.isNotEmpty()) {
                effectiveBase = OnlineLyricsMatcher.mergeRomanizationLines(effectiveBase, romanParsed)
            }
        }
        return LrcShareProtocol.stripOutOfBoundsAttributionLines(effectiveBase)
    }
}

/**
 * Pure-Kotlin query normalizer & candidate scorer inspired by GaBoron/SPW-Lyrics.
 * Prioritizes exact title/artist/duration match, synced LRC timestamps, and bilingual translations.
 */
object LyricsMatchScorer {
    const val AUTO_MATCH_MIN_SCORE = 50

    private val LEADING_TRACK_NO = Regex("""^\s*\d{1,3}\s*[.\-_、)\]]\s*""")
    private val NOISE_PARENS = Regex(
        """[\[(（【]\s*(?:feat\.?|ft\.?|official\s*(?:audio|video|mv|lyric\s*video)?|remaster(?:ed)?(?:\s+\d{4})?|explicit|clean|deluxe|bonus\s*track|ver\.?|version|short\s*ver\.?|tv\s*size|inst\.?|instrumental)[^\]）】)]*[\])）】]""",
        RegexOption.IGNORE_CASE,
    )
    private val SPLIT_TOKENS = Regex("""[\s\-_/·,;:|&'"()\[\]{}（）【】]+""")
    private val ARTIST_SPLIT = Regex("""\s*(?:/|;|、|,|\s+&\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*""", RegexOption.IGNORE_CASE)

    fun cleanTrackTitle(raw: String): String {
        val stripped = raw
            .replace(LEADING_TRACK_NO, "")
            .replace(NOISE_PARENS, " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return stripped.ifBlank { raw.trim() }
    }

    fun normalize(raw: String): String =
        cleanTrackTitle(raw)
            .lowercase()
            .replace(SPLIT_TOKENS, " ")
            .trim()

    private fun tokenize(raw: String): Set<String> =
        normalize(raw).split(' ').filter { it.isNotBlank() }.toSet()

    private fun splitArtists(raw: String?): Set<String> =
        raw.orEmpty()
            .split(ARTIST_SPLIT)
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
            .toSet()

    fun scoreCandidate(
        targetTitle: String,
        targetArtist: String?,
        targetAlbum: String?,
        targetDurationSec: Int?,
        candidateTitle: String,
        candidateArtist: String,
        candidateAlbum: String,
        candidateDurationSec: Int?,
        hasSynced: Boolean,
        hasTranslation: Boolean,
        hasWordTiming: Boolean = false,
    ): Int {
        var score = 0
        val tNorm = normalize(targetTitle)
        val cNorm = normalize(candidateTitle)

        // Title match
        if (tNorm.isNotEmpty() && cNorm.isNotEmpty()) {
            score += when {
                tNorm == cNorm -> 45
                cNorm.contains(tNorm) || tNorm.contains(cNorm) -> 28
                else -> {
                    val tTok = tokenize(targetTitle)
                    val cTok = tokenize(candidateTitle)
                    val overlap = tTok.intersect(cTok).size
                    val denom = maxOf(tTok.size, cTok.size).coerceAtLeast(1)
                    if (overlap > 0) (20 * overlap) / denom else -20
                }
            }
        }

        // Artist match
        val tArtists = splitArtists(targetArtist)
        val cArtists = splitArtists(candidateArtist)
        if (tArtists.isNotEmpty() && cArtists.isNotEmpty()) {
            score += when {
                tArtists == cArtists -> 30
                tArtists.intersect(cArtists).isNotEmpty() -> 22
                tArtists.any { ta -> cArtists.any { ca -> ca.contains(ta) || ta.contains(ca) } } -> 14
                else -> -8
            }
        }

        // Album match
        val tAlb = normalize(targetAlbum.orEmpty())
        val cAlb = normalize(candidateAlbum)
        if (tAlb.isNotEmpty() && cAlb.isNotEmpty() && (tAlb == cAlb || cAlb.contains(tAlb) || tAlb.contains(cAlb))) {
            score += 10
        }

        // Duration match (huge signal against covers / TV-size / wrong tracks)
        if (targetDurationSec != null && targetDurationSec > 0 && candidateDurationSec != null && candidateDurationSec > 0) {
            val diff = abs(targetDurationSec - candidateDurationSec)
            score += when {
                diff <= 2 -> 20
                diff <= 5 -> 12
                diff <= 10 -> 4
                diff > 15 -> -25
                else -> 0
            }
        }

        // Format preference bonuses
        if (hasWordTiming) score += 18
        if (hasSynced) score += 15
        if (hasTranslation) score += 6
        return score
    }
}

/**
 * Multi-source online lyrics matcher & local disk cache inspired by GaBoron/SPW-Lyrics.
 * Sources:
 * - LRCLIB (open, free, great for international, Japanese, and anime tracks)
 * - NetEase Cloud Music (great for Chinese/Japanese/ACG tracks + bilingual translations)
 */
class OnlineLyricsMatcher(context: Context) {

    private val cacheDir = File(context.cacheDir, "online_lyrics")

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val lrcShareClient: LrcShareClient by lazy {
        LrcShareClient(httpClient = httpClient, cacheDir = cacheDir)
    }

    companion object {
        private val USER_AGENT = "OrigamiFiles/${BuildConfig.VERSION_NAME} (https://github.com/qwasd7680/OrigamiFiles)"
        private const val TRANSLATION_ALIGN_WINDOW_MS = 350L

        /**
         * Aligns translated lyric lines onto original synced lyric lines by nearest timestamp.
         */
        fun mergeTranslationLines(base: ParsedLyrics, translation: ParsedLyrics): ParsedLyrics {
            if (!base.isSynced || !translation.isSynced || translation.lines.isEmpty()) return base
            val transTimed = translation.lines.filter { it.timeMs != null && it.text.isNotBlank() }
            if (transTimed.isEmpty()) return base
            val merged = base.lines.map { line ->
                val ts = line.timeMs ?: return@map line
                if (!line.translation.isNullOrBlank()) return@map line
                val best = transTimed.minByOrNull { abs((it.timeMs ?: 0L) - ts) }
                if (best != null && abs((best.timeMs ?: 0L) - ts) <= TRANSLATION_ALIGN_WINDOW_MS && best.text != line.text) {
                    line.copy(translation = best.text)
                } else {
                    line
                }
            }
            return base.copy(lines = merged)
        }

        /**
         * Aligns romanized lyric lines (romaji / pinyin / romanization) onto original synced lines.
         */
        fun mergeRomanizationLines(base: ParsedLyrics, romanization: ParsedLyrics): ParsedLyrics {
            if (!base.isSynced || !romanization.isSynced || romanization.lines.isEmpty()) return base
            val romaTimed = romanization.lines.filter { it.timeMs != null && it.text.isNotBlank() }
            if (romaTimed.isEmpty()) return base
            val merged = base.lines.map { line ->
                val ts = line.timeMs ?: return@map line
                if (!line.romanization.isNullOrBlank()) return@map line
                val best = romaTimed.minByOrNull { abs((it.timeMs ?: 0L) - ts) }
                if (best != null && abs((best.timeMs ?: 0L) - ts) <= TRANSLATION_ALIGN_WINDOW_MS && best.text != line.text) {
                    line.copy(romanization = best.text)
                } else {
                    line
                }
            }
            return base.copy(lines = merged)
        }

        private fun hashKey(raw: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            return md.digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(32)
        }
    }

    private fun cacheFileFor(trackPath: String): File = File(cacheDir, "${hashKey(trackPath)}.json")

    fun hasCached(trackPath: String): Boolean = cacheFileFor(trackPath).exists()

    fun loadCached(trackPath: String): ParsedLyrics? = runCatching {
        val f = cacheFileFor(trackPath)
        if (!f.exists()) return null
        val json = JSONObject(f.readText(Charsets.UTF_8))
        val candidate = OnlineLyricCandidate(
            id = json.optString("id"),
            provider = OnlineLyricProvider.fromName(json.optString("provider")),
            title = json.optString("title"),
            artist = json.optString("artist"),
            album = json.optString("album"),
            durationSec = if (json.has("durationSec") && !json.isNull("durationSec")) json.optInt("durationSec") else null,
            syncedLyrics = json.optString("syncedLyrics").takeIf { it.isNotBlank() },
            plainLyrics = json.optString("plainLyrics").takeIf { it.isNotBlank() },
            translationLyrics = json.optString("translationLyrics").takeIf { it.isNotBlank() },
            wordLyrics = json.optString("wordLyrics").takeIf { it.isNotBlank() },
            romanLyrics = json.optString("romanLyrics").takeIf { it.isNotBlank() },
        )
        candidate.takeIf { it.hasAnyLyrics }?.toParsedLyrics()?.takeIf { it.lines.isNotEmpty() }
    }.getOrNull()

    fun saveCached(trackPath: String, candidate: OnlineLyricCandidate) {
        runCatching {
            cacheDir.mkdirs()
            val json = JSONObject().apply {
                put("id", candidate.id)
                put("provider", candidate.provider.name)
                put("title", candidate.title)
                put("artist", candidate.artist)
                put("album", candidate.album)
                if (candidate.durationSec != null) put("durationSec", candidate.durationSec)
                put("syncedLyrics", candidate.syncedLyrics.orEmpty())
                put("plainLyrics", candidate.plainLyrics.orEmpty())
                put("translationLyrics", candidate.translationLyrics.orEmpty())
                put("wordLyrics", candidate.wordLyrics.orEmpty())
                put("romanLyrics", candidate.romanLyrics.orEmpty())
            }
            val target = cacheFileFor(trackPath)
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(json.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    fun clearCached(trackPath: String) {
        runCatching { cacheFileFor(trackPath).delete() }
    }

    suspend fun autoMatch(
        track: FileItem,
        title: String,
        artist: String?,
        album: String?,
        durationMs: Long?,
    ): ParsedLyrics? = withContext(Dispatchers.IO) {
        loadCached(track.path)?.let { return@withContext it }

        val cleanTitle = LyricsMatchScorer.cleanTrackTitle(title)
        val cleanArtist = artist?.trim()?.takeIf { it.isNotBlank() }
        val query = listOfNotNull(cleanTitle.takeIf { it.isNotBlank() }, cleanArtist).joinToString(" ")
        if (query.isBlank()) return@withContext null

        val candidates = search(
            query = query,
            targetTitle = cleanTitle,
            targetArtist = cleanArtist,
            targetAlbum = album,
            targetDurationMs = durationMs ?: track.durationMs,
            isManualSearch = false,
        )
        val best = candidates.firstOrNull { it.score >= LyricsMatchScorer.AUTO_MATCH_MIN_SCORE && it.hasAnyLyrics }
            ?: return@withContext null
        saveCached(track.path, best)
        best.toParsedLyrics().takeIf { it.lines.isNotEmpty() }
    }

    suspend fun search(
        query: String,
        targetTitle: String,
        targetArtist: String?,
        targetAlbum: String?,
        targetDurationMs: Long?,
        isManualSearch: Boolean = true,
    ): List<OnlineLyricCandidate> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext emptyList()
        val durationSec = targetDurationMs?.takeIf { it > 0L }?.let { (it / 1000L).toInt() }

        val rawCandidates = coroutineScope {
            val lrcDef = async { catchingUnlessCancelled { searchLrcLib(cleanQuery, targetTitle, targetArtist, targetAlbum, durationSec) }.getOrDefault(emptyList()) }
            val neDef = async { catchingUnlessCancelled { searchNetease(cleanQuery, targetTitle, targetArtist, targetAlbum, durationSec) }.getOrDefault(emptyList()) }
            val lsDef = async {
                catchingUnlessCancelled {
                    lrcShareClient.search(
                        query = cleanQuery,
                        targetTitle = targetTitle,
                        targetArtist = targetArtist,
                        targetAlbum = targetAlbum,
                        targetDurationSec = durationSec,
                        isManualSearch = isManualSearch,
                    )
                }.getOrDefault(emptyList())
            }
            lrcDef.await() + neDef.await() + lsDef.await()
        }

        rawCandidates
            .filter { it.hasAnyLyrics }
            .sortedByDescending { it.score }
            .take(18)
    }

    private fun searchLrcLib(
        query: String,
        targetTitle: String,
        targetArtist: String?,
        targetAlbum: String?,
        targetDurationSec: Int?,
    ): List<OnlineLyricCandidate> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://lrclib.net/api/search?q=$encoded"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            if (!body.trimStart().startsWith("[")) return emptyList()
            val arr = JSONArray(body)
            val out = mutableListOf<OnlineLyricCandidate>()
            for (i in 0 until minOf(arr.length(), 10)) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optBoolean("instrumental", false)) continue
                val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                if (synced == null && plain == null) continue
                val hasElrcWords = synced != null && Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""").containsMatchIn(synced)
                val cTitle = obj.optString("trackName").ifBlank { obj.optString("name") }
                val cArtist = obj.optString("artistName")
                val cAlbum = obj.optString("albumName")
                val cDur = obj.optDouble("duration", -1.0).takeIf { it > 0.0 }?.toInt()
                val score = LyricsMatchScorer.scoreCandidate(
                    targetTitle = targetTitle,
                    targetArtist = targetArtist,
                    targetAlbum = targetAlbum,
                    targetDurationSec = targetDurationSec,
                    candidateTitle = cTitle,
                    candidateArtist = cArtist,
                    candidateAlbum = cAlbum,
                    candidateDurationSec = cDur,
                    hasSynced = synced != null,
                    hasTranslation = false,
                    hasWordTiming = hasElrcWords,
                )
                out.add(
                    OnlineLyricCandidate(
                        id = "lrclib_${obj.optLong("id", i.toLong())}",
                        provider = OnlineLyricProvider.LRCLIB,
                        title = cTitle,
                        artist = cArtist,
                        album = cAlbum,
                        durationSec = cDur,
                        syncedLyrics = synced,
                        plainLyrics = plain,
                        translationLyrics = null,
                        wordLyrics = if (hasElrcWords) synced else null,
                        score = score,
                    ),
                )
            }
            return out
        }
    }

    private suspend fun searchNetease(
        query: String,
        targetTitle: String,
        targetArtist: String?,
        targetAlbum: String?,
        targetDurationSec: Int?,
    ): List<OnlineLyricCandidate> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val searchUrl = "https://music.163.com/api/search/get/web?s=$encoded&type=1&limit=6"
        val searchReq = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "https://music.163.com/")
            .build()

        data class SongHit(val id: Long, val title: String, val artist: String, val album: String, val durationSec: Int?)

        val hits = httpClient.newCall(searchReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            val root = catchingUnlessCancelled { JSONObject(body) }.getOrNull() ?: return emptyList()
            val songs = root.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
            val list = mutableListOf<SongHit>()
            for (i in 0 until minOf(songs.length(), 6)) {
                val s = songs.optJSONObject(i) ?: continue
                val id = s.optLong("id", -1L)
                if (id <= 0L) continue
                val name = s.optString("name")
                val artistsArr = s.optJSONArray("artists")
                val artists = buildList {
                    if (artistsArr != null) {
                        for (j in 0 until artistsArr.length()) {
                            artistsArr.optJSONObject(j)?.optString("name")?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }.joinToString(" / ")
                val album = s.optJSONObject("album")?.optString("name").orEmpty()
                val durSec = s.optLong("duration", -1L).takeIf { it > 0L }?.let { (it / 1000L).toInt() }
                list.add(SongHit(id, name, artists, album, durSec))
            }
            list
        }

        if (hits.isEmpty()) return emptyList()

        // Pre-rank by metadata and fetch lyrics for top 3 hits concurrently
        val topHits = hits.sortedByDescending { h ->
            LyricsMatchScorer.scoreCandidate(
                targetTitle = targetTitle,
                targetArtist = targetArtist,
                targetAlbum = targetAlbum,
                targetDurationSec = targetDurationSec,
                candidateTitle = h.title,
                candidateArtist = h.artist,
                candidateAlbum = h.album,
                candidateDurationSec = h.durationSec,
                hasSynced = true,
                hasTranslation = false,
            )
        }.take(3)

        return coroutineScope {
            topHits.map { hit ->
                async {
                    val neCandidates = mutableListOf<OnlineLyricCandidate>()
                    val neDef = async {
                        catchingUnlessCancelled {
                            val lyricUrl = "https://music.163.com/api/song/lyric?id=${hit.id}&lv=-1&tv=-1&rv=-1&yv=-1"
                            val lReq = Request.Builder()
                                .url(lyricUrl)
                                .header("User-Agent", USER_AGENT)
                                .header("Referer", "https://music.163.com/")
                                .build()
                            httpClient.newCall(lReq).execute().use { lResp ->
                                if (!lResp.isSuccessful) return@use null
                                val root = JSONObject(lResp.body?.string().orEmpty())
                                val lrcText = root.optJSONObject("lrc")?.optString("lyric")?.takeIf { it.isNotBlank() && it != "null" }
                                val tLrcText = root.optJSONObject("tlyric")?.optString("lyric")?.takeIf { it.isNotBlank() && it != "null" }
                                val romaLrcText = root.optJSONObject("romalrc")?.optString("lyric")?.takeIf { it.isNotBlank() && it != "null" }
                                val yrcText = root.optJSONObject("yrc")?.optString("lyric")?.takeIf { it.isNotBlank() && it.contains(Regex("""\[\d+,\d+]""")) }
                                if (lrcText == null && yrcText == null) return@use null
                                arrayOf(lrcText, tLrcText, yrcText, romaLrcText)
                            }
                        }.getOrNull()
                    }
                    val amllDef = async {
                        catchingUnlessCancelled {
                            val metaScore = LyricsMatchScorer.scoreCandidate(
                                targetTitle = targetTitle,
                                targetArtist = targetArtist,
                                targetAlbum = targetAlbum,
                                targetDurationSec = targetDurationSec,
                                candidateTitle = hit.title,
                                candidateArtist = hit.artist,
                                candidateAlbum = hit.album,
                                candidateDurationSec = hit.durationSec,
                                hasSynced = false,
                                hasTranslation = false,
                            )
                            if (metaScore < 30) return@catchingUnlessCancelled null
                            val ttmlUrl = "https://cdn.jsdelivr.net/gh/amll-dev/amll-ttml-db@main/ncm-lyrics/${hit.id}.ttml"
                            val req = Request.Builder()
                                .url(ttmlUrl)
                                .header("User-Agent", USER_AGENT)
                                .build()
                            httpClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use null
                                val body = resp.body?.string().orEmpty()
                                if (TtmlLyrics.hasTimedParagraph(body)) {
                                    body
                                } else {
                                    null
                                }
                            }
                        }.getOrNull()
                    }

                    val neData = neDef.await()
                    val ttmlText = amllDef.await()
                    val lrcText = neData?.get(0)
                    val tLrcText = neData?.get(1)
                    val yrcText = neData?.get(2)
                    val romaLrcText = neData?.get(3)

                    if (ttmlText != null) {
                        val hasInlineTrans = TtmlLyrics.hasTranslationTrack(ttmlText)
                        val hasInlineRoman = TtmlLyrics.hasRomanizationTrack(ttmlText)
                        val amllScore = LyricsMatchScorer.scoreCandidate(
                            targetTitle = targetTitle,
                            targetArtist = targetArtist,
                            targetAlbum = targetAlbum,
                            targetDurationSec = targetDurationSec,
                            candidateTitle = hit.title,
                            candidateArtist = hit.artist,
                            candidateAlbum = hit.album,
                            candidateDurationSec = hit.durationSec,
                            hasSynced = true,
                            hasTranslation = hasInlineTrans || tLrcText != null,
                            hasWordTiming = true,
                        ) + 4 // Slight preference for community-curated Apple Music-style TTML
                        neCandidates.add(
                            OnlineLyricCandidate(
                                id = "amll_ncm_${hit.id}",
                                provider = OnlineLyricProvider.AMLL,
                                title = hit.title,
                                artist = hit.artist,
                                album = hit.album,
                                durationSec = hit.durationSec,
                                syncedLyrics = lrcText,
                                plainLyrics = null,
                                translationLyrics = if (hasInlineTrans) null else tLrcText,
                                wordLyrics = ttmlText,
                                romanLyrics = if (hasInlineRoman) null else romaLrcText,
                                score = amllScore,
                            ),
                        )
                    }

                    if (lrcText != null || yrcText != null) {
                        val hasTime = yrcText != null || lrcText?.contains(Regex("""\[\d{1,2}:\d{2}""")) == true
                        val hasWord = yrcText != null
                        val score = LyricsMatchScorer.scoreCandidate(
                            targetTitle = targetTitle,
                            targetArtist = targetArtist,
                            targetAlbum = targetAlbum,
                            targetDurationSec = targetDurationSec,
                            candidateTitle = hit.title,
                            candidateArtist = hit.artist,
                            candidateAlbum = hit.album,
                            candidateDurationSec = hit.durationSec,
                            hasSynced = hasTime,
                            hasTranslation = tLrcText != null,
                            hasWordTiming = hasWord,
                        )
                        neCandidates.add(
                            OnlineLyricCandidate(
                                id = "netease_${hit.id}",
                                provider = OnlineLyricProvider.NETEASE,
                                title = hit.title,
                                artist = hit.artist,
                                album = hit.album,
                                durationSec = hit.durationSec,
                                syncedLyrics = if (hasTime) lrcText else null,
                                plainLyrics = if (!hasTime) lrcText else null,
                                translationLyrics = tLrcText,
                                wordLyrics = yrcText,
                                romanLyrics = romaLrcText,
                                score = score,
                            ),
                        )
                    }
                    neCandidates
                }
            }.awaitAll().flatten()
        }
    }
}
