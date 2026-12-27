package com.origami.files.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.graphics.shapes.*
import com.origami.files.ui.theme.*
import kotlin.math.min

private fun Modifier.drawMorphBehind(morph: Morph, progress: () -> Float, rotationDeg: () -> Float, color: () -> Color, androidPath: android.graphics.Path): Modifier =
    drawWithCache {
        val composePath = Path()
        onDrawBehind {
            morph.toPath(progress = progress(), path = androidPath)
            composePath.reset()
            composePath.addPath(androidPath.asComposePath())
            val s = min(size.width, size.height)
            rotate(degrees = rotationDeg()) {
                translate((size.width - s) / 2f, (size.height - s) / 2f) {
                    scale(s, s, Offset.Zero) { drawPath(composePath, color = color()) }
                }
            }
        }
    }

@Composable
fun MorphActionButton(
    isActive: Boolean,
    icon: ImageVector,
    activeIcon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = AppSizes.scanButton,
    containerColor: Color = AppTheme.colorScheme.primaryContainer,
    contentColor: Color = AppTheme.colorScheme.onPrimaryContainer,
) {
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val progress by animateFloatAsState(if (isActive) 1f else 0f, tween(AppDurations.MORPH_BUTTON_MS, easing = AppEasing.emphasizedDecelerate), label = "morph9Progress")
    val spin = if (isActive && !AppTheme.reducedMotion) rememberInfiniteTransition(label = "morphSpin").animateFloat(
        0f, 360f, infiniteRepeatable(tween(AppDurations.SCAN_ROTATION_MS, easing = LinearEasing), RepeatMode.Restart), label = "spinDeg") else null
    val androidPath = remember { android.graphics.Path() }
    val interaction = remember { MutableInteractionSource() }

    Box(modifier.size(size).clickable(interaction, null, onClick = onClick)
        .drawMorphBehind(morph, { progress }, { progress * 40f + (spin?.value ?: 0f) }, { containerColor }, androidPath),
        contentAlignment = Alignment.Center) {
        Icon(if (isActive) activeIcon else icon, contentDescription, tint = contentColor, modifier = Modifier.size(size * 0.42f))
    }
}

@Composable
fun HeroBackdropLobedShape(
    isActive: Boolean,
    modifier: Modifier = Modifier,
    color: Color = AppTheme.colorScheme.primary.copy(alpha = if (AppTheme.isDark) 0.06f else 0.08f),
) {
    val composePath = remember { MaterialShapes.Cookie12Sided.toPath(android.graphics.Path()).asComposePath() }
    val scaleFactor by animateFloatAsState(if (isActive) 1.12f else 1.0f, tween(AppDurations.GLOW_SPAN_MS, easing = AppEasing.glowCurve), label = "backdropScale")
    val rotation = if (isActive && !AppTheme.reducedMotion) rememberInfiniteTransition(label = "backdropRot").animateFloat(
        0f, 360f, infiniteRepeatable(tween(AppDurations.BACKDROP_ROTATION_MS, easing = LinearEasing), RepeatMode.Restart), label = "deg") else null

    Box(modifier.drawWithCache {
        val side = min(size.width, size.height)
        onDrawBehind {
            val s = side * scaleFactor
            rotate(degrees = rotation?.value ?: 0f) {
                translate((size.width - s) / 2f, (size.height - s) / 2f) {
                    scale(s, s, Offset.Zero) { drawPath(composePath, color = color) }
                }
            }
        }
    })
}

@Composable
fun MorphToggleTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitleMaxLines: Int = 1,
) {
    val scheme = AppTheme.colorScheme
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie6Sided) }
    val progress by animateFloatAsState(if (checked) 1f else 0f, tween(AppDurations.COMMON_MS, easing = AppEasing.emphasizedDecelerate), label = "cookie6Progress")
    val plateColor by animateColorAsState(if (checked) scheme.primary else currentSurfaceColor(SurfaceLevel.INSET), tween(AppDurations.MID_MS, easing = AppEasing.standard), label = "plateColor")
    val iconColor by animateColorAsState(if (checked) scheme.onPrimary else scheme.onSurfaceVariant, tween(AppDurations.MID_MS, easing = AppEasing.standard), label = "iconColor")
    val androidPath = remember { android.graphics.Path() }

    Row(modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = AppSpace.space4), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(AppTheme.spacing.toggleIconPlateSize).drawMorphBehind(morph, { progress }, { progress * 30f }, { plateColor }, androidPath), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = iconColor, modifier = Modifier.size(AppSpace.space22))
        }
        Spacer(Modifier.width(AppSpace.space14))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
            Text(title, style = AppText.CALLOUT.style(true, AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = subtitleMaxLines, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(AppSpace.space10))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
