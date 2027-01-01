package com.origami.files.ui.screens.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.data.ApkAnalysisReport
import com.origami.files.data.ApkInstallRelation
import com.origami.files.data.ApkInstalledCompare
import com.origami.files.data.ApkMetadata
import com.origami.files.data.FileItem
import com.origami.files.data.LyricLine
import com.origami.files.data.LyricWord
import com.origami.files.data.ParsedLyrics
import com.origami.files.data.StorageRepository
import com.origami.files.data.install.InstallMethod
import com.origami.files.ui.screens.ApkExtraAction
import com.origami.files.ui.screens.PreviewRequest
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.util.zip.ZipFile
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

    @Test fun apkActionsStayAboveTheSystemNavigationArea() {
        val pkg = context.packageName
        val apk = FileItem(context.applicationInfo.sourceDir, "Sample.apk", false, 2048, 0)
        val info = ApkMetadata(
            appName = "Sample",
            packageName = pkg,
            versionName = "1.0",
            versionCode = 1,
            minSdk = 28,
            targetSdk = 36,
            installedCompare = ApkInstalledCompare(ApkInstallRelation.SAME_VERSION, signatureMatches = true),
            permissions = List(12) { "example.permission.$it" },
        )
        var opened = false
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                ApkPreviewSheet(
                    apk = PreviewRequest.Apk(apk, info),
                    defaultMethod = InstallMethod.SYSTEM,
                    onInstall = {},
                    onBrowseArchive = { opened = true },
                    onDismiss = {},
                )
            }
        }
        val action = compose.onNodeWithText(context.getString(R.string.apk_browse_contents_btn))
        action.performScrollTo().assertIsDisplayed()
        val window = compose.onNode(isDialog()).fetchSemanticsNode().boundsInRoot
        val button = action.fetchSemanticsNode().boundsInRoot
        val clearance = with(compose.density) { (window.bottom - button.bottom).toDp() }
        assertTrue("Action under navigation bar: $clearance", clearance >= 16.dp)
        action.performClick()
        compose.runOnIdle { assertTrue(opened) }
    }

    @Test fun splitArchiveNeverOffersSingleApkToolsOrAnUnrequestedInstall() {
        val apk = FileItem(context.applicationInfo.sourceDir, "App.apks", false, 2048, 0)
        var installed: InstallMethod? = null
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                ApkPreviewSheet(
                    apk = PreviewRequest.Apk(apk, null, parts = listOf(java.io.File(apk.path))),
                    defaultMethod = InstallMethod.SHIZUKU,
                    onInstall = { installed = it },
                    apkExtraAction = ApkExtraAction(R.string.common_more) {},
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.apk_analyze_btn)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.common_more)).assertDoesNotExist()
        compose.runOnIdle { assertNull(installed) }
        compose.onNodeWithText(context.getString(R.string.installer_direct)).performClick()
        compose.runOnIdle { assertEquals(InstallMethod.SHIZUKU, installed) }
    }

    @Test fun compactAnalyzerKeepsItsTitleAndAllActions() {
        val apk = FileItem("/Sample.apk", "Sample.apk", false, 2048, 0)
        val report = ApkAnalysisReport(
            apk.path, apk.name, "Sample", "org.example.sample", "1.0", 1, 28, 36, 37,
        )
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                Box(Modifier.width(360.dp)) {
                    ApkAnalyzerScreen(
                        item = apk,
                        analyzeLocal = { Result.success(apk to report) },
                        onInstall = {},
                        apkExtraAction = ApkExtraAction(R.string.common_more) {},
                        onBrowseArchive = {},
                        onCopyText = { _, _ -> },
                        onClose = {},
                    )
                }
            }
        }
        val title = compose.onNodeWithText(context.getString(R.string.apk_analyzer_title))
        val layouts = mutableListOf<TextLayoutResult>()
        title.assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        compose.onNodeWithContentDescription(context.getString(R.string.common_more)).assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.apk_browse_contents_btn)).assertIsDisplayed()
        val install = context.getString(R.string.apk_install_btn)
        compose.onNode(hasText(install) or hasContentDescription(install)).assertIsDisplayed()
    }

    @Test fun optionalEnginesAreOnlyInstalledWithFull() {
        val optionalClasses = listOf(
            "com.origami.files.data.apk.ApkKeystoreManager",
            "com.origami.files.data.archive.InPlaceExtractor",
            "dev.hatchzip.app.engine.Native",
            "com.origami.files.media.alignment.OnDeviceAlignment",
            "com.reandroid.apk.ApkModule",
            "com.android.apksig.ApkSigner",
            "org.pytorch.executorch.Module",
        )
        for (name in optionalClasses) {
            val installed = runCatching { Class.forName(name, false, context.classLoader) }.isSuccess
            assertEquals(name, BuildConfig.IS_FULL, installed)
        }
        val app = context.applicationInfo
        val containsEngine = (listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()).any { apk ->
            ZipFile(apk).use { zip -> zip.entries().asSequence().any { it.name.endsWith("/libhatchzip_android.so") } }
        }
        assertEquals("HatchZip native library", BuildConfig.IS_FULL, containsEngine)
        assertEquals(BuildConfig.IS_FULL, "hatchzip.txt" in context.assets.list("licenses").orEmpty())
    }

    @Test fun installedApkOmitsUnusedFrameworksAnd32BitAlignmentDependencies() {
        val app = context.applicationInfo
        val files = (listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()).flatMap { apk ->
            ZipFile(apk).use { zip -> zip.entries().asSequence().map { it.name }.toList() }
        }.toSet()
        assertTrue(files.none { it.startsWith("frameworks/android/") && it.endsWith(".apk") })
        for (abi in listOf("armeabi-v7a", "x86")) {
            assertTrue("lib/$abi/libfbjni.so" !in files)
            assertTrue("lib/$abi/libc++_shared.so" !in files)
        }
        for (engine in files.filter { it.endsWith("/libexecutorch.so") }) {
            val dir = engine.substringBeforeLast('/')
            assertTrue("$dir/libfbjni.so" in files)
            assertTrue("$dir/libc++_shared.so" in files)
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
