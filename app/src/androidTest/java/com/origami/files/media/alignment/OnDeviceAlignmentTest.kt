package com.origami.files.media.alignment

import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.data.LyricsParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class OnDeviceAlignmentTest {
    @Test fun nativeBridgeLoadsOnSupportedAbi() {
        assumeTrue(android.os.Process.is64Bit())
        assertTrue(LyricAlignNativeBridge.available)
        HeardSong(16_000, 2).use { song ->
            song.push(FloatArray(16_000), FloatArray(16_000), 16_000)
            assertEquals(1, song.finish().windows)
        }
    }

    @Test fun alignLocalFixture() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Supply -e nlaFixture <base name> to enable model inference", args.containsKey("nlaFixture"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = requireNotNull(args.getString("nlaFixture"))
        val extension = args.getString("nlaFormat", "wav")
        val audio = File(context.filesDir, "$name.$extension")
        val raw = File(context.filesDir, "$name.txt").readText()
        runBlocking {
            if (args.getString("nlaImport") == "true") {
                OnDeviceAlignment.importOffline(context) { File(context.filesDir, "nla-offline.zip").inputStream() }
            }
            val input = LyricsParser.parse(raw)
            val result = requireNotNull(OnDeviceAlignment.align(context, audio, input) {
                android.util.Log.i("NlaTest", "stage $it")
            })
            assertTrue(result.hasWordTiming)
            assertEquals(input.lines.map { it.text }, result.lines.map { it.text })
            assertTrue(result.lines.zipWithNext().all { (a, b) -> a.timeMs!! <= b.timeMs!! })
            val timed = result.lines.filter { it.hasWordTiming }
            timed.forEach { line ->
                assertEquals(line.text, line.words.joinToString("") { it.text })
                assertTrue(line.words.all { it.startMs >= 0 && it.endMs > it.startMs })
            }
            android.util.Log.i("NlaTest", "timed ${timed.size}/${result.lines.size}, onsets ${timed.map { it.timeMs }}")
            assertEquals(result, OnDeviceAlignment.align(context, audio, input) { error("Expected cache hit") })
        }
    }
}
