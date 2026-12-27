package com.origami.files.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.ui.theme.*
import kotlinx.coroutines.delay

@Composable
fun BannerHost(banners: List<AppBannerMessage>, onDismiss: (Long) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = AppSpace.space12, vertical = AppSpace.space8), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = AppTheme.spacing.bannerMaxWidth), verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.bannerGap)) {
            banners.take(3).forEach { banner ->
                key(banner.id) {
                    var showing by remember { mutableStateOf(true) }
                    LaunchedEffect(showing) {
                        if (!showing) { delay(AppDurations.BANNER_EXIT_MS.toLong()); onDismiss(banner.id); return@LaunchedEffect }
                        delay(if (banner.actionLabel != null) AppDurations.BANNER_ACTION_HOLD_MS else AppDurations.BANNER_HOLD_MS)
                        showing = false
                    }
                    AnimatedVisibility(
                        showing,
                        enter = slideInVertically(AppSprings.bannerDrop()) { -it } + fadeIn(tween(AppDurations.MID_MS)),
                        exit = slideOutVertically(tween(AppDurations.BANNER_EXIT_MS, easing = AppEasing.standardAccelerate)) { -it } + fadeOut(tween(AppDurations.BANNER_EXIT_MS)),
                    ) {
                        val (icon, tint) = when (banner.tone) {
                            BannerTone.SUCCESS -> Icons.Rounded.CheckCircle to AppTheme.status.success
                            BannerTone.WARNING -> Icons.Rounded.Warning to AppTheme.status.warning
                            BannerTone.ERROR -> Icons.Rounded.Error to AppTheme.status.destructive
                            BannerTone.INFO -> Icons.Rounded.Info to AppTheme.colorScheme.primary
                        }
                        GlassSurface(AppShapes.Xl, Modifier.fillMaxWidth().heightIn(min = AppTheme.spacing.bannerMinHeight), GlassPreset.BANNER) {
                            Row(Modifier.fillMaxWidth().padding(start = AppSpace.space16, end = AppSpace.space8, top = AppSpace.space8, bottom = AppSpace.space8),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                                Icon(icon, null, tint = tint, modifier = Modifier.size(AppSpace.space20))
                                Text(banner.message, style = AppText.SUBHEADLINE.style(true, AppTheme.fontFamily), color = AppTheme.colorScheme.onSurface,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (banner.actionLabel != null && banner.onAction != null) {
                                    TextButton(onClick = { banner.onAction.invoke(); showing = false }) { Text(banner.actionLabel) }
                                }
                                Icon(Icons.Rounded.Close, stringResource(R.string.common_close), tint = AppTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(AppSpace.space32).clickable { showing = false }.padding(AppSpace.space6))
                            }
                        }
                    }
                }
            }
        }
    }
}
