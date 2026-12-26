package com.origami.files.ui.screens.preview

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.ParsedLyrics
import com.origami.files.media.alignment.AlignmentStage
import com.origami.files.media.alignment.OnDeviceAlignment
import com.origami.files.media.alignment.RemoteAlignmentAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File

internal data class LyricTimingState(
    val lyrics: ParsedLyrics,
    val statusLabel: String?,
)

/**
 * Headless on-device lyric timing driver controlled from Settings ([LyricTimingScreen]).
 * Keeps the original lyrics immutable; turning the setting off or switching tracks cancels
 * in-flight analysis and restores the source immediately.
 */
@Composable
internal fun rememberLyricTiming(
    track: FileItem,
    source: ParsedLyrics,
    durationMs: Long,
    enabled: Boolean,
    remote: RemoteAlignmentAudio? = null,
): LyricTimingState {
    val context = LocalContext.current.applicationContext
    val readable = if (track.isRemoteSmb) remote != null else track.path.startsWith('/')
    val eligible = readable && !track.isVirtualZipEntry && !track.isRootProtected &&
        durationMs <= OnDeviceAlignment.MAX_DURATION_MS && !source.hasWordTiming && source.lines.size in 2..2000
    val capture = enabled && durationMs <= OnDeviceAlignment.MAX_DURATION_MS && !source.hasWordTiming
    LaunchedEffect(remote, capture) {
        remote?.collecting = capture
    }

    var aligned by remember(track.path, source, enabled, eligible, remote) { mutableStateOf<ParsedLyrics?>(null) }
    var stage by remember(track.path, source, enabled, eligible, remote) { mutableStateOf(AlignmentStage.IDLE) }

    LaunchedEffect(track.path, source, eligible, enabled, remote) {
        if (!enabled || !eligible) return@LaunchedEffect
        stage = if (remote != null) AlignmentStage.WAITING else AlignmentStage.ANALYZING
        delay(650) // Skip transient tracks and allow online lyrics to settle.
        try {
            val result = if (remote != null) {
                OnDeviceAlignment.alignRemote(context, remote, source) { stage = it }
            } else {
                OnDeviceAlignment.align(context, File(track.path), source) { stage = it }
            }
            aligned = result
            if (stage != AlignmentStage.UNSUPPORTED) {
                stage = if (result == null) AlignmentStage.UNMATCHED else AlignmentStage.ALIGNED
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("LyricAlignment", "Could not align track", error)
            stage = AlignmentStage.FAILED
        } catch (error: LinkageError) {
            Log.w("LyricAlignment", "Runtime unavailable", error)
            stage = AlignmentStage.UNSUPPORTED
        }
    }

    val statusRes = if (!enabled || !eligible) {
        null
    } else {
        when (stage) {
            AlignmentStage.WAITING -> R.string.timing_waiting
            AlignmentStage.INSTALLING -> R.string.timing_installing
            AlignmentStage.ANALYZING -> R.string.timing_analyzing
            AlignmentStage.FAILED -> R.string.timing_failed
            AlignmentStage.IDLE,
            AlignmentStage.ALIGNED,
            AlignmentStage.UNMATCHED,
            AlignmentStage.UNSUPPORTED,
            -> null
        }
    }
    val statusLabel = statusRes?.let { stringResource(it) }
    return remember(aligned, source, statusLabel) {
        LyricTimingState(aligned ?: source, statusLabel)
    }
}
