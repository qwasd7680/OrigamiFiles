package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RubyLyricsAlignerTest {

    @Test
    fun alignsMultiClauseNeteaseRomalrcExactPerKanjiAndKana() {
        val text = "君に乗っかる感じで悪いけど もしも君が良いのなら"
        val roma = "ki mi ni no kka ru ka n ji de wa ru i ke do mo shi mo ki mi ga yo i no na ra"
        val segs = RubyLyricsAligner.align(text, roma)
        assertNotNull(segs)
        val pairs = segs!!.map { it.text to it.ruby }
        assertEquals(
            listOf(
                "君" to "kimi",
                "に" to "ni",
                "乗" to "no",
                "っか" to "kka",
                "る" to "ru",
                "感" to "kan",
                "じ" to "ji",
                "で" to "de",
                "悪" to "waru",
                "い" to "i",
                "け" to "ke",
                "ど" to "do",
                " " to null,
                "も" to "mo",
                "し" to "shi",
                "も" to "mo",
                "君" to "kimi",
                "が" to "ga",
                "良" to "yo",
                "い" to "i",
                "の" to "no",
                "な" to "na",
                "ら" to "ra",
            ),
            pairs,
        )
        // Reconstructing text from segments must be lossless
        assertEquals(text, segs.joinToString("") { it.text })
    }

    @Test
    fun alignsBothMoraSpacedAndWordSpacedJapaneseRomaji() {
        val text = "重ねた手のひらから幼さが"
        val wordSpaced = "kasane ta tenohira kara osana sa ga"
        val moraSpaced = "ka sa ne ta te no hi ra ka ra o sa na sa ga"
        val expected = listOf(
            "重" to "kasa",
            "ね" to "ne",
            "た" to "ta",
            "手" to "te",
            "の" to "no",
            "ひ" to "hi",
            "ら" to "ra",
            "か" to "ka",
            "ら" to "ra",
            "幼" to "osana",
            "さ" to "sa",
            "が" to "ga",
        )
        assertEquals(expected, RubyLyricsAligner.align(text, wordSpaced)!!.map { it.text to it.ruby })
        assertEquals(expected, RubyLyricsAligner.align(text, moraSpaced)!!.map { it.text to it.ruby })
    }

    @Test
    fun alignsParallelPhrasesYoonAndParticles() {
        val segs1 = RubyLyricsAligner.align("抱えたいこと 叶えたいこと", "ka ka e ta i ko to ka na e ta i ko to")!!
        assertEquals("kaka", segs1.first { it.text == "抱" }.ruby)
        assertEquals("kana", segs1.first { it.text == "叶" }.ruby)

        val segs2 = RubyLyricsAligner.align("ひとりじゃ吐き出せそうにないから", "hi to ri ja ha ki da se so u ni na i ka ra")!!
        assertEquals("ja", segs2.first { it.text == "じゃ" }.ruby)
        assertEquals("ha", segs2.first { it.text == "吐" }.ruby)
        assertEquals("da", segs2.first { it.text == "出" }.ruby)

        val segs3 = RubyLyricsAligner.align("空へ夢を僕は描く", "so ra e yu me wo bo ku wa e ga ku")!!
        assertEquals("sora", segs3.first { it.text == "空" }.ruby)
        assertEquals("e", segs3.first { it.text == "へ" }.ruby)
        assertEquals("yume", segs3.first { it.text == "夢" }.ruby)
        assertEquals("wo", segs3.first { it.text == "を" }.ruby)
        assertEquals("boku", segs3.first { it.text == "僕" }.ruby)
        assertEquals("wa", segs3.first { it.text == "は" }.ruby)
        assertEquals("ega", segs3.first { it.text == "描" }.ruby)
    }

    @Test
    fun handlesMixedEnglishKatakanaAndInterKanjiSokuon() {
        val mixed = RubyLyricsAligner.align("君との SToRY を描こう", "ki mi to no SToRY wo e ga ko u")!!
        assertEquals("kimi", mixed.first { it.text == "君" }.ruby)
        assertNull(mixed.first { it.text == "SToRY" }.ruby)
        assertEquals("ega", mixed.first { it.text == "描" }.ruby)

        val sokuon = RubyLyricsAligner.align("真っ白な世界", "ma sshi ro na se ka i")!!
        assertEquals("masshiro", sokuon.first { it.text == "真っ白" }.ruby)
        assertEquals("na", sokuon.first { it.text == "な" }.ruby)
        assertEquals("sekai", sokuon.first { it.text == "世界" }.ruby)

        val katakana = RubyLyricsAligner.align("ストーリー", "su to o ri i")!!
        assertEquals("su", katakana[0].ruby)
        assertEquals("to", katakana[1].ruby)
        assertEquals("o", katakana[2].ruby)
        assertEquals("ri", katakana[3].ruby)
        assertEquals("i", katakana[4].ruby)
    }

    @Test
    fun supportsPinyinAndHangulAndRejectsMismatchedRomanization() {
        val zh = RubyLyricsAligner.align("你好世界", "ni hao shi jie")!!
        assertEquals(listOf("你" to "ni", "好" to "hao", "世" to "shi", "界" to "jie"), zh.map { it.text to it.ruby })

        val ko = RubyLyricsAligner.align("사랑해", "sa rang hae")!!
        assertEquals(listOf("사" to "sa", "랑" to "rang", "해" to "hae"), ko.map { it.text to it.ruby })

        // Pure English returns null (no ruby needed)
        assertNull(RubyLyricsAligner.align("What a good thing we lose", "what a good thing we lose"))
        // Badly mismatched romaji falls back safely to null instead of drifting
        assertNull(RubyLyricsAligner.align("君に乗っかる感じで悪いけど", "hello world completely wrong"))
        // Strict ruby alignment is enabled by default
        assertTrue(AppPreferences().strictRubyRomanization)
    }
}
