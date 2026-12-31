// Adapted from NeriPlayer (cwuom and contributors), GPL-3.0. See docs/lyric-alignment.md.
@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.origami.files.media.alignment

import android.media.AudioFormat
import android.media.MediaFormat
import androidx.media3.common.Format
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal interface PcmConsumer<out R> {
    fun push(mid: FloatArray, side: FloatArray, count: Int)
    fun finish(): R
}

internal class PcmSink<R>(declared: Format, private val open: (sampleRate: Int) -> PcmConsumer<R>) {
    private var channels = declared.channelCount.coerceAtLeast(1)
    private var sampleRate = declared.sampleRate
    private var encoding = declared.pcmEncoding.takeUnless { it == Format.NO_VALUE } ?: AudioFormat.ENCODING_PCM_16BIT
    private var consumer: PcmConsumer<R>? = null
    private val mid = FloatArray(4096)
    private var shorts = ShortArray(0)

    fun onFormat(format: MediaFormat) = update(
        format.integer(MediaFormat.KEY_SAMPLE_RATE, sampleRate),
        format.integer(MediaFormat.KEY_CHANNEL_COUNT, channels),
        format.integer(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT),
    )

    fun onPcm16(rate: Int, channelCount: Int) = update(rate, channelCount, AudioFormat.ENCODING_PCM_16BIT)

    private fun update(rate: Int, channelCount: Int, pcmEncoding: Int) {
        channels = channelCount.coerceAtLeast(1)
        encoding = pcmEncoding
        if (rate != sampleRate && consumer != null) throw IOException("Sample rate changed while analyzing")
        sampleRate = rate
    }

    fun accept(buffer: ByteBuffer) {
        val target = consumer ?: (
            if (sampleRate > 0) open(sampleRate) else throw IOException("Unknown sample rate")
        ).also { consumer = it }
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        var frames = buffer.remaining() / (bytesPerSample() * channels)
        while (frames > 0) {
            val count = minOf(frames, mid.size)
            if (encoding == AudioFormat.ENCODING_PCM_16BIT) splitShorts(buffer, count) else splitSamples(buffer, count)
            target.push(mid, EMPTY_SIDE, count)
            frames -= count
        }
    }

    fun finish(): R = consumer?.finish() ?: throw IOException("Decoder produced no audio")

    private fun splitShorts(buffer: ByteBuffer, count: Int) {
        val total = count * channels
        if (shorts.size < total) shorts = ShortArray(total)
        buffer.asShortBuffer().get(shorts, 0, total)
        buffer.position(buffer.position() + total * Short.SIZE_BYTES)
        val second = if (channels > 1) 1 else 0
        var pos = 0
        for (i in 0 until count) {
            mid[i] = (shorts[pos].toInt() + shorts[pos + second].toInt()) * HALF_SHORT
            pos += channels
        }
    }

    private fun splitSamples(buffer: ByteBuffer, count: Int) {
        val skipped = (channels - 2).coerceAtLeast(0) * bytesPerSample()
        for (i in 0 until count) {
            val left = buffer.nextSample()
            val right = if (channels > 1) buffer.nextSample() else left
            buffer.position(buffer.position() + skipped)
            mid[i] = (left + right) * 0.5f
        }
    }

    private fun bytesPerSample(): Int = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> 1
        AudioFormat.ENCODING_PCM_16BIT -> 2
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
        AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 4
        else -> throw IOException("Unsupported PCM encoding: $encoding")
    }

    private fun ByteBuffer.nextSample(): Float = when (encoding) {
        AudioFormat.ENCODING_PCM_FLOAT -> float
        AudioFormat.ENCODING_PCM_8BIT -> ((get().toInt() and 0xFF) - 128) / 128f
        AudioFormat.ENCODING_PCM_32BIT -> int / 2_147_483_648f
        else -> {
            val lo = get().toInt() and 0xFF
            val hi = get().toInt() and 0xFF
            ((get().toInt() shl 16) or (hi shl 8) or lo) / 8_388_608f
        }
    }

    private fun MediaFormat.integer(key: String, fallback: Int): Int = if (containsKey(key)) getInteger(key) else fallback

    private companion object {
        const val HALF_SHORT = 1f / 65_536f
        val EMPTY_SIDE = FloatArray(0)
    }
}
