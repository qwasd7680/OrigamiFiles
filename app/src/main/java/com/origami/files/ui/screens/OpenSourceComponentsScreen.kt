package com.origami.files.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.SubPageTopBar
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

internal enum class OssCat(@StringRes val labelRes: Int) {
    ALL(R.string.about_cat_all),
    UI(R.string.about_cat_ui),
    MEDIA(R.string.about_cat_media),
    NETWORK(R.string.about_cat_network),
    DESIGN(R.string.about_cat_design),
}

internal data class OssComp(
    val name: String,
    val version: String,
    val license: String,
    val category: OssCat,
    @StringRes val descRes: Int,
    val url: String,
    val accent: Color,
    @StringRes val versionRes: Int? = null,
    @StringRes val licenseRes: Int? = null,
)

private val CoreOss = listOf(
    OssComp(
        name = "Jetpack Compose",
        version = "BOM 2026.11.01",
        license = "Apache-2.0",
        category = OssCat.UI,
        descRes = R.string.about_oss_compose,
        url = "https://developer.android.com/compose",
        accent = Color(0xFF4285F4),
    ),
    OssComp(
        name = "Material 3 Expressive",
        version = "1.5.0-alpha22",
        license = "Apache-2.0",
        category = OssCat.UI,
        descRes = R.string.about_oss_m3,
        url = "https://m3.material.io",
        accent = Color(0xFF6750A4),
    ),
    OssComp(
        name = "AndroidX Graphics Shapes",
        version = "1.1.0",
        license = "Apache-2.0",
        category = OssCat.UI,
        descRes = R.string.about_oss_shapes,
        url = "https://developer.android.com/jetpack/androidx/releases/graphics",
        accent = Color(0xFF00C7BE),
    ),
    OssComp(
        name = "Haze",
        version = "2.2.0",
        license = "Apache-2.0",
        category = OssCat.UI,
        descRes = R.string.about_oss_haze,
        url = "https://github.com/chrisbanes/haze",
        accent = Color(0xFF5856D6),
    ),
    OssComp(
        name = "Capsule",
        version = "2.1.3",
        license = "Apache-2.0",
        category = OssCat.UI,
        descRes = R.string.about_oss_capsule,
        url = "https://github.com/Kyant0/Capsule",
        accent = Color(0xFF007AFF),
    ),
    OssComp(
        name = "MaterialKolor",
        version = "6.1.0",
        license = "MIT",
        category = OssCat.UI,
        descRes = R.string.about_oss_kolor,
        url = "https://github.com/jordond/MaterialKolor",
        accent = Color(0xFFAF52DE),
    ),
    OssComp(
        name = "Coil 3",
        version = "3.7.0",
        license = "Apache-2.0",
        category = OssCat.MEDIA,
        descRes = R.string.about_oss_coil,
        url = "https://github.com/coil-kt/coil",
        accent = Color(0xFF34C759),
    ),
    OssComp(
        name = "AndroidX Media3",
        version = "1.11.1",
        license = "Apache-2.0",
        category = OssCat.MEDIA,
        descRes = R.string.about_oss_media3,
        url = "https://github.com/androidx/media",
        accent = Color(0xFFFF2D55),
    ),
    OssComp(
        name = "Media3 FFmpeg Decoder",
        version = "1.11.1+2",
        license = "LGPL / Apache-2.0",
        category = OssCat.MEDIA,
        descRes = R.string.about_oss_ffmpeg,
        url = "https://github.com/androidx/media",
        accent = Color(0xFFFF6B00),
    ),
    OssComp(
        name = "AndroidX ExifInterface",
        version = "1.3.7",
        license = "Apache-2.0",
        category = OssCat.MEDIA,
        descRes = R.string.about_oss_exif,
        url = "https://developer.android.com/jetpack/androidx/releases/exifinterface",
        accent = Color(0xFF30B158),
    ),
    OssComp(
        name = "SMBJ",
        version = "0.15.0",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.about_oss_smbj,
        url = "https://github.com/hierynomus/smbj",
        accent = Color(0xFF0A84FF),
    ),
    OssComp(
        name = "BouncyCastle",
        version = "1.86",
        license = "MIT",
        category = OssCat.NETWORK,
        descRes = R.string.about_oss_bc,
        url = "https://github.com/bcgit/bc-java",
        accent = Color(0xFF8E8E93),
    ),
    OssComp(
        name = "Apache Commons Net",
        version = "3.11.1",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.about_oss_ftp,
        url = "https://github.com/apache/commons-net",
        accent = Color(0xFFFF8D28),
    ),
    OssComp(
        name = "JSch (mwiede fork)",
        version = "0.2.26",
        license = "BSD-3-Clause",
        category = OssCat.NETWORK,
        descRes = R.string.about_oss_jsch,
        url = "https://github.com/mwiede/jsch",
        accent = Color(0xFF5AC8FA),
    ),
    OssComp(
        name = "jsoup",
        version = "1.22.1",
        license = "MIT",
        category = OssCat.MEDIA,
        descRes = R.string.about_oss_jsoup,
        url = "https://jsoup.org/",
        accent = Color(0xFF34C759),
    ),
    OssComp(
        name = "OkHttp",
        version = "4.12.0",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.about_oss_okhttp,
        url = "https://square.github.io/okhttp/",
        accent = Color(0xFF00C7BE),
    ),
    OssComp(
        name = "AndroidX DataStore",
        version = "1.1.1",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.about_oss_datastore,
        url = "https://developer.android.com/topic/libraries/architecture/datastore",
        accent = Color(0xFF64D2FF),
    ),
    OssComp(
        name = "Kotlin Coroutines",
        version = "1.10.1",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.about_oss_coroutines,
        url = "https://github.com/Kotlin/kotlinx.coroutines",
        accent = Color(0xFF7F52FF),
    ),
    OssComp(
        name = "Shizuku API",
        version = "13.1.5",
        license = "MIT",
        category = OssCat.NETWORK,
        descRes = R.string.installer_oss_shizuku,
        url = "https://github.com/RikkaApps/Shizuku-API",
        accent = Color(0xFF00AADC),
    ),
    OssComp(
        name = "Dhizuku API",
        version = "2.9.0",
        license = "MIT",
        category = OssCat.NETWORK,
        descRes = R.string.installer_oss_dhizuku,
        url = "https://github.com/iamr0s/Dhizuku-API",
        accent = Color(0xFF4D8B78),
    ),
    OssComp(
        name = "Kotlin Serialization Protobuf",
        version = "1.13.0",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.installer_oss_protobuf,
        url = "https://github.com/Kotlin/kotlinx.serialization",
        accent = Color(0xFF7F52FF),
    ),
    OssComp(
        name = "libsu",
        version = "6.0.0",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.installer_oss_libsu,
        url = "https://github.com/topjohnwu/libsu",
        accent = Color(0xFF4D8B78),
    ),
    OssComp(
        name = "AndroidX WorkManager",
        version = "2.11.2",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.installer_oss_work,
        url = "https://developer.android.com/jetpack/androidx/releases/work",
        accent = Color(0xFF64D2FF),
    ),
    OssComp(
        name = "woff2-android",
        version = "0.0.3",
        license = "Apache-2.0",
        category = OssCat.MEDIA,
        descRes = R.string.font_preview_oss_woff2,
        url = "https://github.com/khoben/woff2-android",
        accent = Color(0xFF4D8B78),
    ),
    OssComp(
        name = "Arimo",
        version = "1.341",
        license = "OFL-1.1",
        category = OssCat.MEDIA,
        descRes = R.string.word_font_compat,
        url = "https://fonts.google.com/specimen/Arimo",
        accent = Color(0xFF52648C),
    ),
    OssComp(
        name = "Caladea",
        version = "1.002",
        license = "Apache-2.0",
        category = OssCat.MEDIA,
        descRes = R.string.word_font_compat,
        url = "https://ctan.org/pkg/caladea",
        accent = Color(0xFF52648C),
    ),
    OssComp(
        name = "Carlito",
        version = "1.104",
        license = "OFL-1.1",
        category = OssCat.MEDIA,
        descRes = R.string.word_font_compat,
        url = "https://fonts.google.com/specimen/Carlito",
        accent = Color(0xFF52648C),
    ),
    OssComp(
        name = "Tinos",
        version = "1.340",
        license = "OFL-1.1",
        category = OssCat.MEDIA,
        descRes = R.string.word_font_compat,
        url = "https://fonts.google.com/specimen/Tinos",
        accent = Color(0xFF52648C),
    ),
    OssComp(
        name = "Apache Commons Compress",
        version = "1.28.0",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.archive_oss_commons,
        url = "https://commons.apache.org/proper/commons-compress/",
        accent = Color(0xFFAC8E68),
    ),
    OssComp(
        name = "XZ for Java",
        version = "1.12",
        license = "0BSD",
        category = OssCat.NETWORK,
        descRes = R.string.archive_oss_xz,
        url = "https://tukaani.org/xz/java.html",
        accent = Color(0xFFAC8E68),
    ),
    OssComp(
        name = "zstd-jni",
        version = "1.6.0-3",
        license = "BSD-2-Clause",
        category = OssCat.NETWORK,
        descRes = R.string.archive_oss_zstd,
        url = "https://github.com/luben/zstd-jni",
        accent = Color(0xFFAC8E68),
    ),
    OssComp(
        name = "zip4j",
        version = "2.12.0",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.archive_oss_zip4j,
        url = "https://github.com/srikanth-lingala/zip4j",
        accent = Color(0xFFAC8E68),
    ),
    OssComp(
        name = "unrar5j",
        version = "v3.0.1",
        license = "Apache-2.0",
        category = OssCat.NETWORK,
        descRes = R.string.archive_oss_unrar,
        url = "https://github.com/RealBurst/unrar5j",
        accent = Color(0xFFAC8E68),
    ),
    *editionLibraries(),
    OssComp(
        name = "prism_ui",
        version = "",
        license = "",
        category = OssCat.DESIGN,
        descRes = R.string.about_oss_prism_desc,
        url = "https://github.com/chen08209/prism_ui",
        accent = Color(0xFFAF52DE),
        versionRes = R.string.about_oss_prism_ver,
        licenseRes = R.string.about_oss_prism_lic,
    ),
)

internal val openSourceComponentCount: Int get() = CoreOss.size

@Composable
internal fun OpenSourceComponentsScreen(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    bottomPadding: PaddingValues,
) {
    val margin = AppTheme.spacing.listInsets.margin
    val scheme = AppTheme.colorScheme
    var selected by remember { mutableStateOf(OssCat.ALL) }
    val filtered = remember(selected) {
        if (selected == OssCat.ALL) CoreOss else CoreOss.filter { it.category == selected }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding.calculateBottomPadding() + 40.dp),
    ) {
        item(key = "header") {
            SubPageTopBar(
                title = stringResource(R.string.about_oss_title),
                onBack = onBack,
                backDescription = stringResource(R.string.about_oss_back_cd),
                subtitle = stringResource(R.string.about_oss_header_sub, CoreOss.size),
                sideMargin = margin,
            )
        }
        item(key = "filters") {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                contentPadding = PaddingValues(horizontal = margin),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(OssCat.entries, key = { it.name }) { cat ->
                    PillChip(
                        label = stringResource(cat.labelRes),
                        selected = cat == selected,
                        prominent = true,
                        onClick = { selected = cat },
                    )
                }
            }
        }
        item(key = "list") {
            Spacer(Modifier.height(4.dp))
            GroupedListSection {
                filtered.forEachIndexed { idx, comp ->
                    if (idx > 0) ListRowDivider(hasLeadingIcon = true)
                    val ver = comp.versionRes?.let { stringResource(it) } ?: comp.version
                    val lic = comp.licenseRes?.let { stringResource(it) } ?: comp.license
                    PrismListRow(
                        title = comp.name,
                        titleMaxLines = 2,
                        subtitle = "$ver · $lic\n${stringResource(comp.descRes)}",
                        subtitleMaxLines = Int.MAX_VALUE,
                        leadingIcon = when (comp.category) {
                            OssCat.UI -> Icons.Rounded.Palette
                            OssCat.MEDIA -> Icons.Rounded.AutoAwesome
                            OssCat.NETWORK -> Icons.Rounded.CloudQueue
                            OssCat.DESIGN -> Icons.Rounded.Shield
                            OssCat.ALL -> Icons.Rounded.Code
                        },
                        leadingPlateColor = comp.accent,
                        trailing = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = stringResource(R.string.about_open_link_cd),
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
