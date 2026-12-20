package com.origami.files.ui.components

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
import androidx.compose.ui.unit.dp
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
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
            .padding(6.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            // Top bar line
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(28.dp)
                        .height(5.dp)
                        .background(colorScheme.onSurface.copy(alpha = 0.75f), AppShapes.Full),
                )
                Box(
                    Modifier
                        .size(8.dp)
                        .background(card, AppShapes.Full),
                )
            }
            // Hero card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .background(card, AppShapes.Sm)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.width(22.dp).height(4.dp).background(colorScheme.onSurface.copy(alpha = 0.7f), AppShapes.Full))
                    Box(Modifier.width(14.dp).height(3.dp).background(colorScheme.onSurfaceVariant.copy(alpha = 0.45f), AppShapes.Full))
                }
                Box(Modifier.size(12.dp).background(colorScheme.primary, AppShapes.Full))
            }
            // Two small blocks / tab animation preview
            if (midTabAnimation != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(Modifier.weight(1f).height(16.dp).background(block, AppShapes.Xs))
                    Box(Modifier.weight(1f).height(16.dp).background(block, AppShapes.Xs))
                }
            }
            // List rows under nav bar
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(2) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(7.dp)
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
                .height(if (floatingBar) 10.dp else 12.dp)
                .background(navBg, if (floatingBar) AppShapes.Full else AppShapes.Xs)
                .then(
                    if (floatingBar && liquidGlass) {
                        Modifier.border(0.5.dp, Color.White.copy(alpha = 0.65f), AppShapes.Full)
                    } else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(4.dp).background(colorScheme.primary, AppShapes.Full))
                Box(Modifier.size(4.dp).background(colorScheme.onSurfaceVariant.copy(alpha = 0.45f), AppShapes.Full))
                Box(Modifier.size(4.dp).background(colorScheme.onSurfaceVariant.copy(alpha = 0.45f), AppShapes.Full))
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
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        choices.forEach { choice ->
            val isSelected = choice.value == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(AppShapes.Lg)
                    .background(cardColor)
                    .border(
                        width = if (isSelected) 2.dp else 0.5.dp,
                        color = if (isSelected) scheme.primary else scheme.outlineVariant,
                        shape = AppShapes.Lg,
                    )
                    .clickable { onSelect(choice.value) }
                    .padding(8.dp),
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
                            contentDescription = "已选",
                            tint = scheme.primary,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(16.dp)
                                .background(Color.White, AppShapes.Full),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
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
