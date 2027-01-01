package com.origami.files.ui.screens

import com.origami.files.data.SavedDownload
import com.origami.files.data.TransferStatus
import com.origami.files.data.TransferTask
import com.origami.files.data.TransferType
import com.origami.files.ui.theme.FileCategory
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadNoticeTest {
    private val folder = File("Download/Origami Files")
    private fun task(name: String, group: String? = null) = TransferTask(
        name, name, TransferType.DOWNLOAD, FileCategory.CODE,
        status = TransferStatus.COMPLETED, downloadBatchId = group,
        savedDownload = SavedDownload(File(folder, name).path, isDirectory = false),
    )

    @Test fun multiSelectionWaitsForItsLastTaskAndOpensOnlyTheSharedDirectory() {
        val one = task("one.txt", "batch")
        val two = task("two.txt", "batch")
        val running = two.copy(status = TransferStatus.RUNNING, savedDownload = null)
        assertNull(listOf(one, running).downloadNotice())
        val complete = listOf(two, one, task("unrelated.txt")).downloadNotice()
        assertEquals(setOf(one.id, two.id), complete!!.taskIds)
        assertEquals(SavedDownload(folder.path, true, 2), complete.saved)
        val cancelled = running.copy(status = TransferStatus.CANCELLED)
        assertEquals(one.savedDownload, listOf(one, cancelled).downloadNotice()!!.saved)
    }

    @Test fun aDismissedResultAndAnUnrelatedBatchAreNeverMerged() {
        val old = task("old.pdf")
        val hidden = old.copy(savedDownload = old.savedDownload!!.copy(pending = false))
        val other = task("single.txt", "other")
        assertEquals(DownloadNotice(setOf(other.id), other.savedDownload!!), listOf(hidden, other).downloadNotice())
        assertNull(listOf(hidden).downloadNotice())
        assertNull(emptyList<TransferTask>().downloadNotice())
    }
}
