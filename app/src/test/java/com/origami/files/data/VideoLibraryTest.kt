package com.origami.files.data

import com.origami.files.ui.screens.preview.codecLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VideoLibraryTest {
    private fun file(path: String) = FileItem(path, path.substringAfterLast('/'), false, 1000, 100)

    @Test fun keepsFolderSortAndDoesNotDuplicatePlayingVideo() {
        val current = file("/shows/02.mkv")
        val first = file("/shows/03.mp4")
        val library = VideoLibrary.from(current, listOf(
            first, file("/music/01.mkv"), file("/shows/theme.aac"), current,
            first, file("/shows/dir.mp4").copy(isDirectory = true),
        ))
        assertEquals(listOf(first, current), library.videos)
    }

    @Test fun matchesOnlyCompanionSubtitlesForTheCorrectEpisode() {
        val video = file("/video/Show 1.mkv")
        val names = listOf("Show 1.srt", "Show 1.zh-Hans.ass", "SHOW 1.en.forced.vtt", "Show 1_ja.SSA")
        val siblings = (names + listOf("Show 10.srt", "Show 1.2.ass", "Show 1 Special.mp4",
            "Show 1 Special.en.srt", "Show 1.txt")).map { file("/video/$it") }
        val library = VideoLibrary.from(video, siblings + file("/other/Show 1.srt"))
        assertEquals(names, library.subtitlesFor(video).map { it.name })
        assertEquals(video, library.videos.first())
    }

    @Test fun remoteVideosStayOnTheirOwnConnectionAndPath() {
        fun remote(path: String, server: String = "one") = file("sftp://$server/$path").copy(
            isRemoteSmb = true, remoteProtocol = RemoteProtocol.SFTP,
            smbConnectionId = server, smbRelativePath = path, remoteSource = server,
        )
        val item = remote("films/one.mkv")
        val second = remote("films/two.mkv")
        val sub = remote("films/one.srt")
        val library = VideoLibrary.from(item, listOf(item, second, sub, remote("films/one.ass","two"),
            remote("films/three.mp4", "two"), remote("films/subdir/x.mp4"), file("/films/local.mkv")))
        assertEquals(listOf(item, second), library.videos)
        assertEquals(listOf(sub), library.subtitlesFor(item))
        assertFalse(library.subtitlesFor(second).isNotEmpty())
    }

    @Test fun languageAndCodecNamesAreReadable() {
        assertEquals("zh-Hans", subtitleLanguage("Film.CHS.srt"))
        assertEquals("zh-Hant", subtitleLanguage("Film.zh-Hant.ass"))
        assertEquals("en", subtitleLanguage("Film.eng.forced.vtt"))
        assertEquals("SRT", codecLabel("application/x-media3-cues", "application/x-subrip"))
        assertEquals("SSA / ASS", codecLabel("application/x-media3-cues", "text/x-ssa"))
        assertEquals("Dolby Vision", codecLabel("video/dolby-vision"))
        assertEquals("Dolby TrueHD", codecLabel("audio/true-hd"))
    }
}
