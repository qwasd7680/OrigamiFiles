package com.origami.files.ui.screens.preview

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.BuildConfig
import com.origami.files.data.FileItem
import com.origami.files.data.LyricLine
import com.origami.files.data.LyricWord
import com.origami.files.data.ParsedLyrics
import com.origami.files.data.StorageRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EditionFeaturesTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun installedPackageRemainsAnalyzableInBothEditions() = runBlocking {
        val report = StorageRepository(context).analyzeApk(context.applicationInfo.sourceDir)
        assertEquals(context.packageName, report.packageName)
        assertEquals(28, report.minSdk)
        assertTrue(report.archive.dexFiles.isNotEmpty())
        assertTrue(report.certificates.isNotEmpty())
        assertTrue(report.archive.fileSha256.isNotEmpty())
    }

    @Test fun optionalEnginesAreOnlyInstalledWithFull() {
        val optionalClasses = listOf(
            "com.origami.files.data.apk.ApkKeystoreManager",
            "com.origami.files.media.alignment.OnDeviceAlignment",
            "com.reandroid.apk.ApkModule",
            "com.android.apksig.ApkSigner",
            "org.pytorch.executorch.Module",
        )
        for (name in optionalClasses) {
            val installed = runCatching { Class.forName(name, false, context.classLoader) }.isSuccess
            assertEquals(name, BuildConfig.IS_FULL, installed)
        }
    }

    @Test fun existingWordTimingIsKeptEvenWhenTheAutomaticPreferenceIsOn() {
        val track = FileItem("/Music/test.mp3", "test.mp3", false, 1000L, 0L)
        val source = ParsedLyrics(
            listOf(LyricLine(0L, "Test", words = listOf(LyricWord("Test", 0, 900)))),
            isSynced = true,
        )
        var rendered: LyricTimingState? = null
        compose.setContent {
            rendered = rememberLyricTiming(track, source, 1000L, enabled = true)
        }
        compose.runOnIdle {
            assertSame(source, rendered?.lyrics)
            assertNull(rendered?.statusLabel)
        }
    }
}
