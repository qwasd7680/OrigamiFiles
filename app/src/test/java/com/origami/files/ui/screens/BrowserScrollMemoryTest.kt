package com.origami.files.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserScrollMemoryTest {

    @Test
    fun returningFromSubfolderRestoresParentScrollAndClearsChild() {
        val mem = BrowserScrollMemory()
        val parent = "local:/storage/emulated/0/Download"
        val child = "local:/storage/emulated/0/Download/QQ"

        mem.save(parent, isGrid = false, index = 24, offset = 135)
        // Drill forward into subfolder
        mem.onNavigate(fromKey = parent, toKey = child, isNavigatingBack = false)
        assertEquals(BrowserScrollPosition(0, 0), mem.get(child, isGrid = false))
        assertEquals(BrowserScrollPosition(24, 135), mem.get(parent, isGrid = false))

        // Scroll inside child, then navigate back to parent
        mem.save(child, isGrid = false, index = 7, offset = 40)
        mem.onNavigate(fromKey = child, toKey = parent, isNavigatingBack = true)
        assertEquals(BrowserScrollPosition(24, 135), mem.get(parent, isGrid = false))
        assertEquals(BrowserScrollPosition(0, 0), mem.get(child, isGrid = false))
    }

    @Test
    fun breadcrumbJumpToAncestorRestoresAncestorWithoutBackFlag() {
        val mem = BrowserScrollMemory()
        val root = "local:/storage/emulated/0"
        val dl = "local:/storage/emulated/0/Download"
        val qq = "local:/storage/emulated/0/Download/QQ"

        mem.save(root, isGrid = false, index = 12, offset = 60)
        mem.onNavigate(root, dl)
        mem.save(dl, isGrid = false, index = 5, offset = 15)
        mem.onNavigate(dl, qq)
        mem.save(qq, isGrid = false, index = 3, offset = 9)

        // Tap root directly in breadcrumb bar (isNavigatingBack = false, ancestor detected automatically)
        assertTrue(BrowserScrollMemory.isAncestorLocation(qq, root))
        mem.onNavigate(qq, root, isNavigatingBack = false)
        assertEquals(BrowserScrollPosition(12, 60), mem.get(root, isGrid = false))
        assertEquals(BrowserScrollPosition(0, 0), mem.get(qq, isGrid = false))
    }

    @Test
    fun exitingZipRestoresHostDirectoryScroll() {
        val mem = BrowserScrollMemory()
        val folder = "local:/storage/emulated/0/Download"
        val zipRoot = "zip:/storage/emulated/0/Download/app.apk::"
        val zipRes = "zip:/storage/emulated/0/Download/app.apk::res"

        mem.save(folder, isGrid = true, index = 18, offset = 22)
        mem.onNavigate(folder, zipRoot)
        mem.save(zipRoot, isGrid = true, index = 4, offset = 10)
        mem.onNavigate(zipRoot, zipRes)

        assertTrue(BrowserScrollMemory.isAncestorLocation(zipRes, zipRoot))
        assertTrue(BrowserScrollMemory.isAncestorLocation(zipRoot, folder))
        assertFalse(BrowserScrollMemory.isAncestorLocation(folder, zipRoot))

        mem.onNavigate(zipRes, zipRoot, isNavigatingBack = true)
        assertEquals(BrowserScrollPosition(4, 10), mem.get(zipRoot, isGrid = true))

        mem.onNavigate(zipRoot, folder, isNavigatingBack = true)
        assertEquals(BrowserScrollPosition(18, 22), mem.get(folder, isGrid = true))
    }

    @Test
    fun remoteSubfolderNavigationPreservesParentAndSeparatesListFromGrid() {
        val mem = BrowserScrollMemory()
        val smbRoot = "remote:nas1::"
        val smbSub = "remote:nas1::Anime/2026"

        mem.save(smbRoot, isGrid = false, index = 31, offset = 88)
        mem.save(smbRoot, isGrid = true, index = 9, offset = 12)
        mem.onNavigate(smbRoot, smbSub)
        mem.onNavigate(smbSub, smbRoot, isNavigatingBack = true)

        assertEquals(BrowserScrollPosition(31, 88), mem.get(smbRoot, isGrid = false))
        assertEquals(BrowserScrollPosition(9, 12), mem.get(smbRoot, isGrid = true))
    }
}
