package com.origami.files.media

import com.origami.files.data.ChunkBlockCache
import com.origami.files.data.FileItem
import com.origami.files.data.PrebufferHeadCache

internal fun createRemoteTiming(
    item: FileItem,
    heads: PrebufferHeadCache,
    chunks: ChunkBlockCache,
    enabled: Boolean,
): RemoteTimingSession? = null
