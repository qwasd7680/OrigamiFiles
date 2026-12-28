package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import java.util.Locale
import com.origami.files.ui.screens.preview.emphasisAt
import com.origami.files.ui.screens.preview.sungRiseAt

class LyricsParserTest {

    @Test fun matchesOutOfOrderLinesWithoutReorderingOrReplacingExistingText() {
        val base = ParsedLyrics(listOf(
            LyricLine(2000, "B"),
            LyricLine(0, "A"),
            LyricLine(1400, "exact"),
            LyricLine(1900, "nearest"),
            LyricLine(1250, "earlier"),
            LyricLine(null, "untimed"),
            LyricLine(900, "outside"),
            LyricLine(0, "existing", translation = "keep", romanization = "keep"),
        ), true)
        val other = ParsedLyrics(
            listOf(LyricLine(2050, "second"), LyricLine(50, "first"), LyricLine(1400, "middle")),
            true,
        )
        val translated = OnlineLyricsMatcher.mergeTranslationLines(base, other)
        val romanized = OnlineLyricsMatcher.mergeRomanizationLines(base, other)
        assertEquals(base.lines.map { it.text }, translated.lines.map { it.text })
        val expected = listOf("second", "first", "middle", "second", "middle", null, null, "keep")
        assertEquals(expected, translated.lines.map { it.translation })
        assertEquals(expected, romanized.lines.map { it.romanization })
    }

    @Test
    fun parsesStandardMultiTagEnhancedAndBilingualLrc() {
        val raw = """
            [ti:Sample Song]
            [ar:Origami]
            [offset:0]
            [00:05.00][00:20.50]Hello <00:05.50>world
            [00:05.00]你好世界
            [00:10.250]Second line
        """.trimIndent()

        val parsed = LyricsParser.parse(raw, sourceLabel = "同目录歌词")
        assertTrue(parsed.isSynced)
        assertEquals("同目录歌词", parsed.sourceLabel)
        assertEquals(3, parsed.lines.size)

        assertEquals(5_000L, parsed.lines[0].timeMs)
        assertEquals("Hello world", parsed.lines[0].text)
        assertEquals("你好世界", parsed.lines[0].translation)

        assertEquals(10_250L, parsed.lines[1].timeMs)
        assertEquals("Second line", parsed.lines[1].text)
        assertNull(parsed.lines[1].translation)

        assertEquals(20_500L, parsed.lines[2].timeMs)
        assertEquals("Hello world", parsed.lines[2].text)

        assertEquals(-1, parsed.activeIndexAt(4_999L))
        assertEquals(0, parsed.activeIndexAt(5_000L))
        assertEquals(0, parsed.activeIndexAt(10_249L))
        assertEquals(1, parsed.activeIndexAt(10_250L))
        assertEquals(2, parsed.activeIndexAt(25_000L))
    }

    @Test
    fun appliesOffsetTagCorrectly() {
        val raw = """
            [offset:500]
            [00:02.00]Line A
        """.trimIndent()
        val parsed = LyricsParser.parse(raw)
        assertTrue(parsed.isSynced)
        assertEquals(1_500L, parsed.lines[0].timeMs)
    }

    @Test
    fun fallsBackToStaticUnsyncedLines() {
        val raw = """
            [ti:No Timestamps]
            First verse
            Second verse
        """.trimIndent()
        val parsed = LyricsParser.parse(raw, sourceLabel = "内嵌歌词")
        assertFalse(parsed.isSynced)
        assertEquals(2, parsed.lines.size)
        assertEquals("First verse", parsed.lines[0].text)
        assertNull(parsed.lines[0].timeMs)
        assertEquals(-1, parsed.activeIndexAt(10_000L))
    }

    @Test
    fun decodesUtf8BomAndGbkLyricsBytes() {
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "[00:01.00]中文歌词".toByteArray(Charsets.UTF_8)
        assertEquals("[00:01.00]中文歌词", LyricsParser.decodeLyricsBytes(utf8Bom))

        val gbkBytes = "[00:02.00]简体中文歌词".toByteArray(Charset.forName("GB18030"))
        assertEquals("[00:02.00]简体中文歌词", LyricsParser.decodeLyricsBytes(gbkBytes))
    }

    @Test fun inlineTtmlKeepsLanguagesSeparateAndPreservesSyllables() {
        val parsed = LyricsParser.parse("""
            <tt xml:lang="ja"><body><div>
              <p begin="1s" end="4s" ttm:agent="v1"><span begin="1s">Light</span> <span begin="2s" dur="1s">up</span><span ttm:role="x-roman">raito</span><span ttm:role="x-translation" xml:lang="zh-Hans">点亮</span><span ttm:role="x-translation" xml:lang="en">Shine</span><span ttm:role="x-bg"><span ttm:role="x-translation">ignored</span></span></p>
              <p begin="4s" ttm:agent="v2">Moon<span role="translation" xml:lang="en">The moon</span></p>
            </div></body></tt>
        """.trimIndent())
        val first = parsed.lines.first()
        assertEquals("Light up", first.text)
        assertEquals("raito", first.romanization)
        assertEquals(listOf("zh-Hans", "en"), parsed.translationLanguages)
        assertEquals(listOf(2000L, 3000L), first.words.map { it.endMs })
        assertEquals(first.text, first.words.joinToString("") { it.text })
        assertTrue(parsed.isDuet)
        assertEquals(LyricAlignment.END, parsed.lines.last().alignment)
        assertEquals("Shine", parsed.withTranslation("auto", Locale.US).lines[0].translation)
        val simplified = parsed.withTranslation("zh-Hans", Locale.US)
        assertEquals("点亮", simplified.lines.first().translation)
        assertNull(simplified.lines.last().translation)
        assertEquals("Shine", parsed.withTranslation("fr", Locale.US).lines.first().translation)
        val hidden = parsed.withTranslation("off", Locale.CHINA)
        assertTrue(hidden.lines.all { it.translation == null })
        assertEquals(first.romanization, hidden.lines.first().romanization)
        assertEquals(first.words, hidden.lines.first().words)
    }

    @Test fun appleMetadataLinksTranslationsByKeyEvenOutOfOrder() {
        val parsed = LyricsParser.parse("""
            <tt xmlns:itunes="http://music.apple.com/lyric-ttml-internal"><head><metadata>
              <itunes:translations>
                <itunes:translation xml:lang="ja"><itunes:text for="L2">空</itunes:text><itunes:text for="L1">光</itunes:text></itunes:translation>
                <itunes:translation xml:lang="zh_CN"><itunes:text for="L1">光芒</itunes:text></itunes:translation>
              </itunes:translations>
              <itunes:transliteration><itunes:text for="#L1">hikari</itunes:text></itunes:transliteration>
            </metadata></head><body><div>
              <p itunes:key="L1" begin="00:01.000">Light &amp; stars</p>
              <p itunes:key="L2" begin="00:02.000">Sky</p>
            </div></body></tt>
        """.trimIndent())
        assertEquals("Light & stars", parsed.lines[0].text)
        assertEquals("hikari", parsed.lines[0].romanization)
        assertEquals("空", parsed.lines[1].translations["ja"])
        assertEquals("光芒", parsed.withTranslation("auto", Locale.CHINA).lines[0].translation)
    }

    @Test fun timedTranslationParagraphAndNestedTextAreNotSeparateLines() {
        val parsed = LyricsParser.parse("""
            <tt><body><p begin='500ms' end='2200ms'><span begin='500ms'><span>Go</span>!</span></p>
            <p role='x-translation' begin='500ms' xml:lang='fr'>Allez !</p></body></tt>
        """.trimIndent())
        assertEquals("Go!", parsed.lines.single().text)
        assertEquals("Allez !", parsed.lines.single().translations["fr"])
        assertEquals(2200L, parsed.lines.single().words.single().endMs)
    }

    @Test fun rejectsDocumentTypesAndMalformedTtml() {
        assertTrue(LyricsParser.parse("<!DOCTYPE tt><tt><p begin='1s'>No</p></tt>").lines.isEmpty())
        assertTrue(LyricsParser.parse("<tt><p begin='1s'>Oops</tt>").lines.isEmpty())
    }

    @Test fun enhancedLrcUsesTerminalTimestampAndYrcKeepsWordBoundaries() {
        val line = LyricsParser.parse("[00:01.00]<00:01.00>Go <00:01.30>home<00:03.25>").lines.single()
        assertEquals(3250L, line.words.last().endMs)
        assertEquals("Go home", line.text)
        val yrc = LyricsParser.parse("[1000,1600](1000,300,0) Go (1300,1300,0)home").lines.single()
        assertEquals(yrc.text, yrc.words.joinToString("") { it.text })
        assertEquals(0.5f, yrc.words.last().progressAt(1950L), 0.001f)
    }

    @Test fun onlySustainedWordsLiftAndReleaseAfterTheirOwnTiming() {
        val short = LyricWord("a", 900, 1200)
        val held = LyricWord("note", 1200, 2600)
        assertEquals(0f, short.emphasisAt(1100), 0f)
        assertEquals(0f, held.emphasisAt(1199), 0f)
        assertTrue(held.emphasisAt(1400) in 0.01f..0.99f)
        assertEquals(1f, held.emphasisAt(2100), 0.001f)
        assertTrue(held.emphasisAt(2700) < held.emphasisAt(2600))
        assertEquals(0f, held.emphasisAt(2900), 0f)
        assertEquals(0f, short.emphasisAt(2100), 0f)

        // Monotonic sung lift: rises smoothly during the word and stays elevated at 1f after completion
        assertEquals(0f, sungRiseAt(0f), 0f)
        val mid = sungRiseAt(0.4f)
        assertTrue(mid in 0.2f..0.8f)
        assertTrue(sungRiseAt(0.7f) > mid)
        assertEquals(1f, sungRiseAt(1f), 0f)
    }

    @Test fun automaticChineseTranslationRespectsScriptAndExplicitChoice() {
        val raw = """<tt><body><p begin='1s'>Bird<span role='x-translation' xml:lang='zh-Hant'>鳥</span><span role='x-translation' xml:lang='zh-Hans'>鸟</span></p></body></tt>"""
        assertTrue(TtmlLyrics.hasTimedParagraph(raw))
        assertTrue(TtmlLyrics.hasTranslationTrack(raw))
        val lyrics = LyricsParser.parse(raw)
        assertEquals("鸟", lyrics.withTranslation("auto", Locale.CHINA).lines.single().translation)
        assertEquals("鳥", lyrics.withTranslation("auto", Locale.TAIWAN).lines.single().translation)
        assertEquals("鳥", lyrics.withTranslation("zh-Hant", Locale.CHINA).lines.single().translation)
    }

    @Test fun ttmlAlignsLineStartToFirstWordAndSupportsOverlappingDuets() {
        val raw = """
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <body><div>
                <p begin="56.030" end="58.243" itunes:key="L16" ttm:agent="v2"><span begin="56.030" end="56.565">Woah-</span><span begin="56.565" end="57.024">oh-</span><span begin="57.024" end="57.450">oh-</span><span begin="57.450" end="57.773">oh-</span><span begin="57.773" end="58.243">oh!</span></p>
                <p begin="56.629" end="1:00.068" itunes:key="L17" ttm:agent="v1"><span begin="58.473" end="58.718">Keep</span> <span begin="58.718" end="1:00.068">movin'</span></p>
                <p begin="1:07.764" end="1:09.923" itunes:key="L22" ttm:agent="v2"><span begin="1:07.764" end="1:08.182">Woah-</span><span begin="1:08.182" end="1:09.923">oh!</span></p>
                <p begin="1:09.817" end="1:11.470" itunes:key="L23" ttm:agent="v1"><span begin="1:09.817" end="1:10.025">Jump</span> <span begin="1:10.025" end="1:11.470">high</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val parsed = LyricsParser.parse(raw)
        assertEquals(4, parsed.lines.size)

        // L17's <p begin="56.629"> is 1.84s earlier than its first word (58.473):
        // line.timeMs MUST align to 58_473 so L16 ("Woah-oh-oh-oh-oh!") finishes completely!
        assertEquals(56_030L, parsed.lines[0].timeMs)
        assertEquals(58_473L, parsed.lines[1].timeMs)
        assertEquals(0, parsed.activeIndexAt(57_800L))
        assertEquals(0, parsed.activeIndexAt(58_242L))
        assertEquals(1, parsed.activeIndexAt(58_473L))

        // L22 (1:07.764..1:09.923) and L23 (1:09.817..1:11.470) genuinely overlap by 106ms:
        // both lines report isSingingAt(1:09.860) == true so L22 finishes its last syllable & glow cleanly!
        assertTrue(parsed.lines[2].isSingingAt(69_860L))
        assertTrue(parsed.lines[3].isSingingAt(69_860L))
        assertFalse(parsed.lines[2].isSingingAt(70_250L))
    }

    @Test fun translationOffAlsoHidesSimpleBilingualLrcAndYrcKeepsParentheses() {
        val lyric = LyricsParser.parse("[00:01.00]Hello\n[00:01.00]Bonjour")
        assertEquals("Bonjour", lyric.lines.first().translation)
        assertNull(lyric.withTranslation("off", Locale.US).lines.first().translation)
        assertEquals("A(Yeah!)", LyricsParser.parse("[1000,1000](1000,1000,0)A(Yeah!)").lines.single().text)
    }

}
