package com.origami.files.data

/** One immutable index shared by the home rail, video browser and metadata jobs. */
class VideoCatalog(
    val videos: List<FileItem>,
    sidecars: List<FileItem>,
) {
    val groups = VideoLibraryGrouper.group(videos, sidecars)
    val byPath = buildMap {
        for (group in groups) for (video in group.videos) put(video.path, group)
    }
    // Build once on the first metadata request. Concurrent scrape workers share this snapshot.
    val sidecarIndex by lazy { VideoArtworkRef.SidecarIndex(sidecars) }
    private val sidecarsByDirectory by lazy { sidecars.groupBy(VideoLibraryGrouper::dirKeyFor) }

    fun sidecarsFor(group: VideoLibraryGroup): List<FileItem> {
        val folders = linkedSetOf(group.folderDirKey)
        group.videos.mapTo(folders, VideoLibraryGrouper::dirKeyFor)
        if (folders.size == 1) return sidecarsByDirectory[group.folderDirKey].orEmpty()
        return folders.flatMap { sidecarsByDirectory[it].orEmpty() }
    }

    fun groupsFor(source: List<FileItem>): List<VideoLibraryGroup> {
        if (source === videos || source == videos) return groups
        val visible = source.mapTo(hashSetOf()) { it.path }
        return groups.mapNotNull { group ->
            val subset = group.videos.filter { it.path in visible }
            when (subset.size) {
                0 -> null
                group.videos.size -> group
                else -> group.copy(
                    videos = subset,
                    coverItem = subset.first(),
                    totalBytes = subset.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                    seasons = subset.mapNotNull {
                        val folder = VideoLibraryGrouper.parentFolderNameOf(it)
                        VideoTitleParser.extractEpisodeForVideo(it.name, folder)?.season
                            ?: VideoTitleParser.extractSeasonFromFolderName(folder)
                    }.distinct().sorted().ifEmpty { listOf(1) },
                )
            }
        }
    }

    companion object {
        val EMPTY = VideoCatalog(emptyList(), emptyList())
    }
}
