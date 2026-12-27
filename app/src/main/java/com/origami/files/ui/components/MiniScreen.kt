package com.origami.files.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.ui.theme.*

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

    Box(modifier.fillMaxSize().background(page).padding(AppSpace.space6)) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(AppSpace.space5)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Box(Modifier.width(AppSpace.space28).height(AppSpace.space5).background(colorScheme.onSurface.copy(alpha = 0.75f), AppShapes.Full))
                Box(Modifier.size(AppSpace.space8).background(card, AppShapes.Full))
            }
            Row(Modifier.fillMaxWidth().height(AppSpace.space22).background(card, AppShapes.Sm).padding(horizontal = AppSpace.space6, vertical = AppSpace.space4),
                Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space3)) {
                    Box(Modifier.width(AppSpace.space22).height(AppSpace.space4).background(colorScheme.onSurface.copy(alpha = 0.7f), AppShapes.Full))
                    Box(Modifier.width(AppSpace.space14).height(AppSpace.space3).background(colorScheme.onSurfaceVariant.copy(alpha = 0.45f), AppShapes.Full))
                }
                Box(Modifier.size(AppSpace.space12).background(colorScheme.primary, AppShapes.Full))
            }
            if (midTabAnimation != null) {
                Row(Modifier.fillMaxWidth().height(AppSpace.space24), horizontalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
                    Box(Modifier.weight(if (midTabAnimation == TabAnimation.SLIDE) 0.55f else 1f).fillMaxHeight()
                        .background(card.copy(alpha = if (midTabAnimation == TabAnimation.FADE) 0.55f else 1f), AppShapes.Sm))
                    if (midTabAnimation == TabAnimation.SLIDE) Box(Modifier.weight(0.45f).fillMaxHeight().background(colorScheme.primaryContainer, AppShapes.Sm))
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
                    repeat(2) { Box(Modifier.weight(1f).height(AppSpace.space16).background(block, AppShapes.Xs)) }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space3)) {
                repeat(2) { Box(Modifier.fillMaxWidth().height(AppSpace.space7).background(inset.copy(alpha = 0.85f), AppShapes.Full)) }
            }
        }
        val navBg = if (floatingBar && liquidGlass) colorScheme.primary.copy(alpha = if (isDark) 0.25f else 0.16f) else card
        val navShape = if (floatingBar) AppShapes.Full else AppShapes.Xs
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(if (floatingBar) 0.90f else 1f).height(if (floatingBar) AppSpace.space10 else AppSpace.space12)
            .background(navBg, navShape).then(if (floatingBar && liquidGlass) Modifier.border(AppSizes.hairline, Color.White.copy(alpha = 0.65f), navShape) else Modifier),
            contentAlignment = Alignment.Center) {
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                Box(Modifier.size(AppSpace.space4).background(colorScheme.primary, AppShapes.Full))
                repeat(2) { Box(Modifier.size(AppSpace.space4).background(colorScheme.onSurfaceVariant.copy(alpha = 0.45f), AppShapes.Full)) }
            }
        }
    }
}

@Composable
fun MiniSplitScreen(lightScheme: ColorScheme, darkScheme: ColorScheme, floatingBar: Boolean, liquidGlass: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxSize()) {
        MiniScreen(lightScheme, false, floatingBar, liquidGlass, Modifier.weight(1f).fillMaxHeight())
        MiniScreen(darkScheme, true, floatingBar, liquidGlass, Modifier.weight(1f).fillMaxHeight())
    }
}

data class PreviewChoice<T>(val value: T, val label: String, val thumbnail: @Composable () -> Unit)

@Composable
fun <T> PreviewChoiceGroup(choices: List<PreviewChoice<T>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val scheme = AppTheme.colorScheme; val cardColor = currentSurfaceColor(SurfaceLevel.CARD)
    Row(modifier.fillMaxWidth().padding(horizontal = AppTheme.spacing.listInsets.margin), horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
        choices.forEach { choice ->
            val isSelected = choice.value == selected
            Column(Modifier.weight(1f).clip(AppShapes.Lg).background(cardColor)
                .border(if (isSelected) AppSpace.space2 else AppSizes.hairline, if (isSelected) scheme.primary else scheme.outlineVariant, AppShapes.Lg)
                .clickable { onSelect(choice.value) }.padding(AppSpace.space8), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().aspectRatio(0.95f).clip(AppShapes.Md)) {
                    choice.thumbnail()
                    if (isSelected) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.common_selected_short), tint = scheme.primary,
                        modifier = Modifier.align(Alignment.TopEnd).padding(AppSpace.space4).size(AppSpace.space16).background(Color.White, AppShapes.Full))
                }
                Spacer(Modifier.height(AppSpace.space6))
                Text(choice.label, style = AppText.FOOTNOTE.style(isSelected, AppTheme.fontFamily),
                    color = if (isSelected) scheme.primary else scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
