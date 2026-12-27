package com.origami.files.data

import java.io.File
import java.io.IOException
import java.nio.charset.CharacterCodingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class VideoMetadataScraper(
    private val readRemote: suspend (FileItem) -> String?,
    val providers: VideoMetadataProviders = VideoMetadataProviders(),
) {
    constructor(remoteFiles: RemoteFiles) : this(readRemote = { item ->
        remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB].readTextInMemory(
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
        if (config.localNfoEnabled) {
            readLocalNfoMetadata(group, sidecars, sidecarPoster, sidecarBackdrop)?.let { return@withContext it }
        }

        fun sidecarOnly() = ScrapedVideoMetadata(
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
        if (group.query.skipAutoScrape) return@withContext sidecarPoster?.let { sidecarOnly() }

        val result = providers.search(
            group.query.cleanTitle,
            group.query.year,
            null,
            group.query.mediaTypeHint,
            group.query.isAnimeHint,
            config,
        )
        result.candidates.firstOrNull { it.score >= VideoMatchScorer.AUTO_MATCH_MIN_SCORE }?.let { best ->
            providers.fetchFullDetails(group.key, best, group.seasons, config, isManualMatch = false)?.let { detailed ->
                return@withContext detailed.copy(
                    posterRef = detailed.posterRef ?: sidecarPoster,
                    backdropRef = detailed.backdropRef ?: sidecarBackdrop,
                )
            }
        }
        if (sidecarPoster != null || sidecarBackdrop != null) return@withContext sidecarOnly()
        if (!result.complete) throw IOException("Incomplete metadata search")
        null
    }

    private suspend fun readLocalNfoMetadata(
        group: VideoLibraryGroup,
        sidecars: List<FileItem>,
        sidecarPoster: String?,
        sidecarBackdrop: String?,
    ): ScrapedVideoMetadata? {
        val mainNfoFile = VideoArtworkRef.findGroupNfoFile(group, sidecars) ?: return null
        val parsed = readSmallTextFile(mainNfoFile)?.let(NfoMetadataParser::parse) ?: return null
        if (group.isSeries && parsed.rootTag == "episodedetails") return null

        val episodes = linkedMapOf<String, ScrapedEpisodeInfo>()
        if (group.isSeries) {
            for ((video, nfoFile) in VideoArtworkRef.findEpisodeNfoFiles(group, sidecars)) {
                val epXml = try {
                    readSmallTextFile(nfoFile)
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    null
                } ?: continue
                val epParsed = NfoMetadataParser.parse(epXml) ?: continue
                val epKey = VideoTitleParser.extractEpisodeForVideo(
                    video.name,
                    VideoLibraryGrouper.parentFolderNameOf(video),
                )
                val info = ScrapedEpisodeInfo(
                    season = epParsed.season ?: epKey?.season ?: 1,
                    episode = epParsed.episode ?: epKey?.episode ?: continue,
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
                null
            } catch (_: CharacterCodingException) {
                null
            }
        } else {
            runCatching {
                File(item.path).takeIf { it.isFile && it.length() <= 512 * 1024L }?.readText(Charsets.UTF_8)
            }.getOrNull()
        }
    }
}
