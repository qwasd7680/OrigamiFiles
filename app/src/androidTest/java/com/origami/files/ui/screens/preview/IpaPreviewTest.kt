package com.origami.files.ui.screens.preview

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.ApkCertificateInfo
import com.origami.files.data.FileItem
import com.origami.files.data.FtpSftpRepository
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbRepository
import com.origami.files.data.StorageRepository
import com.origami.files.data.WebDavRepository
import com.origami.files.ui.screens.BrowserState
import com.origami.files.ui.screens.PreviewController
import com.origami.files.ui.screens.PreviewRequest
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class IpaPreviewTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun signerDatesAndDetailsAreReadOnly() {
        val now = System.currentTimeMillis()
        val signer = ApkCertificateInfo(
            subject = "CN=Test Developer",
            issuer = "CN=Test Issuer",
            sha256 = List(32) { "A1" }.joinToString(":"),
            sha1 = "",
            serialNumber = "A0F123",
            sigAlgName = "SHA256withRSA",
            notBeforeMs = now - 172_800_000,
            notAfterMs = now - 86_400_000,
            isExpired = true,
        )
        val current = signer.copy(subject = "CN=Current", notAfterMs = now + 86_400_000, isExpired = false)
        val future = current.copy(subject = "CN=Future", notBeforeMs = now + 43_200_000)
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                Column {
                    IpaCertificateSection(context.getString(R.string.apk_section_certificates, 3), listOf(signer, current, future))
                }
            }
        }
        for (id in listOf(R.string.apk_cert_expired, R.string.ipa_cert_current, R.string.ipa_cert_future)) {
            compose.onNodeWithText(context.getString(id)).assertIsDisplayed()
        }
        compose.onNodeWithText(signer.subject).performClick()
        compose.onNodeWithText(context.getString(R.string.ipa_cert_details)).assertIsDisplayed()
        for (value in listOf(signer.issuer, context.getString(R.string.apk_cert_validity), signer.serialNumber, signer.sigAlgName, signer.sha256)) {
            compose.onNodeWithText(value).performScrollTo().assertIsDisplayed()
        }
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.common_close)).performClick()
        compose.onNodeWithText(context.getString(R.string.ipa_cert_details)).assertDoesNotExist()
    }

    @Test fun ipaRoutesOnlyToReadOnlyPreviewAndCanBrowseTheBundle() {
        val file = File.createTempFile("Example", ".IPA", context.cacheDir)
        val plist = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0"><dict>
        """.trimIndent()
        val end = "</dict></plist>"
        var browsed: String? = null
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                fun entry(name: String, bytes: ByteArray) {
                    zip.putNextEntry(ZipEntry("Payload/Example.app/$name"))
                    zip.write(bytes)
                    zip.closeEntry()
                }
                entry("Info.plist", (plist +
                    "<key>CFBundleDisplayName</key><string>Example</string>" +
                    "<key>CFBundleExecutable</key><string>Example</string>" +
                    "<key>CFBundleIdentifier</key><string>com.example.app</string>" + end).toByteArray())
                entry("Example", ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(0xfeedfacf.toInt()).putInt(12, 2).array())
                entry("embedded.mobileprovision", (plist +
                    "<key>Name</key><string>Demo</string>\n" +
                    "<key>TeamName</key><string>Example Team</string>" + end).toByteArray())
            }
            val item = FileItem(file.path, file.name, false, file.length(), file.lastModified())
            val (controller, preview) = runBlocking {
                val controller = PreviewController(
                    this, StorageRepository(context), PreferencesRepository(context), RootRepository(),
                    RemoteFiles(SmbRepository(), FtpSftpRepository(context), WebDavRepository()),
                    MutableStateFlow(BrowserState()), { _, _ -> }, {}, {}, { path, _, _ -> browsed = path }, { _, _ -> },
                )
                controller.openFileItem(item)
                controller to withTimeout(5_000) { controller.activePreview.filterIsInstance<PreviewRequest.Ipa>().first() }
            }
            compose.setContent {
                OrigamiTheme(ThemeSettings()) {
                    IpaPreviewSheet(preview.item, { controller.openZipDirect(preview.item) }, controller::closePreview)
                }
            }
            compose.waitUntil(10_000) { compose.onAllNodesWithText("com.example.app").fetchSemanticsNodes().isNotEmpty() }
            val hint = context.getString(R.string.ipa_preview_only)
            compose.onNodeWithText(hint).assertDoesNotExist()
            compose.onNodeWithText(context.getString(R.string.apk_install_btn)).assertIsDisplayed().performClick()
            compose.onNodeWithText(hint).assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.common_close)).performClick()
            compose.onNodeWithText(hint).assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(preview, controller.activePreview.value)
                assertEquals(null, browsed)
            }
            compose.onNodeWithText(context.getString(R.string.ipa_unsigned)).assertIsDisplayed()
            for (action in listOf(R.string.installer_method, R.string.installer_direct, R.string.apk_analyze_btn)) {
                compose.onNodeWithText(context.getString(action)).assertDoesNotExist()
            }
            compose.onNodeWithText(context.getString(R.string.ipa_profile_view)).performScrollTo().performClick()
            compose.onNodeWithText("<key>TeamName</key>", substring = true).assertIsDisplayed()
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            compose.onNodeWithText(context.getString(R.string.common_close)).performClick()
            compose.onNodeWithText(context.getString(R.string.apk_browse_contents_btn)).performScrollTo().performClick()
            compose.runOnIdle { assertEquals(file.path, browsed) }
        } finally {
            file.delete()
        }
    }
}
