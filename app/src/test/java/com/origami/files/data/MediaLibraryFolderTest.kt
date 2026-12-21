package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaLibraryFolderTest {

    @Test
    fun encodesAndDecodesLocalAndRemoteMediaFolders() {
        val original = listOf(
            MediaLibraryFolder(
                path = "/storage/emulated/0/Music",
                label = "本地音乐",
                kind = MediaFolderKind.MUSIC,
            ),
            MediaLibraryFolder(
                path = "smb://nas-1/Anime/Season\t1",
                label = "番剧\n库",
                kind = MediaFolderKind.VIDEO,
                connectionId = "nas-1",
                remotePath = "Anime/Season\t1",
                protocol = RemoteProtocol.SMB,
            ),
            MediaLibraryFolder(
                path = "webdav://dav-2/Media",
                label = "WebDAV 媒体",
                kind = MediaFolderKind.BOTH,
                connectionId = "dav-2",
                remotePath = "Media",
                protocol = RemoteProtocol.WEBDAV,
            ),
        )

        val encoded = MediaLibraryFolderStore.encode(original)
        val decoded = MediaLibraryFolderStore.decode(encoded)
        assertEquals(3, decoded.size)
        assertEquals(MediaFolderKind.MUSIC, decoded[0].kind)
        assertFalse(decoded[0].isRemote)
        assertEquals("番剧\n库", decoded[1].label)
        assertEquals(MediaFolderKind.VIDEO, decoded[1].kind)
        assertEquals(RemoteProtocol.SMB, decoded[1].protocol)
        assertTrue(decoded[1].isRemote)
        assertEquals(RemoteProtocol.WEBDAV, decoded[2].protocol)
    }

    @Test
    fun updatesKindAndDeduplicatesByNormalizedKey() {
        var list = MediaLibraryFolderStore.addOrUpdate(
            emptyList(),
            MediaLibraryFolder("/storage/emulated/0/Movies/", "电影", MediaFolderKind.VIDEO),
        )
        list = MediaLibraryFolderStore.addOrUpdate(
            list,
            MediaLibraryFolder("/storage/emulated/0/Movies", "我的电影", MediaFolderKind.BOTH),
        )
        assertEquals(1, list.size)
        assertEquals("我的电影", list.first().label)
        assertEquals(MediaFolderKind.BOTH, list.first().kind)

        list = MediaLibraryFolderStore.updateKind(list, "/storage/emulated/0/Movies/", MediaFolderKind.VIDEO)
        assertEquals(MediaFolderKind.VIDEO, list.first().kind)

        list = MediaLibraryFolderStore.remove(list, "/storage/emulated/0/Movies")
        assertTrue(list.isEmpty())
    }

    @Test
    fun filtersShortAndSystemJunkLocalAudioOnly() {
        val realSong = FileItem(
            path = "/storage/emulated/0/Music/Song.flac",
            name = "Song.flac",
            isDirectory = false,
            sizeBytes = 30_000_000L,
            lastModifiedMs = 1L,
            category = FileCategory.AUDIO,
            durationMs = 210_000L,
        )
        assertFalse(PlayerMediaRules.isLikelyJunkLocalAudio(realSong))

        val shortClip = realSong.copy(durationMs = 4_000L)
        assertTrue(PlayerMediaRules.isLikelyJunkLocalAudio(shortClip))

        val wechatVoice = realSong.copy(path = "/storage/emulated/0/Tencent/MicroMsg/abc/voice2/msg.amr")
        assertTrue(PlayerMediaRules.isLikelyJunkLocalAudio(wechatVoice))

        val notificationTone = realSong.copy(path = "/storage/emulated/0/Notifications/ding.ogg", durationMs = 20_000L)
        assertTrue(PlayerMediaRules.isLikelyJunkLocalAudio(notificationTone))

        val remoteAudio = realSong.copy(isRemoteSmb = true, durationMs = 5_000L)
        assertFalse(PlayerMediaRules.isLikelyJunkLocalAudio(remoteAudio))
    }

    @Test
    fun resolvesPlaybackHistoryEntryToLocalAndRemoteFileItems() {
        val cfg = SmbConnectionConfig(
            id = "nas-1",
            name = "NAS",
            host = "192.168.1.10",
            shareName = "Media",
            protocol = RemoteProtocol.SMB,
        )
        val localEntry = PlaybackHistoryEntry(
            mediaKey = "local:/storage/emulated/0/Movies/ep01.mkv",
            title = "ep01.mkv",
            positionMs = 45_000L,
            durationMs = 1_440_000L,
            updatedAtMs = 100L,
            isVideo = true,
        )
        val localItem = PlayerMediaRules.toFileItemOrNull(localEntry, mapOf(cfg.id to cfg))
        assertNotNull(localItem)
        assertFalse(localItem!!.isRemoteSmb)
        assertEquals("/storage/emulated/0/Movies/ep01.mkv", localItem.path)

        val remoteEntry = PlaybackHistoryEntry(
            mediaKey = "remote:smb:nas-1:Anime/01.mkv",
            title = "01.mkv",
            positionMs = 120_000L,
            durationMs = 1_500_000L,
            updatedAtMs = 200L,
            isVideo = true,
        )
        val remoteItem = PlayerMediaRules.toFileItemOrNull(remoteEntry, mapOf(cfg.id to cfg))
        assertNotNull(remoteItem)
        assertTrue(remoteItem!!.isRemoteSmb)
        assertEquals("nas-1", remoteItem.smbConnectionId)
        assertEquals("Anime/01.mkv", remoteItem.smbRelativePath)
        assertEquals(RemoteProtocol.SMB, remoteItem.remoteProtocol)

        val missingConn = PlayerMediaRules.toFileItemOrNull(remoteEntry, emptyMap())
        assertNull(missingConn)
    }
}
