package com.origami.files.media

import com.origami.files.data.FileItem
import com.origami.files.data.PlaybackByteCapture

internal const val MAX_TIMING_DURATION_MS = 900_000L

/** Optional observer of bytes already fetched by the player. */
internal interface RemoteTimingSession {
    val item: FileItem
    val capture: PlaybackByteCapture?
    var collecting: Boolean
    var ready: Boolean
    var loadedToEnd: Boolean
}
