package com.origami.files.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.R
import com.origami.files.data.AppCacheCleaner
import com.origami.files.data.BannerTone
import com.origami.files.data.CacheGroup
import com.origami.files.data.CacheInventory
import com.origami.files.data.FileFormatters.formatBytes
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class CacheCleanupController(
    private val scope: CoroutineScope,
    private val cleaner: AppCacheCleaner,
    private val showBanner: (String, BannerTone) -> Unit,
) {
    private val busy = MutableStateFlow(false)
    val clearing = busy.asStateFlow()

    suspend fun scan() = catchingUnlessCancelled { cleaner.scan() }

    // The confirmed job survives closing Settings. Scans belong only to the visible row.
    fun clear(snapshot: CacheInventory, selected: Set<CacheGroup>) {
        if (selected.isEmpty() || !busy.compareAndSet(false, true)) return
        scope.launch {
            try {
                catchingUnlessCancelled { cleaner.clear(snapshot, selected) }
                    .onSuccess {
                        val size = formatBytes(it.bytes)
                        if (it.skipped > 0) {
                            showBanner(AppStrings.get(R.string.cache_partial, size, it.skipped), BannerTone.WARNING)
                        } else {
                            showBanner(AppStrings.get(R.string.cache_done, size), BannerTone.SUCCESS)
                        }
                    }
                    .onFailure { showBanner(AppStrings.get(R.string.cache_failed), BannerTone.ERROR) }
            } finally {
                busy.value = false
            }
        }
    }
}

@Composable
internal fun CacheCleanupRow(controller: CacheCleanupController) {
    val clearing by controller.clearing.collectAsStateWithLifecycle()
    var open by remember(controller) { mutableStateOf(false) }
    var scan by remember(controller) { mutableStateOf<Result<CacheInventory>?>(null) }
    LaunchedEffect(controller, clearing, open) {
        if (!clearing) scan = controller.scan()
    }
    val snapshot = scan?.getOrNull()
    val title = stringResource(R.string.cache_cleanup)
    val inspect = {
        scan = null
        open = true
    }
    PrismListRow(
        title = title,
        titleMaxLines = 2,
        value = when {
            clearing -> stringResource(R.string.cache_clearing)
            snapshot != null -> formatBytes(snapshot.total)
            scan == null -> stringResource(R.string.cache_scanning)
            else -> stringResource(R.string.common_retry)
        },
        leadingIcon = Icons.Rounded.DeleteSweep,
        leadingPlateColor = AppAccents.teal,
        showChevron = !clearing,
        onClick = if (clearing) null else inspect,
    )
    if (!open) return
    val groups = snapshot?.sizes.orEmpty()
    var selected by remember(snapshot) {
        mutableStateOf(groups.keys - setOf(CacheGroup.TIMINGS, CacheGroup.LYRICS))
    }
    val close = { open = false }
    AlertDialog(
        onDismissRequest = close,
        shape = AppShapes.Card,
        title = { Text(title, style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                when {
                    scan == null -> {
                        Text(stringResource(R.string.cache_scanning))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    snapshot == null -> Text(stringResource(R.string.cache_failed))
                    groups.isEmpty() && snapshot.unreadable == 0 -> Text(stringResource(R.string.cache_empty))
                    else -> {
                        Text(stringResource(R.string.cache_retained))
                        for (group in CacheGroup.entries) {
                            val size = groups[group] ?: continue
                            val checked = group in selected
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = AppTheme.spacing.minTouchTarget)
                                    .toggleable(checked, role = Role.Checkbox) { enabled ->
                                        selected = if (enabled) selected + group else selected - group
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Text(
                                    stringResource(group.label),
                                    Modifier.weight(1f),
                                    style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                )
                                Text(formatBytes(size), color = AppTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (CacheGroup.TIMINGS in selected || CacheGroup.LYRICS in selected) {
                            Text(stringResource(R.string.cache_lyrics_note), color = AppTheme.status.warning)
                        }
                        if (snapshot.unreadable > 0) Text(stringResource(R.string.cache_unreadable))
                    }
                }
            }
        },
        confirmButton = {
            if (snapshot != null && groups.isNotEmpty()) {
                Button(
                    onClick = {
                        controller.clear(snapshot, selected)
                        scan = null
                        close()
                    },
                    enabled = selected.isNotEmpty() && !clearing,
                ) {
                    Text(stringResource(R.string.cache_confirm, formatBytes(selected.sumOf { groups.getValue(it) })))
                }
            } else {
                TextButton(onClick = close) { Text(stringResource(R.string.common_close)) }
            }
        },
        dismissButton = {
            if (groups.isNotEmpty()) TextButton(onClick = close) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

private val CacheGroup.label: Int get() = when (this) {
    CacheGroup.PREVIEWS -> R.string.cache_previews
    CacheGroup.IMAGES -> R.string.cache_images
    CacheGroup.LYRICS -> R.string.cache_lyrics
    CacheGroup.TIMINGS -> R.string.cache_timings
    CacheGroup.UPDATES -> R.string.cache_updates
}
