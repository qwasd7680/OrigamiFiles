package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaybackHistoryStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun roundTripPersistsSpecialCharactersAcrossInstances() {
        val file = tempFolder.newFile("playback_history.tsv")
        val now = 1_700_000_000_000L
        val title = "Track\t01\nLine\\Two\rEnd"
        val key = "local:/storage/emulated/0/Music/track.flac"

        val writer = PlaybackHistoryStore(file)
        writer.recordProgress(
            mediaKey = key,
            title = title,
            positionMs = 45_000L,
            durationMs = 240_000L,
            isVideo = false,
            retentionDays = PlaybackHistoryRetention.DAYS_30.days,
            nowMs = now,
        )
        assertEquals(1, writer.entryCount.value)

        val reader = PlaybackHistoryStore(file)
        assertEquals(45_000L, reader.loadResumePosition(key, 30, nowMs = now + 1_000L))
        val entries = reader.listEntries(30, nowMs = now + 1_000L)
        assertEquals(1, entries.size)
        assertEquals(title, entries.first().title)
        assertFalse(entries.first().isVideo)
    }

    @Test
    fun shortMediaAndNearStartAreSkippedAndNearEndClears() {
        val file = tempFolder.newFile("playback_rules.tsv")
        val store = PlaybackHistoryStore(file)
        val now = 1_700_000_000_000L
        val key = "local:/storage/emulated/0/Movies/demo.mkv"

        // Duration < 15s ignored
        store.recordProgress(key, "clip", 5_000L, 10_000L, true, 30, now)
        assertNull(store.loadResumePosition(key, 30, now))
        assertEquals(0, store.entryCount.value)

        // Valid progress saved
        store.recordProgress(key, "movie", 60_000L, 600_000L, true, 30, now)
        assertEquals(60_000L, store.loadResumePosition(key, 30, now))

        // Saving < 3s removes previous offset
        store.recordProgress(key, "movie", 2_000L, 600_000L, true, 30, now)
        assertNull(store.loadResumePosition(key, 30, now))
        assertEquals(0, store.entryCount.value)

        // Save again then reach >= 95% completion
        store.recordProgress(key, "movie", 120_000L, 600_000L, true, 30, now)
        store.recordProgress(key, "movie", 571_000L, 600_000L, true, 30, now)
        assertNull(store.loadResumePosition(key, 30, now))

        // Within last 5s also counts as completed
        store.recordProgress(key, "movie", 20_000L, 60_000L, true, 30, now)
        store.recordProgress(key, "movie", 55_500L, 60_000L, true, 30, now)
        assertNull(store.loadResumePosition(key, 30, now))

        assertTrue(PlaybackHistoryStore.isCompletedPosition(595_000L, 600_000L))
        assertFalse(PlaybackHistoryStore.shouldResume(2_999L, 60_000L))
        assertFalse(PlaybackHistoryStore.shouldResume(5_000L, 14_999L))
        assertTrue(PlaybackHistoryStore.shouldResume(5_000L, 15_000L))
    }

    @Test
    fun retentionPruningRespectsDaysAndForever() {
        val file = tempFolder.newFile("playback_retention.tsv")
        val store = PlaybackHistoryStore(file)
        val dayMs = 86_400_000L
        val base = 1_700_000_000_000L

        store.recordProgress("k_old", "old", 30_000L, 300_000L, true, 0, base)
        store.recordProgress("k_mid", "mid", 30_000L, 300_000L, true, 0, base + 25 * dayMs)
        store.recordProgress("k_new", "new", 30_000L, 300_000L, true, 0, base + 31 * dayMs)
        val checkAt = base + 32 * dayMs

        // Forever keeps everything
        assertEquals(0, store.pruneExpired(PlaybackHistoryRetention.FOREVER.days, checkAt))
        assertEquals(3, store.entryCount.value)

        // 30 days drops k_old (32 days old)
        assertEquals(1, store.pruneExpired(PlaybackHistoryRetention.DAYS_30.days, checkAt))
        assertNull(store.loadResumePosition("k_old", 30, checkAt))
        assertEquals(30_000L, store.loadResumePosition("k_mid", 30, checkAt))
        assertEquals(2, store.entryCount.value)

        // 7 days keeps k_mid (7 days old exact) and k_new (1 day old)
        assertEquals(0, store.pruneExpired(PlaybackHistoryRetention.DAYS_7.days, checkAt))
        assertEquals(1, store.pruneExpired(PlaybackHistoryRetention.DAYS_7.days, checkAt + 1))
        assertEquals(1, store.entryCount.value)
        assertEquals(30_000L, store.loadResumePosition("k_new", 7, checkAt + 1))
    }

    @Test
    fun markCompletedAndClearAllUpdateState() {
        val file = tempFolder.newFile("playback_clear.tsv")
        val store = PlaybackHistoryStore(file)
        val now = 1_700_000_000_000L

        store.recordProgress("a", "A", 10_000L, 120_000L, false, 30, now)
        store.recordProgress("b", "B", 20_000L, 120_000L, true, 30, now)
        assertEquals(2, store.entryCount.value)

        store.markCompleted("a")
        assertNull(store.loadResumePosition("a", 30, now))
        assertEquals(1, store.entryCount.value)

        store.clearAll()
        assertEquals(0, store.entryCount.value)
        assertFalse(file.exists())
        assertNull(store.loadResumePosition("b", 30, now))
    }

    @Test
    fun overflowEvictsOldestEntriesAtMaxLimit() {
        val file = tempFolder.newFile("playback_overflow.tsv")
        val store = PlaybackHistoryStore(file)
        val base = 1_700_000_000_000L
        val total = PlaybackHistoryStore.MAX_ENTRIES + 25

        for (i in 0 until total) {
            store.recordProgress(
                mediaKey = "k_$i",
                title = "Item $i",
                positionMs = 10_000L,
                durationMs = 120_000L,
                isVideo = true,
                retentionDays = 0,
                nowMs = base + i,
            )
        }

        assertEquals(PlaybackHistoryStore.MAX_ENTRIES, store.entryCount.value)
        assertNull(store.loadResumePosition("k_0", 0, base + total))
        assertNull(store.loadResumePosition("k_24", 0, base + total))
        assertEquals(10_000L, store.loadResumePosition("k_25", 0, base + total))
        assertEquals(10_000L, store.loadResumePosition("k_${total - 1}", 0, base + total))
    }

    @Test
    fun mediaKeyForDistinguishesLocalAndRemotePathsAndNormalizesSlashes() {
        val localSdcard = FileItem(
            path = "/sdcard/Movies/test.mkv/",
            name = "test.mkv",
            isDirectory = false,
            sizeBytes = 100L,
            lastModifiedMs = 0L,
        )
        val localCanonical = FileItem(
            path = "/storage/emulated/0/Movies/test.mkv",
            name = "test.mkv",
            isDirectory = false,
            sizeBytes = 100L,
            lastModifiedMs = 0L,
        )
        assertEquals(
            PlaybackHistoryStore.mediaKeyFor(localSdcard),
            PlaybackHistoryStore.mediaKeyFor(localCanonical),
        )

        val smbItem = FileItem(
            path = "smb://conn1/Movies/test.mkv",
            name = "test.mkv",
            isDirectory = false,
            sizeBytes = 100L,
            lastModifiedMs = 0L,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            smbConnectionId = "conn1",
            smbRelativePath = "/Movies/test.mkv",
        )
        val sftpItem = smbItem.copy(
            path = "sftp://conn1/Movies/test.mkv",
            remoteProtocol = RemoteProtocol.SFTP,
        )
        val keySmb = PlaybackHistoryStore.mediaKeyFor(smbItem)
        val keySftp = PlaybackHistoryStore.mediaKeyFor(sftpItem)
        assertTrue(keySmb.startsWith("remote:smb:conn1:"))
        assertTrue(keySftp.startsWith("remote:sftp:conn1:"))
        assertTrue(keySmb != keySftp)
        assertTrue(keySmb != PlaybackHistoryStore.mediaKeyFor(localCanonical))
    }
}
