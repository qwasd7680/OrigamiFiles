package com.origami.files.ui.screens

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.data.AppReleaseInfo
import com.origami.files.data.AppUpdateRepository
import com.origami.files.data.AppUpdateState
import com.origami.files.data.FileFormatters
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.HeroBackdropLobedShape
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import androidx.annotation.StringRes
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

private enum class OpenSourceCategory(@StringRes val labelRes: Int) {
    ALL(R.string.about_cat_all),
    UI(R.string.about_cat_ui),
    MEDIA(R.string.about_cat_media),
    NETWORK(R.string.about_cat_network),
    DESIGN(R.string.about_cat_design);

    val label: String get() = AppStrings.get(labelRes)
}

private data class OpenSourceComponent(
    val name: String,
    val version: String,
    val license: String,
    val category: OpenSourceCategory,
    val description: String,
    val url: String,
    val accentColor: Color,
)

private val CoreOpenSourceComponents: List<OpenSourceComponent>
    get() = listOf(
    OpenSourceComponent(
        name = "Jetpack Compose",
        version = "BOM 2026.11.01",
        license = "Apache-2.0",
        category = OpenSourceCategory.UI,
        description = AppStrings.get(R.string.about_oss_compose),
        url = "https://developer.android.com/compose",
        accentColor = Color(0xFF4285F4),
    ),
    OpenSourceComponent(
        name = "Material 3 Expressive",
        version = "1.5.0-alpha22",
        license = "Apache-2.0",
        category = OpenSourceCategory.UI,
        description = AppStrings.get(R.string.about_oss_m3),
        url = "https://m3.material.io",
        accentColor = Color(0xFF6750A4),
    ),
    OpenSourceComponent(
        name = "AndroidX Graphics Shapes",
        version = "1.1.0",
        license = "Apache-2.0",
        category = OpenSourceCategory.UI,
        description = AppStrings.get(R.string.about_oss_shapes),
        url = "https://developer.android.com/jetpack/androidx/releases/graphics",
        accentColor = Color(0xFF00C7BE),
    ),
    OpenSourceComponent(
        name = "Haze",
        version = "2.2.0",
        license = "Apache-2.0",
        category = OpenSourceCategory.UI,
        description = AppStrings.get(R.string.about_oss_haze),
        url = "https://github.com/chrisbanes/haze",
        accentColor = Color(0xFF5856D6),
    ),
    OpenSourceComponent(
        name = "Capsule",
        version = "2.1.3",
        license = "Apache-2.0",
        category = OpenSourceCategory.UI,
        description = AppStrings.get(R.string.about_oss_capsule),
        url = "https://github.com/Kyant0/Capsule",
        accentColor = Color(0xFF007AFF),
    ),
    OpenSourceComponent(
        name = "MaterialKolor",
        version = "6.1.0",
        license = "MIT",
        category = OpenSourceCategory.UI,
        description = AppStrings.get(R.string.about_oss_kolor),
        url = "https://github.com/jordond/MaterialKolor",
        accentColor = Color(0xFFAF52DE),
    ),
    OpenSourceComponent(
        name = "Coil 3",
        version = "3.7.0",
        license = "Apache-2.0",
        category = OpenSourceCategory.MEDIA,
        description = AppStrings.get(R.string.about_oss_coil),
        url = "https://github.com/coil-kt/coil",
        accentColor = Color(0xFF34C759),
    ),
    OpenSourceComponent(
        name = "AndroidX Media3",
        version = "1.11.1",
        license = "Apache-2.0",
        category = OpenSourceCategory.MEDIA,
        description = AppStrings.get(R.string.about_oss_media3),
        url = "https://github.com/androidx/media",
        accentColor = Color(0xFFFF2D55),
    ),
    OpenSourceComponent(
        name = "Media3 FFmpeg Decoder",
        version = "1.11.1+2",
        license = "LGPL / Apache-2.0",
        category = OpenSourceCategory.MEDIA,
        description = AppStrings.get(R.string.about_oss_ffmpeg),
        url = "https://github.com/androidx/media",
        accentColor = Color(0xFFFF6B00),
    ),
    OpenSourceComponent(
        name = "AndroidX ExifInterface",
        version = "1.3.7",
        license = "Apache-2.0",
        category = OpenSourceCategory.MEDIA,
        description = AppStrings.get(R.string.about_oss_exif),
        url = "https://developer.android.com/jetpack/androidx/releases/exifinterface",
        accentColor = Color(0xFF30B158),
    ),
    OpenSourceComponent(
        name = "SMBJ",
        version = "0.15.0",
        license = "Apache-2.0",
        category = OpenSourceCategory.NETWORK,
        description = AppStrings.get(R.string.about_oss_smbj),
        url = "https://github.com/hierynomus/smbj",
        accentColor = Color(0xFF0A84FF),
    ),
    OpenSourceComponent(
        name = "BouncyCastle",
        version = "1.78.1",
        license = "MIT",
        category = OpenSourceCategory.NETWORK,
        description = AppStrings.get(R.string.about_oss_bc),
        url = "https://github.com/bcgit/bc-java",
        accentColor = Color(0xFF8E8E93),
    ),
    OpenSourceComponent(
        name = "Apache Commons Net",
        version = "3.11.1",
        license = "Apache-2.0",
        category = OpenSourceCategory.NETWORK,
        description = AppStrings.get(R.string.about_oss_ftp),
        url = "https://github.com/apache/commons-net",
        accentColor = Color(0xFFFF8D28),
    ),
    OpenSourceComponent(
        name = "JSch (mwiede fork)",
        version = "0.2.26",
        license = "BSD-3-Clause",
        category = OpenSourceCategory.NETWORK,
        description = AppStrings.get(R.string.about_oss_jsch),
        url = "https://github.com/mwiede/jsch",
        accentColor = Color(0xFF5AC8FA),
    ),
    OpenSourceComponent(
        name = "OkHttp",
        version = "4.12.0",
        license = "Apache-2.0",
        category = OpenSourceCategory.NETWORK,
        description = AppStrings.get(R.string.about_oss_okhttp),
        url = "https://square.github.io/okhttp/",
        accentColor = Color(0xFF00C7BE),
    ),
    OpenSourceComponent(
        name = "AndroidX DataStore",
        version = "1.1.1",
        license = "Apache-2.0",
        category = OpenSourceCategory.NETWORK,
        description = AppStrings.get(R.string.about_oss_datastore),
        url = "https://developer.android.com/topic/libraries/architecture/datastore",
        accentColor = Color(0xFF64D2FF),
    ),
    OpenSourceComponent(
        name = "Kotlin Coroutines",
        version = "1.10.1",
        license = "Apache-2.0",
        category = OpenSourceCategory.NETWORK,
        description = AppStrings.get(R.string.about_oss_coroutines),
        url = "https://github.com/Kotlin/kotlinx.coroutines",
        accentColor = Color(0xFF7F52FF),
    ),
    OpenSourceComponent(
        name = "prism_ui",
        version = AppStrings.get(R.string.about_oss_prism_ver),
        license = AppStrings.get(R.string.about_oss_prism_lic),
        category = OpenSourceCategory.DESIGN,
        description = AppStrings.get(R.string.about_oss_prism_desc),
        url = "https://github.com/chen08209/prism_ui",
        accentColor = Color(0xFFAF52DE),
    ),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutScreen(
    updateState: AppUpdateState,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (AppReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallUpdate: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyText: (String, String) -> Unit,
    bottomPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    var showOpenSourcePage by remember { mutableStateOf(false) }

    BackHandler(enabled = showOpenSourcePage) {
        showOpenSourcePage = false
    }

    AnimatedContent(
        targetState = showOpenSourcePage,
        transitionSpec = {
            if (targetState) {
                (slideInHorizontally(tween(220)) { it / 10 } + fadeIn(tween(180))) togetherWith
                    (slideOutHorizontally(tween(180)) { -it / 14 } + fadeOut(tween(140)))
            } else {
                (slideInHorizontally(tween(220)) { -it / 10 } + fadeIn(tween(180))) togetherWith
                    (slideOutHorizontally(tween(180)) { it / 14 } + fadeOut(tween(140)))
            }
        },
        modifier = modifier,
        label = "aboutSubPage",
    ) { showingLicenses ->
        if (showingLicenses) {
            OpenSourceComponentsScreen(
                onBack = { showOpenSourcePage = false },
                onOpenUrl = onOpenUrl,
                bottomPadding = bottomPadding,
            )
            return@AnimatedContent
        }

        val spacing = AppTheme.spacing
        val scheme = AppTheme.colorScheme
        val primaryAbi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty().ifBlank { AppStrings.get(R.string.common_unknown) }
        val diagnosticsSummary = buildString {
            appendLine("Origami Files v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
            appendLine("Package: ${BuildConfig.APPLICATION_ID}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("ABI: $primaryAbi")
            append("Repo: ${AppUpdateRepository.REPO_URL}")
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(currentSurfaceColor(SurfaceLevel.PAGE)),
            contentPadding = PaddingValues(
                top = 8.dp,
                bottom = bottomPadding.calculateBottomPadding() + 40.dp,
            ),
        ) {
        // Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = spacing.listInsets.margin, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = AppStrings.get(R.string.common_back),
                    onClick = onBack,
                )
                Text(
                    text = AppStrings.get(R.string.about_title),
                    style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
            }
        }

        // Hero Identity + Interactive Update Card
        item {
            Spacer(Modifier.height(6.dp))
            DashboardCard(
                modifier = Modifier.padding(horizontal = spacing.listInsets.margin),
                clipContent = true,
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    HeroBackdropLobedShape(
                        isActive = updateState is AppUpdateState.Checking || updateState is AppUpdateState.Downloading,
                        modifier = Modifier
                            .size(164.dp)
                            .align(Alignment.TopEnd)
                            .offset(x = 42.dp, y = (-26).dp),
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(AppShapes.Lg)
                                    .background(scheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderZip,
                                    contentDescription = null,
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Origami Files",
                                    style = AppText.TITLE1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = AppStrings.get(R.string.settings_about_tagline),
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            MetaPill(text = "v${BuildConfig.VERSION_NAME}")
                            MetaPill(text = "Build ${BuildConfig.VERSION_CODE}")
                            MetaPill(text = "Android ${Build.VERSION.RELEASE}")
                        }

                        UpdateActionPanel(
                            updateState = updateState,
                            onCheckUpdate = onCheckUpdate,
                            onDownloadUpdate = onDownloadUpdate,
                            onCancelDownload = onCancelDownload,
                            onInstallUpdate = onInstallUpdate,
                            onOpenUrl = onOpenUrl,
                        )
                    }
                }
            }
        }

        // Developer Introduction
        item {
            ListSectionHeader(title = AppStrings.get(R.string.about_developer))
            DashboardCard(
                modifier = Modifier.padding(horizontal = spacing.listInsets.margin),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.author_avatar),
                            contentDescription = AppStrings.get(R.string.about_avatar_cd, AppUpdateRepository.REPO_OWNER),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape),
                        )
                        Text(
                            text = AppUpdateRepository.REPO_OWNER,
                            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OutlinedButton(
                        onClick = { onOpenUrl("https://github.com/${AppUpdateRepository.REPO_OWNER}") },
                        shape = AppShapes.Full,
                    ) {
                        Icon(Icons.Rounded.Person, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(AppStrings.get(R.string.about_github_profile))
                    }
                }
            }
        }

        // Project & Repository Links
        item {
            ListSectionHeader(title = AppStrings.get(R.string.about_project_feedback))
            GroupedListSection {
                PrismListRow(
                    title = AppStrings.get(R.string.about_github_repo),
                    subtitle = "${AppUpdateRepository.REPO_OWNER}/${AppUpdateRepository.REPO_NAME}",
                    leadingIcon = Icons.Rounded.Code,
                    leadingPlateColor = Color(0xFF1C1C1E),
                    trailing = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = { onOpenUrl(AppUpdateRepository.REPO_URL) },
                )
                ListRowDivider()
                PrismListRow(
                    title = AppStrings.get(R.string.about_releases_title),
                    subtitle = AppStrings.get(R.string.about_releases_sub),
                    leadingIcon = Icons.Rounded.NewReleases,
                    leadingPlateColor = scheme.primary,
                    showChevron = true,
                    onClick = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                )
                ListRowDivider()
                PrismListRow(
                    title = AppStrings.get(R.string.about_issues_title),
                    subtitle = AppStrings.get(R.string.about_issues_sub),
                    leadingIcon = Icons.Rounded.BugReport,
                    leadingPlateColor = Color(0xFFFF8D28),
                    showChevron = true,
                    onClick = { onOpenUrl(AppUpdateRepository.ISSUES_URL) },
                )
                ListRowDivider()
                PrismListRow(
                    title = AppStrings.get(R.string.about_copy_repo),
                    subtitle = AppUpdateRepository.REPO_URL,
                    leadingIcon = Icons.Rounded.ContentCopy,
                    leadingPlateColor = Color(0xFF5856D6),
                    onClick = { onCopyText(AppStrings.get(R.string.about_copy_repo_label), AppUpdateRepository.REPO_URL) },
                )
            }
        }

        // Key Highlights
        item {
            ListSectionHeader(title = AppStrings.get(R.string.about_core_features))
            GroupedListSection {
                PrismListRow(
                    title = AppStrings.get(R.string.about_feat_storage_title),
                    subtitle = AppStrings.get(R.string.about_feat_storage_sub),
                    leadingIcon = Icons.Rounded.Storage,
                    leadingPlateColor = Color(0xFF34C759),
                )
                ListRowDivider()
                PrismListRow(
                    title = AppStrings.get(R.string.about_feat_remote_title),
                    subtitle = AppStrings.get(R.string.about_feat_remote_sub),
                    leadingIcon = Icons.Rounded.CloudQueue,
                    leadingPlateColor = Color(0xFF007AFF),
                )
                ListRowDivider()
                PrismListRow(
                    title = AppStrings.get(R.string.about_feat_media_title),
                    subtitle = AppStrings.get(R.string.about_feat_media_sub),
                    leadingIcon = Icons.Rounded.AutoAwesome,
                    leadingPlateColor = Color(0xFF00C7BE),
                )
                ListRowDivider()
                PrismListRow(
                    title = AppStrings.get(R.string.about_feat_m3_title),
                    subtitle = AppStrings.get(R.string.about_feat_m3_sub),
                    leadingIcon = Icons.Rounded.Palette,
                    leadingPlateColor = scheme.primary,
                )
            }
        }

        // Acknowledgements
        item {
            ListSectionHeader(title = AppStrings.get(R.string.about_oss_section))
            GroupedListSection {
                PrismListRow(
                    title = AppStrings.get(R.string.about_oss_row_title),
                    subtitle = AppStrings.get(R.string.about_oss_row_sub, CoreOpenSourceComponents.size),
                    value = AppStrings.get(R.string.common_view),
                    leadingIcon = Icons.Rounded.Info,
                    leadingPlateColor = scheme.primary,
                    showChevron = true,
                    onClick = { showOpenSourcePage = true },
                )
            }
        }

        // Build & Device Diagnostics
        item {
            ListSectionHeader(title = AppStrings.get(R.string.about_build_info))
            GroupedListSection {
                PrismListRow(
                    title = AppStrings.get(R.string.about_package_name),
                    subtitle = BuildConfig.APPLICATION_ID,
                    leadingIcon = Icons.Rounded.Smartphone,
                    leadingPlateColor = Color(0xFF8E8E93),
                )
                ListRowDivider()
                PrismListRow(
                    title = AppStrings.get(R.string.about_version_info),
                    value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    leadingIcon = Icons.Rounded.SystemUpdate,
                    leadingPlateColor = Color(0xFF8E8E93),
                )
                ListRowDivider()
                PrismListRow(
                    title = AppStrings.get(R.string.about_abi_os),
                    subtitle = "${Build.MANUFACTURER} ${Build.MODEL}",
                    value = "$primaryAbi · API ${Build.VERSION.SDK_INT}",
                    leadingIcon = Icons.Rounded.Code,
                    leadingPlateColor = Color(0xFF8E8E93),
                )
                ListRowDivider()
                PrismListRow(
                    title = AppStrings.get(R.string.about_copy_diag),
                    subtitle = AppStrings.get(R.string.about_copy_diag_sub),
                    leadingIcon = Icons.Rounded.ContentCopy,
                    leadingPlateColor = scheme.primary,
                    onClick = { onCopyText(AppStrings.get(R.string.about_copy_diag_label), diagnosticsSummary) },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        }
    }
}

@Composable
private fun OpenSourceComponentsScreen(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    bottomPadding: PaddingValues,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    var selectedCategory by remember { mutableStateOf(OpenSourceCategory.ALL) }
    val filtered = remember(selectedCategory) {
        if (selectedCategory == OpenSourceCategory.ALL) CoreOpenSourceComponents
        else CoreOpenSourceComponents.filter { it.category == selectedCategory }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(
            top = 8.dp,
            bottom = bottomPadding.calculateBottomPadding() + 40.dp,
        ),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = spacing.listInsets.margin, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = AppStrings.get(R.string.about_oss_back_cd),
                    onClick = onBack,
                )
                Column {
                    Text(
                        text = AppStrings.get(R.string.about_oss_title),
                        style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                    )
                    Text(
                        text = AppStrings.get(R.string.about_oss_header_sub, CoreOpenSourceComponents.size),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                contentPadding = PaddingValues(horizontal = spacing.listInsets.margin),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(OpenSourceCategory.entries) { cat ->
                    val active = cat == selectedCategory
                    Box(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(if (active) scheme.primary else currentSurfaceColor(SurfaceLevel.CARD))
                            .clickable { selectedCategory = cat }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = cat.label,
                            style = AppText.CAPTION1.style(emphasized = active, fontFamily = AppTheme.fontFamily),
                            color = if (active) scheme.onPrimary else scheme.onSurface,
                        )
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            GroupedListSection {
                filtered.forEachIndexed { idx, comp ->
                    if (idx > 0) ListRowDivider()
                    PrismListRow(
                        title = "${comp.name}  ·  ${comp.version}",
                        subtitle = "${comp.license} — ${comp.description}",
                        leadingIcon = when (comp.category) {
                            OpenSourceCategory.UI -> Icons.Rounded.Palette
                            OpenSourceCategory.MEDIA -> Icons.Rounded.AutoAwesome
                            OpenSourceCategory.NETWORK -> Icons.Rounded.CloudQueue
                            OpenSourceCategory.DESIGN -> Icons.Rounded.Shield
                            OpenSourceCategory.ALL -> Icons.Rounded.Code
                        },
                        leadingPlateColor = comp.accentColor,
                        trailing = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = AppStrings.get(R.string.about_open_link_cd),
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        onClick = { onOpenUrl(comp.url) },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MetaPill(text: String) {
    val scheme = AppTheme.colorScheme
    Box(
        modifier = Modifier
            .background(currentSurfaceColor(SurfaceLevel.INSET), AppShapes.Full)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun UpdateActionPanel(
    updateState: AppUpdateState,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (AppReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallUpdate: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val insetColor = currentSurfaceColor(SurfaceLevel.INSET)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Lg)
            .background(insetColor)
            .padding(14.dp),
    ) {
        AnimatedContent(
            targetState = updateState,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "aboutUpdateState",
        ) { state ->
            when (state) {
                AppUpdateState.Idle -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = AppStrings.get(R.string.about_update_card_title),
                                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                            Text(
                                text = AppStrings.get(R.string.about_update_card_idle_sub),
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { onOpenUrl(AppUpdateRepository.RELEASES_URL) }) {
                                Text("Releases")
                            }
                            Button(onClick = onCheckUpdate, shape = AppShapes.Full) {
                                Text(AppStrings.get(R.string.settings_update_title))
                            }
                        }
                    }
                }

                AppUpdateState.Checking -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = scheme.primary,
                        )
                        Text(
                            text = AppStrings.get(R.string.about_update_checking_msg),
                            style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                    }
                }

                is AppUpdateState.UpToDate -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = AppTheme.status.success,
                                modifier = Modifier.size(20.dp),
                            )
                            Column {
                                Text(
                                    text = AppStrings.get(R.string.about_update_uptodate_title),
                                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = AppStrings.get(R.string.about_update_uptodate_sub, state.currentVersion, state.latestTag?.let { AppStrings.get(R.string.about_update_remote_tag, it) }.orEmpty()),
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                        OutlinedButton(onClick = onCheckUpdate, shape = AppShapes.Full) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(AppStrings.get(R.string.about_recheck))
                        }
                    }
                }

                is AppUpdateState.NoReleaseYet -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Column {
                                Text(
                                    text = AppStrings.get(R.string.settings_update_none),
                                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = AppStrings.get(R.string.about_no_release_sub),
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onCheckUpdate, shape = AppShapes.Full) {
                                Text(AppStrings.get(R.string.about_recheck))
                            }
                            OutlinedButton(
                                onClick = { onOpenUrl(AppUpdateRepository.REPO_URL) },
                                shape = AppShapes.Full,
                            ) {
                                Text(AppStrings.get(R.string.about_view_repo))
                            }
                        }
                    }
                }

                is AppUpdateState.UpdateAvailable -> {
                    val release = state.release
                    val dateLabel = release.publishedAt.takeIf { it.length >= 10 }?.substring(0, 10)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = AppStrings.get(R.string.about_new_version, release.tagName),
                                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = AppTheme.status.success,
                                )
                                val subtitle = buildString {
                                    append(release.releaseName)
                                    if (dateLabel != null) append(" · $dateLabel")
                                    if (release.apkAsset != null && release.apkAsset.sizeBytes > 0L) {
                                        append(" · ${FileFormatters.formatBytes(release.apkAsset.sizeBytes)}")
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (release.body.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(92.dp)
                                    .clip(AppShapes.Md)
                                    .background(currentSurfaceColor(SurfaceLevel.CARD))
                                    .verticalScroll(rememberScrollState())
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = release.body,
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (release.apkAsset != null) {
                                Button(
                                    onClick = { onDownloadUpdate(release) },
                                    shape = AppShapes.Full,
                                ) {
                                    Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(AppStrings.get(R.string.about_download_install))
                                }
                            }
                            OutlinedButton(
                                onClick = { onOpenUrl(release.htmlUrl) },
                                shape = AppShapes.Full,
                            ) {
                                Text(AppStrings.get(R.string.about_open_releases))
                            }
                        }
                    }
                }

                is AppUpdateState.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = AppStrings.get(R.string.about_downloading_tag, state.release.tagName),
                                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                            Text(
                                text = "${(state.progress * 100).toInt()}%",
                                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.primary,
                            )
                        }
                        WavyMeter(progress = state.progress)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val bytesText = if (state.totalBytes > 0L) {
                                "${FileFormatters.formatBytes(state.downloadedBytes)} / ${FileFormatters.formatBytes(state.totalBytes)}"
                            } else {
                                FileFormatters.formatBytes(state.downloadedBytes)
                            }
                            Text(
                                text = bytesText,
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                            TextButton(onClick = onCancelDownload) {
                                Text(AppStrings.get(R.string.common_cancel))
                            }
                        }
                    }
                }

                is AppUpdateState.ReadyToInstall -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = AppStrings.get(R.string.about_ready_title),
                                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = AppTheme.status.success,
                            )
                            Text(
                                text = state.release.tagName,
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onCheckUpdate) {
                                Text(AppStrings.get(R.string.about_recheck))
                            }
                            Button(
                                onClick = { onInstallUpdate(state.apkPath) },
                                shape = AppShapes.Full,
                            ) {
                                Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(AppStrings.get(R.string.about_install_now))
                            }
                        }
                    }
                }

                is AppUpdateState.Error -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = AppTheme.status.warning,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = state.message,
                                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onCheckUpdate, shape = AppShapes.Full) {
                                Text(AppStrings.get(R.string.common_retry))
                            }
                            OutlinedButton(
                                onClick = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                                shape = AppShapes.Full,
                            ) {
                                Text(AppStrings.get(R.string.about_open_releases))
                            }
                        }
                    }
                }
            }
        }
    }
}
