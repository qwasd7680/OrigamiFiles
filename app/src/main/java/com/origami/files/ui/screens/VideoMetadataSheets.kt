package com.origami.files.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import com.origami.files.data.*
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private val RatingStarGold = Color(0xFFFFCA28)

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
    val model: Any? = remember(artworkRef, maxDimensionPx) {
        when {
            artworkRef.isNullOrBlank() -> null
            VideoArtworkRef.isHttpUrl(artworkRef) -> RemoteHttpImageRequest(artworkRef, maxDimensionPx)
            else -> VideoArtworkRef.localPathOrNull(artworkRef)?.let(::File)
                ?: VideoArtworkRef.toSmbImageRequestOrNull(artworkRef, maxDimensionPx)
        }
    }
    if (model == null) {
        ArtworkFallback(fallbackItem, shape, showIcon = true, modifier = modifier)
        return
    }
    val request = remember(context, model) { ImageRequest.Builder(context).data(model).crossfade(220).build() }
    SubcomposeAsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = contentScale,
        onSuccess = { s -> if (onBitmapLoaded != null) (s.result.image as? BitmapImage)?.bitmap?.let(onBitmapLoaded) },
        loading = { ArtworkFallback(fallbackItem, shape, showIcon = false, modifier = Modifier.fillMaxSize()) },
        error = { ArtworkFallback(fallbackItem, shape, showIcon = true, modifier = Modifier.fillMaxSize()) },
        modifier = modifier.clip(shape),
    )
}

@Composable
private fun ArtworkFallback(fallbackItem: FileItem?, shape: Shape, showIcon: Boolean, modifier: Modifier) {
    val scheme = AppTheme.colorScheme
    if (fallbackItem != null) {
        FileThumbnail(fallbackItem, size = null, shape = shape, modifier = modifier)
    } else {
        Box(modifier.clip(shape).background(scheme.surfaceVariant.copy(alpha = if (showIcon) 0.65f else 0.55f)), contentAlignment = Alignment.Center) {
            if (showIcon) Icon(Icons.Rounded.Movie, null, tint = scheme.onSurfaceVariant.copy(alpha = 0.5f), modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
internal fun VideoRatingBadge(rating: Double, modifier: Modifier = Modifier) {
    TagBadge(
        text = String.format(Locale.US, "%.1f", rating),
        containerColor = Color.Black.copy(alpha = 0.66f),
        contentColor = Color.White,
        icon = Icons.Rounded.Star,
        modifier = modifier,
    )
}

@Composable
internal fun VideoProviderBadge(provider: VideoMetadataProvider, modifier: Modifier = Modifier) {
    val tint = when (provider) {
        VideoMetadataProvider.TMDB -> Color(0xFF01B4E4)
        VideoMetadataProvider.BANGUMI -> Color(0xFFF09199)
        VideoMetadataProvider.TVMAZE -> Color(0xFF3C948B)
        VideoMetadataProvider.LOCAL_NFO -> AppAccents.indigo
    }
    TagBadge(text = provider.label, containerColor = tint.copy(alpha = 0.16f), contentColor = tint, modifier = modifier)
}

@Composable
internal fun VideoScrapeProgressBanner(currentTitle: String?, done: Int, total: Int, onCancel: () -> Unit) {
    AsyncProgressBanner(
        title = stringResource(R.string.video_scrape_progress_title, currentTitle.orEmpty()),
        subtitle = stringResource(R.string.video_scrape_progress_stats, done, total),
        onStop = onCancel,
    )
}

// ─── Manual Video Metadata Search & Match Sheet ───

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
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpace.space18).padding(bottom = AppSpace.space24),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.video_match_sheet_title), style = AppText.TITLE3.style(true, AppTheme.fontFamily), color = scheme.onSurface)
                    Text(target.displayName, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (hasExistingMatch) {
                    TextButton(onClick = { onClearMatch(); onDismiss() }) {
                        Text(stringResource(R.string.video_match_clear), color = AppTheme.status.destructive)
                    }
                }
            }
            if (!hasTmdbKey) {
                Row(
                    Modifier.fillMaxWidth().clip(AppShapes.Md).background(scheme.primaryContainer.copy(alpha = 0.45f))
                        .clickable { onDismiss(); onOpenScrapeSettings() }
                        .padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    Icon(Icons.Rounded.Key, null, tint = scheme.primary, modifier = Modifier.size(AppSpace.space16))
                    Text(stringResource(R.string.video_match_no_tmdb_hint), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 2, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.video_match_configure_tmdb), style = AppText.CAPTION1.style(true, AppTheme.fontFamily), color = scheme.primary)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                OrigamiSearchField(
                    query = searchState.query,
                    onQueryChange = onQueryChange,
                    placeholder = stringResource(R.string.video_match_search_hint),
                    onSearch = { onSearch(searchState.query) },
                    modifier = Modifier.weight(1f),
                )
                FilledTonalIconButton(
                    onClick = { onSearch(searchState.query) },
                    enabled = searchState.query.isNotBlank() && !searchState.isLoading && !searchState.isApplying,
                ) { Icon(Icons.Rounded.AutoAwesome, stringResource(R.string.common_search), tint = scheme.primary) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8), verticalAlignment = Alignment.CenterVertically) {
                listOf(null to R.string.player_source_all, VideoMediaType.TV to R.string.video_type_tv, VideoMediaType.MOVIE to R.string.video_type_movie).forEach { (type, res) ->
                    PillChip(stringResource(res), searchState.mediaTypeFilter == type, { onFilterChange(type) })
                }
            }
            Box(Modifier.fillMaxWidth().height(380.dp)) {
                when {
                    searchState.isApplying || searchState.isLoading -> Column(
                        Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        LoadingIndicator(Modifier.size(AppSpace.space32))
                        if (searchState.isApplying) {
                            Spacer(Modifier.height(AppSpace.space10))
                            Text(stringResource(R.string.video_match_applying), style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                        }
                    }
                    searchState.searchedOnce && searchState.candidates.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.video_match_no_results), style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                    }
                    else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(AppSpace.space8), contentPadding = PaddingValues(vertical = AppSpace.space4)) {
                        items(searchState.candidates, key = { it.uniqueId }) { candidate ->
                            VideoCandidateRow(candidate) { onSelectCandidate(candidate) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoCandidateRow(candidate: VideoScrapeCandidate, onClick: () -> Unit) {
    val scheme = AppTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(AppShapes.Lg).background(currentSurfaceColor(SurfaceLevel.INSET))
            .border(AppSizes.hairline, scheme.outlineVariant.copy(alpha = 0.6f), AppShapes.Lg)
            .clickable(onClick = onClick).padding(AppSpace.space10),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
        verticalAlignment = Alignment.Top,
    ) {
        VideoArtworkImage(candidate.posterRef, candidate.title, Modifier.width(56.dp).aspectRatio(2f / 3f), shape = AppShapes.Sm, maxDimensionPx = 240)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
            Text(candidate.title, style = AppText.SUBHEADLINE.style(true, AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (candidate.originalTitle.isNotBlank()) {
                Text(candidate.originalTitle, style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                VideoProviderBadge(candidate.provider)
                TagBadge(stringResource(if (candidate.mediaType == VideoMediaType.TV) R.string.video_type_tv else R.string.video_type_movie), containerColor = scheme.surfaceVariant, contentColor = scheme.onSurfaceVariant)
                candidate.year?.let { Text(it.toString(), style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant) }
                candidate.rating?.let { r ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
                        Icon(Icons.Rounded.Star, null, tint = RatingStarGold, modifier = Modifier.size(AppSpace.space12))
                        Text(String.format(Locale.US, "%.1f", r), style = AppText.CAPTION2.style(true, AppTheme.fontFamily), color = scheme.onSurface)
                    }
                }
            }
            if (candidate.overview.isNotBlank()) {
                Text(candidate.overview, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ─── Video Scraping Settings Sheet ───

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
    var enabled by remember { mutableStateOf(config.enabled) }
    var tmdbKey by remember { mutableStateOf(config.tmdbApiKey) }
    var showKey by remember { mutableStateOf(false) }
    var apiBase by remember { mutableStateOf(config.tmdbApiBaseUrl) }
    var imgBase by remember { mutableStateOf(config.tmdbImageBaseUrl) }
    var showProxyFields by remember { mutableStateOf(config.tmdbApiBaseUrl.isNotBlank() || config.tmdbImageBaseUrl.isNotBlank()) }
    var bangumiEnabled by remember { mutableStateOf(config.bangumiEnabled) }
    var tvmazeEnabled by remember { mutableStateOf(config.tvmazeEnabled) }
    var localNfoEnabled by remember { mutableStateOf(config.localNfoEnabled) }
    var language by remember { mutableStateOf(config.language) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun draft() = VideoScrapeConfig(enabled, tmdbKey.trim(), apiBase.trim(), imgBase.trim(), bangumiEnabled, tvmazeEnabled, localNfoEnabled, language)
    val saveAndClose = { onSaveConfig(draft()); onDismiss() }
    val testOkLabel = stringResource(R.string.video_scrape_test_ok)

    OrigamiBottomSheet(onDismissRequest = saveAndClose) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = AppSpace.space18).padding(bottom = AppSpace.space28),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = scheme.primary)
                    Text(stringResource(R.string.video_scrape_settings_title), style = AppText.TITLE3.style(true, AppTheme.fontFamily), color = scheme.onSurface)
                }
                TextButton(onClick = saveAndClose) { Text(stringResource(R.string.video_scrape_save)) }
            }

            Column(Modifier.fillMaxWidth().clip(AppShapes.Lg).background(currentSurfaceColor(SurfaceLevel.INSET))) {
                PrismSwitchRow(
                    title = stringResource(R.string.video_scrape_auto_title),
                    subtitle = stringResource(R.string.video_scrape_auto_sub),
                    checked = enabled,
                    onCheckedChange = { enabled = it; onSaveConfig(draft()) },
                )
            }

            // TMDB Configuration
            Column(Modifier.fillMaxWidth().clip(AppShapes.Lg).background(currentSurfaceColor(SurfaceLevel.INSET)).padding(AppSpace.space14), verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                    Icon(Icons.Rounded.Key, null, tint = Color(0xFF01B4E4), modifier = Modifier.size(AppSpace.space18))
                    Text(stringResource(R.string.video_scrape_tmdb_section), style = AppText.SUBHEADLINE.style(true, AppTheme.fontFamily), color = scheme.onSurface)
                }
                OutlinedTextField(
                    value = tmdbKey, onValueChange = { tmdbKey = it; testResult = null },
                    label = { Text(stringResource(R.string.video_scrape_tmdb_key_label)) },
                    supportingText = { Text(stringResource(R.string.video_scrape_tmdb_key_hint)) },
                    singleLine = true, shape = AppShapes.Md, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSaveConfig(draft()) }),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { showKey = !showKey }) { Icon(if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null, Modifier.size(AppSpace.space18)) }
                            if (tmdbKey.isNotEmpty()) IconButton(onClick = { tmdbKey = ""; testResult = null }) { Icon(Icons.Rounded.Close, null, Modifier.size(AppSpace.space18)) }
                        }
                    },
                )
                Row(Modifier.fillMaxWidth().clip(AppShapes.Sm).clickable { showProxyFields = !showProxyFields }.padding(vertical = AppSpace.space4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                        Icon(Icons.Rounded.Public, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(AppSpace.space16))
                        Text(stringResource(R.string.video_scrape_tmdb_proxy_toggle), style = AppText.CAPTION1.style(true, AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                    }
                    Icon(if (showProxyFields) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(AppSpace.space18))
                }
                AnimatedVisibility(showProxyFields) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        OutlinedTextField(apiBase, { apiBase = it; testResult = null }, label = { Text(stringResource(R.string.video_scrape_tmdb_api_base)) }, placeholder = { Text(VideoScrapeConfig.DEFAULT_TMDB_API_BASE) }, singleLine = true, shape = AppShapes.Md, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(imgBase, { imgBase = it }, label = { Text(stringResource(R.string.video_scrape_tmdb_img_base)) }, placeholder = { Text(VideoScrapeConfig.DEFAULT_TMDB_IMAGE_BASE) }, singleLine = true, shape = AppShapes.Md, modifier = Modifier.fillMaxWidth())
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(
                        enabled = tmdbKey.isNotBlank() && !testing,
                        shape = AppShapes.Full,
                        onClick = {
                            val d = draft(); onSaveConfig(d); testing = true; testResult = null
                            scope.launch {
                                val res = onTestTmdb(d); testing = false
                                testResult = res.fold({ true to testOkLabel }, { false to (it.message ?: "Error") })
                            }
                        },
                    ) {
                        if (testing) LoadingIndicator(Modifier.size(AppSpace.space18)) else Icon(Icons.Rounded.Tune, null, Modifier.size(AppSpace.space16))
                        Spacer(Modifier.width(AppSpace.space6))
                        Text(stringResource(if (testing) R.string.video_scrape_testing else R.string.video_scrape_test_conn))
                    }
                    testResult?.let { (ok, msg) ->
                        val tint = if (ok) AppTheme.status.success else AppTheme.status.warning
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
                            Icon(if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null, tint = tint, modifier = Modifier.size(AppSpace.space16))
                            Text(msg, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = tint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // Built-in Sources
            val sourceToggles = listOf(
                Triple(R.string.video_scrape_bangumi_title, R.string.video_scrape_bangumi_sub, bangumiEnabled to { v: Boolean -> bangumiEnabled = v; onSaveConfig(draft()) }),
                Triple(R.string.video_scrape_tvmaze_title, R.string.video_scrape_tvmaze_sub, tvmazeEnabled to { v: Boolean -> tvmazeEnabled = v; onSaveConfig(draft()) }),
                Triple(R.string.video_scrape_nfo_title, R.string.video_scrape_nfo_sub, localNfoEnabled to { v: Boolean -> localNfoEnabled = v; onSaveConfig(draft()) }),
            )
            Column(Modifier.fillMaxWidth().clip(AppShapes.Lg).background(currentSurfaceColor(SurfaceLevel.INSET))) {
                Text(stringResource(R.string.video_scrape_sources_section), style = AppText.SUBHEADLINE.style(true, AppTheme.fontFamily), color = scheme.onSurface, modifier = Modifier.padding(start = AppSpace.space14, top = AppSpace.space12, bottom = AppSpace.space4))
                sourceToggles.forEachIndexed { idx, (titleRes, subRes, stateAndSetter) ->
                    PrismSwitchRow(stringResource(titleRes), stateAndSetter.first, stateAndSetter.second, subtitle = stringResource(subRes))
                    if (idx < sourceToggles.lastIndex) HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant.copy(alpha = 0.5f), modifier = Modifier.padding(horizontal = AppSpace.space14))
                }
            }

            // Language selector
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                Text(stringResource(R.string.video_scrape_lang_title), style = AppText.SUBHEADLINE.style(true, AppTheme.fontFamily), color = scheme.onSurface)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    ScrapeLanguageOptions.forEach { opt ->
                        val optLabel = opt.literal ?: opt.labelRes?.let { stringResource(it) }.orEmpty()
                        PillChip(optLabel, language.equals(opt.code, ignoreCase = true), { language = opt.code; onSaveConfig(draft()) })
                    }
                }
            }

            // Cache & Batch Actions
            Column(Modifier.fillMaxWidth().clip(AppShapes.Lg).background(currentSurfaceColor(SurfaceLevel.INSET)).padding(AppSpace.space14), verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.video_scrape_cache_section), style = AppText.SUBHEADLINE.style(true, AppTheme.fontFamily), color = scheme.onSurface)
                    Text(stringResource(R.string.video_scrape_cache_count, cachedCount), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                    Button(onClick = { val d = draft(); onSaveConfig(d); onScrapeAllNow(d); onDismiss() }, enabled = !isScraping, shape = AppShapes.Full, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(AppSpace.space16)); Spacer(Modifier.width(AppSpace.space6))
                        Text(stringResource(R.string.video_scrape_now_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val destructiveTint = if (cachedCount > 0) AppTheme.status.destructive else scheme.onSurfaceVariant
                    OutlinedButton(onClick = onClearCache, enabled = cachedCount > 0, shape = AppShapes.Full) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = destructiveTint, modifier = Modifier.size(AppSpace.space16)); Spacer(Modifier.width(AppSpace.space4))
                        Text(stringResource(R.string.video_scrape_clear_cache_btn), color = destructiveTint)
                    }
                }
            }
        }
    }
}
