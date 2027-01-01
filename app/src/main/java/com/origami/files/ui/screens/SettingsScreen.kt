package com.origami.files.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.install.InstallMethod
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
import com.origami.files.ui.components.Segment
import com.origami.files.ui.components.SegmentedPicker
import com.origami.files.ui.components.SubPageTopBar
import com.origami.files.ui.components.sheetVerticalScroll
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

internal enum class SettingsSubPage { NONE, BROWSING, PLAYBACK, APPEARANCE, LYRIC_TIMING, ABOUT }

@Composable
internal fun SettingsScreen(
    preferences: AppPreferences,
    hasAllFilesAccess: Boolean,
    updateState: AppUpdateState,
    playbackHistoryCount: Int,
    cacheCleanup: CacheCleanupController,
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
    onSelectInstallMethod: (InstallMethod) -> Unit,
    onAddSmb: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onOpenTransfers: () -> Unit,
    onOpenAbout: () -> Unit,
    bottomPadding: PaddingValues,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    page: SettingsSubPage = SettingsSubPage.NONE,
    onNavigate: (SettingsSubPage) -> Unit = {},
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    var showRetentionSheet by remember { mutableStateOf(false) }
    var showLanguageSheet by remember { mutableStateOf(false) }
    var showInstallerDialog by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    val retention = PlaybackHistoryRetention.fromDays(preferences.playbackHistoryRetentionDays)
    val player = preferences.playerModeEnabled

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
        if (page == SettingsSubPage.NONE) {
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
            item(key = "index") {
                SettingsHome(
                    preferences = preferences,
                    cacheCleanup = cacheCleanup,
                    hasAllFilesAccess = hasAllFilesAccess,
                    currentLanguage = currentLanguage,
                    updateState = updateState,
                    onTogglePlayerMode = onTogglePlayerMode,
                    onOpenAppearance = onOpenAppearance,
                    onOpenLanguage = { showLanguageSheet = true },
                    onNavigate = onNavigate,
                    onAddSmb = onAddSmb,
                    onOpenTransfers = onOpenTransfers,
                    onOpenAbout = onOpenAbout,
                )
            }
        } else {
            item(key = "back") {
                SubPageTopBar(
                    title = stringResource(
                        if (page == SettingsSubPage.BROWSING) browsingTitle(player) else R.string.settings_playback_lyrics,
                    ),
                    onBack = { onNavigate(SettingsSubPage.NONE) },
                    sideMargin = spacing.listInsets.margin,
                )
            }
        }
        if (page == SettingsSubPage.BROWSING) {
            item(key = "browsing") {
                ListSectionHeader(
                    stringResource(if (player) R.string.settings_media_library else R.string.settings_section_browsing),
                    topPadding = AppSpace.space8,
                )
                GroupedListSection {
                    if (player) {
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
                        ListRowDivider(hasLeadingIcon = true)
                    } else {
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
                    ListRowDivider(hasLeadingIcon = true)
                    CacheCleanupRow(cacheCleanup)
                    if (!player) {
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
                        ListRowDivider(hasLeadingIcon = true)
                        PrismListRow(
                            title = stringResource(R.string.installer_method),
                            subtitle = stringResource(R.string.installer_method_desc),
                            value = stringResource(preferences.installMethod.label),
                            leadingIcon = Icons.Rounded.InstallMobile,
                            leadingPlateColor = AppAccents.teal,
                            showChevron = true,
                            onClick = { showInstallerDialog = true },
                        )
                    }
                }
            }
        }
        if (page == SettingsSubPage.PLAYBACK) {
            item(key = "history") {
                ListSectionHeader(stringResource(R.string.settings_history_group), topPadding = AppSpace.space8)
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
                        onClick = if (playbackHistoryCount > 0) ({ showClearHistoryDialog = true }) else null,
                    )
                }
            }
            item(key = "lyrics") {
                ListSectionHeader(stringResource(R.string.audio_toggle_lyrics))
                GroupedListSection {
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
                    TimingSettingsEntry(preferences.autoLyricTiming, onOpenLyricTiming)
                }
            }
            item(key = "video") {
                val cfg = preferences.videoScrapeConfig
                val sources = listOfNotNull(
                    "TMDB".takeIf { cfg.hasTmdbKey },
                    "Bangumi".takeIf { cfg.bangumiEnabled },
                    "TVMaze".takeIf { cfg.tvmazeEnabled },
                    "NFO".takeIf { cfg.localNfoEnabled },
                )
                ListSectionHeader(stringResource(R.string.nav_videos))
                GroupedListSection {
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
                }
            }
        }
    }

    if (showInstallerDialog) {
        InstallMethodDialog(
            selected = preferences.installMethod,
            onSelect = {
                onSelectInstallMethod(it)
                showInstallerDialog = false
            },
            onDismiss = { showInstallerDialog = false },
        )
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

@Composable
private fun SettingsHome(
    preferences: AppPreferences,
    cacheCleanup: CacheCleanupController,
    hasAllFilesAccess: Boolean,
    currentLanguage: AppLanguage,
    updateState: AppUpdateState,
    onTogglePlayerMode: (Boolean) -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenLanguage: () -> Unit,
    onNavigate: (SettingsSubPage) -> Unit,
    onAddSmb: () -> Unit,
    onOpenTransfers: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val player = preferences.playerModeEnabled
    val margin = spacing.listInsets.margin
    val modeLabel = stringResource(R.string.settings_section_mode)
    val gap = Arrangement.spacedBy(AppSpace.space16)
    val personalization: @Composable () -> Unit = {
        SegmentedPicker(
            options = listOf(
                Segment(
                    false,
                    stringResource(if (spacing.compactLabels) R.string.nav_files else R.string.settings_mode_files),
                    Icons.Rounded.Folder,
                ),
                Segment(
                    true,
                    stringResource(
                        if (spacing.compactLabels) R.string.settings_mode_player_short else R.string.settings_player_mode_title,
                    ),
                    Icons.Rounded.PlayCircle,
                ),
            ),
            selected = player,
            onSelect = onTogglePlayerMode,
            labelToken = if (spacing.compactLabels) AppText.FOOTNOTE else AppText.SUBHEADLINE,
            modifier = Modifier.padding(horizontal = margin).semantics { contentDescription = modeLabel },
        )
        GroupedListSection {
            PrismListRow(
                title = stringResource(R.string.settings_appearance_title),
                titleMaxLines = 2,
                value = stringResource(preferences.themeSettings.themeMode.labelRes),
                leadingIcon = Icons.Rounded.ColorLens,
                leadingPlateColor = scheme.primary,
                showChevron = true,
                onClick = onOpenAppearance,
            )
            ListRowDivider(hasLeadingIcon = true)
            PrismListRow(
                title = stringResource(R.string.language_title),
                value = currentLanguage.nativeName ?: stringResource(R.string.language_follow_system),
                leadingIcon = Icons.Rounded.Language,
                leadingPlateColor = AppAccents.indigo,
                showChevron = true,
                onClick = onOpenLanguage,
            )
        }
    }
    val tools: @Composable () -> Unit = {
        GroupedListSection {
            PrismListRow(
                title = stringResource(browsingTitle(player)),
                value = when {
                    !hasAllFilesAccess -> stringResource(R.string.settings_all_files_val_off)
                    player -> countLabel(R.plurals.settings_folder_count, preferences.mediaLibraryFolders.size)
                    else -> null
                },
                leadingIcon = if (player) Icons.Rounded.VideoLibrary else Icons.Rounded.FolderOpen,
                leadingPlateColor = if (hasAllFilesAccess) AppAccents.blue else AppTheme.status.warning,
                showChevron = true,
                titleMaxLines = 2,
                onClick = { onNavigate(SettingsSubPage.BROWSING) },
            )
            ListRowDivider(hasLeadingIcon = true)
            PrismListRow(
                title = stringResource(R.string.settings_playback_lyrics),
                titleMaxLines = 2,
                leadingIcon = Icons.Rounded.GraphicEq,
                leadingPlateColor = AppAccents.purple,
                showChevron = true,
                onClick = { onNavigate(SettingsSubPage.PLAYBACK) },
            )
            ListRowDivider(hasLeadingIcon = true)
            CacheCleanupRow(cacheCleanup)
        }
        GroupedListSection {
            PrismListRow(
                title = stringResource(R.string.remote_title_add),
                value = preferences.smbConnections.size.takeIf { it > 0 }?.let {
                    countLabel(R.plurals.settings_connection_count, it)
                },
                leadingIcon = Icons.Rounded.Dns,
                leadingPlateColor = AppAccents.teal,
                showChevron = true,
                titleMaxLines = 2,
                onClick = onAddSmb,
            )
            if (!player) {
                ListRowDivider(hasLeadingIcon = true)
                PrismListRow(
                    title = stringResource(R.string.settings_transfers_title),
                    leadingIcon = Icons.Rounded.SwapVert,
                    leadingPlateColor = AppAccents.orange,
                    showChevron = true,
                    onClick = onOpenTransfers,
                )
            }
        }
    }
    val about: @Composable () -> Unit = {
        GroupedListSection {
            PrismListRow(
                title = stringResource(R.string.settings_about_updates),
                value = when (updateState) {
                    is AppUpdateState.Checking -> stringResource(R.string.settings_update_val_checking)
                    is AppUpdateState.UpdateAvailable -> updateState.release.tagName
                    is AppUpdateState.Downloading -> "${(updateState.progress * 100).toInt()}%"
                    is AppUpdateState.ReadyToInstall -> stringResource(R.string.settings_update_val_install)
                    is AppUpdateState.Error -> stringResource(R.string.common_retry)
                    else -> "${BuildConfig.EDITION_NAME} · v${BuildConfig.VERSION_NAME}"
                },
                leadingIcon = Icons.Rounded.Info,
                leadingPlateColor = when (updateState) {
                    is AppUpdateState.UpdateAvailable, is AppUpdateState.ReadyToInstall -> AppTheme.status.success
                    is AppUpdateState.Error -> AppTheme.status.warning
                    else -> AppAccents.gray
                },
                showChevron = true,
                onClick = onOpenAbout,
            )
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        if (maxWidth >= spacing.ap(700.dp)) {
            Row {
                Column(modifier = Modifier.weight(1f), verticalArrangement = gap) {
                    personalization()
                    about()
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = gap) { tools() }
            }
        } else {
            Column(verticalArrangement = gap) {
                personalization()
                tools()
                about()
            }
        }
    }
}

@StringRes
private fun browsingTitle(player: Boolean): Int =
    if (player) R.string.settings_library_access else R.string.settings_files_access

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
