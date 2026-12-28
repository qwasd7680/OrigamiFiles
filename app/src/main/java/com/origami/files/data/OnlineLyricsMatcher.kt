package com.origami.files.data

import android.content.Context
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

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
        wordLyrics?.let(TtmlLyrics::hasTranslationTrack) == true
    val hasAnyLyrics: Boolean get() = hasWordTiming || hasSynced || !plainLyrics.isNullOrBlank()

    fun toParsedLyrics(): ParsedLyrics {
        val raw = wordLyrics?.takeIf { it.isNotBlank() }
            ?: syncedLyrics?.takeIf { it.isNotBlank() }
            ?: plainLyrics.orEmpty()
        val label = AppStrings.get(R.string.audio_source_online_lyrics, provider.label)
        var parsed = LyricsParser.parse(raw, sourceLabel = label)
        if (parsed.lines.isEmpty() && !syncedLyrics.isNullOrBlank() && raw != syncedLyrics) {
            parsed = LyricsParser.parse(syncedLyrics, sourceLabel = label)
        }
        translationLyrics?.takeIf { it.isNotBlank() }?.let { t ->
            val tp = LyricsParser.parse(t, sourceLabel = label)
            if (parsed.isSynced && tp.isSynced && tp.lines.isNotEmpty()) {
                parsed = OnlineLyricsMatcher.mergeTranslationLines(parsed, tp)
            }
        }
        romanLyrics?.takeIf { it.isNotBlank() }?.let { r ->
            val rp = LyricsParser.parse(r, sourceLabel = label)
            if (parsed.isSynced && rp.isSynced && rp.lines.isNotEmpty()) {
                parsed = OnlineLyricsMatcher.mergeRomanizationLines(parsed, rp)
            }
        }
        return LrcShareProtocol.stripOutOfBoundsAttributionLines(parsed)
    }
}

object LyricsMatchScorer {
    const val AUTO_MATCH_MIN_SCORE = 50
    private val LEADING_TRACK_NO = Regex("""^\s*\d{1,3}\s*[.\-_、)\]]\s*""")
    private val NOISE_PARENS = Regex(
        """[\[(（【]\s*(?:feat\.?|ft\.?|official\s*(?:audio|video|mv|lyric\s*video)?|""" +
            """remaster(?:ed)?(?:\s+\d{4})?|explicit|clean|deluxe|bonus\s*track|ver\.?|version|""" +
            """short\s*ver\.?|tv\s*size|inst\.?|instrumental)[^\]）】)]*[\])）】]""",
        RegexOption.IGNORE_CASE,
    )
    private val WHITESPACE = Regex("""\s+""")
    private val SPLIT_TOKENS = Regex("""[\s\-_/·,;:|&'"()\[\]{}（）【】]+""")
    private val ARTIST_SPLIT = Regex("""\s*(?:/|;|、|,|\s+&\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*""", RegexOption.IGNORE_CASE)

    fun cleanTrackTitle(raw: String): String =
        raw.replace(LEADING_TRACK_NO, "").replace(NOISE_PARENS, " ").replace(WHITESPACE, " ").trim().ifBlank { raw.trim() }

    fun normalize(raw: String): String = cleanTrackTitle(raw).lowercase().replace(SPLIT_TOKENS, " ").trim()
    private fun tokenize(raw: String): Set<String> = normalize(raw).split(' ').filter { it.isNotBlank() }.toSet()
    private fun splitArtists(raw: String?): Set<String> = raw.orEmpty()
        .split(ARTIST_SPLIT)
        .map(::normalize)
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
        if (tNorm.isNotEmpty() && cNorm.isNotEmpty()) {
            score += when {
                tNorm == cNorm -> 45
                cNorm.contains(tNorm) || tNorm.contains(cNorm) -> 28
                else -> {
                    val tTok = tokenize(targetTitle)
                    val cTok = tokenize(candidateTitle)
                    val overlap = tTok.intersect(cTok).size
                    if (overlap > 0) (20 * overlap) / maxOf(tTok.size, cTok.size).coerceAtLeast(1) else -20
                }
            }
        }
        val tArt = splitArtists(targetArtist)
        val cArt = splitArtists(candidateArtist)
        if (tArt.isNotEmpty() && cArt.isNotEmpty()) {
            score += when {
                tArt == cArt -> 30
                tArt.intersect(cArt).isNotEmpty() -> 22
                tArt.any { ta -> cArt.any { ca -> ca.contains(ta) || ta.contains(ca) } } -> 14
                else -> -8
            }
        }
        val tAlb = normalize(targetAlbum.orEmpty())
        val cAlb = normalize(candidateAlbum)
        if (tAlb.isNotEmpty() && cAlb.isNotEmpty() && (tAlb == cAlb || cAlb.contains(tAlb) || tAlb.contains(cAlb))) {
            score += 10
        }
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
        if (hasWordTiming) score += 18
        if (hasSynced) score += 15
        if (hasTranslation) score += 6
        return score
    }
}

class OnlineLyricsMatcher(context: Context) {
    private val cacheDir = File(context.cacheDir, "online_lyrics")
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).followRedirects(true).build()
    }
    private val lrcShareClient: LrcShareClient by lazy { LrcShareClient(httpClient, cacheDir) }

    companion object {
        private val USER_AGENT = "OrigamiFiles/${BuildConfig.VERSION_NAME} (https://github.com/qwasd7680/OrigamiFiles)"
        private const val TRANSLATION_ALIGN_WINDOW_MS = 350L
        private val ELRC_WORD_REGEX = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")
        private val YRC_LINE_TAG_REGEX = Regex("""\[\d+,\d+]""")
        private val LRC_TIME_PREFIX_REGEX = Regex("""\[\d{1,2}:\d{2}""")

        private fun mergeByTimestamp(
            base: ParsedLyrics,
            secondary: ParsedLyrics,
            alreadyPresent: (LyricLine) -> Boolean,
            attach: (LyricLine, String) -> LyricLine,
        ): ParsedLyrics {
            if (!base.isSynced || !secondary.isSynced || secondary.lines.isEmpty()) return base
            val secTimed = secondary.lines.filter { it.timeMs != null && it.text.isNotBlank() }.sortedBy { it.timeMs ?: 0L }
            if (secTimed.isEmpty()) return base
            var j = 0
            val merged = base.lines.map { line ->
                val ts = line.timeMs ?: return@map line
                if (alreadyPresent(line)) return@map line
                // Never rewind the forward scan. For an earlier timestamp search the prefix
                // already visited, so even alternating early/late lines cannot force rescans.
                val left = if (j > 0 && ts < requireNotNull(secTimed[j].timeMs)) {
                    val match = secTimed.binarySearchBy(ts, toIndex = j) { it.timeMs }
                    if (match >= 0) match else (-match - 2).coerceAtLeast(0)
                } else {
                    while (j + 1 < secTimed.size && (secTimed[j + 1].timeMs ?: 0L) <= ts) j++
                    j
                }
                val c1 = secTimed[left]
                val c2 = secTimed.getOrNull(left + 1)
                val d1 = abs((c1.timeMs ?: 0L) - ts)
                val d2 = c2?.let { abs((it.timeMs ?: 0L) - ts) } ?: Long.MAX_VALUE
                val best = if (c2 != null && d2 < d1) c2 else c1
                if (minOf(d1, d2) <= TRANSLATION_ALIGN_WINDOW_MS && best.text != line.text) attach(line, best.text) else line
            }
            return base.copy(lines = merged)
        }

        fun mergeTranslationLines(base: ParsedLyrics, translation: ParsedLyrics): ParsedLyrics =
            mergeByTimestamp(base, translation, { !it.translation.isNullOrBlank() }, { l, t -> l.copy(translation = t) })

        fun mergeRomanizationLines(base: ParsedLyrics, romanization: ParsedLyrics): ParsedLyrics =
            mergeByTimestamp(base, romanization, { !it.romanization.isNullOrBlank() }, { l, r -> l.copy(romanization = r) })
    }

    private fun cacheFileFor(trackPath: String): File =
        File(cacheDir, "${AtomicPersistence.sha256Hex(trackPath.toByteArray(Charsets.UTF_8)).take(32)}.json")

    fun loadCached(trackPath: String): ParsedLyrics? = runCatching {
        val f = cacheFileFor(trackPath).takeIf { it.exists() } ?: return null
        val json = JSONObject(f.readText(Charsets.UTF_8))
        OnlineLyricCandidate(
            id = json.optString("id"),
            provider = OnlineLyricProvider.fromName(json.optString("provider")),
            title = json.optString("title"),
            artist = json.optString("artist"),
            album = json.optString("album"),
            durationSec = json.optInt("durationSec").takeIf { json.has("durationSec") && !json.isNull("durationSec") },
            syncedLyrics = json.optString("syncedLyrics").takeIf { it.isNotBlank() },
            plainLyrics = json.optString("plainLyrics").takeIf { it.isNotBlank() },
            translationLyrics = json.optString("translationLyrics").takeIf { it.isNotBlank() },
            wordLyrics = json.optString("wordLyrics").takeIf { it.isNotBlank() },
            romanLyrics = json.optString("romanLyrics").takeIf { it.isNotBlank() },
        ).takeIf { it.hasAnyLyrics }?.toParsedLyrics()?.takeIf { it.lines.isNotEmpty() }
    }.getOrNull()

    fun saveCached(trackPath: String, candidate: OnlineLyricCandidate) {
        runCatching {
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
            AtomicPersistence.writeTextAtomic(cacheFileFor(trackPath), json.toString())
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
        val best = search(query, cleanTitle, cleanArtist, album, durationMs ?: track.durationMs, isManualSearch = false)
            .firstOrNull { it.score >= LyricsMatchScorer.AUTO_MATCH_MIN_SCORE && it.hasAnyLyrics }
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
        val durSec = targetDurationMs?.takeIf { it > 0L }?.let { (it / 1000L).toInt() }
        coroutineScope {
            val lrc = async {
                catchingUnlessCancelled {
                    searchLrcLib(cleanQuery, targetTitle, targetArtist, targetAlbum, durSec)
                }.getOrDefault(emptyList())
            }
            val ne = async {
                catchingUnlessCancelled {
                    searchNetease(cleanQuery, targetTitle, targetArtist, targetAlbum, durSec)
                }.getOrDefault(emptyList())
            }
            val ls = async {
                catchingUnlessCancelled {
                    lrcShareClient.search(cleanQuery, targetTitle, targetArtist, targetAlbum, durSec, isManualSearch)
                }.getOrDefault(emptyList())
            }
            (lrc.await() + ne.await() + ls.await()).filter { it.hasAnyLyrics }.sortedByDescending { it.score }.take(18)
        }
    }

    private fun httpGet(url: String, referer: String? = null): String? {
        val b = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        if (referer != null) b.header("Referer", referer)
        return httpClient.newCall(b.build()).execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else null }
    }

    private fun searchLrcLib(
        query: String,
        tTitle: String,
        tArtist: String?,
        tAlbum: String?,
        tDur: Int?,
    ): List<OnlineLyricCandidate> {
        val body = httpGet("https://lrclib.net/api/search?q=${URLEncoder.encode(query, "UTF-8")}") ?: return emptyList()
        if (!body.trimStart().startsWith("[")) return emptyList()
        val arr = JSONArray(body)
        return buildList {
            for (i in 0 until minOf(arr.length(), 10)) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optBoolean("instrumental", false)) continue
                val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                if (synced == null && plain == null) continue
                val hasElrc = synced != null && ELRC_WORD_REGEX.containsMatchIn(synced)
                val cTitle = obj.optString("trackName").ifBlank { obj.optString("name") }
                val cArtist = obj.optString("artistName")
                val cAlbum = obj.optString("albumName")
                val cDur = obj.optDouble("duration", -1.0).takeIf { it > 0.0 }?.toInt()
                add(
                    OnlineLyricCandidate(
                        id = "lrclib_${obj.optLong("id", i.toLong())}",
                        provider = OnlineLyricProvider.LRCLIB,
                        title = cTitle,
                        artist = cArtist,
                        album = cAlbum,
                        durationSec = cDur,
                        syncedLyrics = synced,
                        plainLyrics = plain,
                        wordLyrics = if (hasElrc) synced else null,
                        score = LyricsMatchScorer.scoreCandidate(
                            targetTitle = tTitle,
                            targetArtist = tArtist,
                            targetAlbum = tAlbum,
                            targetDurationSec = tDur,
                            candidateTitle = cTitle,
                            candidateArtist = cArtist,
                            candidateAlbum = cAlbum,
                            candidateDurationSec = cDur,
                            hasSynced = synced != null,
                            hasTranslation = false,
                            hasWordTiming = hasElrc,
                        ),
                    ),
                )
            }
        }
    }

    private suspend fun searchNetease(
        query: String,
        tTitle: String,
        tArtist: String?,
        tAlbum: String?,
        tDur: Int?,
    ): List<OnlineLyricCandidate> {
        val ref = "https://music.163.com/"
        val searchUrl = "https://music.163.com/api/search/get/web?s=${URLEncoder.encode(query, "UTF-8")}&type=1&limit=6"
        val body = httpGet(searchUrl, ref) ?: return emptyList()
        val songs = catchingUnlessCancelled { JSONObject(body) }
            .getOrNull()
            ?.optJSONObject("result")
            ?.optJSONArray("songs")
            ?: return emptyList()
        data class SongHit(val id: Long, val title: String, val artist: String, val album: String, val dur: Int?)
        val hits = buildList {
            for (i in 0 until minOf(songs.length(), 6)) {
                val s = songs.optJSONObject(i) ?: continue
                val id = s.optLong("id", -1L).takeIf { it > 0L } ?: continue
                val arr = s.optJSONArray("artists")
                val artists = buildList {
                    if (arr != null) {
                        for (j in 0 until arr.length()) {
                            arr.optJSONObject(j)?.optString("name")?.takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }.joinToString(" / ")
                val durSec = s.optLong("duration", -1L).takeIf { it > 0L }?.let { (it / 1000L).toInt() }
                add(
                    SongHit(
                        id = id,
                        title = s.optString("name"),
                        artist = artists,
                        album = s.optJSONObject("album")?.optString("name").orEmpty(),
                        dur = durSec,
                    ),
                )
            }
        }
        if (hits.isEmpty()) return emptyList()
        val topHits = hits.sortedByDescending {
            LyricsMatchScorer.scoreCandidate(
                targetTitle = tTitle,
                targetArtist = tArtist,
                targetAlbum = tAlbum,
                targetDurationSec = tDur,
                candidateTitle = it.title,
                candidateArtist = it.artist,
                candidateAlbum = it.album,
                candidateDurationSec = it.dur,
                hasSynced = true,
                hasTranslation = false,
            )
        }.take(3)

        return coroutineScope {
            topHits.map { hit ->
                async {
                    val neDef = async {
                        catchingUnlessCancelled {
                            val lyricUrl = "https://music.163.com/api/song/lyric?id=${hit.id}&lv=-1&tv=-1&rv=-1&yv=-1"
                            val lBody = httpGet(lyricUrl, ref) ?: return@catchingUnlessCancelled null
                            val root = JSONObject(lBody)
                            val lrc = root.optJSONObject("lrc")?.optString("lyric")
                                ?.takeIf { it.isNotBlank() && it != "null" }
                            val tLrc = root.optJSONObject("tlyric")?.optString("lyric")
                                ?.takeIf { it.isNotBlank() && it != "null" }
                            val roma = root.optJSONObject("romalrc")?.optString("lyric")
                                ?.takeIf { it.isNotBlank() && it != "null" }
                            val yrc = root.optJSONObject("yrc")?.optString("lyric")
                                ?.takeIf { it.isNotBlank() && YRC_LINE_TAG_REGEX.containsMatchIn(it) }
                            if (lrc == null && yrc == null) null else arrayOf(lrc, tLrc, yrc, roma)
                        }.getOrNull()
                    }
                    val amllDef = async {
                        catchingUnlessCancelled {
                            val roughScore = LyricsMatchScorer.scoreCandidate(
                                targetTitle = tTitle,
                                targetArtist = tArtist,
                                targetAlbum = tAlbum,
                                targetDurationSec = tDur,
                                candidateTitle = hit.title,
                                candidateArtist = hit.artist,
                                candidateAlbum = hit.album,
                                candidateDurationSec = hit.dur,
                                hasSynced = false,
                                hasTranslation = false,
                            )
                            if (roughScore < 30) return@catchingUnlessCancelled null
                            val ttmlUrl = "https://cdn.jsdelivr.net/gh/amll-dev/amll-ttml-db@main/ncm-lyrics/${hit.id}.ttml"
                            httpGet(ttmlUrl)?.takeIf(TtmlLyrics::hasTimedParagraph)
                        }.getOrNull()
                    }
                    val neData = neDef.await()
                    val ttml = amllDef.await()
                    val lrc = neData?.get(0)
                    val tLrc = neData?.get(1)
                    val yrc = neData?.get(2)
                    val roma = neData?.get(3)
                    buildList {
                        if (ttml != null) {
                            val hasT = TtmlLyrics.hasTranslationTrack(ttml)
                            val hasR = TtmlLyrics.hasRomanizationTrack(ttml)
                            add(
                                OnlineLyricCandidate(
                                    id = "amll_ncm_${hit.id}",
                                    provider = OnlineLyricProvider.AMLL,
                                    title = hit.title,
                                    artist = hit.artist,
                                    album = hit.album,
                                    durationSec = hit.dur,
                                    syncedLyrics = lrc,
                                    translationLyrics = if (hasT) null else tLrc,
                                    wordLyrics = ttml,
                                    romanLyrics = if (hasR) null else roma,
                                    score = LyricsMatchScorer.scoreCandidate(
                                        targetTitle = tTitle,
                                        targetArtist = tArtist,
                                        targetAlbum = tAlbum,
                                        targetDurationSec = tDur,
                                        candidateTitle = hit.title,
                                        candidateArtist = hit.artist,
                                        candidateAlbum = hit.album,
                                        candidateDurationSec = hit.dur,
                                        hasSynced = true,
                                        hasTranslation = hasT || tLrc != null,
                                        hasWordTiming = true,
                                    ) + 4,
                                ),
                            )
                        }
                        if (lrc != null || yrc != null) {
                            val hasTime = yrc != null || lrc?.let { LRC_TIME_PREFIX_REGEX.containsMatchIn(it) } == true
                            add(
                                OnlineLyricCandidate(
                                    id = "netease_${hit.id}",
                                    provider = OnlineLyricProvider.NETEASE,
                                    title = hit.title,
                                    artist = hit.artist,
                                    album = hit.album,
                                    durationSec = hit.dur,
                                    syncedLyrics = if (hasTime) lrc else null,
                                    plainLyrics = if (!hasTime) lrc else null,
                                    translationLyrics = tLrc,
                                    wordLyrics = yrc,
                                    romanLyrics = roma,
                                    score = LyricsMatchScorer.scoreCandidate(
                                        targetTitle = tTitle,
                                        targetArtist = tArtist,
                                        targetAlbum = tAlbum,
                                        targetDurationSec = tDur,
                                        candidateTitle = hit.title,
                                        candidateArtist = hit.artist,
                                        candidateAlbum = hit.album,
                                        candidateDurationSec = hit.dur,
                                        hasSynced = hasTime,
                                        hasTranslation = tLrc != null,
                                        hasWordTiming = yrc != null,
                                    ),
                                ),
                            )
                        }
                    }
                }
            }.awaitAll().flatten()
        }
    }
}
