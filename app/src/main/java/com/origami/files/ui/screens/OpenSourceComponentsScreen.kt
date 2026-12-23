package com.origami.files.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.PrismListRow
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

internal val openSourceComponentCount: Int get() = CoreOpenSourceComponents.size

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
        version = "1.86",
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
        name = "Android apksig",
        version = "9.4.1",
        license = "Apache-2.0",
        category = OpenSourceCategory.NETWORK,
        description = AppStrings.get(R.string.about_oss_apksig),
        url = "https://android.googlesource.com/platform/tools/apksig",
        accentColor = Color(0xFF34C759),
    ),
    OpenSourceComponent(
        name = "ARSCLib",
        version = "1.4.0",
        license = "Apache-2.0",
        category = OpenSourceCategory.NETWORK,
        description = AppStrings.get(R.string.about_oss_arsclib),
        url = "https://github.com/REAndroid/ARSCLib",
        accentColor = Color(0xFFFF9500),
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

@Composable
internal fun OpenSourceComponentsScreen(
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
