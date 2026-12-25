package com.origami.files.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.charset.CharacterCodingException

internal class VideoMetadataScraper(
    private val readRemote: suspend (FileItem) -> String?,
    val providers: VideoMetadataProviders = VideoMetadataProviders(),
) {
    constructor(remoteFiles: RemoteFiles) : this(readRemote = { item ->
        val protocol = item.remoteProtocol ?: RemoteProtocol.SMB
        remoteFiles[protocol].readTextInMemory(
            requireNotNull(item.smbConnectionId),
            requireNotNull(item.smbRelativePath),
            maxBytes = 512 * 1024,
        ).getOrThrow().text
    })

    suspend fun scrapeGroup(
        group: VideoLibraryGroup,
        sidecars: List<FileItem>,
        config: VideoScrapeConfig,
    ): ScrapedVideoMetadata? = withContext(Dispatchers.IO) {
        val (sidecarPoster, sidecarBackdrop) = if (config.localNfoEnabled) {
            VideoArtworkRef.findSidecarArtwork(group, sidecars)
        } else {
            null to null
        }

        // 1. Try local / remote NFO first (instant, exact, works offline on Jellyfin/Emby/TMM libraries)
        if (config.localNfoEnabled) {
            val nfoMeta = readLocalNfoMetadata(group, sidecars, sidecarPoster, sidecarBackdrop)
            if (nfoMeta != null) {
                return@withContext nfoMeta
            }
        }

        if (group.query.skipAutoScrape) {
            // Even for skipped clips, preserve user-supplied sidecar poster if present
            if (sidecarPoster != null) {
                return@withContext ScrapedVideoMetadata(
                    targetKey = group.key,
                    provider = VideoMetadataProvider.LOCAL_NFO,
                    providerId = "sidecar",
                    mediaType = group.query.mediaTypeHint,
                    title = group.displayName,
                    posterRef = sidecarPoster,
                    backdropRef = sidecarBackdrop,
                    updatedAtMs = System.currentTimeMillis(),
                )
            }
            return@withContext null
        }

        // 2. Online auto-match across configured providers
        val result = providers.search(
            query = group.query.cleanTitle,
            year = group.query.year,
            mediaTypeFilter = null,
            preferredType = group.query.mediaTypeHint,
            isAnimeHint = group.query.isAnimeHint,
            config = config,
        )
        val best = result.candidates.firstOrNull { it.score >= VideoMatchScorer.AUTO_MATCH_MIN_SCORE }
        if (best != null) {
            val detailed = providers.fetchFullDetails(
                targetKey = group.key,
                candidate = best,
                neededSeasons = group.seasons,
                config = config,
                isManualMatch = false,
            )
            if (detailed != null) {
                return@withContext detailed.copy(
                    posterRef = detailed.posterRef ?: sidecarPoster,
                    backdropRef = detailed.backdropRef ?: sidecarBackdrop,
                )
            }
        }

        // An unavailable provider is not evidence that the title is missing.


        // 3. Fallback to local sidecar artwork if available
        if (sidecarPoster != null || sidecarBackdrop != null) {
            return@withContext ScrapedVideoMetadata(
                targetKey = group.key,
                provider = VideoMetadataProvider.LOCAL_NFO,
                providerId = "sidecar",
                mediaType = group.query.mediaTypeHint,
                title = group.displayName,
                year = group.query.year,
                posterRef = sidecarPoster,
                backdropRef = sidecarBackdrop,
                updatedAtMs = System.currentTimeMillis(),
            )
        }

        if (!result.complete) throw IOException("Incomplete metadata search")
        null
    }

    // ─── Local / Remote NFO Reader ───

    private suspend fun readLocalNfoMetadata(
        group: VideoLibraryGroup,
        sidecars: List<FileItem>,
        sidecarPoster: String?,
        sidecarBackdrop: String?,
    ): ScrapedVideoMetadata? {
        val mainNfoFile = VideoArtworkRef.findGroupNfoFile(group, sidecars) ?: return null
        val xml = readSmallTextFile(mainNfoFile) ?: return null
        val parsed = NfoMetadataParser.parse(xml) ?: return null
        if (group.isSeries && parsed.rootTag == "episodedetails") return null

        val episodes = linkedMapOf<String, ScrapedEpisodeInfo>()
        if (group.isSeries) {
            val epNfos = VideoArtworkRef.findEpisodeNfoFiles(group, sidecars)
            for ((video, nfoFile) in epNfos) {
                val epXml = try {
                    readSmallTextFile(nfoFile)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                } ?: continue
                val epParsed = NfoMetadataParser.parse(epXml) ?: continue
                val epKey = VideoTitleParser.extractEpisodeForVideo(
                    video.name,
                    VideoLibraryGrouper.parentFolderNameOf(video),
                )
                val season = epParsed.season ?: epKey?.season ?: 1
                val episode = epParsed.episode ?: epKey?.episode ?: continue
                val info = ScrapedEpisodeInfo(
                    season = season,
                    episode = episode,
                    title = epParsed.title,
                    overview = epParsed.overview,
                    stillRef = epParsed.posterUrl,
                    airDate = epParsed.airDate,
                    runtimeMinutes = epParsed.runtimeMinutes,
                    rating = epParsed.rating,
                )
                episodes[info.key] = info
            }
        }

        return ScrapedVideoMetadata(
            targetKey = group.key,
            provider = VideoMetadataProvider.LOCAL_NFO,
            providerId = parsed.tmdbId ?: mainNfoFile.name,
            mediaType = if (group.isSeries) VideoMediaType.TV else parsed.mediaType,
            title = parsed.title,
            originalTitle = parsed.originalTitle,
            year = parsed.year ?: group.query.year,
            rating = parsed.rating,
            genres = parsed.genres,
            overview = parsed.overview,
            posterRef = sidecarPoster ?: parsed.posterUrl,
            backdropRef = sidecarBackdrop ?: parsed.backdropUrl,
            runtimeMinutes = parsed.runtimeMinutes,
            cast = parsed.cast,
            seasonCount = group.seasons.size.takeIf { group.isSeries && it > 0 },
            episodes = episodes,
            updatedAtMs = System.currentTimeMillis(),
            isManualMatch = false,
        )
    }

    private suspend fun readSmallTextFile(item: FileItem): String? {
        if (item.sizeBytes > 512 * 1024L) return null
        return if (item.isRemoteSmb) {
            try {
                readRemote(item)
            } catch (_: IllegalArgumentException) {
                // Non-UTF-8 / binary scene .nfo files should gracefully fall through to online scraping.
                null
            } catch (_: CharacterCodingException) {
                null
            }
        } else {
            runCatching { File(item.path).takeIf { it.isFile && it.length() <= 512 * 1024L }?.readText(Charsets.UTF_8) }.getOrNull()
        }
    }
}
