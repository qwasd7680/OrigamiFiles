package com.origami.files

import com.origami.files.data.StorageRepository
import com.origami.files.ui.theme.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class MimeTypeAndCategoryTest {

    @Test
    fun mapsOfficeAndVideoExtensionsToProperCategories() {
        assertEquals(FileCategory.SPREADSHEET, FileCategory.fromFileName("budget.xlsx", false))
        assertEquals(FileCategory.SPREADSHEET, FileCategory.fromFileName("macro.xlsm", false))
        assertEquals(FileCategory.VIDEO, FileCategory.fromFileName("IMG_001.MOV", false))
        assertEquals(FileCategory.VIDEO, FileCategory.fromFileName("movie.mkv", false))
        assertEquals(FileCategory.VIDEO, FileCategory.fromFileName("clip.m2ts", false))
        assertEquals(FileCategory.DOCUMENT, FileCategory.fromFileName("report.docx", false))
        assertEquals(FileCategory.PRESENTATION, FileCategory.fromFileName("slides.pptx", false))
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
