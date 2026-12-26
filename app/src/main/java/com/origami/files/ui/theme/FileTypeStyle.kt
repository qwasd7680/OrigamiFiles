package com.origami.files.ui.theme

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.MenuBook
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
        icon = Icons.Rounded.MenuBook,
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
        icon = Icons.Rounded.InsertDriveFile,
        monochromeLightTone = 58.0,
        monochromeDarkTone = 56.0,
    );

    val displayName: String get() = if (this == PDF) "PDF" else AppStrings.get(displayNameRes)

    companion object {
        private val extensionMap: Map<String, FileCategory> = mapOf(
            // Images
            "jpg" to IMAGE, "jpeg" to IMAGE, "png" to IMAGE, "webp" to IMAGE,
            "heic" to IMAGE, "heif" to IMAGE, "gif" to IMAGE, "svg" to IMAGE,
            "raw" to IMAGE, "dng" to IMAGE, "bmp" to IMAGE, "avif" to IMAGE,
            // Videos
            "mp4" to VIDEO, "mkv" to VIDEO, "mov" to VIDEO, "avi" to VIDEO,
            "webm" to VIDEO, "flv" to VIDEO, "m4v" to VIDEO, "3gp" to VIDEO,
            "ts" to VIDEO, "m2ts" to VIDEO, "wmv" to VIDEO, "rmvb" to VIDEO,
            // Audio
            "mp3" to AUDIO, "flac" to AUDIO, "alac" to AUDIO, "wav" to AUDIO,
            "aac" to AUDIO, "ogg" to AUDIO, "oga" to AUDIO, "m4a" to AUDIO,
            "m4b" to AUDIO, "m4r" to AUDIO, "opus" to AUDIO, "wma" to AUDIO,
            "ape" to AUDIO, "wv" to AUDIO, "aiff" to AUDIO, "aif" to AUDIO,
            "aifc" to AUDIO, "caf" to AUDIO, "mka" to AUDIO, "ac3" to AUDIO,
            "eac3" to AUDIO, "dts" to AUDIO, "mlp" to AUDIO, "weba" to AUDIO,
            "amr" to AUDIO, "awb" to AUDIO, "mid" to AUDIO,
            // PDF
            "pdf" to PDF,
            // Documents
            "doc" to DOCUMENT, "docx" to DOCUMENT, "odt" to DOCUMENT,
            "rtf" to DOCUMENT, "md" to DOCUMENT, "markdown" to DOCUMENT,
            "mkd" to DOCUMENT, "mdown" to DOCUMENT, "mdx" to DOCUMENT,
            // Spreadsheets
            "xls" to SPREADSHEET, "xlsx" to SPREADSHEET, "xlsm" to SPREADSHEET,
            "xlsb" to SPREADSHEET, "xltx" to SPREADSHEET, "csv" to SPREADSHEET,
            "ods" to SPREADSHEET, "tsv" to SPREADSHEET,
            // Presentations
            "ppt" to PRESENTATION, "pptx" to PRESENTATION, "key" to PRESENTATION,
            "odp" to PRESENTATION,
            // Archives
            "zip" to ARCHIVE, "rar" to ARCHIVE, "7z" to ARCHIVE, "tar" to ARCHIVE,
            "gz" to ARCHIVE, "bz2" to ARCHIVE, "xz" to ARCHIVE, "tgz" to ARCHIVE,
            // Code & Text
            "txt" to CODE, "json" to CODE, "xml" to CODE, "kt" to CODE, "kts" to CODE,
            "java" to CODE, "py" to CODE, "js" to CODE, "jsx" to CODE, "tsx" to CODE,
            "html" to CODE, "htm" to CODE, "css" to CODE, "scss" to CODE, "c" to CODE,
            "cpp" to CODE, "h" to CODE, "rs" to CODE, "go" to CODE, "sh" to CODE,
            "yaml" to CODE, "yml" to CODE, "toml" to CODE, "ini" to CODE, "log" to CODE,
            "sql" to CODE, "gradle" to CODE, "properties" to CODE, "dart" to CODE,
            // APK
            "apk" to APK, "apk.1" to APK, "apks" to APK, "xapk" to APK, "aab" to APK,
            // Ebooks
            "epub" to EBOOK, "mobi" to EBOOK, "azw3" to EBOOK, "fb2" to EBOOK,
            // Fonts
            "ttf" to FONT, "otf" to FONT, "woff" to FONT, "woff2" to FONT,
        )

        val browseCategories: List<FileCategory> = listOf(
            IMAGE, VIDEO, AUDIO, PDF, DOCUMENT, ARCHIVE, CODE, APK, EBOOK, SPREADSHEET, PRESENTATION, FONT,
        )

        fun isApk1FileName(name: String): Boolean =
            name.endsWith(".apk.1", ignoreCase = true)

        fun isApkPackageFileName(name: String): Boolean =
            name.endsWith(".apk", ignoreCase = true) || isApk1FileName(name)

        fun extensionOf(name: String): String =
            if (isApk1FileName(name)) "apk.1" else name.substringAfterLast('.', "").lowercase()

        fun fromFileName(name: String, isDirectory: Boolean): FileCategory {
            if (isDirectory) return FOLDER
            return extensionMap[extensionOf(name)] ?: OTHER
        }

        fun fromExtension(ext: String): FileCategory =
            extensionMap[ext.lowercase().removePrefix(".")] ?: OTHER
    }
}

@Immutable
data class FileBadgeColors(
    val plate: Color,
    val ink: Color,
)

object FileTypeStyle {
    fun contrastInkFor(plate: Color): Color {
        val lum = plate.luminance()
        return if ((lum + 0.05f) * (lum + 0.05f) > 0.15f) {
            Color(0xFF141414)
        } else {
            Color.White
        }
    }

    fun badgeColorsFor(
        category: FileCategory,
        colorScheme: ColorScheme,
        isDark: Boolean,
        style: ColorStyle,
        iconStyle: ListIconStyle = ListIconStyle.SOLID,
        surfaceColor: Color = SurfaceLevel.CARD.colorOf(colorScheme, isDark),
    ): FileBadgeColors {
        val basePlate = when {
            style == ColorStyle.MONOCHROME -> {
                val seedHue = hueOf(colorScheme.primary)
                lchToColor(
                    Lch(
                        l = if (isDark) category.monochromeDarkTone else category.monochromeLightTone,
                        c = 6.0,
                        h = seedHue,
                    ),
                )
            }
            category == FileCategory.FOLDER -> colorScheme.primary
            category == FileCategory.OTHER -> {
                val seedLch = argbToLch(colorScheme.primary.toArgb())
                lchToColor(
                    Lch(
                        l = if (isDark) 58.0 else 52.0,
                        c = minOf(seedLch.c / 4.0, 12.0),
                        h = seedLch.h,
                    ),
                )
            }
            else -> if (isDark) category.darkPlate else category.lightPlate
        }
        return when (iconStyle) {
            ListIconStyle.SOLID -> FileBadgeColors(
                plate = basePlate,
                ink = contrastInkFor(basePlate),
            )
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
