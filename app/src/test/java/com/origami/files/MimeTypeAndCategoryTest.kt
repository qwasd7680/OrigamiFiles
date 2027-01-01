package com.origami.files

import com.origami.files.data.StorageRepository
import com.origami.files.data.FileItem
import com.origami.files.ui.theme.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class MimeTypeAndCategoryTest {

    @Test
    fun ipaIsBrowsableButNeverAnAndroidPackage() {
        val item = FileItem("Sample.IpA", "Sample.IpA", false, 0, 0)
        assertEquals(FileCategory.APK, item.category)
        assertEquals(FileCategory.APK, FileCategory.fromExtension(".IPA"))
        assertEquals(true, item.isIpaPackage)
        assertEquals(false, item.isApkPackage)
        assertEquals(false, item.isSplitApkArchive)
        assertEquals(false, item.copy(isDirectory = true).isIpaPackage)
        assertEquals(false, item.copy(name = "Sample.ipa.zip").isIpaPackage)
        assertEquals("application/zip", StorageRepository.guessCanonicalMimeType(item.name))
    }

    @Test
    fun previewableFontsIncludeCollectionsAndWebFontsAndIgnoreCase() {
        fun item(name: String, directory: Boolean = false) = FileItem(name, name, directory, 0, 0)
        assertEquals(FileCategory.FONT, item("Book.TtF").category)
        assertEquals(true, item("Book.TTF").isPreviewableFont)
        assertEquals(true, item("Book.otf").isPreviewableFont)
        assertEquals(false, item("Folder.ttf", directory = true).isPreviewableFont)
        for ((ext, mime) in mapOf("TTC" to "collection", "otC" to "collection", "Woff" to "woff", "WOFF2" to "woff2")) {
            val name = "Book.$ext"
            assertEquals(FileCategory.FONT, item(name).category)
            assertEquals(true, item(name).isPreviewableFont)
            assertEquals("font/$mime", StorageRepository.guessCanonicalMimeType(name))
        }
        assertEquals(false, item("Book.ttf.zip").isPreviewableFont)
        assertEquals("font/ttf", StorageRepository.guessCanonicalMimeType("Book.TTF"))
        assertEquals("font/otf", StorageRepository.guessCanonicalMimeType("Book.otf"))
    }

    @Test
    fun splitPackagesAreBrowsableArchivesWithNoSingleApkActions() {
        listOf("app.ApKs", "backup.XAPK", "app.apkm").forEach { name ->
            assertEquals(FileCategory.APK, FileCategory.fromFileName(name, false))
            assertEquals(true, FileCategory.isSplitApkArchive(name))
            assertEquals(false, FileCategory.isApkPackageFileName(name))
            assertEquals("application/zip", StorageRepository.guessCanonicalMimeType(name))
        }
        listOf("app.apk", "backup.apk.1", "app.aab", "app.zip", "apk").forEach {
            assertEquals(false, FileCategory.isSplitApkArchive(it))
        }
    }

    @Test
    fun mapsOfficeAndVideoExtensionsToProperCategories() {
        assertEquals(FileCategory.SPREADSHEET, FileCategory.fromFileName("macro.xlsm", false))
        assertEquals(FileCategory.VIDEO, FileCategory.fromFileName("IMG_001.MOV", false))
        assertEquals(FileCategory.VIDEO, FileCategory.fromFileName("clip.m2ts", false))
        assertEquals(FileCategory.DOCUMENT, FileCategory.fromFileName("report.docx", false))
    }

    @Test
    fun returnsCanonicalMimeTypesForCommonRemoteFormats() {
        assertEquals(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            StorageRepository.guessCanonicalMimeType("report.xlsx"),
        )
        assertEquals("application/vnd.ms-excel", StorageRepository.guessCanonicalMimeType("old.xls"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            StorageRepository.guessCanonicalMimeType("doc.docx"),
        )
        assertEquals(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            StorageRepository.guessCanonicalMimeType("deck.pptx"),
        )
        assertEquals("video/quicktime", StorageRepository.guessCanonicalMimeType("clip.MOV"))
        assertEquals("video/x-matroska", StorageRepository.guessCanonicalMimeType("film.mkv"))
        assertEquals("application/pdf", StorageRepository.guessCanonicalMimeType("manual.pdf"))
        assertEquals("application/vnd.android.package-archive", StorageRepository.guessCanonicalMimeType("app.apk"))
        assertEquals("application/vnd.android.package-archive", StorageRepository.guessCanonicalMimeType("app.apk.1"))
        assertEquals("application/vnd.android.package-archive", StorageRepository.guessCanonicalMimeType("app.APK.1"))
        assertEquals("application/zip", StorageRepository.guessCanonicalMimeType("archive.zip"))
    }
}
