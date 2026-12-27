package com.origami.files.ui.theme

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.origami.files.R
import com.origami.files.i18n.AppStrings

enum class FileCategory(
    @StringRes val displayNameRes: Int,
    val lightPlate: Color,
    val darkPlate: Color,
    val icon: ImageVector,
    val monochromeLightTone: Double,
    val monochromeDarkTone: Double,
) {
    FOLDER(R.string.cat_folder, Color(0xFF007AFF), Color(0xFF0A84FF), Icons.Rounded.Folder, 22.0, 88.0),
    IMAGE(R.string.cat_image, Color(0xFF34C759), Color(0xFF30D158), Icons.Rounded.Image, 32.0, 80.0),
    VIDEO(R.string.cat_video, Color(0xFFFF2D55), Color(0xFFFF375F), Icons.Rounded.Movie, 26.0, 84.0),
    AUDIO(R.string.cat_audio, Color(0xFFFF8D28), Color(0xFFFF9F0A), Icons.Rounded.MusicNote, 38.0, 74.0),
    PDF(R.string.cat_document, Color(0xFFFF3B30), Color(0xFFFF453A), Icons.Rounded.PictureAsPdf, 29.0, 82.0),
    DOCUMENT(R.string.cat_document, Color(0xFF007AFF), Color(0xFF0A84FF), Icons.Rounded.Description, 35.0, 78.0),
    SPREADSHEET(R.string.cat_spreadsheet, Color(0xFF30B158), Color(0xFF32D74B), Icons.Rounded.TableChart, 42.0, 72.0),
    PRESENTATION(R.string.cat_presentation, Color(0xFFFF6B00), Color(0xFFFF7A1A), Icons.Rounded.Slideshow, 45.0, 69.0),
    ARCHIVE(R.string.cat_archive, Color(0xFFA2845E), Color(0xFFAC8E68), Icons.Rounded.FolderZip, 48.0, 66.0),
    CODE(R.string.cat_code, Color(0xFF5856D6), Color(0xFF5E5CE6), Icons.Rounded.Code, 20.0, 90.0),
    APK(R.string.cat_apk, Color(0xFF00C7BE), Color(0xFF63E6E2), Icons.Rounded.Android, 40.0, 76.0),
    EBOOK(R.string.cat_ebook, Color(0xFFCB30E0), Color(0xFFBF5AF2), Icons.AutoMirrored.Rounded.MenuBook, 30.0, 81.0),
    FONT(R.string.cat_font, Color(0xFF8E8E93), Color(0xFF98989D), Icons.Rounded.FontDownload, 52.0, 62.0),
    OTHER(R.string.cat_other, Color(0xFF8E8E93), Color(0xFF98989D), Icons.AutoMirrored.Rounded.InsertDriveFile, 58.0, 56.0);

    val displayName: String get() = if (this == PDF) "PDF" else AppStrings.get(displayNameRes)

    companion object {
        private fun exts(category: FileCategory, names: String) = names.split(' ').map { it to category }
        private val extensionMap: Map<String, FileCategory> = buildList {
            addAll(exts(IMAGE, "jpg jpeg png webp heic heif gif svg raw dng bmp avif"))
            addAll(exts(VIDEO, "mp4 mkv mov avi webm flv m4v 3gp ts m2ts wmv rmvb"))
            addAll(exts(AUDIO, "mp3 flac alac wav aac ogg oga m4a m4b m4r opus wma ape wv aiff aif aifc caf mka ac3 eac3 dts mlp weba amr awb mid"))
            add("pdf" to PDF)
            addAll(exts(DOCUMENT, "doc docx odt rtf md markdown mkd mdown mdx"))
            addAll(exts(SPREADSHEET, "xls xlsx xlsm xlsb xltx csv ods tsv"))
            addAll(exts(PRESENTATION, "ppt pptx key odp"))
            addAll(exts(ARCHIVE, "zip rar 7z tar gz bz2 xz tgz"))
            addAll(exts(CODE, "txt json xml kt kts java py js jsx tsx html htm css scss c cpp h rs go sh yaml yml toml ini log sql gradle properties dart"))
            addAll(exts(APK, "apk apk.1 apks xapk aab"))
            addAll(exts(EBOOK, "epub mobi azw3 fb2"))
            addAll(exts(FONT, "ttf otf woff woff2"))
        }.toMap()

        val browseCategories: List<FileCategory> = listOf(
            IMAGE, VIDEO, AUDIO, PDF, DOCUMENT, ARCHIVE, CODE, APK, EBOOK, SPREADSHEET, PRESENTATION, FONT,
        )

        fun isApk1FileName(name: String): Boolean = name.endsWith(".apk.1", ignoreCase = true)
        fun isApkPackageFileName(name: String): Boolean = name.endsWith(".apk", ignoreCase = true) || isApk1FileName(name)
        fun extensionOf(name: String): String = if (isApk1FileName(name)) "apk.1" else name.substringAfterLast('.', "").lowercase()
        fun fromFileName(name: String, isDirectory: Boolean): FileCategory = if (isDirectory) FOLDER else extensionMap[extensionOf(name)] ?: OTHER
        fun fromExtension(ext: String): FileCategory = extensionMap[ext.lowercase().removePrefix(".")] ?: OTHER
    }
}

@Immutable data class FileBadgeColors(val plate: Color, val ink: Color)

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
            style == ColorStyle.MONOCHROME -> lchToColor(Lch(if (isDark) category.monochromeDarkTone else category.monochromeLightTone, 6.0, hueOf(colorScheme.primary)))
            category == FileCategory.FOLDER -> colorScheme.primary
            category == FileCategory.OTHER -> argbToLch(colorScheme.primary.toArgb()).let {
                lchToColor(Lch(if (isDark) 58.0 else 52.0, minOf(it.c / 4.0, 12.0), it.h))
            }
            else -> if (isDark) category.darkPlate else category.lightPlate
        }
        return when (iconStyle) {
            ListIconStyle.SOLID -> FileBadgeColors(basePlate, contrastInkFor(basePlate))
            ListIconStyle.SOFT -> FileBadgeColors(basePlate.copy(alpha = if (isDark) 0.24f else 0.16f).compositeOver(surfaceColor), basePlate)
            ListIconStyle.LINEAR -> FileBadgeColors(Color.Transparent, colorScheme.onSurfaceVariant)
        }
    }

    fun iconFor(category: FileCategory): ImageVector = category.icon
}
