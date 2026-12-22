package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageScanPrunerTest {

    private fun file(path: String, sizeBytes: Long) = FileItem(
        path = path,
        name = path.substringAfterLast('/'),
        isDirectory = false,
        sizeBytes = sizeBytes,
        lastModifiedMs = 1_000L,
    )

    @Test
    fun `prune removes deleted temp apk and large files and recalculates totals`() {
        val big1 = file("/storage/emulated/0/Download/movie.mp4", 120L * 1024 * 1024)
        val bigApk = file("/storage/emulated/0/Download/game.apk", 80L * 1024 * 1024)
        val tmp1 = file("/storage/emulated/0/cache/a.tmp", 5L * 1024 * 1024)
        val tmp2 = file("/storage/emulated/0/cache/b.log", 2L * 1024 * 1024)
        val scan = StorageScanResult(
            largeFilesCount = 2,
            largeFilesBytes = big1.sizeBytes + bigApk.sizeBytes,
            tempFilesCount = 2,
            tempFilesBytes = tmp1.sizeBytes + tmp2.sizeBytes,
            apkCount = 1,
            apkBytes = bigApk.sizeBytes,
            largeFiles = listOf(big1, bigApk),
            cleanableFiles = listOf(bigApk, tmp1, tmp2),
        )

        val pruned = StorageScanPruner.prune(scan, listOf(bigApk.path, tmp1.path))

        assertEquals(1, pruned.largeFilesCount)
        assertEquals(big1.sizeBytes, pruned.largeFilesBytes)
        assertEquals(listOf(big1), pruned.largeFiles)

        assertEquals(1, pruned.tempFilesCount)
        assertEquals(tmp2.sizeBytes, pruned.tempFilesBytes)
        assertEquals(0, pruned.apkCount)
        assertEquals(0L, pruned.apkBytes)
        assertEquals(tmp2.sizeBytes, pruned.reclaimableBytes)
        assertEquals(listOf(tmp2), pruned.cleanableFiles)
    }

    @Test
    fun `prune matches sdcard alias against storage emulated 0 path`() {
        val apk = file("/storage/emulated/0/Download/test.apk", 30L * 1024 * 1024)
        val scan = StorageScanResult(
            apkCount = 1,
            apkBytes = apk.sizeBytes,
            cleanableFiles = listOf(apk),
        )

        val pruned = StorageScanPruner.prune(scan, listOf("/sdcard/Download/test.apk"))

        assertEquals(0, pruned.apkCount)
        assertEquals(0L, pruned.apkBytes)
        assertTrue(pruned.cleanableFiles.isEmpty())
    }

    @Test
    fun `prune removes children when parent directory is deleted`() {
        val child1 = file("/storage/emulated/0/Download/junk/a.tmp", 1024L)
        val child2 = file("/storage/emulated/0/Download/junk/sub/b.log", 2048L)
        val keep = file("/storage/emulated/0/Download/junk2/c.tmp", 4096L)
        val scan = StorageScanResult(
            tempFilesCount = 3,
            tempFilesBytes = 7168L,
            cleanableFiles = listOf(child1, child2, keep),
        )

        val pruned = StorageScanPruner.prune(scan, listOf("/storage/emulated/0/Download/junk/"))

        assertEquals(1, pruned.tempFilesCount)
        assertEquals(4096L, pruned.tempFilesBytes)
        assertEquals(listOf(keep), pruned.cleanableFiles)
    }

    @Test
    fun `pruneItems filters list with normalized paths`() {
        val a = file("/storage/emulated/0/a.tmp", 10L)
        val b = file("/storage/emulated/0/b.tmp", 20L)

        val remaining = StorageScanPruner.pruneItems(listOf(a, b), listOf("/sdcard/a.tmp"))

        assertEquals(listOf(b), remaining)
    }

    @Test
    fun `renameInScan updates file path and name while keeping totals`() {
        val apk = file("/storage/emulated/0/Download/old.apk", 5000L)
        val scan = StorageScanResult(
            apkCount = 1,
            apkBytes = 5000L,
            cleanableFiles = listOf(apk),
        )

        val renamed = StorageScanPruner.renameInScan(scan, apk.path, "new.apk")

        assertEquals(1, renamed.apkCount)
        assertEquals(5000L, renamed.apkBytes)
        assertEquals("new.apk", renamed.cleanableFiles.single().name)
        assertTrue(renamed.cleanableFiles.single().path.endsWith("/Download/new.apk"))
    }

    @Test
    fun `prune and rename treat apk1 files as apk packages`() {
        val apk1 = file("/storage/emulated/0/Download/wechat.apk.1", 12L * 1024 * 1024)
        val tmp = file("/storage/emulated/0/Download/junk.tmp", 1024L)
        val scan = StorageScanResult(
            tempFilesCount = 1,
            tempFilesBytes = tmp.sizeBytes,
            apkCount = 1,
            apkBytes = apk1.sizeBytes,
            cleanableFiles = listOf(apk1, tmp),
        )

        val renamed = StorageScanPruner.renameInScan(scan, apk1.path, "renamed.APK.1")
        assertEquals(1, renamed.apkCount)
        assertEquals(apk1.sizeBytes, renamed.apkBytes)
        assertEquals(1, renamed.tempFilesCount)
        assertEquals(tmp.sizeBytes, renamed.tempFilesBytes)

        val pruned = StorageScanPruner.prune(renamed, listOf(tmp.path))
        assertEquals(1, pruned.apkCount)
        assertEquals(apk1.sizeBytes, pruned.apkBytes)
        assertEquals(0, pruned.tempFilesCount)
        assertEquals(0L, pruned.tempFilesBytes)
    }

    @Test fun renameReclassifiesBothListsAndDropsOrdinaryDocumentsFromCleanup() {
        val apk = file("/sdcard/a.apk.1", 80L * 1024 * 1024)
        val scan = StorageScanResult(largeFiles = listOf(apk), cleanableFiles = listOf(apk))
        val changed = StorageScanPruner.renameInScan(scan, apk.path, "report.pdf")
        assertTrue(changed.cleanableFiles.isEmpty())
        assertEquals(0L, changed.reclaimableBytes)
        val pdf = changed.largeFiles.single()
        assertEquals("application/pdf", pdf.mimeType)
        assertEquals(com.origami.files.ui.theme.FileCategory.PDF, pdf.category)
        val restored = StorageScanPruner.renameInScan(changed, pdf.path, "report.APK.1")
        assertEquals(restored.largeFiles, restored.cleanableFiles)
        assertEquals(1, restored.apkCount)
    }

    @Test fun renameCanAddAnUnlistedFileAndRemapOnlyActualDescendants() {
        val doc = file("/sdcard/docs/a.pdf", 700)
        val keep = file("/sdcard/docs2/b.tmp", 500)
        val initial = StorageScanResult(cleanableFiles = listOf(keep))
        val added = StorageScanPruner.renameInScan(initial, doc.path, "a.tmp", doc)
        val moved = StorageScanPruner.renameInScan(added, "/sdcard/docs", "new")
        assertEquals(listOf("/storage/emulated/0/new/a.tmp", keep.path), moved.cleanableFiles.map { it.path })
        assertEquals(1200L, moved.tempFilesBytes)
    }

    @Test fun batchRemovalLooksUpAncestorsWithoutIteratingDeletedPaths() {
        val paths = (1..4000).map { "/storage/emulated/0/d$it" }.toSet()
        val indexed = object : Set<String> by paths {
            override fun iterator(): Iterator<String> = error("unexpected full scan")
        }
        assertTrue(StorageScanPruner.matchesDeleted("/sdcard/d123/child/file.tmp", indexed))
        assertTrue(StorageScanPruner.matchesDeleted("/sdcard/d1", indexed))
        assertTrue(!StorageScanPruner.matchesDeleted("/sdcard/d1234-copy/file.tmp", indexed))
        assertTrue(!StorageScanPruner.matchesDeleted("/sdcard/file.tmp", setOf("/")))
    }
}
