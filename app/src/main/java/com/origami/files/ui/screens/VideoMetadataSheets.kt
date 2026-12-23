package com.origami.files.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.BitmapImage
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.RemoteHttpImageRequest
import com.origami.files.data.VideoArtworkRef
import com.origami.files.data.VideoLibraryGroup
import com.origami.files.data.VideoMediaType
import com.origami.files.data.VideoMetadataProvider
import com.origami.files.data.VideoScrapeCandidate
import com.origami.files.data.VideoScrapeConfig
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private val RatingStarGold = Color(0xFFFFCA28)

/**
 * Unified artwork renderer for scraped posters, backdrops, and episode stills across:
 * - Remote HTTP/HTTPS URLs (TMDB, Bangumi, TVMaze via [RemoteHttpImageRequest] disk cache)
 * - Local sidecar artwork (`file://.../poster.jpg`)
 * - Remote NAS sidecar artwork (`remote::SMB::...`)
 * Smoothly falls back to [fallbackItem]'s video thumbnail or a styled placeholder when missing.
 */
@Composable
internal fun VideoArtworkImage(
    artworkRef: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: Shape = AppShapes.Md,
    maxDimensionPx: Int = 560,
    contentScale: ContentScale = ContentScale.Crop,
    fallbackItem: FileItem? = null,
    onBitmapLoaded: ((Bitmap) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scheme = AppTheme.colorScheme
    val model: Any? = remember(artworkRef, maxDimensionPx) {
        when {
            artworkRef.isNullOrBlank() -> null
            VideoArtworkRef.isHttpUrl(artworkRef) -> RemoteHttpImageRequest(artworkRef, maxDimensionPx)
            VideoArtworkRef.localPathOrNull(artworkRef) != null -> File(VideoArtworkRef.localPathOrNull(artworkRef)!!)
            else -> VideoArtworkRef.toSmbImageRequestOrNull(artworkRef, maxDimensionPx)
        }
    }

    if (model == null) {
        if (fallbackItem != null) {
            FileThumbnail(
                item = fallbackItem,
                size = null,
                shape = shape,
                modifier = modifier,
            )
        } else {
            Box(
                modifier = modifier
                    .clip(shape)
                    .background(scheme.surfaceVariant.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        return
    }

    val request = remember(context, model) {
        ImageRequest.Builder(context)
            .data(model)
            .crossfade(220)
            .build()
    }

    SubcomposeAsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = contentScale,
        onSuccess = { success ->
            if (onBitmapLoaded != null) {
                (success.result.image as? BitmapImage)?.bitmap?.let(onBitmapLoaded)
            }
        },
        loading = {
            if (fallbackItem != null) {
                FileThumbnail(
                    item = fallbackItem,
                    size = null,
                    shape = shape,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(scheme.surfaceVariant.copy(alpha = 0.55f)),
                )
            }
        },
        error = {
            if (fallbackItem != null) {
                FileThumbnail(
                    item = fallbackItem,
                    size = null,
                    shape = shape,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(scheme.surfaceVariant.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        },
        modifier = modifier.clip(shape),
    )
}

@Composable
internal fun VideoRatingBadge(
    rating: Double,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.66f), AppShapes.Full)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Star,
            contentDescription = null,
            tint = RatingStarGold,
            modifier = Modifier.size(11.dp),
        )
        Text(
            text = String.format(Locale.US, "%.1f", rating),
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = Color.White,
            maxLines = 1,
        )
    }
}

@Composable
internal fun VideoProviderBadge(
    provider: VideoMetadataProvider,
    modifier: Modifier = Modifier,
) {
    val tint = when (provider) {
        VideoMetadataProvider.TMDB -> Color(0xFF01B4E4)
        VideoMetadataProvider.BANGUMI -> Color(0xFFF09199)
        VideoMetadataProvider.TVMAZE -> Color(0xFF3C948B)
        VideoMetadataProvider.LOCAL_NFO -> AppAccents.indigo
    }
    Box(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(tint.copy(alpha = 0.16f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = provider.label,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
internal fun VideoScrapeProgressBanner(
    currentTitle: String?,
    done: Int,
    total: Int,
    onCancel: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(
        padding = PaddingValues(horizontal = AppSpace.space16, vertical = AppSpace.space12),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.2.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.video_scrape_progress_title, currentTitle.orEmpty()),
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.video_scrape_progress_stats, done, total),
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.player_stop_scan))
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Manual Video Metadata Search & Match Bottom Sheet
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoMetadataSearchSheet(
    target: VideoLibraryGroup,
    hasExistingMatch: Boolean,
    hasTmdbKey: Boolean,
    searchState: VideoMetadataSearchState,
    onQueryChange: (String) -> Unit,
    onFilterChange: (VideoMediaType?) -> Unit,
    onSearch: (String) -> Unit,
    onSelectCandidate: (VideoScrapeCandidate) -> Unit,
    onClearMatch: () -> Unit,
    onOpenScrapeSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.CARD),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.space18)
                .padding(bottom = AppSpace.space24),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.video_match_sheet_title),
                        style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                    )
                    Text(
                        text = target.displayName,
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasExistingMatch) {
                    TextButton(onClick = {
                        onClearMatch()
                        onDismiss()
                    }) {
                        Text(
                            text = stringResource(R.string.video_match_clear),
                            color = AppTheme.status.destructive,
                        )
                    }
                }
            }

            if (!hasTmdbKey) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Md)
                        .background(scheme.primaryContainer.copy(alpha = 0.45f))
                        .clickable {
                            onDismiss()
                            onOpenScrapeSettings()
                        }
                        .padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.video_match_no_tmdb_hint),
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                            maxLines = 2,
                        )
                    }
                    Spacer(Modifier.width(AppSpace.space8))
                    Text(
                        text = stringResource(R.string.video_match_configure_tmdb),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.primary,
                    )
                }
            }

            OutlinedTextField(
                value = searchState.query,
                onValueChange = onQueryChange,
                placeholder = { Text(stringResource(R.string.video_match_search_hint)) },
                singleLine = true,
                shape = AppShapes.Full,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (searchState.query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(
                            onClick = { onSearch(searchState.query) },
                            enabled = searchState.query.isNotBlank() && !searchState.isLoading && !searchState.isApplying,
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = scheme.primary)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(searchState.query) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = currentSurfaceColor(SurfaceLevel.PAGE),
                    unfocusedContainerColor = currentSurfaceColor(SurfaceLevel.PAGE),
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectablePillChip(
                    label = stringResource(R.string.player_source_all),
                    selected = searchState.mediaTypeFilter == null,
                    onClick = { onFilterChange(null) },
                )
                SelectablePillChip(
                    label = stringResource(R.string.video_type_tv),
                    selected = searchState.mediaTypeFilter == VideoMediaType.TV,
                    onClick = { onFilterChange(VideoMediaType.TV) },
                )
                SelectablePillChip(
                    label = stringResource(R.string.video_type_movie),
                    selected = searchState.mediaTypeFilter == VideoMediaType.MOVIE,
                    onClick = { onFilterChange(VideoMediaType.MOVIE) },
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
            ) {
                when {
                    searchState.isApplying -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            LoadingIndicator(modifier = Modifier.size(34.dp))
                            Spacer(Modifier.height(AppSpace.space10))
                            Text(
                                text = stringResource(R.string.video_match_applying),
                                style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    searchState.isLoading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LoadingIndicator(modifier = Modifier.size(32.dp))
                        }
                    }
                    searchState.searchedOnce && searchState.candidates.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.video_match_no_results),
                                style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            contentPadding = PaddingValues(vertical = AppSpace.space4),
                        ) {
                            items(searchState.candidates, key = { it.uniqueId }) { candidate ->
                                VideoCandidateRow(
                                    candidate = candidate,
                                    onClick = { onSelectCandidate(candidate) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoCandidateRow(
    candidate: VideoScrapeCandidate,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Lg)
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .border(AppSizes.hairline, scheme.outlineVariant.copy(alpha = 0.6f), AppShapes.Lg)
            .clickable(onClick = onClick)
            .padding(AppSpace.space10),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
        verticalAlignment = Alignment.Top,
    ) {
        VideoArtworkImage(
            artworkRef = candidate.posterRef,
            contentDescription = candidate.title,
            shape = AppShapes.Sm,
            maxDimensionPx = 240,
            modifier = Modifier
                .width(56.dp)
                .aspectRatio(2f / 3f),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = candidate.title,
                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (candidate.originalTitle.isNotBlank()) {
                Text(
                    text = candidate.originalTitle,
                    style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
            ) {
                VideoProviderBadge(provider = candidate.provider)
                MediaSourceTag(
                    label = stringResource(
                        if (candidate.mediaType == VideoMediaType.TV) R.string.video_type_tv else R.string.video_type_movie,
                    ),
                )
                candidate.year?.let { y ->
                    Text(
                        text = y.toString(),
                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
                candidate.rating?.let { r ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = RatingStarGold,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f", r),
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                    }
                }
            }
            if (candidate.overview.isNotBlank()) {
                Text(
                    text = candidate.overview,
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Video Scraping Settings Bottom Sheet (TMDB Key / Proxy / Sources / Cache)
// ═══════════════════════════════════════════════════════════════════════════════

private data class ScrapeLangOption(val code: String, val labelRes: Int?, val literal: String?)

private val ScrapeLanguageOptions = listOf(
    ScrapeLangOption("auto", R.string.video_scrape_lang_auto, null),
    ScrapeLangOption("zh-CN", null, "简体中文"),
    ScrapeLangOption("zh-TW", null, "繁體中文"),
    ScrapeLangOption("en-US", null, "English"),
    ScrapeLangOption("ja-JP", null, "日本語"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoScrapeSettingsSheet(
    config: VideoScrapeConfig,
    cachedCount: Int,
    isScraping: Boolean,
    onSaveConfig: (VideoScrapeConfig) -> Unit,
    onTestTmdb: suspend (VideoScrapeConfig) -> Result<Unit>,
    onScrapeAllNow: (VideoScrapeConfig) -> Unit,
    onClearCache: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var enabled by remember(config) { mutableStateOf(config.enabled) }
    var tmdbKey by remember(config) { mutableStateOf(config.tmdbApiKey) }
    var showKey by remember { mutableStateOf(false) }
    var apiBase by remember(config) { mutableStateOf(config.tmdbApiBaseUrl) }
    var imgBase by remember(config) { mutableStateOf(config.tmdbImageBaseUrl) }
    var showProxyFields by remember(config) {
        mutableStateOf(config.tmdbApiBaseUrl.isNotBlank() || config.tmdbImageBaseUrl.isNotBlank())
    }
    var bangumiEnabled by remember(config) { mutableStateOf(config.bangumiEnabled) }
    var tvmazeEnabled by remember(config) { mutableStateOf(config.tvmazeEnabled) }
    var localNfoEnabled by remember(config) { mutableStateOf(config.localNfoEnabled) }
    var language by remember(config) { mutableStateOf(config.language) }

    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun buildDraft(): VideoScrapeConfig = VideoScrapeConfig(
        enabled = enabled,
        tmdbApiKey = tmdbKey.trim(),
        tmdbApiBaseUrl = apiBase.trim(),
        tmdbImageBaseUrl = imgBase.trim(),
        bangumiEnabled = bangumiEnabled,
        tvmazeEnabled = tvmazeEnabled,
        localNfoEnabled = localNfoEnabled,
        language = language,
    )

    val testOkLabel = stringResource(R.string.video_scrape_test_ok)

    ModalBottomSheet(
        onDismissRequest = {
            onSaveConfig(buildDraft())
            onDismiss()
        },
        sheetState = sheetState,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.CARD),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpace.space18)
                .padding(bottom = AppSpace.space28),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = scheme.primary)
                    Text(
                        text = stringResource(R.string.video_scrape_settings_title),
                        style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                    )
                }
                TextButton(
                    onClick = {
                        onSaveConfig(buildDraft())
                        onDismiss()
                    },
                ) {
                    Text(stringResource(R.string.video_scrape_save))
                }
            }

            // Master auto-scrape switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Lg)
                    .background(currentSurfaceColor(SurfaceLevel.PAGE))
                    .clickable {
                        enabled = !enabled
                        onSaveConfig(buildDraft())
                    }
                    .padding(horizontal = AppSpace.space14, vertical = AppSpace.space12),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.video_scrape_auto_title),
                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.video_scrape_auto_sub),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        onSaveConfig(buildDraft())
                    },
                )
            }

            // TMDB Configuration Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Lg)
                    .background(currentSurfaceColor(SurfaceLevel.PAGE))
                    .padding(AppSpace.space14),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, tint = Color(0xFF01B4E4), modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.video_scrape_tmdb_section),
                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                    )
                }

                OutlinedTextField(
                    value = tmdbKey,
                    onValueChange = {
                        tmdbKey = it
                        testResult = null
                    },
                    label = { Text(stringResource(R.string.video_scrape_tmdb_key_label)) },
                    supportingText = { Text(stringResource(R.string.video_scrape_tmdb_key_hint)) },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            if (tmdbKey.isNotEmpty()) {
                                IconButton(onClick = {
                                    tmdbKey = ""
                                    testResult = null
                                }) {
                                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    },
                    shape = AppShapes.Md,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Sm)
                        .clickable { showProxyFields = !showProxyFields }
                        .padding(vertical = AppSpace.space4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        Icon(Icons.Rounded.Public, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.video_scrape_tmdb_proxy_toggle),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = if (showProxyFields) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }

                AnimatedVisibility(visible = showProxyFields) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        OutlinedTextField(
                            value = apiBase,
                            onValueChange = {
                                apiBase = it
                                testResult = null
                            },
                            label = { Text(stringResource(R.string.video_scrape_tmdb_api_base)) },
                            placeholder = { Text(VideoScrapeConfig.DEFAULT_TMDB_API_BASE) },
                            singleLine = true,
                            shape = AppShapes.Md,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = imgBase,
                            onValueChange = { imgBase = it },
                            label = { Text(stringResource(R.string.video_scrape_tmdb_img_base)) },
                            placeholder = { Text(VideoScrapeConfig.DEFAULT_TMDB_IMAGE_BASE) },
                            singleLine = true,
                            shape = AppShapes.Md,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = {
                            val draft = buildDraft()
                            onSaveConfig(draft)
                            testing = true
                            testResult = null
                            scope.launch {
                                val res = onTestTmdb(draft)
                                testing = false
                                testResult = res.fold(
                                    onSuccess = { true to testOkLabel },
                                    onFailure = { false to (it.message ?: "Error") },
                                )
                            }
                        },
                        enabled = tmdbKey.isNotBlank() && !testing,
                        shape = AppShapes.Full,
                    ) {
                        if (testing) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(AppSpace.space6))
                            Text(stringResource(R.string.video_scrape_testing))
                        } else {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(AppSpace.space6))
                            Text(stringResource(R.string.video_scrape_test_conn))
                        }
                    }

                    testResult?.let { (ok, msg) ->
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (ok) AppTheme.status.success else AppTheme.status.warning,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = msg,
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = if (ok) AppTheme.status.success else AppTheme.status.warning,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Free / Built-in Sources Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Lg)
                    .background(currentSurfaceColor(SurfaceLevel.PAGE))
                    .padding(AppSpace.space14),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
            ) {
                Text(
                    text = stringResource(R.string.video_scrape_sources_section),
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
                SourceToggleRow(
                    title = stringResource(R.string.video_scrape_bangumi_title),
                    subtitle = stringResource(R.string.video_scrape_bangumi_sub),
                    checked = bangumiEnabled,
                    onCheckedChange = {
                        bangumiEnabled = it
                        onSaveConfig(buildDraft())
                    },
                )
                HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant.copy(alpha = 0.5f))
                SourceToggleRow(
                    title = stringResource(R.string.video_scrape_tvmaze_title),
                    subtitle = stringResource(R.string.video_scrape_tvmaze_sub),
                    checked = tvmazeEnabled,
                    onCheckedChange = {
                        tvmazeEnabled = it
                        onSaveConfig(buildDraft())
                    },
                )
                HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant.copy(alpha = 0.5f))
                SourceToggleRow(
                    title = stringResource(R.string.video_scrape_nfo_title),
                    subtitle = stringResource(R.string.video_scrape_nfo_sub),
                    checked = localNfoEnabled,
                    onCheckedChange = {
                        localNfoEnabled = it
                        onSaveConfig(buildDraft())
                    },
                )
            }

            // Language selector
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                Text(
                    text = stringResource(R.string.video_scrape_lang_title),
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    ScrapeLanguageOptions.forEach { opt ->
                        val label = opt.literal ?: stringResource(opt.labelRes!!)
                        SelectablePillChip(
                            label = label,
                            selected = language.equals(opt.code, ignoreCase = true),
                            onClick = {
                                language = opt.code
                                onSaveConfig(buildDraft())
                            },
                        )
                    }
                }
            }

            // Cache & Batch Actions
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Lg)
                    .background(currentSurfaceColor(SurfaceLevel.PAGE))
                    .padding(AppSpace.space14),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.video_scrape_cache_section),
                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.video_scrape_cache_count, cachedCount),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                ) {
                    Button(
                        onClick = {
                            val draft = buildDraft()
                            onSaveConfig(draft)
                            onScrapeAllNow(draft)
                            onDismiss()
                        },
                        enabled = !isScraping,
                        shape = AppShapes.Full,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(AppSpace.space6))
                        Text(stringResource(R.string.video_scrape_now_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onClearCache,
                        enabled = cachedCount > 0,
                        shape = AppShapes.Full,
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = if (cachedCount > 0) AppTheme.status.destructive else scheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(AppSpace.space4))
                        Text(
                            text = stringResource(R.string.video_scrape_clear_cache_btn),
                            color = if (cachedCount > 0) AppTheme.status.destructive else scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = AppSpace.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
            )
            Text(
                text = subtitle,
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
