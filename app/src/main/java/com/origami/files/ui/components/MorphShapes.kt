package com.origami.files.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

/**
 * M3 Expressive hero action button: Circle morphs into Cookie9Sided while active,
 * rotating 2π/9 (40°) over 450ms, matching DESIGN.md §4.2 & §8.2.
 */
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
    val morph = remember {
        Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided)
    }
    val progress by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = tween(
            durationMillis = AppDurations.MORPH_BUTTON_MS,
            easing = AppEasing.emphasizedDecelerate,
        ),
        label = "morph9Progress",
    )
    val spinRotation = if (isActive && !AppTheme.reducedMotion) {
        val infinite = rememberInfiniteTransition(label = "morphSpin")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = AppDurations.SCAN_ROTATION_MS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "spinDeg",
        )
    } else null

    val interactionSource = remember { MutableInteractionSource() }
    val androidPath = remember { android.graphics.Path() }

    Box(
        modifier = modifier
            .size(size)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .drawWithCache {
                val composePath = Path()
                onDrawBehind {
                    morph.toPath(progress = progress, path = androidPath)
                    composePath.reset()
                    composePath.addPath(androidPath.asComposePath())
                    val scaleVal = kotlin.math.min(this.size.width, this.size.height)
                    rotate(degrees = progress * 40f + (spinRotation?.value ?: 0f)) {
                        translate(
                            left = (this.size.width - scaleVal) / 2f,
                            top = (this.size.height - scaleVal) / 2f,
                        ) {
                            scale(scaleVal, scaleVal, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                                drawPath(composePath, color = containerColor)
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isActive) activeIcon else icon,
            contentDescription = contentDescription,
            tint = contentColor,
            modifier = Modifier.size(size * 0.42f),
        )
    }
}

/**
 * 12-lobed soft background decoration sitting behind the hero card action button.
 */
@Composable
fun HeroBackdropLobedShape(
    isActive: Boolean,
    modifier: Modifier = Modifier,
    color: Color = AppTheme.colorScheme.primary.copy(alpha = if (AppTheme.isDark) 0.06f else 0.08f),
) {
    val polygon = remember { MaterialShapes.Cookie12Sided }
    val scaleFactor by animateFloatAsState(
        targetValue = if (isActive) 1.12f else 1.0f,
        animationSpec = tween(durationMillis = AppDurations.GLOW_SPAN_MS, easing = AppEasing.glowCurve),
        label = "backdropScale",
    )
    val rotation = if (isActive && !AppTheme.reducedMotion) {
        val infinite = rememberInfiniteTransition(label = "backdropRot")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = AppDurations.BACKDROP_ROTATION_MS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "deg",
        )
    } else null

    val composePath = remember {
        polygon.toPath().asComposePath()
    }

    Box(
        modifier = modifier.drawWithCache {
            val side = kotlin.math.min(size.width, size.height)
            onDrawBehind {
                val s = side * scaleFactor
                rotate(degrees = rotation?.value ?: 0f) {
                    translate(
                        left = (size.width - s) / 2f,
                        top = (size.height - s) / 2f,
                    ) {
                        scale(s, s, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                            drawPath(composePath, color = color)
                        }
                    }
                }
            }
        },
    )
}

/**
 * Switch tile with Circle ↔ Cookie6Sided morphing 48dp icon plate (DESIGN.md §4.2 & §5.4).
 */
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
    val spacing = AppTheme.spacing
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie6Sided) }
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(durationMillis = AppDurations.COMMON_MS, easing = AppEasing.emphasizedDecelerate),
        label = "cookie6Progress",
    )
    val plateColor by animateColorAsState(
        targetValue = if (checked) scheme.primary else currentSurfaceColor(SurfaceLevel.INSET),
        animationSpec = tween(durationMillis = AppDurations.MID_MS, easing = AppEasing.standard),
        label = "plateColor",
    )
    val iconColor by animateColorAsState(
        targetValue = if (checked) scheme.onPrimary else scheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = AppDurations.MID_MS, easing = AppEasing.standard),
        label = "iconColor",
    )
    val androidPath = remember { android.graphics.Path() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = AppSpace.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(spacing.toggleIconPlateSize)
                .drawWithCache {
                    val composePath = Path()
                    onDrawBehind {
                        morph.toPath(progress = progress, path = androidPath)
                        composePath.reset()
                        composePath.addPath(androidPath.asComposePath())
                        val s = kotlin.math.min(size.width, size.height)
                        rotate(degrees = progress * 30f) {
                            translate(left = (size.width - s) / 2f, top = (size.height - s) / 2f) {
                                scale(s, s, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                                    drawPath(composePath, color = plateColor)
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(AppSpace.space22),
            )
        }
        Spacer(Modifier.width(AppSpace.space14))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
        ) {
            Text(
                text = title,
                style = AppText.CALLOUT.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                maxLines = subtitleMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(AppSpace.space10))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
