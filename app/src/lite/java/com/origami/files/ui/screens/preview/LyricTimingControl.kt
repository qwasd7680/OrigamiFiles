package com.origami.files.ui.screens.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.origami.files.data.FileItem
import com.origami.files.data.ParsedLyrics
import com.origami.files.media.RemoteTimingSession

@Composable
internal fun rememberLyricTiming(
    track: FileItem,
    source: ParsedLyrics,
    durationMs: Long,
    enabled: Boolean,
    session: RemoteTimingSession? = null,
): LyricTimingState = remember(source) { LyricTimingState(source, null) }
