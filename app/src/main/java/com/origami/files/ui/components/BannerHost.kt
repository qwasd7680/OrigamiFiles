package com.origami.files.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.AppBannerMessage
import com.origami.files.data.BannerTone
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import kotlinx.coroutines.delay

@Composable
fun BannerHost(
    banners: List<AppBannerMessage>,
    onDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier.widthIn(max = AppTheme.spacing.bannerMaxWidth),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.bannerGap),
        ) {
            banners.take(3).forEach { banner ->
                key(banner.id) {
                    var showing by remember { mutableStateOf(true) }
                    val hold = if (banner.actionLabel != null) AppDurations.BANNER_ACTION_HOLD_MS else AppDurations.BANNER_HOLD_MS
                    val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
                        originalTimeoutMillis = hold, containsIcons = true, containsText = true, containsControls = true,
                    ) ?: hold
                    LaunchedEffect(showing, timeout) {
                        if (!showing) {
                            delay(AppDurations.BANNER_EXIT_MS.toLong())
                            onDismiss(banner.id)
                            return@LaunchedEffect
                        }
                        delay(timeout)
                        showing = false
                    }
                    AnimatedVisibility(
                        visible = showing,
                        enter = slideInVertically(AppSprings.bannerDrop()) { -it } +
                            fadeIn(tween(AppDurations.MID_MS)),
                        exit = slideOutVertically(
                            tween(AppDurations.BANNER_EXIT_MS, easing = AppEasing.standardAccelerate),
                        ) { -it } + fadeOut(tween(AppDurations.BANNER_EXIT_MS)),
                    ) {
                        val (icon, tint) = when (banner.tone) {
                            BannerTone.SUCCESS -> Icons.Rounded.CheckCircle to AppTheme.status.success
                            BannerTone.WARNING -> Icons.Rounded.Warning to AppTheme.status.warning
                            BannerTone.ERROR -> Icons.Rounded.Error to AppTheme.status.destructive
                            BannerTone.INFO -> Icons.Rounded.Info to AppTheme.colorScheme.primary
                        }
                        GlassSurface(
                            shape = AppShapes.Xl,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = AppTheme.spacing.bannerMinHeight)
                                .semantics { liveRegion = LiveRegionMode.Polite }
                                // Own the hit area without adding a fake click action.
                                .pointerInput(Unit) {},
                            preset = GlassPreset.BANNER,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = AppSpace.space16,
                                        end = AppSpace.space8,
                                        top = AppSpace.space8,
                                        bottom = AppSpace.space8,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(AppSpace.space20),
                                )
                                Text(
                                    text = banner.message,
                                    style = AppText.SUBHEADLINE.style(
                                        emphasized = true,
                                        fontFamily = AppTheme.fontFamily,
                                    ),
                                    color = AppTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (banner.actionLabel != null && banner.onAction != null) {
                                    TextButton(
                                        onClick = {
                                            banner.onAction.invoke()
                                            showing = false
                                        },
                                    ) {
                                        Text(banner.actionLabel)
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.common_close),
                                    tint = AppTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(AppTheme.spacing.minTouchTarget)
                                        .clickable { showing = false }
                                        .padding(AppSpace.space14),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
