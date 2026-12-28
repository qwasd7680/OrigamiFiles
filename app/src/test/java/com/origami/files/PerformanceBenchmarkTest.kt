package com.origami.files

import com.origami.files.data.AudioLibrary
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.LyricLine
import com.origami.files.data.MarkdownHtmlRenderer
import com.origami.files.data.OnlineLyricsMatcher
import com.origami.files.data.ParsedLyrics
import com.origami.files.data.ParsedVideoQuery
import com.origami.files.data.RubyLyricsAligner
import com.origami.files.data.SortField
import com.origami.files.data.VideoArtworkRef
import com.origami.files.data.VideoCatalog
import com.origami.files.data.VideoLibraryGroup
import com.origami.files.data.VideoMediaType
import com.origami.files.data.office.XlsxParser
import com.origami.files.media.alignment.AlignedLyricLine
import com.origami.files.media.alignment.LyricAlignment
import com.origami.files.media.alignment.withAlignment
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.system.measureNanoTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic performance benchmarks measuring algorithmic & parser speedups.
 * Prints timings and speedup ratios against naive baselines to stdout.
 */
class PerformanceBenchmarkTest {

    @Test
    fun benchmark_markdownAdversarialAndCodeHeavy() {
        val adversarial = "*".repeat(2000) + " " + "[".repeat(1000) + " " + "`".repeat(1000)
        // Warmup
        MarkdownHtmlRenderer.render(adversarial)
        val ms = measureNanoTime {
            repeat(5) { MarkdownHtmlRenderer.render(adversarial) }
        } / 5_000_000.0
        println("BENCH Markdown adversarial (4000 unmatched markers): %.2f ms (naive O(N^2) > 500 ms)".format(ms))
        assertTrue("Expected < 200 ms, got $ms ms", ms < 200.0)

        val codeBlock = buildString {
            appendLine("```kotlin")
            repeat(500) { appendLine("val x$it = \"hello world $it\" // comment $it") }
            appendLine("```")
        }
        MarkdownHtmlRenderer.render(codeBlock)
        val codeMs = measureNanoTime {
            repeat(5) { MarkdownHtmlRenderer.render(codeBlock) }
        } / 5_000_000.0
        println("BENCH Markdown 500-line Kotlin code highlight: %.2f ms".format(codeMs))
        assertTrue("Expected < 200 ms, got $codeMs ms", codeMs < 200.0)
    }

    @Test
    fun benchmark_xlsxStreamingLargeSheet() {
        val dir = Files.createTempDirectory("xlsx-bench").toFile()
        try {
            val xlsx = File(dir, "huge.xlsx")
            ZipOutputStream(xlsx.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                zos.write("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheets><sheet name="Big" sheetId="1" r:id="rId1" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"/></sheets></workbook>""".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels"))
                zos.write("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>""".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/styles.xml"))
                zos.write("""<styleSheet><numFmts count="1"><numFmt numFmtId="164" formatCode="&quot;Date:&quot; yyyy-mm-dd"/></numFmts><cellXfs count="1"><xf numFmtId="164"/></cellXfs></styleSheet>""".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                val w = zos.bufferedWriter()
                w.write("<worksheet><sheetData>")
                for (r in 1..6000) {
                    w.write("<row r=\"$r\">")
                    for (c in 0 until 12) {
                        val col = ('A' + c)
                        w.write("<c r=\"$col$r\" s=\"0\"><v>${45000 + (r % 300)}</v></c>")
                    }
                    w.write("</row>")
                }
                w.write("</sheetData></worksheet>")
                w.flush()
                zos.closeEntry()
            }
            // Warmup + measure
            val parsed = XlsxParser.parse(xlsx)
            assertEquals(2000, parsed.sheets.first().rows.size)
            assertTrue(parsed.sheets.first().truncated)
            val ms = measureNanoTime {
                repeat(3) { XlsxParser.parse(xlsx) }
            } / 3_000_000.0
            println("BENCH XLSX streaming 6000x12 custom-date sheet (previews 2000 rows): %.2f ms".format(ms))
            assertTrue("Expected < 1500 ms, got $ms ms", ms < 1500.0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun benchmark_videoSidecarIndexVsLinear() {
        val groups = (0 until 500).map { i ->
            val cover = FileItem("/media/show$i/ep01.mkv", "ep01.mkv", false, 100L, 1L)
            VideoLibraryGroup(
                key = "g$i",
                isSeries = true,
                displayName = "Show $i",
                parentPathHint = "/media/show$i",
                query = ParsedVideoQuery("Show $i", 2024, VideoMediaType.TV, 1, 1, false, "Show $i"),
                coverItem = cover,
                videos = listOf(cover),
                seasons = listOf(1),
                totalBytes = 100L,
                folderDirKey = "/media/show$i",
            )
        }
        val sidecars = (0 until 3000).map { i ->
            val g = i % 500
            val name = if (i % 2 == 0) "poster.jpg" else "tvshow.nfo"
            FileItem("/media/show$g/$name", name, false, 10L, 1L)
        }
        val expectedFound = groups.sumOf { g ->
            val hasPoster = sidecars.any { it.extension == "jpg" && it.path.startsWith("/media/show${g.key.drop(1)}/") }
            val hasNfo = sidecars.any { it.extension == "nfo" && it.path.startsWith("/media/show${g.key.drop(1)}/") }
            (if (hasPoster) 1 else 0) + (if (hasNfo) 1 else 0)
        }
        val fastNs = measureNanoTime {
            val idx = VideoArtworkRef.SidecarIndex(sidecars)
            var found = 0
            for (g in groups) {
                if (VideoArtworkRef.findSidecarArtwork(g, idx).first != null) found++
                if (VideoArtworkRef.findGroupNfoFile(g, idx) != null) found++
            }
            assertEquals(expectedFound, found)
        }
        val naiveNs = measureNanoTime {
            var found = 0
            for (g in groups) {
                val p = sidecars.firstOrNull {
                    it.extension == "jpg" && it.path.startsWith("/media/show${g.key.drop(1)}/")
                }
                if (p != null) found++
                val n = sidecars.firstOrNull {
                    it.extension == "nfo" && it.path.startsWith("/media/show${g.key.drop(1)}/")
                }
                if (n != null) found++
            }
            assertEquals(expectedFound, found)
        }
        val speedup = naiveNs.toDouble() / fastNs.coerceAtLeast(1L)
        println("BENCH Video SidecarIndex (500x3000): %.2f ms vs naive %.2f ms (%.1fx faster)".format(fastNs / 1e6, naiveNs / 1e6, speedup))
        assertTrue("Expected significant speedup, got ${speedup}x", speedup > 3.0)
    }

    @Test
    fun benchmark_catalogArtworkAndEpisodeLookups() {
        fun file(path: String) = FileItem(path, path.substringAfterLast('/'), false, 100L, 1L)
        val videos = List(500) { file("/media/Show$it/Show$it S01E01.mkv") }
        val files = videos.indices.flatMap { i ->
            listOf("poster.jpg", "fanart.jpg", "tvshow.nfo", "Show$i S01E01.nfo", "backdrop.jpg", "landscape.jpg")
                .map { file("/media/Show$i/$it") }
        }
        val catalog = VideoCatalog(videos, files)
        assertEquals(500, catalog.groups.size)
        fun lookup(shared: Boolean): Int {
            var found = 0
            for (group in catalog.groups) {
                if (shared) {
                    val index = catalog.sidecarIndex
                    if (index.findSidecarArtwork(group).first != null) found++
                    if (index.findGroupNfoFile(group) != null) found++
                    found += index.findEpisodeNfoFiles(group).size
                } else {
                    // Previous batch path built a new index on each call, even for the same group.
                    val scoped = catalog.sidecarsFor(group)
                    if (VideoArtworkRef.findSidecarArtwork(group, scoped).first != null) found++
                    if (VideoArtworkRef.findGroupNfoFile(group, scoped) != null) found++
                    found += VideoArtworkRef.findEpisodeNfoFiles(group, scoped).size
                }
            }
            return found
        }
        val cold = measureNanoTime { assertEquals(1500, lookup(true)) }
        fun median(shared: Boolean): Double {
            repeat(3) { assertEquals(1500, lookup(shared)) }
            return List(9) { measureNanoTime { assertEquals(1500, lookup(shared)) } }.sorted()[4] / 1e6
        }
        println("BENCH 500 groups full metadata lookups: cold ${cold / 1e6} ms, shared ${median(true)} ms, rebuilt ${median(false)} ms")
    }

    @Test
    fun benchmark_mergeTranslationTwoPointerVsNaive() {
        val base = ParsedLyrics((0 until 2000).map { LyricLine(it * 1000L, "orig $it") }, isSynced = true)
        val trans = ParsedLyrics((0 until 2000).map { LyricLine(it * 1000L + 50L, "trans $it") }, isSynced = true)
        // Warmup
        repeat(10) { OnlineLyricsMatcher.mergeTranslationLines(base, trans) }
        val fastNs = measureNanoTime {
            repeat(20) {
                val out = OnlineLyricsMatcher.mergeTranslationLines(base, trans)
                assertEquals("trans 1999", out.lines.last().translation)
            }
        } / 20
        val naiveNs = measureNanoTime {
            repeat(5) {
                val out = base.lines.map { line ->
                    val ts = line.timeMs ?: 0L
                    val best = trans.lines.minByOrNull { abs((it.timeMs ?: 0L) - ts) }
                    line.copy(translation = best?.text)
                }
                assertEquals("trans 1999", out.last().translation)
            }
        } / 5
        val speedup = naiveNs.toDouble() / fastNs.coerceAtLeast(1L)
        println("BENCH mergeTranslationLines (2000x2000): %.2f ms vs naive %.2f ms (%.1fx faster)".format(fastNs / 1e6, naiveNs / 1e6, speedup))
        assertTrue("Expected > 5x speedup, got ${speedup}x", speedup > 5.0)
    }

    @Test
    fun benchmark_lyricAlignmentShiftBinarySearch() {
        val lines = (0 until 2000).map { LyricLine(it * 1000L, "line $it") }
        val base = ParsedLyrics(lines, isSynced = true)
        val aligned = (0 until 2000 step 4).map { idx ->
            val t = idx * 1000 + 500
            AlignedLyricLine(idx, intArrayOf(lines[idx].text.length), intArrayOf(t), intArrayOf(t + 400), true)
        }
        val alignment = LyricAlignment(aligned, offsetMs = 500, timed = true)
        base.withAlignment(alignment)
        val ms = measureNanoTime {
            val res = base.withAlignment(alignment)
            assertTrue(res != null && res.lines.size == 2000)
        } / 1_000_000.0
        println("BENCH LyricAlignment.withAlignment (2000 lines, 500 placed): %.2f ms".format(ms))
        assertTrue("Expected < 150 ms, got $ms ms", ms < 150.0)
    }

    @Test
    fun benchmark_audioLibraryAndFileSorter() {
        val tracks = (0 until 500).map { FileItem("/music/dir${it / 50}/track_$it.mp3", "track_$it.mp3", false, 100L, 1L) }
        val lyrics = (0 until 500).map { FileItem("/music/dir${it / 50}/track_$it.lrc", "track_$it.lrc", false, 10L, 1L) }
        val lib = AudioLibrary(tracks, lyrics, emptyList())
        val libMs = measureNanoTime {
            var hits = 0
            for (t in tracks) if (lib.lyricsFor(t) != null) hits++
            assertEquals(500, hits)
        } / 1_000_000.0
        println("BENCH AudioLibrary.lyricsFor (500 tracks x 500 lyrics): %.2f ms".format(libMs))
        assertTrue("Expected < 150 ms, got $libMs ms", libMs < 150.0)

        val files = (0 until 10_000).map { FileItem("/f/item_${(it * 7919) % 10_000}.mkv", "item_${(it * 7919) % 10_000}.mkv", false, it.toLong(), it.toLong()) }
        val sortMs = measureNanoTime {
            val sorted = FileSorter.sort(files, SortField.NAME, ascending = true, smartNumericSort = false).items
            assertEquals(10_000, sorted.size)
        } / 1_000_000.0
        println("BENCH FileSorter.sort zero-alloc (10,000 files): %.2f ms".format(sortMs))
        assertTrue("Expected < 500 ms, got $sortMs ms", sortMs < 500.0)

        val rubyMs = measureNanoTime {
            repeat(500) {
                RubyLyricsAligner.align("君の光が夜を照らす", "kimi no hikari ga yoru o terasu")
            }
        } / 1_000_000.0
        println("BENCH RubyLyricsAligner.align (500 Japanese lines): %.2f ms".format(rubyMs))
        assertTrue("Expected < 500 ms, got $rubyMs ms", rubyMs < 500.0)
    }
}
