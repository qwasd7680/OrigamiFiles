package com.origami.files.ui.components

import androidx.compose.ui.res.stringResource
import com.origami.files.R

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.TabAnimation
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
fun MiniScreen(
    colorScheme: ColorScheme,
    isDark: Boolean,
    floatingBar: Boolean,
    liquidGlass: Boolean,
    modifier: Modifier = Modifier,
    midTabAnimation: TabAnimation? = null,
) {
    val page = SurfaceLevel.PAGE.colorOf(colorScheme, isDark)
    val card = SurfaceLevel.CARD.colorOf(colorScheme, isDark)
    val block = SurfaceLevel.BLOCK.colorOf(colorScheme, isDark)
    val inset = SurfaceLevel.INSET.colorOf(colorScheme, isDark)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(page)
            .padding(AppSpace.space6),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space5),
        ) {
            // Top bar line
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(AppSpace.space28)
                        .height(AppSpace.space5)
                        .background(colorScheme.onSurface.copy(alpha = 0.75f), AppShapes.Full),
                )
                Box(
                    Modifier
                        .size(AppSpace.space8)
                        .background(card, AppShapes.Full),
                )
            }
            // Hero card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppSpace.space22)
                    .background(card, AppShapes.Sm)
                    .padding(horizontal = AppSpace.space6, vertical = AppSpace.space4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space3)) {
                    Box(Modifier.width(AppSpace.space22).height(AppSpace.space4).background(colorScheme.onSurface.copy(alpha = 0.7f), AppShapes.Full))
                    Box(Modifier.width(AppSpace.space14).height(AppSpace.space3).background(colorScheme.onSurfaceVariant.copy(alpha = 0.45f), AppShapes.Full))
                }
                Box(Modifier.size(AppSpace.space12).background(colorScheme.primary, AppShapes.Full))
            }
            // Two small blocks / tab animation preview
            if (midTabAnimation != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(AppSpace.space24),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                ) {
                    Box(
                        Modifier
                            .weight(if (midTabAnimation == TabAnimation.SLIDE) 0.55f else 1f)
                            .fillMaxHeight()
                            .background(
                                card.copy(alpha = if (midTabAnimation == TabAnimation.FADE) 0.55f else 1f),
                                AppShapes.Sm,
                            ),
                    )
                    if (midTabAnimation == TabAnimation.SLIDE) {
                        Box(
                            Modifier
                                .weight(0.45f)
                                .fillMaxHeight()
                                .background(colorScheme.primaryContainer, AppShapes.Sm),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                ) {
                    Box(Modifier.weight(1f).height(AppSpace.space16).background(block, AppShapes.Xs))
                    Box(Modifier.weight(1f).height(AppSpace.space16).background(block, AppShapes.Xs))
                }
            }
            // List rows under nav bar
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space3)) {
                repeat(2) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(AppSpace.space7)
                            .background(inset.copy(alpha = 0.85f), AppShapes.Full),
                    )
                }
            }
        }

        // Bottom bar representation
        val navBg = when {
            !floatingBar -> card
            liquidGlass -> colorScheme.primary.copy(alpha = if (isDark) 0.25f else 0.16f)
            else -> card
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(if (floatingBar) 0.90f else 1f)
                .height(if (floatingBar) AppSpace.space10 else AppSpace.space12)
                .background(navBg, if (floatingBar) AppShapes.Full else AppShapes.Xs)
                .then(
                    if (floatingBar && liquidGlass) {
                        Modifier.border(AppSizes.hairline, Color.White.copy(alpha = 0.65f), AppShapes.Full)
                    } else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                Box(Modifier.size(AppSpace.space4).background(colorScheme.primary, AppShapes.Full))
                Box(Modifier.size(AppSpace.space4).background(colorScheme.onSurfaceVariant.copy(alpha = 0.45f), AppShapes.Full))
                Box(Modifier.size(AppSpace.space4).background(colorScheme.onSurfaceVariant.copy(alpha = 0.45f), AppShapes.Full))
            }
        }
    }
}

@Composable
fun MiniSplitScreen(
    lightScheme: ColorScheme,
    darkScheme: ColorScheme,
    floatingBar: Boolean,
    liquidGlass: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxSize()) {
        MiniScreen(
            colorScheme = lightScheme,
            isDark = false,
            floatingBar = floatingBar,
            liquidGlass = liquidGlass,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        MiniScreen(
            colorScheme = darkScheme,
            isDark = true,
            floatingBar = floatingBar,
            liquidGlass = liquidGlass,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

data class PreviewChoice<T>(
    val value: T,
    val label: String,
    val thumbnail: @Composable () -> Unit,
)

@Composable
fun <T> PreviewChoiceGroup(
    choices: List<PreviewChoice<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val cardColor = currentSurfaceColor(SurfaceLevel.CARD)
    val spacing = AppTheme.spacing

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.listInsets.margin),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        choices.forEach { choice ->
            val isSelected = choice.value == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(AppShapes.Lg)
                    .background(cardColor)
                    .border(
                        width = if (isSelected) AppSpace.space2 else AppSizes.hairline,
                        color = if (isSelected) scheme.primary else scheme.outlineVariant,
                        shape = AppShapes.Lg,
                    )
                    .clickable { onSelect(choice.value) }
                    .padding(AppSpace.space8),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.95f)
                        .clip(AppShapes.Md),
                ) {
                    choice.thumbnail()
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = stringResource(R.string.common_selected_short),
                            tint = scheme.primary,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(AppSpace.space4)
                                .size(AppSpace.space16)
                                .background(Color.White, AppShapes.Full),
                        )
                    }
                }
                Spacer(Modifier.height(AppSpace.space6))
                Text(
                    text = choice.label,
                    style = AppText.FOOTNOTE.style(
                        emphasized = isSelected,
                        fontFamily = AppTheme.fontFamily,
                    ),
                    color = if (isSelected) scheme.primary else scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
