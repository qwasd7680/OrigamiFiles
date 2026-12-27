package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaLibraryFolderTest {

    @Test fun remotePathsKeepSignificantSpacesAfterReload() {
        val names = listOf("Music", " Music", "Music ")
        val folders = names.map { MediaLibraryFolder("sftp://id/$it", it, connectionId = "id", remotePath = it) }
        val pins = folders.map { PinnedFolder(it.path, it.label, it.connectionId, it.remotePath) }
        assertEquals(folders, MediaLibraryFolderStore.decode(MediaLibraryFolderStore.encode(folders)))
        assertEquals(pins, PinnedFolderStore.decode(PinnedFolderStore.encode(pins)))

        val index = folders.associate { folder ->
            folder.path to listOf(FileItem(folder.path + "/ 1.mp3", " 1.mp3", false, 4, 0,
                isRemoteSmb = true, smbConnectionId = "id", smbRelativePath = folder.remotePath + "/ 1.mp3"))
        }
        assertEquals(index, MediaLibraryIndexCodec.decode(MediaLibraryIndexCodec.encode(index)))
    }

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

    @Test
    fun indexCodecRoundTripsRemoteAndLocalScannedMediaWithSidecars() {
        val remoteSong = FileItem(
            path = "smb://nas-1/Music/AlbumA/01.flac",
            name = "01.flac",
            isDirectory = false,
            sizeBytes = 25_000_000L,
            lastModifiedMs = 1700000L,
            category = FileCategory.AUDIO,
            durationMs = 240_000L,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            remoteSource = "nas-src",
            smbConnectionId = "nas-1",
            smbRelativePath = "Music/AlbumA/01.flac",
            mediaTitle = "Alicia",
            mediaArtist = "Lorien Testard",
            mediaAlbum = "Clair Obscur: Expedition 33",
            trackNumber = 3,
            discNumber = 2,
            year = 2025,
            copyright = "℗ 2025 Example Records",
        )
        val remoteCover = FileItem(
            path = "smb://nas-1/Music/AlbumA/cover.jpg",
            name = "cover.jpg",
            isDirectory = false,
            sizeBytes = 400_000L,
            lastModifiedMs = 1700000L,
            category = FileCategory.IMAGE,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            remoteSource = "nas-src",
            smbConnectionId = "nas-1",
            smbRelativePath = "Music/AlbumA/cover.jpg",
        )
        val localVid = FileItem(
            path = "/storage/emulated/0/Movies/Show/ep01.mkv",
            name = "ep01.mkv",
            isDirectory = false,
            sizeBytes = 900_000_000L,
            lastModifiedMs = 1800000L,
            category = FileCategory.VIDEO,
        )

        val encoded = MediaLibraryIndexCodec.encode(
            mapOf(
                "smb://nas-1/Music" to listOf(remoteSong, remoteCover),
                "/storage/emulated/0/Movies" to listOf(localVid),
            ),
        )
        val decoded = MediaLibraryIndexCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals(2, decoded["smb://nas-1/Music"]?.size)
        assertEquals("Music/AlbumA/01.flac", decoded["smb://nas-1/Music"]?.first()?.smbRelativePath)
        assertEquals(RemoteProtocol.SMB, decoded["smb://nas-1/Music"]?.first()?.remoteProtocol)
        assertEquals(240_000L, decoded["smb://nas-1/Music"]?.first()?.durationMs)
        assertEquals("Alicia", decoded["smb://nas-1/Music"]?.first()?.mediaTitle)
        assertEquals("Alicia", decoded["smb://nas-1/Music"]?.first()?.displayMediaTitle)
        assertEquals("Lorien Testard", decoded["smb://nas-1/Music"]?.first()?.mediaArtist)
        assertEquals("Clair Obscur: Expedition 33", decoded["smb://nas-1/Music"]?.first()?.mediaAlbum)
        assertEquals(3, decoded["smb://nas-1/Music"]?.first()?.trackNumber)
        assertEquals(2, decoded["smb://nas-1/Music"]?.first()?.discNumber)
        assertEquals(2025, decoded["smb://nas-1/Music"]?.first()?.year)
        assertEquals("℗ 2025 Example Records", decoded["smb://nas-1/Music"]?.first()?.copyright)
        assertEquals(1, decoded["/storage/emulated/0/Movies"]?.size)
        assertEquals("ep01.mkv", decoded["/storage/emulated/0/Movies"]?.first()?.name)
        assertEquals("ep01", decoded["/storage/emulated/0/Movies"]?.first()?.displayMediaTitle)

        // Backwards compatibility with v3 17-column cached indexes
        val v3Raw = "v3\n/storage/emulated/0/Music\t/storage/emulated/0/Music/03.flac\t03.flac\t1000\t10\tAUDIO\t-1\t0\t\t\t\t\tSong\tArtist\tAlbum\t3\t1\n"
        val decodedV3 = MediaLibraryIndexCodec.decode(v3Raw)
        assertEquals(3, decodedV3["/storage/emulated/0/Music"]?.first()?.trackNumber)
        assertNull(decodedV3["/storage/emulated/0/Music"]?.first()?.year)

        // Backwards compatibility with v2 15-column cached indexes
        val v2Raw = "v2\n/storage/emulated/0/Music\t/storage/emulated/0/Music/02.flac\t02.flac\t1000\t10\tAUDIO\t-1\t0\t\t\t\t\tSong\tArtist\tAlbum\n"
        val decodedV2 = MediaLibraryIndexCodec.decode(v2Raw)
        assertEquals("Song", decodedV2["/storage/emulated/0/Music"]?.first()?.mediaTitle)
        assertNull(decodedV2["/storage/emulated/0/Music"]?.first()?.trackNumber)

        // Backwards compatibility with v1 12-column cached indexes
        val v1Raw = "v1\n/storage/emulated/0/Music\t/storage/emulated/0/Music/01.flac\t01.flac\t1000\t10\tAUDIO\t-1\t0\t\t\t\t\n"
        val decodedV1 = MediaLibraryIndexCodec.decode(v1Raw)
        assertEquals(1, decodedV1["/storage/emulated/0/Music"]?.size)
        assertNull(decodedV1["/storage/emulated/0/Music"]?.first()?.mediaTitle)

        assertTrue(MediaLibraryIndexCodec.isIndexableFile(remoteSong))
        assertTrue(MediaLibraryIndexCodec.isIndexableFile(remoteCover))
        assertTrue(MediaLibraryIndexCodec.shouldSkipDirectoryName(".thumbnails"))
        assertTrue(MediaLibraryIndexCodec.shouldSkipDirectoryName("@eaDir"))
        assertFalse(MediaLibraryIndexCodec.shouldSkipDirectoryName("AlbumA"))
    }

    @Test
    fun multiFolderAudioQueueIsolatesCoversAndLyricsPerDirectory() {
        val songA = FileItem(
            path = "smb://nas-1/Music/AlbumA/track.flac",
            name = "track.flac",
            isDirectory = false,
            sizeBytes = 10_000_000L,
            lastModifiedMs = 1L,
            category = FileCategory.AUDIO,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            smbConnectionId = "nas-1",
            smbRelativePath = "Music/AlbumA/track.flac",
        )
        val songB = FileItem(
            path = "smb://nas-1/Music/AlbumB/other.flac",
            name = "other.flac",
            isDirectory = false,
            sizeBytes = 10_000_000L,
            lastModifiedMs = 1L,
            category = FileCategory.AUDIO,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            smbConnectionId = "nas-1",
            smbRelativePath = "Music/AlbumB/other.flac",
        )
        val coverA = FileItem(
            path = "smb://nas-1/Music/AlbumA/cover.jpg",
            name = "cover.jpg",
            isDirectory = false,
            sizeBytes = 100_000L,
            lastModifiedMs = 1L,
            category = FileCategory.IMAGE,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            smbConnectionId = "nas-1",
            smbRelativePath = "Music/AlbumA/cover.jpg",
        )
        val lyricB = FileItem(
            path = "smb://nas-1/Music/AlbumB/other.lrc",
            name = "other.lrc",
            isDirectory = false,
            sizeBytes = 2_000L,
            lastModifiedMs = 1L,
            category = FileCategory.DOCUMENT,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            smbConnectionId = "nas-1",
            smbRelativePath = "Music/AlbumB/other.lrc",
        )

        val lib = AudioLibrary.fromQueue(songA, listOf(songA, songB), listOf(coverA, lyricB))
        assertEquals(2, lib.tracks.size)
        assertEquals(coverA.path, lib.coverFor(songA)?.path)
        assertNull(lib.coverFor(songB))
        assertEquals(lyricB.path, lib.lyricsFor(songB)?.path)
        assertNull(lib.lyricsFor(songA))
    }

    @Test
    fun albumPaletteExtractsDualToneAndGuaranteesContrast() {
        // Vibrant crimson + teal artwork
        val pixels = IntArray(400) { idx ->
            if (idx < 280) 0xFFD92B4B.toInt() else 0xFF1BB5A8.toInt()
        }
        val pal = AlbumPaletteExtractor.fromPixels(pixels)
        assertTrue(AlbumPaletteExtractor.relativeLuminance(pal.bgBottomArgb) < 0.08)
        assertTrue(AlbumPaletteExtractor.relativeLuminance(pal.onStagePrimaryArgb) > 0.75)
        // Accent and onAccent must have strong contrast difference
        val accLum = AlbumPaletteExtractor.relativeLuminance(pal.accentArgb)
        val onAccLum = AlbumPaletteExtractor.relativeLuminance(pal.onAccentArgb)
        val contrastRatio = (maxOf(accLum, onAccLum) + 0.05) / (minOf(accLum, onAccLum) + 0.05)
        assertTrue("Expected contrast >= 4.5, was $contrastRatio", contrastRatio >= 4.5)

        // Monochrome / grayscale artwork should still yield a crisp high-contrast palette
        val monoPixels = IntArray(100) { 0xFF2A2A2E.toInt() }
        val monoPal = AlbumPaletteExtractor.fromPixels(monoPixels)
        val monoContrast = (maxOf(
            AlbumPaletteExtractor.relativeLuminance(monoPal.accentArgb),
            AlbumPaletteExtractor.relativeLuminance(monoPal.onAccentArgb),
        ) + 0.05) / (minOf(
            AlbumPaletteExtractor.relativeLuminance(monoPal.accentArgb),
            AlbumPaletteExtractor.relativeLuminance(monoPal.onAccentArgb),
        ) + 0.05)
        assertTrue("Expected monochrome contrast >= 4.5, was $monoContrast", monoContrast >= 4.5)
    }

    @Test
    fun smbTimeoutErrorsAreTreatedAsStaleTransportForAutoReconnect() {
        assertTrue(SmbRepository.isStaleTransportError(java.util.concurrent.TimeoutException("Timed out")))
        assertTrue(SmbRepository.isStaleTransportError(java.net.SocketTimeoutException("Read timed out")))
        assertTrue(SmbRepository.isStaleTransportError(RuntimeException("SMB timeout waiting for reply")))
    }

    @Test
    fun parsesTrackAndDiscNumbersAcrossTagFormats() {
        assertEquals(3, AudioTagReader.parseTrackOrDiscNumber("3"))
        assertEquals(3, AudioTagReader.parseTrackOrDiscNumber("03"))
        assertEquals(7, AudioTagReader.parseTrackOrDiscNumber("7/12"))
        assertEquals(2, AudioTagReader.parseTrackOrDiscNumber(" 02 / 02 "))
        assertNull(AudioTagReader.parseTrackOrDiscNumber("0"))
        assertNull(AudioTagReader.parseTrackOrDiscNumber(""))
        assertNull(AudioTagReader.parseTrackOrDiscNumber(null))

        // Synthetic ID3v2.3 tag with TIT2, TRCK="05/14", TPOS="2/3"
        fun id3Frame(id: String, text: String): ByteArray {
            val payload = byteArrayOf(0x03) + text.toByteArray(Charsets.UTF_8)
            val len = payload.size
            return id.toByteArray(Charsets.ISO_8859_1) +
                byteArrayOf(
                    ((len shr 24) and 0xFF).toByte(),
                    ((len shr 16) and 0xFF).toByte(),
                    ((len shr 8) and 0xFF).toByte(),
                    (len and 0xFF).toByte(),
                    0, 0,
                ) + payload
        }
        val frames = id3Frame("TIT2", "Track Five") + id3Frame("TRCK", "05/14") + id3Frame("TPOS", "2/3")
        val sz = frames.size
        val id3 = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0,
            ((sz shr 21) and 0x7F).toByte(),
            ((sz shr 14) and 0x7F).toByte(),
            ((sz shr 7) and 0x7F).toByte(),
            (sz and 0x7F).toByte(),
        ) + frames
        val id3Tags = AudioTagReader.read(ByteArrayByteSource(id3), includeArtworkAndLyrics = false)
        assertEquals("Track Five", id3Tags.title)
        assertEquals(5, id3Tags.trackNumber)
        assertEquals(2, id3Tags.discNumber)

        // Synthetic MP4/M4A moov -> udta -> meta -> ilst with trkn=9, disk=1
        fun mp4Box(type: String, body: ByteArray): ByteArray {
            val size = body.size + 8
            return byteArrayOf(
                ((size shr 24) and 0xFF).toByte(),
                ((size shr 16) and 0xFF).toByte(),
                ((size shr 8) and 0xFF).toByte(),
                (size and 0xFF).toByte(),
            ) + type.toByteArray(Charsets.ISO_8859_1) + body
        }
        fun mp4Data(payload: ByteArray): ByteArray =
            mp4Box("data", ByteArray(8) + payload)
        val trknAtom = mp4Box("trkn", mp4Data(byteArrayOf(0, 0, 0, 9, 0, 12, 0, 0)))
        val diskAtom = mp4Box("disk", mp4Data(byteArrayOf(0, 0, 0, 1, 0, 2)))
        val ilst = mp4Box("ilst", trknAtom + diskAtom)
        val meta = mp4Box("meta", ByteArray(4) + ilst)
        val udta = mp4Box("udta", meta)
        val moov = mp4Box("moov", udta)
        val ftyp = mp4Box("ftyp", "M4A ".toByteArray(Charsets.ISO_8859_1) + ByteArray(8))
        val mp4Tags = AudioTagReader.read(ByteArrayByteSource(ftyp + moov), includeArtworkAndLyrics = false)
        assertEquals(9, mp4Tags.trackNumber)
        assertEquals(1, mp4Tags.discNumber)
    }

    @Test
    fun userPlaylistCodecRoundTripsAndDeduplicatesTracks() {
        val original = listOf(
            UserPlaylist(
                id = "pl-1",
                name = "深夜歌单\tMix",
                trackPaths = listOf(
                    "smb://nas-1/Music/01.flac",
                    "smb://nas-1/Music/02.m4a",
                    "smb://nas-1/Music/01.flac", // duplicate
                ),
                createdAtMs = 100L,
                updatedAtMs = 200L,
            ),
            UserPlaylist(
                id = "pl-2",
                name = "Empty List\nLine2",
                trackPaths = emptyList(),
                createdAtMs = 300L,
                updatedAtMs = 300L,
            ),
        )

        val encoded = UserPlaylistCodec.encode(original)
        val decoded = UserPlaylistCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("深夜歌单\tMix", decoded[0].name)
        assertEquals(listOf("smb://nas-1/Music/01.flac", "smb://nas-1/Music/02.m4a"), decoded[0].trackPaths)
        assertEquals("Empty List\nLine2", decoded[1].name)
        assertTrue(decoded[1].trackPaths.isEmpty())

        val added = UserPlaylistCodec.addTracks(decoded, "pl-2", listOf("/music/a.flac", "/music/a.flac", "/music/b.flac"), nowMs = 500L)
        assertEquals(listOf("/music/a.flac", "/music/b.flac"), added[1].trackPaths)
        assertEquals(500L, added[1].updatedAtMs)

        val renamed = UserPlaylistCodec.rename(added, "pl-2", "通勤", nowMs = 600L)
        assertEquals("通勤", renamed[1].name)

        val removed = UserPlaylistCodec.removeTrack(renamed, "pl-2", "/music/a.flac", nowMs = 700L)
        assertEquals(listOf("/music/b.flac"), removed[1].trackPaths)
    }

    @Test
    fun prebufferHeadCacheEvictsLeastRecentlyUsedAndClears() {
        val cache = PrebufferHeadCache(maxTracks = 2)
        cache.put("a", byteArrayOf(1, 2, 3))
        cache.put("b", byteArrayOf(4, 5, 6))
        // Touch "a" so "b" becomes least recently used
        assertEquals(3, cache.get("a")?.size)
        cache.put("c", byteArrayOf(7, 8, 9))
        assertNotNull(cache.get("a"))
        assertNull(cache.get("b"))
        assertNotNull(cache.get("c"))
        // Empty byte arrays are ignored
        cache.put("d", ByteArray(0))
        assertNull(cache.get("d"))
        cache.clear()
        assertNull(cache.get("a"))
        assertNull(cache.get("c"))
    }

    @Test
    fun parsesYearFromTagStrings() {
        assertEquals(2025, AudioTagReader.parseYear("2025"))
        assertEquals(2025, AudioTagReader.parseYear("2025-04-24"))
        assertEquals(1999, AudioTagReader.parseYear("1999-12-31T00:00:00Z"))
        assertNull(AudioTagReader.parseYear(""))
        assertNull(AudioTagReader.parseYear("unknown"))
    }

    @Test
    fun parsesFlacStreamInfoDurationAndCopyrightAndMp4MvhdDuration() {
        // Synthetic FLAC: STREAMINFO (duration 10s @ 44100 Hz = 441000 samples) + VORBIS_COMMENT with COPYRIGHT & DATE
        val streamInfo = ByteArray(34)
        val sr = 44100
        val samples = 441_000L
        streamInfo[10] = ((sr shr 12) and 0xFF).toByte()
        streamInfo[11] = ((sr shr 4) and 0xFF).toByte()
        streamInfo[12] = ((sr shl 4) and 0xF0).toByte()
        streamInfo[13] = ((samples shr 32) and 0x0F).toByte()
        streamInfo[14] = ((samples shr 24) and 0xFF).toByte()
        streamInfo[15] = ((samples shr 16) and 0xFF).toByte()
        streamInfo[16] = ((samples shr 8) and 0xFF).toByte()
        streamInfo[17] = (samples and 0xFF).toByte()

        fun leInt(v: Int): ByteArray = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v shr 8) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(),
            ((v shr 24) and 0xFF).toByte(),
        )
        val entries = listOf("DATE=2024-05-01", "COPYRIGHT=℗ 2024 Test Label")
        val vcBody = leInt(0) + leInt(entries.size) + entries.fold(ByteArray(0)) { acc, e ->
            val b = e.toByteArray(Charsets.UTF_8)
            acc + leInt(b.size) + b
        }
        val flac = "fLaC".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(0x00, 0x00, 0x00, 34) + streamInfo +
            byteArrayOf(0x84.toByte(), ((vcBody.size shr 16) and 0xFF).toByte(), ((vcBody.size shr 8) and 0xFF).toByte(), (vcBody.size and 0xFF).toByte()) +
            vcBody
        val flacTags = AudioTagReader.read(ByteArrayByteSource(flac), includeArtworkAndLyrics = false)
        assertEquals(10_000L, flacTags.durationMs)
        assertEquals(2024, flacTags.year)
        assertEquals("℗ 2024 Test Label", flacTags.copyright)

        // Synthetic MP4 with mvhd (v0: timescale=1000, duration=163000ms) + ©day="2023-01-13" + cprt
        fun beInt(v: Int): ByteArray = byteArrayOf(
            ((v shr 24) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(),
            ((v shr 8) and 0xFF).toByte(),
            (v and 0xFF).toByte(),
        )
        fun mp4Box(type: String, body: ByteArray): ByteArray =
            beInt(body.size + 8) + type.toByteArray(Charsets.ISO_8859_1) + body
        fun mp4TextData(s: String): ByteArray =
            mp4Box("data", ByteArray(8) + s.toByteArray(Charsets.UTF_8))

        val mvhdBody = ByteArray(12) + beInt(1000) + beInt(163_000) + ByteArray(8)
        val ilst = mp4Box("ilst", mp4Box("\u00A9day", mp4TextData("2023-01-13")) + mp4Box("cprt", mp4TextData("© 2023 DECO")))
        val moov = mp4Box("moov", mp4Box("mvhd", mvhdBody) + mp4Box("udta", mp4Box("meta", ByteArray(4) + ilst)))
        val ftyp = mp4Box("ftyp", "M4A ".toByteArray(Charsets.ISO_8859_1) + ByteArray(8))
        val mp4Tags = AudioTagReader.read(ByteArrayByteSource(ftyp + moov), includeArtworkAndLyrics = false)
        assertEquals(163_000L, mp4Tags.durationMs)
        assertEquals(2023, mp4Tags.year)
        assertEquals("© 2023 DECO", mp4Tags.copyright)
    }

    @Test
    fun groupsVideosByFullParentDirectoryAndSortsNaturally() {
        val showAEp2 = FileItem(
            path = "smb://nas-1/Anime/ShowA/Season 1/[02].mkv",
            name = "[02].mkv",
            isDirectory = false,
            sizeBytes = 500L,
            lastModifiedMs = 1L,
            category = FileCategory.VIDEO,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            smbConnectionId = "nas-1",
            smbRelativePath = "Anime/ShowA/Season 1/[02].mkv",
        )
        val showAEp1 = showAEp2.copy(
            path = "smb://nas-1/Anime/ShowA/Season 1/[01].mkv",
            name = "[01].mkv",
            smbRelativePath = "Anime/ShowA/Season 1/[01].mkv",
        )
        val showBEp1 = FileItem(
            path = "smb://nas-1/Anime/ShowB/Season 1/[01].mkv",
            name = "[01].mkv",
            isDirectory = false,
            sizeBytes = 700L,
            lastModifiedMs = 1L,
            category = FileCategory.VIDEO,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            smbConnectionId = "nas-1",
            smbRelativePath = "Anime/ShowB/Season 1/[01].mkv",
        )

        val buckets = com.origami.files.ui.screens.groupVideosByFolder(listOf(showAEp2, showBEp1, showAEp1))
        // Two different series sharing leaf name "Season 1" must remain separate buckets
        assertEquals(2, buckets.size)
        val bucketA = buckets.first { it.videos.size == 2 }
        assertEquals("Season 1", bucketA.name)
        assertEquals(listOf("[01].mkv", "[02].mkv"), bucketA.videos.map { it.name })
        assertEquals(1000L, bucketA.totalBytes)
        assertEquals("Anime/ShowA", bucketA.parentPathHint)
    }

    @Test
    fun cleansTrackTitlesForOnlineLyricsMatching() {
        assertEquals("Blinding Lights", LyricsMatchScorer.cleanTrackTitle("01. Blinding Lights (Official Audio)"))
        assertEquals("Ash Again", LyricsMatchScorer.cleanTrackTitle("03-Ash Again [feat. Artist]"))
        assertEquals("Idol", LyricsMatchScorer.cleanTrackTitle("Idol (TV Size)"))
        assertEquals("Song Name", LyricsMatchScorer.cleanTrackTitle("Song Name (Remastered 2024)"))
    }

    @Test
    fun scoresSyncedExactDurationCandidatesAboveUnsyncedOrWrongDuration() {
        val exactSynced = LyricsMatchScorer.scoreCandidate(
            targetTitle = "01. Alicia (Official Audio)",
            targetArtist = "Lorien Testard",
            targetAlbum = "Clair Obscur: Expedition 33",
            targetDurationSec = 240,
            candidateTitle = "Alicia",
            candidateArtist = "Lorien Testard",
            candidateAlbum = "Clair Obscur: Expedition 33",
            candidateDurationSec = 241,
            hasSynced = true,
            hasTranslation = true,
        )
        val wrongDurationUnsynced = LyricsMatchScorer.scoreCandidate(
            targetTitle = "01. Alicia (Official Audio)",
            targetArtist = "Lorien Testard",
            targetAlbum = "Clair Obscur: Expedition 33",
            targetDurationSec = 240,
            candidateTitle = "Alicia",
            candidateArtist = "Lorien Testard",
            candidateAlbum = "Clair Obscur: Expedition 33",
            candidateDurationSec = 90,
            hasSynced = false,
            hasTranslation = false,
        )
        assertTrue("Expected exact match >= threshold, was $exactSynced", exactSynced >= LyricsMatchScorer.AUTO_MATCH_MIN_SCORE)
        assertTrue("Expected exact synced ($exactSynced) > wrong duration unsynced ($wrongDurationUnsynced)", exactSynced > wrongDurationUnsynced)
    }

    @Test
    fun mergesTranslationLinesWithinTimestampWindow() {
        val base = ParsedLyrics(
            lines = listOf(
                LyricLine(timeMs = 10_000L, text = "Hello world"),
                LyricLine(timeMs = 20_000L, text = "Second line"),
            ),
            isSynced = true,
            sourceLabel = "Online · NetEase",
        )
        val trans = ParsedLyrics(
            lines = listOf(
                LyricLine(timeMs = 10_200L, text = "你好世界"),
                LyricLine(timeMs = 21_500L, text = "太远不匹配"),
            ),
            isSynced = true,
            sourceLabel = "Online · NetEase",
        )
        val merged = OnlineLyricsMatcher.mergeTranslationLines(base, trans)
        assertEquals("你好世界", merged.lines[0].translation)
        assertNull(merged.lines[1].translation)
    }

    @Test
    fun parsesNeteaseYrcWordByWordLyrics() {
        val yrc = """
            {"t":0,"c":[{"tx":"作词: Test"}]}
            [12500,2000](12500,500,0)你(13000,500,0)好(13500,1000,0)世界
        """.trimIndent()
        val parsed = LyricsParser.parse(yrc, sourceLabel = "YRC")
        assertTrue(parsed.isSynced)
        assertTrue(parsed.hasWordTiming)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines[0]
        assertEquals("你好世界", line.text)
        assertEquals(12500L, line.timeMs)
        assertEquals(3, line.words.size)
        assertEquals(0f, line.words[0].progressAt(12400L), 0.001f)
        assertEquals(0.5f, line.words[0].progressAt(12750L), 0.001f)
        assertEquals(1f, line.words[0].progressAt(13000L), 0.001f)
    }

    @Test
    fun parsesAmllTtmlWordByWordLyricsWithSpacesAndTranslation() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:01.000" end="00:04.000"><span begin="00:01.000" end="00:01.500">Hello</span> <span begin="00:01.500" end="00:02.500">world</span><span ttm:role="x-bg"><span begin="00:02.000" end="00:02.400">(bg)</span></span><span ttm:role="x-translation">你好 世界</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val parsed = LyricsParser.parse(ttml, sourceLabel = "AMLL")
        assertTrue(parsed.isSynced)
        assertTrue(parsed.hasWordTiming)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines[0]
        assertEquals("Hello world", line.text)
        assertEquals("你好 世界", line.translation)
        assertEquals(2, line.words.size)
        assertEquals("Hello ", line.words[0].text)
        assertEquals("world", line.words[1].text)
    }

    @Test
    fun parsesEnhancedLrcInlineWordTimestamps() {
        val elrc = "[00:10.00]<00:10.00>光 <00:10.50>阴 <00:11.20>的故事"
        val parsed = LyricsParser.parse(elrc, sourceLabel = "ELRC")
        assertTrue(parsed.isSynced)
        assertTrue(parsed.hasWordTiming)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines[0]
        assertEquals(3, line.words.size)
        assertEquals(10_000L, line.words[0].startMs)
        assertEquals(10_500L, line.words[0].endMs)
        assertEquals("的故事", line.words[2].text)

        val leadWord = LyricsParser.parse("[00:05.00]Hello <00:05.50>world")
        assertTrue(leadWord.hasWordTiming)
        assertEquals("Hello world", leadWord.lines[0].text)
        assertEquals(2, leadWord.lines[0].words.size)
        assertEquals("Hello ", leadWord.lines[0].words[0].text)
        assertEquals(5_000L, leadWord.lines[0].words[0].startMs)
        assertEquals(5_500L, leadWord.lines[0].words[0].endMs)
        assertEquals("world", leadWord.lines[0].words[1].text)
    }

    @Test
    fun parsesTtmlDuetAgentAlignmentLeftAndRightAndKeepsSoloLeft() {
        val duet = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <head><metadata>
                <ttm:agent type="person" xml:id="v1"/>
                <ttm:agent type="person" xml:id="v2"/>
                <ttm:agent type="group" xml:id="v1000"/>
              </metadata></head>
              <body><div>
                <p begin="00:01.000" end="00:03.000" ttm:agent="v2">Right voice first</p>
                <p begin="00:03.500" end="00:05.000" ttm:agent="v1">Left voice replies</p>
                <p begin="00:05.500" end="00:07.000" ttm:agent="v1000">Together chorus</p>
              </div></body>
            </tt>
        """.trimIndent()
        val parsedDuet = LyricsParser.parse(duet)
        assertTrue(parsedDuet.isDuet)
        assertEquals(LyricAlignment.END, parsedDuet.lines[0].alignment)
        assertEquals(LyricAlignment.START, parsedDuet.lines[1].alignment)
        assertEquals(LyricAlignment.START, parsedDuet.lines[2].alignment)

        val solo = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <head><metadata>
                <ttm:agent type="person" xml:id="v1"/>
              </metadata></head>
              <body><div>
                <p begin="00:01.000" end="00:03.000" ttm:agent="v1">Solo line</p>
              </div></body>
            </tt>
        """.trimIndent()
        val parsedSolo = LyricsParser.parse(solo)
        assertFalse(parsedSolo.isDuet)
        assertEquals(LyricAlignment.START, parsedSolo.lines[0].alignment)
    }

    @Test
    fun extractsTtmlRomanizationSeparatelyAndMergesNeteaseRomanLrc() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:10.000" end="00:15.000"><span begin="00:10.000" end="00:10.500">モ</span><span begin="00:10.500" end="00:11.000">エ</span><span begin="00:11.000" end="00:11.500">ル</span><span ttm:role="x-roman" xml:lang="ja-Latn">mo e ru</span><span ttm:role="x-translation" xml:lang="zh-CN">燃烧</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val parsed = LyricsParser.parse(ttml)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines[0]
        assertEquals("モエル", line.text)
        assertEquals("mo e ru", line.romanization)
        assertEquals("燃烧", line.translation)
        assertEquals(3, line.words.size)

        val base = ParsedLyrics(
            lines = listOf(LyricLine(timeMs = 10_000L, text = "モエル")),
            isSynced = true,
        )
        val roma = ParsedLyrics(
            lines = listOf(LyricLine(timeMs = 10_150L, text = "mo e ru")),
            isSynced = true,
        )
        val merged = OnlineLyricsMatcher.mergeRomanizationLines(base, roma)
        assertEquals("mo e ru", merged.lines[0].romanization)
    }

    @Test
    fun distinguishesSmbConnectUnreachableErrorsAndTracksCooldownState() {
        assertTrue(SmbRepository.isConnectOrUnreachableError(java.net.UnknownHostException("nas.local")))
        assertTrue(SmbRepository.isConnectOrUnreachableError(java.net.ConnectException("Connection refused")))
        assertTrue(SmbRepository.isConnectOrUnreachableError(java.net.NoRouteToHostException("No route to host")))
        assertTrue(SmbRepository.isConnectOrUnreachableError(java.net.SocketTimeoutException("connect timed out")))
        assertFalse(SmbRepository.isConnectOrUnreachableError(RuntimeException("STATUS_OBJECT_NAME_NOT_FOUND")))
        assertFalse(SmbRepository.isConnectOrUnreachableError(kotlinx.coroutines.CancellationException("cancelled")))

        val repo = SmbRepository()
        assertFalse(repo.isRecentlyUnreachable("nas-1"))
        repo.markUnreachable("nas-1")
        assertTrue(repo.isRecentlyUnreachable("nas-1"))
        repo.clearUnreachable("nas-1")
        assertFalse(repo.isRecentlyUnreachable("nas-1"))
        repo.markUnreachable("nas-1")
        repo.resetAllSessionsForNetworkChange()
        assertFalse(repo.isRecentlyUnreachable("nas-1"))
    }

    @Test
    fun chunkBlockCachePersistsFileLengthsAndSharesMultiTrackChunksSafely() {
        val cache = ChunkBlockCache(maxChunks = 3)
        val trackAKey = "smb-1:/music/a.m4a"
        val trackBKey = "smb-1:/music/b.m4a"
        cache.putLength(trackAKey, 30_000_000L)
        cache.putLength(trackBKey, 42_000_000L)
        cache.putLength("ignored", 0L)
        assertEquals(30_000_000L, cache.getLength(trackAKey))
        assertEquals(42_000_000L, cache.getLength(trackBKey))
        assertNull(cache.getLength("ignored"))

        cache.put("$trackAKey:30000000", 0L, byteArrayOf(1, 2))
        cache.put("$trackAKey:30000000", 1L, byteArrayOf(3, 4))
        cache.put("$trackBKey:42000000", 40L, byteArrayOf(9, 9))
        // Touch chunk 0 of track A so chunk 1 becomes LRU
        assertNotNull(cache.get("$trackAKey:30000000", 0L))
        // Adding a 4th chunk evicts LRU (track A chunk 1), keeping track A chunk 0 & track B tail
        cache.put("$trackBKey:42000000", 41L, byteArrayOf(8, 8))
        assertNotNull(cache.get("$trackAKey:30000000", 0L))
        assertNull(cache.get("$trackAKey:30000000", 1L))
        assertNotNull(cache.get("$trackBKey:42000000", 40L))
        assertNotNull(cache.get("$trackBKey:42000000", 41L))

        cache.clear()
        assertNull(cache.getLength(trackAKey))
        assertNull(cache.get("$trackAKey:30000000", 0L))

        val headCache = PrebufferHeadCache(maxTracks = 2)
        headCache.put("/a.flac", byteArrayOf(1))
        headCache.put("/b.flac", byteArrayOf(2))
        assertNotNull(headCache.get("/a.flac"))
        headCache.put("/c.flac", byteArrayOf(3))
        assertNotNull(headCache.get("/a.flac"))
        assertNull(headCache.get("/b.flac"))
        assertNotNull(headCache.get("/c.flac"))
    }
}
