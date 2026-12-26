package com.origami.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.i18n.AppLanguage
import com.origami.files.data.AppPreferences
import com.origami.files.data.AppUpdateState
import com.origami.files.data.PlaybackHistoryRetention
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    hasAllFilesAccess: Boolean,
    updateState: AppUpdateState,
    playbackHistoryCount: Int,
    currentLanguage: AppLanguage = AppLanguage.SYSTEM,
    onSelectLanguage: (AppLanguage) -> Unit = {},
    onOpenAppearance: () -> Unit,
    onTogglePlayerMode: (Boolean) -> Unit = {},
    onToggleFilterShortAudio: (Boolean) -> Unit = {},
    onToggleOnlineLyrics: (Boolean) -> Unit = {},
    onToggleStrictRubyRomanization: (Boolean) -> Unit = {},
    onOpenLyricTiming: () -> Unit = {},
    onOpenVideoScrapeSettings: () -> Unit = {},
    onManageMediaFolders: () -> Unit = {},
    onToggleShowHidden: (Boolean) -> Unit,
    onToggleGridView: () -> Unit,
    onToggleSmartNumericSort: (Boolean) -> Unit,
    onTogglePlaybackHistory: (Boolean) -> Unit,
    onSelectPlaybackHistoryRetention: (Int) -> Unit,
    onClearPlaybackHistory: () -> Unit,
    onToggleRootMode: (Boolean) -> Unit,
    onAddSmb: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onOpenTransfers: () -> Unit,
    onOpenAbout: () -> Unit,
    onCheckUpdate: () -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit = {},
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    var showRetentionSheet by remember { mutableStateOf(false) }
    var showLanguageSheet by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    val currentRetention = PlaybackHistoryRetention.fromDays(preferences.playbackHistoryRetentionDays)

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(
            top = AppSpace.space8,
            bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
        ),
    ) {
        item {
            Column(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space12),
            ) {
                Text(
                    text = stringResource(R.string.nav_settings),
                    style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
            }
        }

        item {
            ListSectionHeader(title = stringResource(R.string.settings_section_mode), topPadding = AppSpace.space8)
            GroupedListSection {
                PrismListRow(
                    title = stringResource(R.string.settings_player_mode_title),
                    subtitle = stringResource(
                        if (preferences.playerModeEnabled) R.string.settings_player_mode_sub_on
                        else R.string.settings_player_mode_sub_off,
                    ),
                    leadingIcon = Icons.Rounded.PlayCircle,
                    leadingPlateColor = scheme.primary,
                    trailing = {
                        Switch(
                            checked = preferences.playerModeEnabled,
                            onCheckedChange = onTogglePlayerMode,
                        )
                    },
                    onClick = { onTogglePlayerMode(!preferences.playerModeEnabled) },
                )
                if (preferences.playerModeEnabled) {
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.settings_media_folders_title),
                        subtitle = stringResource(R.string.settings_media_folders_sub, preferences.mediaLibraryFolders.size),
                        value = stringResource(R.string.player_manage_short),
                        leadingIcon = Icons.Rounded.FolderOpen,
                        leadingPlateColor = AppAccents.blue,
                        showChevron = true,
                        onClick = onManageMediaFolders,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.settings_filter_short_audio_title),
                        subtitle = stringResource(R.string.settings_filter_short_audio_sub),
                        leadingIcon = Icons.Rounded.FilterList,
                        leadingPlateColor = AppAccents.teal,
                        trailing = {
                            Switch(
                                checked = preferences.playerFilterShortAudio,
                                onCheckedChange = onToggleFilterShortAudio,
                            )
                        },
                        onClick = { onToggleFilterShortAudio(!preferences.playerFilterShortAudio) },
                    )
                }
            }
        }

        item {
            ListSectionHeader(title = stringResource(R.string.settings_section_personalization))
            GroupedListSection {
                PrismListRow(
                    title = stringResource(R.string.settings_appearance_title),
                    subtitle = stringResource(
                        R.string.settings_appearance_subtitle,
                        stringResource(preferences.themeSettings.themeMode.labelRes),
                        stringResource(preferences.themeSettings.colorStyle.labelRes),
                        stringResource(preferences.themeSettings.liquidGlass.labelRes),
                    ),
                    leadingIcon = Icons.Rounded.ColorLens,
                    leadingPlateColor = scheme.primary,
                    showChevron = true,
                    onClick = onOpenAppearance,
                )
                ListRowDivider()
                PrismListRow(
                    title = stringResource(R.string.language_title),
                    subtitle = stringResource(R.string.language_subtitle),
                    value = currentLanguage.nativeName ?: stringResource(R.string.language_follow_system),
                    leadingIcon = Icons.Rounded.Language,
                    leadingPlateColor = AppAccents.indigo,
                    showChevron = true,
                    onClick = { showLanguageSheet = true },
                )
            }
        }

        item {
            ListSectionHeader(title = stringResource(R.string.settings_section_browsing))
            GroupedListSection {
                if (!preferences.playerModeEnabled) {
                    PrismListRow(
                        title = stringResource(R.string.settings_show_hidden_title),
                        subtitle = stringResource(R.string.settings_show_hidden_sub),
                        leadingIcon = Icons.Rounded.VisibilityOff,
                        leadingPlateColor = AppAccents.indigo,
                        trailing = {
                            Switch(
                                checked = preferences.showHiddenFiles,
                                onCheckedChange = onToggleShowHidden,
                            )
                        },
                        onClick = { onToggleShowHidden(!preferences.showHiddenFiles) },
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.settings_grid_view_title),
                        subtitle = stringResource(R.string.settings_grid_view_sub),
                        leadingIcon = Icons.Rounded.GridView,
                        leadingPlateColor = AppAccents.green,
                        trailing = {
                            Switch(
                                checked = preferences.gridViewEnabled,
                                onCheckedChange = { onToggleGridView() },
                            )
                        },
                        onClick = onToggleGridView,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                }
                PrismListRow(
                    title = stringResource(R.string.settings_smart_sort_title),
                    subtitle = stringResource(R.string.settings_smart_sort_sub),
                    leadingIcon = Icons.Rounded.FormatListNumbered,
                    leadingPlateColor = AppAccents.teal,
                    trailing = {
                        Switch(
                            checked = preferences.smartNumericSort,
                            onCheckedChange = onToggleSmartNumericSort,
                        )
                    },
                    onClick = { onToggleSmartNumericSort(!preferences.smartNumericSort) },
                )
                if (!preferences.playerModeEnabled) {
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.settings_transfers_title),
                        subtitle = stringResource(R.string.settings_transfers_sub),
                        leadingIcon = Icons.Rounded.SwapVert,
                        leadingPlateColor = AppAccents.orange,
                        showChevron = true,
                        onClick = onOpenTransfers,
                    )
                }
            }
        }

        item {
            ListSectionHeader(title = stringResource(R.string.settings_section_playback))
            GroupedListSection {
                PrismListRow(
                    title = stringResource(R.string.settings_history_title),
                    subtitle = stringResource(R.string.settings_history_sub),
                    leadingIcon = Icons.Rounded.History,
                    leadingPlateColor = AppAccents.purple,
                    trailing = {
                        Switch(
                            checked = preferences.playbackHistoryEnabled,
                            onCheckedChange = onTogglePlaybackHistory,
                        )
                    },
                    onClick = { onTogglePlaybackHistory(!preferences.playbackHistoryEnabled) },
                )
                ListRowDivider()
                PrismListRow(
                    title = stringResource(R.string.settings_online_lyrics_title),
                    subtitle = stringResource(R.string.settings_online_lyrics_sub),
                    leadingIcon = Icons.Rounded.Lyrics,
                    leadingPlateColor = AppAccents.purple,
                    trailing = {
                        Switch(
                            checked = preferences.onlineLyricsEnabled,
                            onCheckedChange = onToggleOnlineLyrics,
                        )
                    },
                    onClick = { onToggleOnlineLyrics(!preferences.onlineLyricsEnabled) },
                )
                ListRowDivider()
                PrismListRow(
                    title = stringResource(R.string.settings_strict_ruby_title),
                    subtitle = stringResource(R.string.settings_strict_ruby_sub),
                    leadingIcon = Icons.Rounded.Translate,
                    leadingPlateColor = AppAccents.indigo,
                    trailing = {
                        Switch(
                            checked = preferences.strictRubyRomanization,
                            onCheckedChange = onToggleStrictRubyRomanization,
                        )
                    },
                    onClick = { onToggleStrictRubyRomanization(!preferences.strictRubyRomanization) },
                )
                ListRowDivider()
                PrismListRow(
                    title = stringResource(R.string.timing_title),
                    subtitle = stringResource(
                        if (preferences.autoLyricTiming) R.string.timing_settings_sub_on
                        else R.string.timing_settings_sub_off,
                    ),
                    value = stringResource(
                        if (preferences.autoLyricTiming) R.string.timing_state_on
                        else R.string.timing_state_off,
                    ),
                    leadingIcon = Icons.Rounded.GraphicEq,
                    leadingPlateColor = AppAccents.teal,
                    showChevron = true,
                    onClick = onOpenLyricTiming,
                )
                ListRowDivider()
                val scrapeCfg = preferences.videoScrapeConfig
                val activeSources = buildList {
                    if (scrapeCfg.hasTmdbKey) add("TMDB")
                    if (scrapeCfg.bangumiEnabled) add("Bangumi")
                    if (scrapeCfg.tvmazeEnabled) add("TVMaze")
                    if (scrapeCfg.localNfoEnabled) add("NFO")
                }
                PrismListRow(
                    title = stringResource(R.string.video_scrape_settings_title),
                    subtitle = if (!scrapeCfg.enabled) {
                        stringResource(R.string.video_scrape_settings_sub_off)
                    } else {
                        stringResource(R.string.video_scrape_settings_sub_on, activeSources.joinToString(" / ").ifBlank { "-" })
                    },
                    value = if (scrapeCfg.enabled) {
                        stringResource(
                            if (scrapeCfg.hasTmdbKey) R.string.video_scrape_settings_val_tmdb
                            else R.string.video_scrape_settings_val_free,
                        )
                    } else null,
                    leadingIcon = Icons.Rounded.AutoAwesome,
                    leadingPlateColor = AppAccents.blue,
                    showChevron = true,
                    onClick = onOpenVideoScrapeSettings,
                )
                ListRowDivider()
                PrismListRow(
                    title = stringResource(R.string.settings_retention_title),
                    subtitle = stringResource(
                        if (preferences.playbackHistoryEnabled) R.string.settings_retention_sub_on
                        else R.string.settings_retention_sub_off,
                    ),
                    value = stringResource(currentRetention.labelRes),
                    leadingIcon = Icons.Rounded.Schedule,
                    leadingPlateColor = AppAccents.teal,
                    showChevron = true,
                    onClick = { showRetentionSheet = true },
                )
                ListRowDivider()
                PrismListRow(
                    title = stringResource(R.string.settings_clear_history_title),
                    subtitle = if (playbackHistoryCount > 0) {
                        stringResource(R.string.settings_clear_history_sub_count, playbackHistoryCount)
                    } else {
                        stringResource(R.string.settings_clear_history_sub_empty)
                    },
                    value = if (playbackHistoryCount > 0) stringResource(R.string.common_clear) else null,
                    leadingIcon = Icons.Rounded.DeleteSweep,
                    leadingPlateColor = if (playbackHistoryCount > 0) AppTheme.status.warning else AppAccents.gray,
                    onClick = {
                        if (playbackHistoryCount > 0) showClearHistoryDialog = true
                    },
                )
            }
        }

        item {
            ListSectionHeader(title = stringResource(R.string.settings_section_storage))
            GroupedListSection {
                PrismListRow(
                    title = stringResource(R.string.settings_all_files_title),
                    subtitle = stringResource(if (hasAllFilesAccess) R.string.settings_all_files_sub_on else R.string.settings_all_files_sub_off),
                    value = stringResource(if (hasAllFilesAccess) R.string.settings_all_files_val_on else R.string.settings_all_files_val_off),
                    leadingIcon = Icons.Rounded.Security,
                    leadingPlateColor = if (hasAllFilesAccess) AppTheme.status.success else AppTheme.status.warning,
                    showChevron = !hasAllFilesAccess,
                    onClick = onRequestStoragePermission,
                )
                if (!preferences.playerModeEnabled) {
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.settings_root_title),
                        subtitle = stringResource(if (preferences.rootModeEnabled) R.string.settings_root_sub_on else R.string.settings_root_sub_off),
                        leadingIcon = Icons.Rounded.AdminPanelSettings,
                        leadingPlateColor = if (preferences.rootModeEnabled) AppTheme.status.warning else AppAccents.gray,
                        trailing = {
                            Switch(
                                checked = preferences.rootModeEnabled,
                                onCheckedChange = onToggleRootMode,
                            )
                        },
                        onClick = { onToggleRootMode(!preferences.rootModeEnabled) },
                    )
                }
                ListRowDivider()
                PrismListRow(
                    title = stringResource(R.string.settings_remote_title),
                    subtitle = stringResource(R.string.settings_remote_sub, preferences.smbConnections.size),
                    value = stringResource(R.string.common_add),
                    leadingIcon = Icons.Rounded.Dns,
                    leadingPlateColor = AppAccents.blue,
                    showChevron = true,
                    onClick = onAddSmb,
                )
            }
        }

        item {
            ListSectionHeader(title = stringResource(R.string.settings_section_about))
            GroupedListSection {
                PrismListRow(
                    title = if (preferences.playerModeEnabled) stringResource(R.string.player_app_name) else "Origami Files",
                    subtitle = stringResource(if (preferences.playerModeEnabled) R.string.player_about_tagline else R.string.settings_about_tagline),
                    value = "v${BuildConfig.VERSION_NAME}",
                    leadingIcon = Icons.Rounded.Info,
                    leadingPlateColor = AppAccents.gray,
                    showChevron = true,
                    onClick = onOpenAbout,
                )
                ListRowDivider()
                val updateSubtitle = when (updateState) {
                    AppUpdateState.Idle -> stringResource(R.string.settings_update_idle)
                    AppUpdateState.Checking -> stringResource(R.string.settings_update_checking)
                    is AppUpdateState.UpToDate -> stringResource(R.string.settings_update_uptodate, updateState.latestTag ?: "v${updateState.currentVersion}")
                    is AppUpdateState.NoReleaseYet -> stringResource(R.string.settings_update_none)
                    is AppUpdateState.UpdateAvailable -> stringResource(R.string.settings_update_avail, updateState.release.tagName)
                    is AppUpdateState.Downloading -> stringResource(R.string.settings_update_downloading, (updateState.progress * 100).toInt())
                    is AppUpdateState.ReadyToInstall -> stringResource(R.string.settings_update_ready, updateState.release.tagName)
                    is AppUpdateState.Error -> updateState.message
                }
                val updateValue = when (updateState) {
                    AppUpdateState.Idle -> stringResource(R.string.settings_update_val_check)
                    AppUpdateState.Checking -> stringResource(R.string.settings_update_val_checking)
                    is AppUpdateState.UpToDate -> stringResource(R.string.settings_update_val_latest)
                    is AppUpdateState.NoReleaseYet -> stringResource(R.string.settings_update_val_none)
                    is AppUpdateState.UpdateAvailable -> updateState.release.tagName
                    is AppUpdateState.Downloading -> "${(updateState.progress * 100).toInt()}%"
                    is AppUpdateState.ReadyToInstall -> stringResource(R.string.settings_update_val_install)
                    is AppUpdateState.Error -> stringResource(R.string.common_retry)
                }
                val updateTint = when (updateState) {
                    is AppUpdateState.UpdateAvailable, is AppUpdateState.ReadyToInstall -> AppTheme.status.success
                    is AppUpdateState.Error -> AppTheme.status.warning
                    else -> scheme.primary
                }
                PrismListRow(
                    title = stringResource(R.string.settings_update_title),
                    subtitle = updateSubtitle,
                    value = updateValue,
                    leadingIcon = Icons.Rounded.SystemUpdate,
                    leadingPlateColor = updateTint,
                    showChevron = true,
                    onClick = {
                        when (updateState) {
                            is AppUpdateState.UpdateAvailable,
                            is AppUpdateState.Downloading,
                            is AppUpdateState.ReadyToInstall,
                            -> onOpenAbout()
                            else -> onCheckUpdate()
                        }
                    },
                )
                ListRowDivider()
                PrismListRow(
                    title = stringResource(R.string.settings_auto_update_title),
                    subtitle = stringResource(R.string.settings_auto_update_sub),
                    leadingIcon = Icons.Rounded.Schedule,
                    leadingPlateColor = AppAccents.blue,
                    trailing = {
                        Switch(
                            checked = preferences.autoCheckUpdates,
                            onCheckedChange = onToggleAutoCheckUpdates,
                        )
                    },
                    onClick = { onToggleAutoCheckUpdates(!preferences.autoCheckUpdates) },
                )
            }
            Spacer(Modifier.height(AppSpace.space16))
        }
    }

    if (showLanguageSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLanguageSheet = false },
            containerColor = currentSurfaceColor(SurfaceLevel.CARD),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = AppSpace.space24),
            ) {
                Text(
                    text = stringResource(R.string.language_title),
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    modifier = Modifier.padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space12),
                )
                GroupedListSection {
                    AppLanguage.entries.forEachIndexed { idx, lang ->
                        if (idx > 0) ListRowDivider(hasLeadingIcon = false)
                        val selected = lang == currentLanguage
                        val title = lang.nativeName ?: stringResource(R.string.language_follow_system)
                        val subtitle = if (lang == AppLanguage.SYSTEM) {
                            stringResource(R.string.language_follow_system_desc)
                        } else null
                        PrismListRow(
                            title = title,
                            subtitle = subtitle,
                            trailing = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = stringResource(R.string.common_selected),
                                        tint = scheme.primary,
                                    )
                                }
                            } else null,
                            onClick = {
                                showLanguageSheet = false
                                onSelectLanguage(lang)
                            },
                        )
                    }
                }
            }
        }
    }

    if (showRetentionSheet) {
        ModalBottomSheet(
            onDismissRequest = { showRetentionSheet = false },
            containerColor = currentSurfaceColor(SurfaceLevel.CARD),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = AppSpace.space24),
            ) {
                Text(
                    text = stringResource(R.string.settings_retention_title),
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    modifier = Modifier.padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space12),
                )
                GroupedListSection {
                    PlaybackHistoryRetention.entries.forEachIndexed { idx, option ->
                        if (idx > 0) ListRowDivider(hasLeadingIcon = false)
                        val selected = option == currentRetention
                        PrismListRow(
                            title = stringResource(option.labelRes),
                            subtitle = when (option) {
                                PlaybackHistoryRetention.FOREVER -> stringResource(R.string.settings_retention_desc_forever)
                                else -> stringResource(R.string.settings_retention_desc_days, option.days)
                            },
                            trailing = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = stringResource(R.string.common_selected),
                                        tint = scheme.primary,
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                onSelectPlaybackHistoryRetention(option.days)
                                showRetentionSheet = false
                            },
                        )
                    }
                }
            }
        }
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            shape = AppShapes.Card,
            title = { Text(stringResource(R.string.settings_clear_history_title)) },
            text = { Text(stringResource(R.string.settings_clear_history_dialog, playbackHistoryCount)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearHistoryDialog = false
                        onClearPlaybackHistory()
                    },
                ) {
                    Text(stringResource(R.string.common_clear), color = AppTheme.status.destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}
