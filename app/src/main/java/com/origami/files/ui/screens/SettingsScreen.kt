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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.AppUpdateState
import com.origami.files.data.PlaybackHistoryRetention
import com.origami.files.i18n.AppLanguage
import com.origami.files.ui.components.ConfirmDeleteDialog
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.PrismSwitchRow
import com.origami.files.ui.components.sheetVerticalScroll
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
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
    val retention = PlaybackHistoryRetention.fromDays(preferences.playbackHistoryRetentionDays)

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
        item(key = "title") {
            Text(
                text = stringResource(R.string.nav_settings),
                style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space12),
            )
        }
        item(key = "mode") {
            ListSectionHeader(stringResource(R.string.settings_section_mode), topPadding = AppSpace.space8)
            GroupedListSection {
                PrismSwitchRow(
                    title = stringResource(R.string.settings_player_mode_title),
                    checked = preferences.playerModeEnabled,
                    onCheckedChange = onTogglePlayerMode,
                    subtitle = stringResource(
                        if (preferences.playerModeEnabled) {
                            R.string.settings_player_mode_sub_on
                        } else {
                            R.string.settings_player_mode_sub_off
                        },
                    ),
                    leadingIcon = Icons.Rounded.PlayCircle,
                    leadingPlateColor = scheme.primary,
                )
                if (preferences.playerModeEnabled) {
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.settings_media_folders_title),
                        subtitle = stringResource(
                            R.string.settings_media_folders_sub,
                            preferences.mediaLibraryFolders.size,
                        ),
                        value = stringResource(R.string.player_manage_short),
                        leadingIcon = Icons.Rounded.FolderOpen,
                        leadingPlateColor = AppAccents.blue,
                        showChevron = true,
                        onClick = onManageMediaFolders,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismSwitchRow(
                        title = stringResource(R.string.settings_filter_short_audio_title),
                        checked = preferences.playerFilterShortAudio,
                        onCheckedChange = onToggleFilterShortAudio,
                        subtitle = stringResource(R.string.settings_filter_short_audio_sub),
                        leadingIcon = Icons.Rounded.FilterList,
                        leadingPlateColor = AppAccents.teal,
                    )
                }
            }
        }
        item(key = "personalization") {
            ListSectionHeader(stringResource(R.string.settings_section_personalization))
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
                ListRowDivider(hasLeadingIcon = true)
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
        item(key = "browsing") {
            ListSectionHeader(stringResource(R.string.settings_section_browsing))
            GroupedListSection {
                if (!preferences.playerModeEnabled) {
                    PrismSwitchRow(
                        title = stringResource(R.string.settings_show_hidden_title),
                        checked = preferences.showHiddenFiles,
                        onCheckedChange = onToggleShowHidden,
                        subtitle = stringResource(R.string.settings_show_hidden_sub),
                        leadingIcon = Icons.Rounded.VisibilityOff,
                        leadingPlateColor = AppAccents.indigo,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismSwitchRow(
                        title = stringResource(R.string.settings_grid_view_title),
                        checked = preferences.gridViewEnabled,
                        onCheckedChange = { onToggleGridView() },
                        subtitle = stringResource(R.string.settings_grid_view_sub),
                        leadingIcon = Icons.Rounded.GridView,
                        leadingPlateColor = AppAccents.green,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                }
                PrismSwitchRow(
                    title = stringResource(R.string.settings_smart_sort_title),
                    checked = preferences.smartNumericSort,
                    onCheckedChange = onToggleSmartNumericSort,
                    subtitle = stringResource(R.string.settings_smart_sort_sub),
                    leadingIcon = Icons.Rounded.FormatListNumbered,
                    leadingPlateColor = AppAccents.teal,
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
        item(key = "playback") {
            val cfg = preferences.videoScrapeConfig
            val sources = listOfNotNull(
                "TMDB".takeIf { cfg.hasTmdbKey },
                "Bangumi".takeIf { cfg.bangumiEnabled },
                "TVMaze".takeIf { cfg.tvmazeEnabled },
                "NFO".takeIf { cfg.localNfoEnabled },
            )
            ListSectionHeader(stringResource(R.string.settings_section_playback))
            GroupedListSection {
                PrismSwitchRow(
                    title = stringResource(R.string.settings_history_title),
                    checked = preferences.playbackHistoryEnabled,
                    onCheckedChange = onTogglePlaybackHistory,
                    subtitle = stringResource(R.string.settings_history_sub),
                    leadingIcon = Icons.Rounded.History,
                    leadingPlateColor = AppAccents.purple,
                )
                ListRowDivider(hasLeadingIcon = true)
                PrismSwitchRow(
                    title = stringResource(R.string.settings_online_lyrics_title),
                    checked = preferences.onlineLyricsEnabled,
                    onCheckedChange = onToggleOnlineLyrics,
                    subtitle = stringResource(R.string.settings_online_lyrics_sub),
                    leadingIcon = Icons.Rounded.Lyrics,
                    leadingPlateColor = AppAccents.purple,
                )
                ListRowDivider(hasLeadingIcon = true)
                PrismSwitchRow(
                    title = stringResource(R.string.settings_strict_ruby_title),
                    checked = preferences.strictRubyRomanization,
                    onCheckedChange = onToggleStrictRubyRomanization,
                    subtitle = stringResource(R.string.settings_strict_ruby_sub),
                    leadingIcon = Icons.Rounded.Translate,
                    leadingPlateColor = AppAccents.indigo,
                )
                ListRowDivider(hasLeadingIcon = true)
                PrismListRow(
                    title = stringResource(R.string.timing_title),
                    subtitle = stringResource(
                        if (preferences.autoLyricTiming) R.string.timing_settings_sub_on else R.string.timing_settings_sub_off,
                    ),
                    value = stringResource(
                        if (preferences.autoLyricTiming) R.string.timing_state_on else R.string.timing_state_off,
                    ),
                    leadingIcon = Icons.Rounded.GraphicEq,
                    leadingPlateColor = AppAccents.teal,
                    showChevron = true,
                    onClick = onOpenLyricTiming,
                )
                ListRowDivider(hasLeadingIcon = true)
                PrismListRow(
                    title = stringResource(R.string.video_scrape_settings_title),
                    subtitle = if (!cfg.enabled) {
                        stringResource(R.string.video_scrape_settings_sub_off)
                    } else {
                        stringResource(
                            R.string.video_scrape_settings_sub_on,
                            sources.joinToString(" / ").ifBlank { "-" },
                        )
                    },
                    value = if (cfg.enabled) {
                        stringResource(
                            if (cfg.hasTmdbKey) {
                                R.string.video_scrape_settings_val_tmdb
                            } else {
                                R.string.video_scrape_settings_val_free
                            },
                        )
                    } else {
                        null
                    },
                    leadingIcon = Icons.Rounded.AutoAwesome,
                    leadingPlateColor = AppAccents.blue,
                    showChevron = true,
                    onClick = onOpenVideoScrapeSettings,
                )
                ListRowDivider(hasLeadingIcon = true)
                PrismListRow(
                    title = stringResource(R.string.settings_retention_title),
                    subtitle = stringResource(
                        if (preferences.playbackHistoryEnabled) {
                            R.string.settings_retention_sub_on
                        } else {
                            R.string.settings_retention_sub_off
                        },
                    ),
                    value = stringResource(retention.labelRes),
                    leadingIcon = Icons.Rounded.Schedule,
                    leadingPlateColor = AppAccents.teal,
                    showChevron = true,
                    onClick = { showRetentionSheet = true },
                )
                ListRowDivider(hasLeadingIcon = true)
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
                    onClick = { if (playbackHistoryCount > 0) showClearHistoryDialog = true },
                )
            }
        }
        item(key = "storage") {
            ListSectionHeader(stringResource(R.string.settings_section_storage))
            GroupedListSection {
                PrismListRow(
                    title = stringResource(R.string.settings_all_files_title),
                    subtitle = stringResource(
                        if (hasAllFilesAccess) R.string.settings_all_files_sub_on else R.string.settings_all_files_sub_off,
                    ),
                    value = stringResource(
                        if (hasAllFilesAccess) R.string.settings_all_files_val_on else R.string.settings_all_files_val_off,
                    ),
                    leadingIcon = Icons.Rounded.Security,
                    leadingPlateColor = if (hasAllFilesAccess) AppTheme.status.success else AppTheme.status.warning,
                    showChevron = !hasAllFilesAccess,
                    onClick = onRequestStoragePermission,
                )
                if (!preferences.playerModeEnabled) {
                    ListRowDivider(hasLeadingIcon = true)
                    PrismSwitchRow(
                        title = stringResource(R.string.settings_root_title),
                        checked = preferences.rootModeEnabled,
                        onCheckedChange = onToggleRootMode,
                        subtitle = stringResource(
                            if (preferences.rootModeEnabled) {
                                R.string.settings_root_sub_on
                            } else {
                                R.string.settings_root_sub_off
                            },
                        ),
                        leadingIcon = Icons.Rounded.AdminPanelSettings,
                        leadingPlateColor = if (preferences.rootModeEnabled) AppTheme.status.warning else AppAccents.gray,
                    )
                }
                ListRowDivider(hasLeadingIcon = true)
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
        item(key = "about") {
            val (upSub, upVal, upTint) = when (updateState) {
                AppUpdateState.Idle -> Triple(
                    stringResource(R.string.settings_update_idle),
                    stringResource(R.string.settings_update_val_check),
                    scheme.primary,
                )
                AppUpdateState.Checking -> Triple(
                    stringResource(R.string.settings_update_checking),
                    stringResource(R.string.settings_update_val_checking),
                    scheme.primary,
                )
                is AppUpdateState.UpToDate -> Triple(
                    stringResource(
                        R.string.settings_update_uptodate,
                        updateState.latestTag ?: "v${updateState.currentVersion}",
                    ),
                    stringResource(R.string.settings_update_val_latest),
                    scheme.primary,
                )
                is AppUpdateState.NoReleaseYet -> Triple(
                    stringResource(R.string.settings_update_none),
                    stringResource(R.string.settings_update_val_none),
                    scheme.primary,
                )
                is AppUpdateState.UpdateAvailable -> Triple(
                    stringResource(R.string.settings_update_avail, updateState.release.tagName),
                    updateState.release.tagName,
                    AppTheme.status.success,
                )
                is AppUpdateState.Downloading -> {
                    val percent = (updateState.progress * 100).toInt()
                    Triple(
                        stringResource(R.string.settings_update_downloading, percent),
                        "$percent%",
                        scheme.primary,
                    )
                }
                is AppUpdateState.ReadyToInstall -> Triple(
                    stringResource(R.string.settings_update_ready, updateState.release.tagName),
                    stringResource(R.string.settings_update_val_install),
                    AppTheme.status.success,
                )
                is AppUpdateState.Error -> Triple(
                    updateState.message,
                    stringResource(R.string.common_retry),
                    AppTheme.status.warning,
                )
            }
            ListSectionHeader(stringResource(R.string.settings_section_about))
            GroupedListSection {
                PrismListRow(
                    title = if (preferences.playerModeEnabled) {
                        stringResource(R.string.player_app_name)
                    } else {
                        "Origami Files"
                    },
                    subtitle = stringResource(
                        if (preferences.playerModeEnabled) {
                            R.string.player_about_tagline
                        } else {
                            R.string.settings_about_tagline
                        },
                    ),
                    value = "v${BuildConfig.VERSION_NAME}",
                    leadingIcon = Icons.Rounded.Info,
                    leadingPlateColor = AppAccents.gray,
                    showChevron = true,
                    onClick = onOpenAbout,
                )
                ListRowDivider(hasLeadingIcon = true)
                PrismListRow(
                    title = stringResource(R.string.settings_update_title),
                    subtitle = upSub,
                    value = upVal,
                    leadingIcon = Icons.Rounded.SystemUpdate,
                    leadingPlateColor = upTint,
                    showChevron = true,
                    onClick = {
                        val openAboutForUpdate = updateState is AppUpdateState.UpdateAvailable ||
                            updateState is AppUpdateState.Downloading ||
                            updateState is AppUpdateState.ReadyToInstall
                        if (openAboutForUpdate) onOpenAbout() else onCheckUpdate()
                    },
                )
                ListRowDivider(hasLeadingIcon = true)
                PrismSwitchRow(
                    title = stringResource(R.string.settings_auto_update_title),
                    checked = preferences.autoCheckUpdates,
                    onCheckedChange = onToggleAutoCheckUpdates,
                    subtitle = stringResource(R.string.settings_auto_update_sub),
                    leadingIcon = Icons.Rounded.Schedule,
                    leadingPlateColor = AppAccents.blue,
                )
            }
            Spacer(Modifier.height(AppSpace.space16))
        }
    }

    if (showLanguageSheet) {
        OptionPickerSheet(
            title = stringResource(R.string.language_title),
            items = AppLanguage.entries,
            selected = currentLanguage,
            label = { it.nativeName ?: stringResource(R.string.language_follow_system) },
            subtitle = { if (it == AppLanguage.SYSTEM) stringResource(R.string.language_follow_system_desc) else null },
            onSelect = {
                showLanguageSheet = false
                onSelectLanguage(it)
            },
            onDismiss = { showLanguageSheet = false },
        )
    }
    if (showRetentionSheet) {
        OptionPickerSheet(
            title = stringResource(R.string.settings_retention_title),
            items = PlaybackHistoryRetention.entries,
            selected = retention,
            label = { stringResource(it.labelRes) },
            subtitle = {
                if (it == PlaybackHistoryRetention.FOREVER) {
                    stringResource(R.string.settings_retention_desc_forever)
                } else {
                    stringResource(R.string.settings_retention_desc_days, it.days)
                }
            },
            onSelect = {
                onSelectPlaybackHistoryRetention(it.days)
                showRetentionSheet = false
            },
            onDismiss = { showRetentionSheet = false },
        )
    }
    if (showClearHistoryDialog) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.settings_clear_history_title),
            message = stringResource(R.string.settings_clear_history_dialog, playbackHistoryCount),
            confirmLabel = stringResource(R.string.common_clear),
            onConfirm = {
                showClearHistoryDialog = false
                onClearPlaybackHistory()
            },
            onDismiss = { showClearHistoryDialog = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> OptionPickerSheet(
    title: String,
    items: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    subtitle: @Composable (T) -> String?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) = OrigamiBottomSheet(onDismissRequest = onDismiss) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .sheetVerticalScroll()
            .padding(bottom = AppSpace.space24),
    ) {
        Text(
            text = title,
            style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = AppTheme.colorScheme.onSurface,
            modifier = Modifier.padding(
                horizontal = AppTheme.spacing.listInsets.margin,
                vertical = AppSpace.space12,
            ),
        )
        GroupedListSection {
            items.forEachIndexed { idx, item ->
                if (idx > 0) ListRowDivider(hasLeadingIcon = false)
                PrismListRow(
                    title = label(item),
                    subtitle = subtitle(item),
                    trailing = if (item == selected) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = stringResource(R.string.common_selected),
                                tint = AppTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                    onClick = { onSelect(item) },
                )
            }
        }
    }
}
