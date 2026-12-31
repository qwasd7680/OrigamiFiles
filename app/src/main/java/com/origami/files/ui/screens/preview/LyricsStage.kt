package com.origami.files.ui.screens.preview

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.origami.files.R
import com.origami.files.data.LyricAlignment
import com.origami.files.data.ParsedLyrics
import com.origami.files.data.RubyLyricsAligner
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import kotlinx.coroutines.delay
import kotlin.math.abs

private val fadeOutsets = LayerOutsets(horizontal = 20.dp, vertical = 0.dp)
private val lineOutsets = LayerOutsets(32.dp)

@Composable
private fun SwitchLyricsPill(colors: ImmersivePlayerColors, compact: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(colors.accent.copy(alpha = 0.16f))
            .border(0.75.dp, colors.accent.copy(alpha = 0.42f), AppShapes.Full)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = if (compact) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(if (compact) 13.dp else 14.dp),
        )
        Text(
            text = stringResource(R.string.audio_switch_lyrics),
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = colors.accent,
            maxLines = 1,
        )
    }
}

@Composable
internal fun InlineLyricsPreviewCard(
    lyrics: ParsedLyrics,
    activeLyricIndex: Int,
    positionMs: State<Long>,
    colors: ImmersivePlayerColors,
    alignStart: Boolean = false,
    onToggleLyrics: () -> Unit,
) {
    val previewLine = when {
        lyrics.lines.isEmpty() -> null
        lyrics.isSynced && activeLyricIndex in lyrics.lines.indices -> lyrics.lines[activeLyricIndex]
        else -> lyrics.lines.firstOrNull()
    }
    val secondaryLine = when {
        previewLine?.translation != null -> previewLine.translation
        lyrics.translationLanguages.isNotEmpty() -> null
        lyrics.isSynced && activeLyricIndex + 1 in lyrics.lines.indices -> lyrics.lines[activeLyricIndex + 1].text
        !lyrics.isSynced && lyrics.lines.size > 1 -> lyrics.lines[1].text
        else -> null
    }
    val align = if (alignStart) TextAlign.Start else TextAlign.Center
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(AppShapes.ListGroup)
            .background(colors.surfacePill)
            .border(0.75.dp, colors.surfaceRim, AppShapes.ListGroup)
            .clickable(onClick = onToggleLyrics)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = if (alignStart) Alignment.Start else Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        if (previewLine == null) {
            Text(
                text = stringResource(R.string.audio_no_lyrics_inline),
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = colors.onSecondary,
                textAlign = align,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            if (!previewLine.romanization.isNullOrBlank()) {
                Text(
                    text = previewLine.romanization,
                    style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                    color = colors.onSecondary.copy(alpha = 0.85f),
                    textAlign = align,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (previewLine.hasWordTiming && lyrics.isSynced && activeLyricIndex in lyrics.lines.indices) {
                KaraokeLyricLineText(
                    line = previewLine,
                    positionMs = positionMs,
                    activeColor = colors.onPrimary,
                    inactiveColor = colors.onPrimary.copy(alpha = 0.36f),
                    glowColor = colors.accent,
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    textAlign = align,
                    maxLines = 1,
                    compactScale = true,
                )
            } else {
                Text(
                    text = previewLine.text,
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = colors.onPrimary,
                    textAlign = align,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!secondaryLine.isNullOrBlank()) {
                Text(
                    text = secondaryLine,
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = colors.accent,
                    textAlign = align,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun LyricsStageContent(
    bitmap: Bitmap?,
    title: String,
    subtitle: String,
    lyrics: ParsedLyrics,
    activeLyricIndex: Int,
    positionMs: State<Long>,
    colors: ImmersivePlayerColors,
    hasOnlineLyricOverride: Boolean,
    translationChoice: String,
    onTranslationChange: (String) -> Unit,
    onBackToCover: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSearchOnlineLyrics: () -> Unit,
    onRestoreLocalLyrics: () -> Unit,
    strictRubyRomanization: Boolean = true,
    timingStatusLabel: String? = null,
    compactHeader: Boolean = false,
    compactMode: Boolean = false,
) {
    val listState = rememberLazyListState()
    val finishedPosition = remember { mutableLongStateOf(Long.MAX_VALUE) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    val dragging by listState.interactionSource.collectIsDraggedAsState()
    var browsing by remember(lyrics) { mutableStateOf(false) }

    LaunchedEffect(dragging, lyrics) {
        if (dragging) {
            browsing = true
        } else if (browsing) {
            delay(3_000L)
            browsing = false
        }
    }
    LaunchedEffect(activeLyricIndex, lyrics, viewportHeight, browsing) {
        if (viewportHeight == 0 || browsing || !lyrics.isSynced || activeLyricIndex !in lyrics.lines.indices) {
            return@LaunchedEffect
        }
        withFrameNanos { }
        val info = listState.layoutInfo
        val anchor = (info.viewportSize.height * 0.32f).toInt()
        val visible = info.visibleItemsInfo.firstOrNull { it.index == activeLyricIndex }
        if (visible == null) {
            listState.scrollToItem(activeLyricIndex, -anchor + info.beforeContentPadding)
        } else {
            listState.animateScrollBy(
                value = (visible.offset + info.beforeContentPadding - anchor).toFloat(),
                animationSpec = spring(dampingRatio = 0.94f, stiffness = 105f),
            )
        }
    }

    val badge = if (lyrics.hasWordTiming) {
        stringResource(R.string.audio_lyrics_badge_word)
    } else {
        timingStatusLabel
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = if (compactHeader) 0.dp else AppSpace.space20),
    ) {
        if (!compactHeader) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Lg)
                    .background(colors.surfacePill)
                    .border(0.75.dp, colors.surfaceRim, AppShapes.Lg)
                    .clickable(onClick = onBackToCover)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(AppShapes.Md)
                        .background(colors.surfaceDock),
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                            contentDescription = title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = colors.accent)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = colors.onPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            subtitle.takeIf { it.isNotBlank() },
                            lyrics.sourceLabel.takeIf { it.isNotBlank() },
                            badge,
                        ).joinToString(" · "),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = colors.onSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SwitchLyricsPill(colors = colors, compact = false, onClick = onSearchOnlineLyrics)
            }
            Spacer(Modifier.height(AppSpace.space12))
        } else {
            val source = listOfNotNull(lyrics.sourceLabel.takeIf { it.isNotBlank() }, badge).joinToString(" · ")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (source.isNotBlank()) {
                    Text(
                        text = source,
                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                        color = colors.onSecondary.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                SwitchLyricsPill(colors = colors, compact = true, onClick = onSearchOnlineLyrics)
            }
        }

        if (lyrics.lines.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable(onClick = onBackToCover),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = colors.onSecondary.copy(alpha = 0.65f),
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = stringResource(R.string.audio_no_lyrics_title),
                        style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = colors.onPrimary,
                    )
                    Text(
                        text = stringResource(R.string.audio_no_lyrics_desc),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = colors.onSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onSearchOnlineLyrics,
                        shape = AppShapes.Full,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.onAccent,
                        ),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.audio_search_lyrics))
                    }
                }
            }
        } else {
            val density = LocalDensity.current
            val sungLiftPx = with(density) {
                (if (compactMode) KaraokeCompactSungLiftDp else KaraokeSungLiftDp).toPx()
            }
            val mainStyle = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily)
            val rubyStyle = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily).copy(
                fontSize = if (compactMode) 10.sp else 10.5.sp,
                lineHeight = if (compactMode) 12.sp else 13.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-0.15).sp,
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { viewportHeight = it.height }
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                        outsets = fadeOutsets
                    }
                    .drawWithCache {
                        val gutter = fadeOutsets.left.toPx()
                        val edge = (24.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(0.12f)
                        val mask = Brush.verticalGradient(
                            0f to Color.Transparent,
                            edge to Color.Black,
                            1f - edge to Color.Black,
                            1f to Color.Transparent,
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRect(
                                brush = mask,
                                topLeft = Offset(-gutter, 0f),
                                size = Size(size.width + 2f * gutter, size.height),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    },
                contentPadding = PaddingValues(
                    top = if (compactMode) 22.dp else 48.dp,
                    bottom = with(density) { (viewportHeight * 0.65f).toDp() },
                ),
                verticalArrangement = Arrangement.spacedBy(if (compactMode) 12.dp else 18.dp),
            ) {
                itemsIndexed(lyrics.lines, key = { idx, line -> "${idx}_${line.timeMs ?: -1L}" }) { idx, line ->
                    val isSinging by remember(line, lyrics.isSynced, positionMs) {
                        derivedStateOf { lyrics.isSynced && line.hasWordTiming && line.isSingingAt(positionMs.value) }
                    }
                    val isActive = lyrics.isSynced && (idx == activeLyricIndex || isSinging)
                    val hasHyphens = remember(line.text) { line.text.any(::isLyricHyphen) }
                    val keepFinalRuns = hasHyphens &&
                        lyrics.isSynced &&
                        line.hasWordTiming &&
                        !isActive &&
                        idx < activeLyricIndex
                    val drawPosition = if (keepFinalRuns) finishedPosition else positionMs
                    val isEnd = lyrics.isDuet && line.alignment == LyricAlignment.END
                    val lineAlign = if (isEnd) TextAlign.End else TextAlign.Start
                    val lineAlpha by animateFloatAsState(
                        targetValue = when {
                            !lyrics.isSynced -> 0.88f
                            isActive -> 1f
                            browsing -> 0.78f
                            abs(idx - activeLyricIndex) == 1 -> 0.56f
                            abs(idx - activeLyricIndex) == 2 -> 0.40f
                            else -> 0.29f
                        },
                        animationSpec = tween(360),
                        label = "lyricAlpha",
                    )
                    val pastLiftY by animateFloatAsState(
                        targetValue = if (lyrics.isSynced && line.hasWordTiming && idx < activeLyricIndex) {
                            -sungLiftPx
                        } else {
                            0f
                        },
                        animationSpec = tween(260),
                        label = "pastLift",
                    )
                    val activeCol = if (isActive) colors.onPrimary else colors.onSecondary
                    val inactiveCol = if (isActive) colors.onPrimary.copy(alpha = 0.34f) else colors.onSecondary

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = if (isEnd) Alignment.CenterEnd else Alignment.CenterStart,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth(if (lyrics.isDuet) 0.86f else 1f)
                                .clickable(enabled = line.timeMs != null) {
                                    browsing = false
                                    line.timeMs?.let(onSeekTo)
                                }
                                .padding(horizontal = if (compactMode) 6.dp else 10.dp, vertical = 8.dp)
                                .graphicsLayer {
                                    alpha = lineAlpha
                                    outsets = lineOutsets
                                },
                            horizontalAlignment = if (isEnd) Alignment.End else Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            val rubySegments = remember(line.text, line.romanization, strictRubyRomanization) {
                                if (strictRubyRomanization) {
                                    RubyLyricsAligner.align(line.text, line.romanization)
                                } else {
                                    null
                                }
                            }
                            if (rubySegments != null) {
                                RubyLyricLineText(
                                    line = line,
                                    segments = rubySegments,
                                    isActive = isActive || keepFinalRuns,
                                    positionMs = drawPosition,
                                    activeColor = activeCol,
                                    inactiveColor = inactiveCol,
                                    rubyActiveColor = if (isActive) {
                                        colors.onPrimary.copy(alpha = 0.90f)
                                    } else {
                                        colors.onSecondary.copy(alpha = 0.72f)
                                    },
                                    rubyInactiveColor = if (isActive) {
                                        colors.onSecondary.copy(alpha = 0.44f)
                                    } else {
                                        colors.onSecondary.copy(alpha = 0.72f)
                                    },
                                    glowColor = colors.accent,
                                    mainStyle = mainStyle,
                                    rubyStyle = rubyStyle,
                                    textAlign = lineAlign,
                                    pastLiftPx = pastLiftY,
                                    compactScale = compactMode,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                if (!line.romanization.isNullOrBlank()) {
                                    Text(
                                        text = line.romanization,
                                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                        color = colors.onSecondary.copy(alpha = if (isActive) 0.9f else 0.72f),
                                        textAlign = lineAlign,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if ((isActive || keepFinalRuns) && line.hasWordTiming) {
                                    KaraokeLyricLineText(
                                        line = line,
                                        positionMs = drawPosition,
                                        activeColor = activeCol,
                                        inactiveColor = inactiveCol,
                                        glowColor = colors.accent,
                                        style = mainStyle,
                                        textAlign = lineAlign,
                                        modifier = Modifier.fillMaxWidth(),
                                        compactScale = compactMode,
                                    )
                                } else {
                                    Text(
                                        text = line.text,
                                        style = mainStyle,
                                        color = activeCol,
                                        textAlign = lineAlign,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .graphicsLayer { translationY = pastLiftY },
                                    )
                                }
                            }
                            if (!line.translation.isNullOrBlank()) {
                                Text(
                                    text = line.translation,
                                    style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                    color = if (isActive) colors.accent else colors.onSecondary,
                                    textAlign = lineAlign,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
