package com.origami.files.data.archive

import com.origami.files.data.TransferManager
import com.origami.files.data.TransferStatus
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InPlaceJournalTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun noJournalsAfterCompletionDoesNotRequireANativeLibrary() {
        val state = tmp.newFolder("archive-runs")
        val engine = InPlaceExtractor(state, tmp.root)
        assertTrue(engine.paused().isEmpty())
        assertTrue(File(state, "runs").mkdir())
        assertTrue(engine.paused().isEmpty())
    }

    @Test fun pausedJournalSurvivesClearingHistoryUntilTheRunIsResumed() = runTest {
        val manager = TransferManager(this, { _, _ -> }, {})
        val file = tmp.newFile("remaining.zip")
        val run = PausedExtraction("id-1", file, File(tmp.root, "out"), 27, 50, 100)
        manager.showPausedExtractions(listOf(run))
        manager.clearFinished()
        val task = manager.tasks.value.single()
        assertEquals(TransferStatus.PAUSED, task.status)
        assertEquals(file.path, task.archivePath)
        assertEquals(27L, task.bytesFreed)
        assertEquals(50, task.progressPercent)
        assertFalse(task.active)
        manager.showPausedExtractions(emptyList())
        assertTrue(manager.tasks.value.isEmpty())
    }
}
