package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserNavigationPolicyTest {

    private val primaryRoot = "/storage/emulated/0"

    @Test
    fun internalStorageRootFromHomeReturnsToHome() {
        val loc = BrowserLocation(
            currentPath = primaryRoot,
            openedFromHome = true,
            entryRootPath = primaryRoot,
        )
        assertEquals(
            BrowserBackAction.ReturnToHome,
            BrowserNavigationPolicy.resolveBackAction(loc, primaryRoot, rootModeEnabled = false),
        )
        assertTrue(BrowserNavigationPolicy.isAtReturnToHomeRoot(loc, primaryRoot))
    }

    @Test
    fun subfolderUnderHomeEntryNavigatesUpThenStopsAtEntry() {
        val sub = BrowserLocation(
            currentPath = "$primaryRoot/Download/Sub",
            openedFromHome = true,
            entryRootPath = "$primaryRoot/Download",
        )
        assertEquals(
            BrowserBackAction.NavigateLocalParent("$primaryRoot/Download"),
            BrowserNavigationPolicy.resolveBackAction(sub, primaryRoot, rootModeEnabled = false),
        )
        assertFalse(BrowserNavigationPolicy.isAtReturnToHomeRoot(sub, primaryRoot))

        val atEntry = sub.copy(currentPath = "$primaryRoot/Download")
        assertEquals(
            BrowserBackAction.ReturnToHome,
            BrowserNavigationPolicy.resolveBackAction(atEntry, primaryRoot, rootModeEnabled = false),
        )
        assertTrue(BrowserNavigationPolicy.isAtReturnToHomeRoot(atEntry, primaryRoot))
    }

    @Test
    fun smbSubfolderNavigatesUpAndRootReturnsToHome() {
        val inSub = BrowserLocation(
            currentPath = "",
            inSmbMode = true,
            smbPath = "photos/2026",
            openedFromHome = true,
            entryRootPath = "",
        )
        assertEquals(
            BrowserBackAction.NavigateSmbParent("photos"),
            BrowserNavigationPolicy.resolveBackAction(inSub, primaryRoot, rootModeEnabled = false),
        )
        assertFalse(BrowserNavigationPolicy.isAtReturnToHomeRoot(inSub, primaryRoot))

        val atRoot = inSub.copy(smbPath = "")
        assertEquals(
            BrowserBackAction.ReturnToHome,
            BrowserNavigationPolicy.resolveBackAction(atRoot, primaryRoot, rootModeEnabled = false),
        )
        assertTrue(BrowserNavigationPolicy.isAtReturnToHomeRoot(atRoot, primaryRoot))
    }

    @Test
    fun smbRootWithoutHomeFlagAlsoReturnsToHome() {
        val atRoot = BrowserLocation(
            currentPath = "",
            inSmbMode = true,
            smbPath = "",
            openedFromHome = false,
            entryRootPath = null,
        )
        assertEquals(
            BrowserBackAction.ReturnToHome,
            BrowserNavigationPolicy.resolveBackAction(atRoot, primaryRoot, rootModeEnabled = false),
        )
        assertFalse(BrowserNavigationPolicy.isAtReturnToHomeRoot(atRoot, primaryRoot))
    }

    @Test
    fun rootBrowsingThroughPrimaryStorageClimbsToRootThenHome() {
        val insidePrimary = BrowserLocation(
            currentPath = "/storage/emulated/0",
            openedFromHome = true,
            entryRootPath = "/",
        )
        assertEquals(
            BrowserBackAction.NavigateLocalParent("/storage/emulated"),
            BrowserNavigationPolicy.resolveBackAction(insidePrimary, primaryRoot, rootModeEnabled = true),
        )
        assertFalse(BrowserNavigationPolicy.isAtReturnToHomeRoot(insidePrimary, primaryRoot, rootModeEnabled = true))

        val atRoot = insidePrimary.copy(currentPath = "/")
        assertEquals(
            BrowserBackAction.ReturnToHome,
            BrowserNavigationPolicy.resolveBackAction(atRoot, primaryRoot, rootModeEnabled = true),
        )
        assertTrue(BrowserNavigationPolicy.isAtReturnToHomeRoot(atRoot, primaryRoot, rootModeEnabled = true))
    }

    @Test
    fun sdcardAliasNormalizesToPrimaryStorage() {
        val loc = BrowserLocation(
            currentPath = "/sdcard/Android/data",
            openedFromHome = true,
            entryRootPath = "/sdcard/Android/data",
        )
        assertEquals(
            BrowserBackAction.ReturnToHome,
            BrowserNavigationPolicy.resolveBackAction(loc, primaryRoot, rootModeEnabled = true),
        )
        assertTrue(BrowserNavigationPolicy.isAtReturnToHomeRoot(loc, primaryRoot, rootModeEnabled = true))
    }

    @Test
    fun externalSdCardWithoutRootNeverClimbsIntoStorage() {
        val extRoot = "/storage/1234-5678"
        val inSub = BrowserLocation(
            currentPath = "$extRoot/DCIM",
            openedFromHome = false,
            entryRootPath = extRoot,
        )
        assertEquals(
            BrowserBackAction.NavigateLocalParent(extRoot),
            BrowserNavigationPolicy.resolveBackAction(inSub, primaryRoot, rootModeEnabled = false),
        )

        val atExtRoot = inSub.copy(currentPath = extRoot)
        assertEquals(
            BrowserBackAction.ReturnToHome,
            BrowserNavigationPolicy.resolveBackAction(atExtRoot, primaryRoot, rootModeEnabled = false),
        )
    }

    @Test
    fun externalSdCardFromHomeNeverClimbsAboveEntryWithoutRoot() {
        val extRoot = "/storage/1234-5678"
        val atExtRoot = BrowserLocation(
            currentPath = extRoot,
            openedFromHome = true,
            entryRootPath = extRoot,
        )
        assertEquals(
            BrowserBackAction.ReturnToHome,
            BrowserNavigationPolicy.resolveBackAction(atExtRoot, primaryRoot, rootModeEnabled = false),
        )
    }

    @Test
    fun zipFromHomeExitsInnerFoldersThenReturnsToOrigin() {
        val deep = BrowserLocation(
            currentPath = primaryRoot,
            activeZipPath = "$primaryRoot/demo.zip",
            zipInnerPrefix = "a/b/",
            hasZipReturnOrigin = true,
        )
        assertEquals(
            BrowserBackAction.NavigateZipParent("a/"),
            BrowserNavigationPolicy.resolveBackAction(deep, primaryRoot, rootModeEnabled = false),
        )
        assertFalse(BrowserNavigationPolicy.isAtReturnToHomeRoot(deep, primaryRoot))

        val firstLevel = deep.copy(zipInnerPrefix = "a/")
        assertEquals(
            BrowserBackAction.NavigateZipParent(""),
            BrowserNavigationPolicy.resolveBackAction(firstLevel, primaryRoot, rootModeEnabled = false),
        )

        val zipRoot = deep.copy(zipInnerPrefix = "")
        assertEquals(
            BrowserBackAction.ExitZipToOrigin,
            BrowserNavigationPolicy.resolveBackAction(zipRoot, primaryRoot, rootModeEnabled = false),
        )
        assertTrue(BrowserNavigationPolicy.isAtReturnToHomeRoot(zipRoot, primaryRoot))
    }

    @Test
    fun zipFromBrowserExitsToBrowser() {
        val zipRoot = BrowserLocation(
            currentPath = "$primaryRoot/Download",
            activeZipPath = "$primaryRoot/Download/demo.zip",
            zipInnerPrefix = "",
            hasZipReturnOrigin = false,
        )
        assertEquals(
            BrowserBackAction.ExitZipToBrowser,
            BrowserNavigationPolicy.resolveBackAction(zipRoot, primaryRoot, rootModeEnabled = false),
        )
        assertFalse(BrowserNavigationPolicy.isAtReturnToHomeRoot(zipRoot, primaryRoot))
    }

    @Test
    fun selectionAndSearchTakePriorityOverNavigation() {
        val selecting = BrowserLocation(
            currentPath = primaryRoot,
            inSelectionMode = true,
            searchActive = true,
            openedFromHome = true,
            entryRootPath = primaryRoot,
        )
        assertEquals(
            BrowserBackAction.ClearSelection,
            BrowserNavigationPolicy.resolveBackAction(selecting, primaryRoot, rootModeEnabled = false),
        )
        assertFalse(BrowserNavigationPolicy.isAtReturnToHomeRoot(selecting, primaryRoot))

        val searching = selecting.copy(inSelectionMode = false)
        assertEquals(
            BrowserBackAction.CloseSearch,
            BrowserNavigationPolicy.resolveBackAction(searching, primaryRoot, rootModeEnabled = false),
        )
        assertFalse(BrowserNavigationPolicy.isAtReturnToHomeRoot(searching, primaryRoot))
    }
}
