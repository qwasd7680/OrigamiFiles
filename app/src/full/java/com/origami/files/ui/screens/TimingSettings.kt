package com.origami.files.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppAccents

@Composable
internal fun TimingSettingsEntry(enabled: Boolean, onOpen: () -> Unit) {
    ListRowDivider(hasLeadingIcon = true)
    PrismListRow(
        title = stringResource(R.string.timing_title),
        subtitle = stringResource(
            if (enabled) R.string.timing_settings_sub_on else R.string.timing_settings_sub_off,
        ),
        value = stringResource(
            if (enabled) R.string.timing_state_on else R.string.timing_state_off,
        ),
        leadingIcon = Icons.Rounded.GraphicEq,
        leadingPlateColor = AppAccents.teal,
        showChevron = true,
        onClick = onOpen,
    )
}

@Composable
internal fun TimingSettingsRoute(viewModel: MainViewModel, enabled: Boolean, bottomPadding: PaddingValues) {
    LyricTimingScreen(
        enabled = enabled,
        onToggleEnabled = viewModel.settings::setAutoLyricTiming,
        onOpenUrl = viewModel::openExternalUrl,
        onShowBanner = viewModel::showBanner,
        onBack = viewModel.settings::closeLyricTimingScreen,
        bottomPadding = bottomPadding,
    )
}
