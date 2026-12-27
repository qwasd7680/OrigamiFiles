package com.origami.files.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

private enum class OssCat(@StringRes val labelRes: Int) {
    ALL(R.string.about_cat_all), UI(R.string.about_cat_ui), MEDIA(R.string.about_cat_media),
    NETWORK(R.string.about_cat_network), DESIGN(R.string.about_cat_design),
}

private data class OssComp(
    val name: String, val version: String, val license: String, val category: OssCat,
    @StringRes val descRes: Int, val url: String, val accent: Color,
    @StringRes val versionRes: Int? = null, @StringRes val licenseRes: Int? = null,
)

private val CoreOss = listOf(
    OssComp("Jetpack Compose", "BOM 2026.11.01", "Apache-2.0", OssCat.UI, R.string.about_oss_compose, "https://developer.android.com/compose", Color(0xFF4285F4)),
    OssComp("Material 3 Expressive", "1.5.0-alpha22", "Apache-2.0", OssCat.UI, R.string.about_oss_m3, "https://m3.material.io", Color(0xFF6750A4)),
    OssComp("AndroidX Graphics Shapes", "1.1.0", "Apache-2.0", OssCat.UI, R.string.about_oss_shapes, "https://developer.android.com/jetpack/androidx/releases/graphics", Color(0xFF00C7BE)),
    OssComp("Haze", "2.2.0", "Apache-2.0", OssCat.UI, R.string.about_oss_haze, "https://github.com/chrisbanes/haze", Color(0xFF5856D6)),
    OssComp("Capsule", "2.1.3", "Apache-2.0", OssCat.UI, R.string.about_oss_capsule, "https://github.com/Kyant0/Capsule", Color(0xFF007AFF)),
    OssComp("MaterialKolor", "6.1.0", "MIT", OssCat.UI, R.string.about_oss_kolor, "https://github.com/jordond/MaterialKolor", Color(0xFFAF52DE)),
    OssComp("Coil 3", "3.7.0", "Apache-2.0", OssCat.MEDIA, R.string.about_oss_coil, "https://github.com/coil-kt/coil", Color(0xFF34C759)),
    OssComp("AndroidX Media3", "1.11.1", "Apache-2.0", OssCat.MEDIA, R.string.about_oss_media3, "https://github.com/androidx/media", Color(0xFFFF2D55)),
    OssComp("Media3 FFmpeg Decoder", "1.11.1+2", "LGPL / Apache-2.0", OssCat.MEDIA, R.string.about_oss_ffmpeg, "https://github.com/androidx/media", Color(0xFFFF6B00)),
    OssComp("AndroidX ExifInterface", "1.3.7", "Apache-2.0", OssCat.MEDIA, R.string.about_oss_exif, "https://developer.android.com/jetpack/androidx/releases/exifinterface", Color(0xFF30B158)),
    OssComp("SMBJ", "0.15.0", "Apache-2.0", OssCat.NETWORK, R.string.about_oss_smbj, "https://github.com/hierynomus/smbj", Color(0xFF0A84FF)),
    OssComp("BouncyCastle", "1.86", "MIT", OssCat.NETWORK, R.string.about_oss_bc, "https://github.com/bcgit/bc-java", Color(0xFF8E8E93)),
    OssComp("Apache Commons Net", "3.11.1", "Apache-2.0", OssCat.NETWORK, R.string.about_oss_ftp, "https://github.com/apache/commons-net", Color(0xFFFF8D28)),
    OssComp("JSch (mwiede fork)", "0.2.26", "BSD-3-Clause", OssCat.NETWORK, R.string.about_oss_jsch, "https://github.com/mwiede/jsch", Color(0xFF5AC8FA)),
    OssComp("OkHttp", "4.12.0", "Apache-2.0", OssCat.NETWORK, R.string.about_oss_okhttp, "https://square.github.io/okhttp/", Color(0xFF00C7BE)),
    OssComp("AndroidX DataStore", "1.1.1", "Apache-2.0", OssCat.NETWORK, R.string.about_oss_datastore, "https://developer.android.com/topic/libraries/architecture/datastore", Color(0xFF64D2FF)),
    OssComp("Kotlin Coroutines", "1.10.1", "Apache-2.0", OssCat.NETWORK, R.string.about_oss_coroutines, "https://github.com/Kotlin/kotlinx.coroutines", Color(0xFF7F52FF)),
    OssComp("Android apksig", "9.4.1", "Apache-2.0", OssCat.NETWORK, R.string.about_oss_apksig, "https://android.googlesource.com/platform/tools/apksig", Color(0xFF34C759)),
    OssComp("ARSCLib", "1.4.0", "Apache-2.0", OssCat.NETWORK, R.string.about_oss_arsclib, "https://github.com/REAndroid/ARSCLib", Color(0xFFFF9500)),
    OssComp("prism_ui", "", "", OssCat.DESIGN, R.string.about_oss_prism_desc, "https://github.com/chen08209/prism_ui", Color(0xFFAF52DE), R.string.about_oss_prism_ver, R.string.about_oss_prism_lic),
)

internal val openSourceComponentCount: Int get() = CoreOss.size

@Composable
internal fun OpenSourceComponentsScreen(onBack: () -> Unit, onOpenUrl: (String) -> Unit, bottomPadding: PaddingValues) {
    val margin = AppTheme.spacing.listInsets.margin
    val scheme = AppTheme.colorScheme
    var selected by remember { mutableStateOf(OssCat.ALL) }
    val filtered = remember(selected) { if (selected == OssCat.ALL) CoreOss else CoreOss.filter { it.category == selected } }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding.calculateBottomPadding() + 40.dp),
    ) {
        item(key = "header") {
            SubPageTopBar(
                title = stringResource(R.string.about_oss_title), onBack = onBack,
                subtitle = stringResource(R.string.about_oss_header_sub, CoreOss.size), sideMargin = margin,
            )
        }
        item(key = "filters") {
            LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(OssCat.entries, key = { it.name }) { cat ->
                    PillChip(stringResource(cat.labelRes), cat == selected, { selected = cat })
                }
            }
        }
        item(key = "list") {
            Spacer(Modifier.height(4.dp))
            GroupedListSection {
                filtered.forEachIndexed { idx, comp ->
                    if (idx > 0) ListRowDivider()
                    val ver = comp.versionRes?.let { stringResource(it) } ?: comp.version
                    val lic = comp.licenseRes?.let { stringResource(it) } ?: comp.license
                    PrismListRow(
                        title = "${comp.name}  ·  $ver",
                        subtitle = "$lic — ${stringResource(comp.descRes)}",
                        leadingIcon = when (comp.category) {
                            OssCat.UI -> Icons.Rounded.Palette; OssCat.MEDIA -> Icons.Rounded.AutoAwesome
                            OssCat.NETWORK -> Icons.Rounded.CloudQueue; OssCat.DESIGN -> Icons.Rounded.Shield
                            OssCat.ALL -> Icons.Rounded.Code
                        },
                        leadingPlateColor = comp.accent,
                        trailing = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.about_open_link_cd), tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp)) },
                        onClick = { onOpenUrl(comp.url) },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
