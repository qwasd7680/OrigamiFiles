package com.origami.files.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

internal fun selectScrapeTargets(
    groups: List<VideoLibraryGroup>,
    existing: Map<String, ScrapedVideoMetadata>,
    forceRefresh: Boolean,
    excludedKeys: Set<String> = emptySet(),
    recentlyMissed: (String) -> Boolean = { false },
): List<VideoLibraryGroup> = groups.filter { group ->
    if (group.key in excludedKeys) return@filter false
    val current = existing[group.key]
    current?.isManualMatch != true && (forceRefresh || (current == null && !recentlyMissed(group.key)))
}

internal data class VideoScrapeOutcome(
    val group: VideoLibraryGroup,
    val metadata: ScrapedVideoMetadata?,
    val retryable: Boolean = false,
)

/** Three workers pull from a shared cursor. Only the collector writes progress and cache state. */
internal fun scrapeOutcomes(
    targets: List<VideoLibraryGroup>,
    scrape: suspend (VideoLibraryGroup) -> ScrapedVideoMetadata?,
) = channelFlow {
    val next = AtomicInteger()
    repeat(minOf(3, targets.size)) {
        launch(Dispatchers.IO) {
            while (true) {
                currentCoroutineContext().ensureActive()
                val group = targets.getOrNull(next.getAndIncrement()) ?: break
                val result = try {
                    VideoScrapeOutcome(group, scrape(group))
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    VideoScrapeOutcome(group, null, retryable = true)
                }
                send(result)
            }
        }
    }
}
