package com.origami.files.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import com.origami.files.R
import com.origami.files.data.AppUpdateRepository
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.theme.*
import kotlinx.coroutines.launch
import kotlin.math.min

private class MorphingPolygonShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = android.graphics.Path().also { morph.toPath(progress, it) }
        val s = min(size.width, size.height)
        path.transform(android.graphics.Matrix().apply { setScale(s, s); postTranslate((size.width - s) * 0.5f, (size.height - s) * 0.5f) })
        return Outline.Generic(path.asComposePath())
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DeveloperM3eCard(onOpenGithub: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = AppTheme.colorScheme; val haptic = LocalHapticFeedback.current
    var taps by remember { mutableIntStateOf(0) }
    val shapes = remember { listOf(MaterialShapes.Circle, MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Cookie12Sided, MaterialShapes.Cookie6Sided) }
    val morph = remember(taps) { Morph(shapes[((taps - 1).coerceAtLeast(0)) % shapes.size], shapes[taps % shapes.size]) }
    val progress = remember { Animatable(1f) }; val scale = remember { Animatable(1f) }
    LaunchedEffect(taps) {
        if (taps == 0) return@LaunchedEffect
        progress.snapTo(0f); scale.snapTo(1.16f)
        launch { progress.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)) }
        launch { scale.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
    }
    val avatarShape = MorphingPolygonShape(morph, progress.value.coerceIn(0f, 1f))
    DashboardCard(modifier = modifier, clipContent = true) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(56.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value }.clip(avatarShape).background(listOf(scheme.primary, scheme.tertiary, scheme.secondary)[taps % 3].copy(alpha = 0.25f)).clickable(remember { MutableInteractionSource() }, null) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); taps++ }.padding(2.5.dp)) {
                Image(painterResource(R.drawable.author_avatar), stringResource(R.string.about_avatar_cd, AppUpdateRepository.REPO_OWNER), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(avatarShape))
            }
            Text(AppUpdateRepository.REPO_OWNER, style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            FilledTonalButton(onOpenGithub, shape = AppShapes.Full, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), colors = ButtonDefaults.filledTonalButtonColors(scheme.primaryContainer, scheme.onPrimaryContainer)) { Text(stringResource(R.string.about_github_profile), style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), maxLines = 1, softWrap = false); Spacer(Modifier.width(4.dp)); Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(14.dp)) }
        }
    }
}
