package com.origami.files.media.alignment

import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.data.ChunkBlockCache
import com.origami.files.data.FileItem
import com.origami.files.data.LyricsParser
import com.origami.files.data.PipelinedChunkStream
import com.origami.files.data.PrebufferHeadCache
import com.origami.files.data.RemoteProtocol
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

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

    @Test fun decodesRemotePlaybackBlocksWithTrailingSkippedWavMetadata() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sampleRate = 16_000
        val sampleCount = sampleRate / 2 // 0.5s mono PCM16
        val pcmBytes = ByteArray(sampleCount * 2)
        val trailingList = ByteArray(256) { 0x20 }.apply {
            "LIST".toByteArray().copyInto(this, 0)
            ByteBuffer.wrap(this, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(248)
            "INFO".toByteArray().copyInto(this, 8)
        }
        val wav = ByteArrayOutputStream().apply {
            val riffSize = 4 + (8 + 16) + (8 + pcmBytes.size) + trailingList.size
            write("RIFF".toByteArray())
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(riffSize).array())
            write("WAVE".toByteArray())
            write("fmt ".toByteArray())
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(16).array())
            write(
                ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                    .putShort(1) // PCM
                    .putShort(1) // mono
                    .putInt(sampleRate)
                    .putInt(sampleRate * 2)
                    .putShort(2)
                    .putShort(16)
                    .array()
            )
            write("data".toByteArray())
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(pcmBytes.size).array())
            write(pcmBytes)
            write(trailingList)
        }.toByteArray()

        val playableEnd = wav.size - trailingList.size
        val item = FileItem(
            path = "webdav://nas-1/Music/sample.wav",
            name = "sample.wav",
            isDirectory = false,
            sizeBytes = wav.size.toLong(),
            lastModifiedMs = 1_700_000_000_000L,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.WEBDAV,
            remoteSource = "nas",
            smbConnectionId = "nas-1",
            smbRelativePath = "/Music/sample.wav",
        )
        val remote = RemoteAlignmentAudio(item, PrebufferHeadCache(2), ChunkBlockCache(4))
        remote.collecting = true
        // Simulate ExoPlayer WavExtractor reading header + data and never touching trailing LIST chunk.
        remote.capture!!.accept(0L, wav, 0, playableEnd)
        remote.ready = true
        remote.loadedToEnd = true

        val decodedSamples = remote.withAudio(context.cacheDir) { source, uri ->
            TrackAudioDecoder().decode(source, uri, { rate ->
                var total = 0
                object : PcmConsumer<Int> {
                    override fun push(mid: FloatArray, side: FloatArray, count: Int) {
                        total += count
                    }
                    override fun finish(): Int = total
                }
            }) { true }
        }
        assertEquals(sampleCount, decodedSamples)
    }

    @Test fun alignRemoteFixtureReusesPlaybackCacheAndHitsCacheOnReplay() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Supply -e nlaFixture <base name> to enable model inference", args.containsKey("nlaFixture"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = requireNotNull(args.getString("nlaFixture"))
        val extension = args.getString("nlaFormat", "wav")
        val audioBytes = File(context.filesDir, "$name.$extension").readBytes()
        val raw = File(context.filesDir, "$name.txt").readText()
        val input = LyricsParser.parse(raw)
        val item = FileItem(
            path = "smb://test-nas/Music/$name.$extension",
            name = "$name.$extension",
            isDirectory = false,
            sizeBytes = audioBytes.size.toLong(),
            lastModifiedMs = 1_700_000_000_000L,
            isRemoteSmb = true,
            remoteProtocol = RemoteProtocol.SMB,
            remoteSource = "test-nas",
            smbConnectionId = "test-nas",
            smbRelativePath = "/Music/$name.$extension",
        )
        val chunks = ChunkBlockCache(maxChunks = 64)
        val remote = RemoteAlignmentAudio(item, PrebufferHeadCache(2), chunks)
        val smbKey = "test-nas:Music/$name.$extension:${audioBytes.size}"
        runBlocking {
            val job = async {
                OnDeviceAlignment.alignRemote(context, remote, input) {
                    android.util.Log.i("NlaRemoteTest", "stage $it")
                }
            }
            delay(100)
            val block = PipelinedChunkStream.DEFAULT_CHUNK_SIZE
            var offset = 0
            while (offset < audioBytes.size) {
                val end = minOf(audioBytes.size, offset + block)
                chunks.put(smbKey, (offset / block).toLong(), audioBytes.copyOfRange(offset, end))
                offset = end
            }
            remote.ready = true
            val result = requireNotNull(job.await())
            assertTrue(result.hasWordTiming)
            // Replay with an empty cache must still hit AlignmentCache immediately without audio blocks.
            val replay = RemoteAlignmentAudio(item, PrebufferHeadCache(2), ChunkBlockCache(4))
            assertEquals(result, OnDeviceAlignment.alignRemote(context, replay, input) { error("Expected cache hit") })
        }
    }
}
