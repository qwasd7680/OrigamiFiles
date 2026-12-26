package com.origami.files.ui.screens.preview

import android.content.Context
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.ParsedLyrics
import com.origami.files.media.alignment.AlignmentStage
import com.origami.files.media.alignment.OnDeviceAlignment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

internal class LyricTimingControl(
    val lyrics: ParsedLyrics,
    val label: String,
    val onClick: () -> Unit,
)

/** Keep the source immutable. Switching tracks or lyric providers cancels the previous analysis. */
@Composable
internal fun rememberLyricTiming(
    track: FileItem,
    source: ParsedLyrics,
    durationMs: Long,
): LyricTimingControl? {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { context.getSharedPreferences("lyric_timing", Context.MODE_PRIVATE) }
    var enabled by remember(prefs) { mutableStateOf(prefs.getBoolean("auto", false)) }
    val eligible = !track.isRemoteSmb && !track.isVirtualZipEntry && !track.isRootProtected &&
        track.path.startsWith('/') && durationMs <= 900_000L && !source.hasWordTiming &&
        source.lines.size in 2..2000
    if (!eligible && !enabled) return null
    var dialog by remember(track.path, source) { mutableStateOf(false) }
    var retry by remember(track.path, source) { mutableIntStateOf(0) }
    var aligned by remember(track.path, source, enabled, eligible) { mutableStateOf<ParsedLyrics?>(null) }
    var stage by remember(track.path, source, enabled, eligible) { mutableStateOf(AlignmentStage.IDLE) }

    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var importFailed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        importFailed = false
        scope.launch {
            try {
                OnDeviceAlignment.importOffline(context) { context.contentResolver.openInputStream(uri) }
                enabled = true
                prefs.edit().putBoolean("auto", true).apply()
                retry++
                dialog = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("LyricAlignment", "Cannot import package", error)
                importFailed = true
            } finally {
                importing = false
            }
        }
    }

    LaunchedEffect(track.path, source, eligible, enabled, retry) {
        if (!enabled || !eligible) return@LaunchedEffect
        stage = AlignmentStage.ANALYZING
        delay(650) // Skip transient tracks and allow online lyrics to settle.
        try {
            val result = OnDeviceAlignment.align(context, File(track.path), source) { stage = it }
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

    val status = when (stage) {
        AlignmentStage.IDLE -> if (enabled) R.string.timing_on else R.string.timing_action
        AlignmentStage.INSTALLING -> R.string.timing_installing
        AlignmentStage.ANALYZING -> R.string.timing_analyzing
        AlignmentStage.ALIGNED -> R.string.timing_aligned
        AlignmentStage.UNMATCHED -> R.string.timing_unmatched
        AlignmentStage.UNSUPPORTED -> R.string.timing_unsupported
        AlignmentStage.FAILED -> R.string.timing_failed
    }
    if (dialog) {
        AlertDialog(
            onDismissRequest = { if (!importing) dialog = false },
            title = { Text(stringResource(R.string.timing_title)) },
            text = {
                Column {
                    if (enabled) {
                        Text(stringResource(if (!eligible) R.string.timing_skipped else status))
                        Spacer(Modifier.height(12.dp))
                    }
                    Text(stringResource(R.string.timing_description))
                    if (importFailed) Text(stringResource(R.string.timing_bad_zip))
                    if (eligible && stage != AlignmentStage.UNSUPPORTED && stage != AlignmentStage.ANALYZING &&
                        stage != AlignmentStage.INSTALLING && stage != AlignmentStage.ALIGNED) {
                        TextButton(
                            onClick = { picker.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
                            enabled = !importing,
                        ) {
                            Text(stringResource(if (importing) R.string.timing_importing else R.string.timing_import))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !importing, onClick = {
                    enabled = !enabled
                    prefs.edit().putBoolean("auto", enabled).apply()
                    dialog = false
                }) {
                    Text(stringResource(if (enabled) R.string.timing_disable else R.string.timing_enable))
                }
            },
            dismissButton = {
                val canRetry = stage == AlignmentStage.FAILED
                TextButton(enabled = !importing, onClick = {
                    if (canRetry) retry++
                    dialog = false
                }) {
                    Text(stringResource(if (canRetry) R.string.timing_retry else R.string.common_cancel))
                }
            },
        )
    }
    val label = stringResource(status)
    return remember(aligned, source, label, track.path) {
        LyricTimingControl(aligned ?: source, label) { dialog = true }
    }
}
