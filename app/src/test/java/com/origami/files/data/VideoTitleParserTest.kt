package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTitleParserTest {

    @Test
    fun parsesWesternSceneMovieFilename() {
        val parsed = VideoTitleParser.parse(
            fileName = "Dune.Part.Two.2024.2160p.WEB-DL.DDP5.1.Atmos.H265-FLUX.mkv",
            parentFolderName = "Movies",
        )
        assertEquals("Dune Part Two", parsed.cleanTitle)
        assertEquals(2024, parsed.year)
        assertEquals(VideoMediaType.MOVIE, parsed.mediaTypeHint)
        assertNull(parsed.season)
        assertNull(parsed.episode)
        assertFalse(parsed.skipAutoScrape)

        val sequel = VideoTitleParser.parse(
            fileName = "Iron.Man.2.2010.1080p.BluRay.DD5.1.x264.mkv",
            parentFolderName = "Movies",
        )
        assertEquals("Iron Man 2", sequel.cleanTitle)
        assertEquals(2010, sequel.year)
        assertEquals(VideoMediaType.MOVIE, sequel.mediaTypeHint)
        assertNull(sequel.episode)
    }

    @Test
    fun parsesMovieInsideDedicatedFolderWhenStemIsGeneric() {
        val parsed = VideoTitleParser.parse(
            fileName = "movie.mkv",
            parentFolderName = "Oppenheimer (2023)",
            grandParentFolderName = "Movies",
        )
        assertEquals("Oppenheimer", parsed.cleanTitle)
        assertEquals(2023, parsed.year)
        assertEquals(VideoMediaType.MOVIE, parsed.mediaTypeHint)
    }

    @Test
    fun parsesAnimeFansubBracketsAndEpisode() {
        val parsed = VideoTitleParser.parse(
            fileName = "[SweetSub][葬送的芙莉莲][01][1080p][HEVC][CHS].mkv",
            parentFolderName = "Anime",
            isSeriesContext = true,
        )
        assertEquals("葬送的芙莉莲", parsed.cleanTitle)
        assertEquals(VideoMediaType.TV, parsed.mediaTypeHint)
        assertEquals(1, parsed.season)
        assertEquals(1, parsed.episode)
        assertTrue(parsed.isAnimeHint)
    }

    @Test
    fun parsesSeasonSubfolderUsingGrandParentShowName() {
        val parsed = VideoTitleParser.parse(
            fileName = "[LoliHouse] 05 [1080p].mkv",
            parentFolderName = "Season 2",
            grandParentFolderName = "进击的巨人 (2013)",
            isSeriesContext = true,
        )
        assertEquals("进击的巨人", parsed.cleanTitle)
        assertEquals(2013, parsed.year)
        assertEquals(VideoMediaType.TV, parsed.mediaTypeHint)
        assertEquals(2, parsed.season)
        assertEquals(5, parsed.episode)
    }

    @Test
    fun extractsSeasonFromChineseAndSpecialsFolderNames() {
        assertEquals(2, VideoTitleParser.extractSeasonFromFolderName("第二季"))
        assertEquals(3, VideoTitleParser.extractSeasonFromFolderName("第3季"))
        assertEquals(1, VideoTitleParser.extractSeasonFromFolderName("S01"))
        assertEquals(0, VideoTitleParser.extractSeasonFromFolderName("Specials"))
        assertEquals(0, VideoTitleParser.extractSeasonFromFolderName("SPs"))
        assertTrue(VideoTitleParser.isSeasonSubfolder("Season 02"))
        assertFalse(VideoTitleParser.isSeasonSubfolder("Breaking Bad"))
    }

    @Test
    fun skipsPersonalCameraRecordings() {
        val p1 = VideoTitleParser.parse("VID_20260101_120000.mp4", parentFolderName = "Camera")
        val p2 = VideoTitleParser.parse("Screenrecorder-2025-08-12-10-15.mp4", parentFolderName = "Videos")
        assertTrue(p1.skipAutoScrape)
        assertTrue(p2.skipAutoScrape)
    }

    @Test
    fun grouperKeepsFlatMoviesSeparateAndCollapsesMultiSeasonSeries() {
        val m1 = fakeVideo("/storage/Movies/Dune.Part.Two.2024.mkv")
        val m2 = fakeVideo("/storage/Movies/Interstellar.2014.1080p.mkv")
        val ep1 = fakeVideo("/storage/Anime/葬送的芙莉莲/Season 1/[01].mkv")
        val ep2 = fakeVideo("/storage/Anime/葬送的芙莉莲/Season 1/[02].mkv")
        val ep3 = fakeVideo("/storage/Anime/葬送的芙莉莲/Season 2/[01].mkv")

        val groups = VideoLibraryGrouper.group(listOf(m1, m2, ep1, ep2, ep3))
        assertEquals(3, groups.size)

        val movies = groups.filter { !it.isSeries }
        assertEquals(2, movies.size)
        assertTrue(movies.any { it.displayName == "Dune Part Two" })
        assertTrue(movies.any { it.displayName == "Interstellar" })

        val series = groups.single { it.isSeries }
        assertEquals("葬送的芙莉莲", series.displayName)
        assertEquals(3, series.videos.size)
        assertEquals(listOf(1, 2), series.seasons)
    }

    @Test
    fun grouperDetectsSeriesViaTvShowNfoEvenWithSingleVideo() {
        val ep = fakeVideo("/storage/Shows/Arcane/pilot.mkv")
        val nfo = FileItem(
            path = "/storage/Shows/Arcane/tvshow.nfo",
            name = "tvshow.nfo",
            isDirectory = false,
            sizeBytes = 512L,
            lastModifiedMs = 1L,
            category = FileCategory.OTHER,
        )
        val groups = VideoLibraryGrouper.group(listOf(ep), sidecars = listOf(nfo))
        assertEquals(1, groups.size)
        assertTrue(groups.first().isSeries)
    }

    @Test fun separatesUnrelatedMoviesEvenInCustomFolders() {
        val movies = listOf("Dune.2021", "Inception.2010").map { fakeVideo("/Favorites/$it.mkv") }
        val groups = VideoLibraryGrouper.group(movies)
        assertEquals(2, groups.size)
        assertTrue(groups.none { it.isSeries })
    }

    private fun fakeVideo(path: String): FileItem = FileItem(
        path = path,
        name = path.substringAfterLast('/'),
        isDirectory = false,
        sizeBytes = 1024L * 1024L,
        lastModifiedMs = 1000L,
        category = FileCategory.VIDEO,
    )
}
