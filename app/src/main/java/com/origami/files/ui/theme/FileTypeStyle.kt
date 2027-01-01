package com.origami.files.ui.theme

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import com.origami.files.R
import com.origami.files.data.archive.ArchiveFormat
import com.origami.files.i18n.AppStrings

enum class FileCategory(
    @StringRes val displayNameRes: Int,
    val lightPlate: Color,
    val darkPlate: Color,
    val icon: ImageVector,
    val monochromeLightTone: Double,
    val monochromeDarkTone: Double,
) {
    FOLDER(
        displayNameRes = R.string.cat_folder,
        lightPlate = Color(0xFF007AFF),
        darkPlate = Color(0xFF0A84FF),
        icon = Icons.Rounded.Folder,
        monochromeLightTone = 22.0,
        monochromeDarkTone = 88.0,
    ),
    IMAGE(
        displayNameRes = R.string.cat_image,
        lightPlate = Color(0xFF34C759),
        darkPlate = Color(0xFF30D158),
        icon = Icons.Rounded.Image,
        monochromeLightTone = 32.0,
        monochromeDarkTone = 80.0,
    ),
    VIDEO(
        displayNameRes = R.string.cat_video,
        lightPlate = Color(0xFFFF2D55),
        darkPlate = Color(0xFFFF375F),
        icon = Icons.Rounded.Movie,
        monochromeLightTone = 26.0,
        monochromeDarkTone = 84.0,
    ),
    AUDIO(
        displayNameRes = R.string.cat_audio,
        lightPlate = Color(0xFFFF8D28),
        darkPlate = Color(0xFFFF9F0A),
        icon = Icons.Rounded.MusicNote,
        monochromeLightTone = 38.0,
        monochromeDarkTone = 74.0,
    ),
    PDF(
        displayNameRes = R.string.cat_document,
        lightPlate = Color(0xFFFF3B30),
        darkPlate = Color(0xFFFF453A),
        icon = Icons.Rounded.PictureAsPdf,
        monochromeLightTone = 29.0,
        monochromeDarkTone = 82.0,
    ),
    DOCUMENT(
        displayNameRes = R.string.cat_document,
        lightPlate = Color(0xFF007AFF),
        darkPlate = Color(0xFF0A84FF),
        icon = Icons.Rounded.Description,
        monochromeLightTone = 35.0,
        monochromeDarkTone = 78.0,
    ),
    SPREADSHEET(
        displayNameRes = R.string.cat_spreadsheet,
        lightPlate = Color(0xFF30B158),
        darkPlate = Color(0xFF32D74B),
        icon = Icons.Rounded.TableChart,
        monochromeLightTone = 42.0,
        monochromeDarkTone = 72.0,
    ),
    PRESENTATION(
        displayNameRes = R.string.cat_presentation,
        lightPlate = Color(0xFFFF6B00),
        darkPlate = Color(0xFFFF7A1A),
        icon = Icons.Rounded.Slideshow,
        monochromeLightTone = 45.0,
        monochromeDarkTone = 69.0,
    ),
    ARCHIVE(
        displayNameRes = R.string.cat_archive,
        lightPlate = Color(0xFFA2845E),
        darkPlate = Color(0xFFAC8E68),
        icon = Icons.Rounded.FolderZip,
        monochromeLightTone = 48.0,
        monochromeDarkTone = 66.0,
    ),
    CODE(
        displayNameRes = R.string.cat_code,
        lightPlate = Color(0xFF5856D6),
        darkPlate = Color(0xFF5E5CE6),
        icon = Icons.Rounded.Code,
        monochromeLightTone = 20.0,
        monochromeDarkTone = 90.0,
    ),
    APK(
        displayNameRes = R.string.cat_apk,
        lightPlate = Color(0xFF00C7BE),
        darkPlate = Color(0xFF63E6E2),
        icon = Icons.Rounded.Android,
        monochromeLightTone = 40.0,
        monochromeDarkTone = 76.0,
    ),
    EBOOK(
        displayNameRes = R.string.cat_ebook,
        lightPlate = Color(0xFFCB30E0),
        darkPlate = Color(0xFFBF5AF2),
        icon = Icons.AutoMirrored.Rounded.MenuBook,
        monochromeLightTone = 30.0,
        monochromeDarkTone = 81.0,
    ),
    FONT(
        displayNameRes = R.string.cat_font,
        lightPlate = Color(0xFF8E8E93),
        darkPlate = Color(0xFF98989D),
        icon = Icons.Rounded.FontDownload,
        monochromeLightTone = 52.0,
        monochromeDarkTone = 62.0,
    ),
    OTHER(
        displayNameRes = R.string.cat_other,
        lightPlate = Color(0xFF8E8E93),
        darkPlate = Color(0xFF98989D),
        icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
        monochromeLightTone = 58.0,
        monochromeDarkTone = 56.0,
    );

    val displayName: String get() = if (this == PDF) "PDF" else AppStrings.get(displayNameRes)

    companion object {
        private fun exts(category: FileCategory, names: String) = names.split(' ').map { it to category }

        private val extensionMap: Map<String, FileCategory> = buildList {
            addAll(exts(IMAGE, "jpg jpeg png webp heic heif gif svg raw dng bmp avif"))
            addAll(exts(VIDEO, "mp4 mkv mov avi webm flv m4v 3gp ts m2ts wmv rmvb"))
            addAll(
                exts(
                    AUDIO,
                    "mp3 flac alac wav aac ogg oga m4a m4b m4r opus wma ape wv aiff aif aifc caf mka ac3 eac3 dts mlp weba amr awb mid",
                ),
            )
            add("pdf" to PDF)
            addAll(exts(DOCUMENT, "doc docx odt rtf md markdown mkd mdown mdx"))
            addAll(exts(SPREADSHEET, "xls xlsx xlsm xlsb xltx csv ods tsv"))
            addAll(exts(PRESENTATION, "ppt pptx key odp"))
            addAll(ArchiveFormat.extensions.map { it to ARCHIVE })
            addAll(
                exts(
                    CODE,
                    "txt json xml kt kts java py js jsx tsx html htm css scss c cpp h rs go sh yaml yml toml ini log sql gradle properties dart",
                ),
            )
            addAll(exts(APK, "apk apk.1 apks apkm xapk aab ipa"))
            addAll(exts(EBOOK, "epub mobi azw3 fb2"))
            addAll(exts(FONT, "ttf otf ttc otc woff woff2"))
        }.toMap()

        val browseCategories: List<FileCategory> = listOf(
            IMAGE,
            VIDEO,
            AUDIO,
            PDF,
            DOCUMENT,
            ARCHIVE,
            CODE,
            APK,
            EBOOK,
            SPREADSHEET,
            PRESENTATION,
            FONT,
        )

        fun isApk1FileName(name: String): Boolean = name.endsWith(".apk.1", ignoreCase = true)

        fun isApkPackageFileName(name: String): Boolean =
            name.endsWith(".apk", ignoreCase = true) || isApk1FileName(name)

        fun isSplitApkArchive(name: String): Boolean = when (extensionOf(name)) {
            "apks", "apkm", "xapk" -> true
            else -> false
        }

        fun extensionOf(name: String): String = when {
            isApk1FileName(name) -> "apk.1"
            name.endsWith(".001") -> ArchiveFormat.suffixOf(name)
            else -> name.substringAfterLast('.', "").lowercase()
        }

        fun fromFileName(name: String, isDirectory: Boolean): FileCategory =
            if (isDirectory) FOLDER else extensionMap[extensionOf(name)] ?: OTHER

        fun fromExtension(ext: String): FileCategory =
            extensionMap[ext.lowercase().removePrefix(".")] ?: OTHER
    }
}

@Immutable
data class FileBadgeColors(val plate: Color, val ink: Color)

object FileTypeStyle {
    fun contrastInkFor(plate: Color): Color =
        if ((plate.luminance() + 0.05f).let { it * it > 0.15f }) Color(0xFF141414) else Color.White

    fun badgeColorsFor(
        category: FileCategory,
        colorScheme: ColorScheme,
        isDark: Boolean,
        style: ColorStyle,
        iconStyle: ListIconStyle = ListIconStyle.SOLID,
        surfaceColor: Color = SurfaceLevel.CARD.colorOf(colorScheme, isDark),
    ): FileBadgeColors {
        val basePlate = when {
            style == ColorStyle.MONOCHROME -> lchToColor(
                Lch(
                    l = if (isDark) category.monochromeDarkTone else category.monochromeLightTone,
                    c = 6.0,
                    h = hueOf(colorScheme.primary),
                ),
            )
            category == FileCategory.FOLDER -> colorScheme.primary
            category == FileCategory.OTHER -> argbToLch(colorScheme.primary.toArgb()).let {
                lchToColor(Lch(l = if (isDark) 58.0 else 52.0, c = minOf(it.c / 4.0, 12.0), h = it.h))
            }
            else -> if (isDark) category.darkPlate else category.lightPlate
        }
        return when (iconStyle) {
            ListIconStyle.SOLID -> FileBadgeColors(plate = basePlate, ink = contrastInkFor(basePlate))
            ListIconStyle.SOFT -> FileBadgeColors(
                plate = basePlate.copy(alpha = if (isDark) 0.24f else 0.16f).compositeOver(surfaceColor),
                ink = basePlate,
            )
            ListIconStyle.LINEAR -> FileBadgeColors(
                plate = Color.Transparent,
                ink = colorScheme.onSurfaceVariant,
            )
        }
    }

    fun iconFor(category: FileCategory): ImageVector = category.icon
}
