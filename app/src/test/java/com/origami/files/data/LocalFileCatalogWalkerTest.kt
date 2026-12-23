package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalFileCatalogWalkerTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun findsApksAndDocsInsideNomediaDownloadFoldersWhileSkippingHiddenAndAndroidData() {
        val root = temp.newFolder("storage")
        val qqDir = File(root, "Download/QQ").apply { mkdirs() }
        File(qqDir, ".nomedia").writeText("")
        val apk1 = File(qqDir, "app-arm64-release (1).apk").apply { writeBytes(ByteArray(32)) }
        val apkDot1 = File(qqDir, "wechat_pkg.apk.1").apply { writeBytes(ByteArray(32)) }
        val doc = File(qqDir, "DESIGN.md").apply { writeText("# hi") }
        val sheet = File(qqDir, "table (1).xlsx").apply { writeBytes(ByteArray(16)) }

        // Should be skipped: hidden file, hidden folder, Android/data, Android/obb
        File(qqDir, ".hidden.apk").writeBytes(ByteArray(8))
        File(root, ".thumbnails").apply { mkdirs() }.let { File(it, "thumb.apk").writeBytes(ByteArray(8)) }
        File(root, "Android/data/com.example/files").apply { mkdirs() }.let { File(it, "private.apk").writeBytes(ByteArray(8)) }
        File(root, "Android/obb/com.example").apply { mkdirs() }.let { File(it, "obb.apk").writeBytes(ByteArray(8)) }

        // Android/media should still be walked (e.g. WhatsApp / Telegram)
        val mediaApk = File(root, "Android/media/com.chat/shared.apk").apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(16))
        }

        val foundApks = mutableListOf<String>()
        val foundAllNonMedia = mutableListOf<String>()
        LocalFileCatalogWalker.walkRoots(listOf(root)) { file, cat ->
            if (LocalFileCatalogWalker.isNonMediaCategory(cat)) {
                foundAllNonMedia.add(file.name)
                if (cat == FileCategory.APK) foundApks.add(file.name)
            }
            true
        }

        assertEquals(
            setOf(apk1.name, apkDot1.name, mediaApk.name),
            foundApks.toSet(),
        )
        assertTrue(doc.name in foundAllNonMedia)
        assertTrue(sheet.name in foundAllNonMedia)
        assertFalse(".hidden.apk" in foundAllNonMedia)
        assertFalse("thumb.apk" in foundAllNonMedia)
        assertFalse("private.apk" in foundAllNonMedia)
        assertFalse("obb.apk" in foundAllNonMedia)
    }
}
