package com.origami.files.data

import androidx.compose.ui.graphics.Color
import com.origami.files.BuildConfig
import com.origami.files.ui.screens.formatReleaseNotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateRepositoryTest {

    @Test
    fun repositoryConstantsPointToConfiguredGitHubRemote() {
        assertEquals("qwasd7680", AppUpdateRepository.REPO_OWNER)
        assertEquals("OrigamiFiles", AppUpdateRepository.REPO_NAME)
        assertEquals("https://github.com/qwasd7680/OrigamiFiles", AppUpdateRepository.REPO_URL)
        assertEquals("https://github.com/qwasd7680/OrigamiFiles/releases", AppUpdateRepository.RELEASES_URL)
        assertEquals("https://github.com/qwasd7680/OrigamiFiles/issues", AppUpdateRepository.ISSUES_URL)
        assertEquals(
            "https://api.github.com/repos/qwasd7680/OrigamiFiles/releases/latest",
            AppUpdateRepository.LATEST_RELEASE_API,
        )
        assertEquals(
            "https://api.github.com/repos/qwasd7680/OrigamiFiles/releases?per_page=5",
            AppUpdateRepository.RELEASES_LIST_API,
        )
    }

    @Test
    fun versionComparatorHandlesCoreAndPrereleaseOrdering() {
        assertTrue(AppVersionComparator.isNewer("v1.0.1", "1.0.0"))
        assertTrue(AppVersionComparator.isNewer("1.10.0", "1.2.0"))
        assertEquals(0, AppVersionComparator.compare("1.0.0", "v1.0.0"))
        assertTrue(AppVersionComparator.compare("1.0.0", "1.0.0-beta.1") > 0)
        assertTrue(AppVersionComparator.isNewer("1.1.0-beta.1", "1.0.0"))
        assertTrue(AppVersionComparator.compare("1.1.0-rc.2", "1.1.0-rc.1") > 0)
        assertTrue(AppVersionComparator.compare("1.1.0-beta.10", "1.1.0-beta.2") > 0)
        assertFalse(AppVersionComparator.isNewer("0.9.9", "1.0.0"))
        assertFalse(AppVersionComparator.isNewer("V1.0.0", "1.0.0"))
    }

    @Test
    fun parseReleaseObjectHandlesEscapedBodyAndSelectsBestApk() {
        val json = """
            {
              "tag_name": "v1.2.0",
              "name": "Origami Files v1.2.0",
              "body": "Line 1\n- Added \"About\" page\n- \u66f4\u65b0\u68c0\u67e5",
              "html_url": "https://github.com/qwasd7680/OrigamiFiles/releases/tag/v1.2.0",
              "published_at": "2026-12-21T00:00:00Z",
              "prerelease": false,
              "draft": false,
              "assets": [
                {
                  "name": "checksums.sha256",
                  "browser_download_url": "https://example.com/checksums.sha256",
                  "size": 128
                },
                {
                  "name": "origami-${BuildConfig.FLAVOR}-armeabi-v7a.apk",
                  "browser_download_url": "https://example.com/armv7.apk",
                  "size": 7000000
                },
                {
                  "name": "origami-${BuildConfig.FLAVOR}-arm64-v8a.apk",
                  "browser_download_url": "https://example.com/arm64.apk",
                  "size": 8000000
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdateRepository.parseReleaseObject(json, supportedAbis = listOf("arm64-v8a"))
        assertNotNull(release)
        assertEquals("v1.2.0", release!!.tagName)
        assertEquals("Origami Files v1.2.0", release.releaseName)
        assertEquals("Line 1\n- Added \"About\" page\n- 更新检查", release.body)
        assertEquals("origami-${BuildConfig.FLAVOR}-arm64-v8a.apk", release.apkAsset?.name)
        assertEquals(8000000L, release.apkAsset?.sizeBytes)
        assertFalse(release.isPrerelease)
    }

    @Test
    fun parseReleaseListFiltersDraftsAndHandlesEmptyArray() {
        assertTrue(AppUpdateRepository.parseReleaseList("[]").isEmpty())

        val json = """
            [
              {
                "tag_name": "v2.0.0-draft",
                "draft": true,
                "assets": []
              },
              {
                "tag_name": "v1.1.0-beta.1",
                "name": "Beta 1",
                "prerelease": true,
                "draft": false,
                "assets": []
              }
            ]
        """.trimIndent()

        val releases = AppUpdateRepository.parseReleaseList(json)
        assertEquals(1, releases.size)
        assertEquals("v1.1.0-beta.1", releases.first().tagName)
        assertTrue(releases.first().isPrerelease)
        assertNull(releases.first().apkAsset)
    }

    @Test
    fun selectBestApkAssetRejectsWrongAbiAndIgnoresNonApk() {
        fun selectLegacy(assets: List<AppReleaseAsset>, abis: List<String>) =
            AppUpdateRepository.selectBestApkAsset(assets, abis, edition = "full")

        val nonApkOnly = listOf(
            AppReleaseAsset("source.zip", "https://example.com/s.zip", 100L),
            AppReleaseAsset("notes.txt", "https://example.com/n.txt", 10L),
        )
        assertNull(selectLegacy(nonApkOnly, listOf("arm64-v8a")))

        val withUniversal = listOf(
            AppReleaseAsset("app-x86_64.apk", "https://example.com/x86.apk", 100L),
            AppReleaseAsset("app-universal.apk", "https://example.com/uni.apk", 200L),
            AppReleaseAsset("app.sha256", "https://example.com/sha", 64L),
        )
        assertEquals(
            "app-universal.apk",
            selectLegacy(withUniversal, listOf("arm64-v8a"))?.name,
        )

        val singleGeneric = listOf(
            AppReleaseAsset("OrigamiFiles-v1.0.1.apk", "https://example.com/app.apk", 300L),
        )
        assertEquals(
            "OrigamiFiles-v1.0.1.apk",
            selectLegacy(singleGeneric, listOf("arm64-v8a"))?.name,
        )

        val abiMismatchFallback = listOf(
            AppReleaseAsset("app-armeabi-v7a.apk", "https://example.com/armv7.apk", 150L),
        )
        assertNull(selectLegacy(abiMismatchFallback, listOf("arm64-v8a")))
        assertNull(selectLegacy(
            listOf(AppReleaseAsset("install-x86.apk", "https://example.com/x86.apk", 150L)), listOf("arm64-v8a"),
        ))

        val x86VsX8664 = listOf(
            AppReleaseAsset("OrigamiFiles-v1.1.0-x86_64.apk", "https://example.com/x86_64.apk", 200L),
            AppReleaseAsset("OrigamiFiles-v1.1.0-x86.apk", "https://example.com/x86.apk", 180L),
            AppReleaseAsset("OrigamiFiles-v1.1.0-arm64-v8a.apk", "https://example.com/arm64.apk", 210L),
            AppReleaseAsset("OrigamiFiles-v1.1.0-armeabi-v7a.apk", "https://example.com/armv7.apk", 190L),
            AppReleaseAsset("OrigamiFiles-v1.1.0-universal.apk", "https://example.com/uni.apk", 350L),
        )
        assertEquals(
            "OrigamiFiles-v1.1.0-x86.apk",
            selectLegacy(x86VsX8664, listOf("x86"))?.name,
        )
        assertEquals(
            "OrigamiFiles-v1.1.0-x86_64.apk",
            selectLegacy(x86VsX8664, listOf("x86_64", "x86"))?.name,
        )
        assertEquals(
            "OrigamiFiles-v1.1.0-arm64-v8a.apk",
            selectLegacy(x86VsX8664, listOf("arm64-v8a", "armeabi-v7a"))?.name,
        )
        assertEquals(
            "OrigamiFiles-v1.1.0-armeabi-v7a.apk",
            selectLegacy(x86VsX8664, listOf("armeabi-v7a", "armeabi"))?.name,
        )
    }

    @Test
    fun updateKeepsEditionBeforeChoosingArchitectureAndFallback() {
        fun asset(name: String) = AppReleaseAsset(name, "https://example.com/$name", 1)
        val full = asset("OrigamiFiles-v2.0.0-Full-arm64-v8a.apk")
        val lite = asset("OrigamiFiles-v2.0.0-Lite-arm64-v8a.apk")
        val universal = asset("OrigamiFiles-v2.0.0-Lite-universal.apk")
        val legacy = asset("OrigamiFiles-v1.5.0-arm64-v8a.apk")
        val unsigned = asset("app-lite-arm64-v8a-release-unsigned.apk")
        val abis = listOf("arm64-v8a")
        fun pick(edition: String, vararg items: AppReleaseAsset) =
            AppUpdateRepository.selectBestApkAsset(items.toList(), abis, edition)

        assertEquals(full, pick("full", legacy, lite, full))
        assertEquals(lite, pick("lite", full, unsigned, universal, lite))
        assertEquals(universal, pick("lite", full, universal))
        assertNull(pick("lite", legacy, full, unsigned))
        assertNull(pick("full", lite, universal))
        assertEquals(legacy, pick("full", legacy))
        assertEquals(
            if (BuildConfig.IS_FULL) full else lite,
            AppUpdateRepository.selectBestApkAsset(listOf(full, lite), abis),
        )
    }

    @Test
    fun formatReleaseNotesRendersHeadingsBoldCodeAndBulletsCleanly() {
        val raw = """
            ### 🎵 逐字歌词
            - **在线匹配**：支持 `TTML` 与 `YRC`
              - 子条目
        """.trimIndent()
        val formatted = formatReleaseNotes(raw, Color.Blue)
        val plain = formatted.text
        assertFalse(plain.contains("###"))
        assertFalse(plain.contains("**"))
        assertFalse(plain.contains("`"))
        assertTrue(plain.contains("🎵 逐字歌词"))
        assertTrue(plain.contains("• 在线匹配：支持 TTML 与 YRC"))
        assertTrue(plain.contains("◦ 子条目"))
        assertTrue(formatted.spanStyles.isNotEmpty())
        assertTrue(AppPreferences().autoCheckUpdates)
    }

    @Test
    fun backgroundDownloadPolicyThrottlesNotificationsAndResolvesStatesCleanly() {
        // Progress percentage: null (indeterminate) when totalBytes <= 0, clamped 0..100 otherwise
        assertNull(AppUpdateDownloadPolicy.computeNotificationProgressPercent(0.5f, 0L))
        assertEquals(0, AppUpdateDownloadPolicy.computeNotificationProgressPercent(-0.2f, 1000L))
        assertEquals(42, AppUpdateDownloadPolicy.computeNotificationProgressPercent(0.429f, 1000L))
        assertEquals(100, AppUpdateDownloadPolicy.computeNotificationProgressPercent(1.5f, 1000L))

        // Notification throttling
        assertTrue(AppUpdateDownloadPolicy.shouldEmitNotificationUpdate(0L, 100L, null, 0))
        assertFalse(AppUpdateDownloadPolicy.shouldEmitNotificationUpdate(1000L, 1150L, 10, 11))
        assertFalse(AppUpdateDownloadPolicy.shouldEmitNotificationUpdate(1000L, 1150L, 10, 15))
        assertTrue(AppUpdateDownloadPolicy.shouldEmitNotificationUpdate(1000L, 1250L, 10, 12))
        assertTrue(AppUpdateDownloadPolicy.shouldEmitNotificationUpdate(1000L, 1500L, 10, 10))
        assertTrue(AppUpdateDownloadPolicy.shouldEmitNotificationUpdate(1000L, 1050L, 10, 10, force = true))

        // Foreground vs background completion action
        assertEquals(
            PostDownloadAction.LAUNCH_INSTALLER_FOREGROUND,
            AppUpdateDownloadPolicy.resolvePostDownloadAction(isAppInForeground = true),
        )
        assertEquals(
            PostDownloadAction.NOTIFY_READY_BACKGROUND,
            AppUpdateDownloadPolicy.resolvePostDownloadAction(isAppInForeground = false),
        )

        // State restoration after cancellation
        val release = AppReleaseInfo(
            tagName = "v1.4.3",
            releaseName = "Origami Files v1.4.3",
            body = "",
            htmlUrl = AppUpdateRepository.RELEASES_URL,
            publishedAt = "",
            isPrerelease = false,
            apkAsset = AppReleaseAsset("app-arm64-v8a.apk", "https://example.com/a.apk", 10_000_000L),
        )
        assertEquals(
            AppUpdateState.UpdateAvailable(release),
            AppUpdateDownloadPolicy.resolveStateAfterCancel(
                currentState = AppUpdateState.Downloading(release, 0.3f, 3_000_000L, 10_000_000L),
                fallbackRelease = null,
            ),
        )
        assertEquals(
            AppUpdateState.UpdateAvailable(release),
            AppUpdateDownloadPolicy.resolveStateAfterCancel(
                currentState = AppUpdateState.Idle,
                fallbackRelease = release,
            ),
        )
        assertEquals(
            AppUpdateState.Idle,
            AppUpdateDownloadPolicy.resolveStateAfterCancel(
                currentState = AppUpdateState.Idle,
                fallbackRelease = null,
            ),
        )
    }
}
