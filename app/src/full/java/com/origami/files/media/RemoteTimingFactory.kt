package com.origami.files.media

import com.origami.files.data.ChunkBlockCache
import com.origami.files.data.FileItem
import com.origami.files.data.PrebufferHeadCache
import com.origami.files.media.alignment.MAX_REMOTE_AUDIO_BYTES
import com.origami.files.media.alignment.RemoteAlignmentAudio

internal fun createRemoteTiming(
    item: FileItem,
    heads: PrebufferHeadCache,
    chunks: ChunkBlockCache,
    enabled: Boolean,
): RemoteTimingSession? {
    if (!item.isRemoteSmb || item.sizeBytes !in 1..MAX_REMOTE_AUDIO_BYTES ||
        item.smbConnectionId == null || item.smbRelativePath == null
    ) return null
    return RemoteAlignmentAudio(item, heads, chunks).apply {
        collecting = enabled && (item.durationMs == null || item.durationMs <= MAX_TIMING_DURATION_MS)
    }
}
