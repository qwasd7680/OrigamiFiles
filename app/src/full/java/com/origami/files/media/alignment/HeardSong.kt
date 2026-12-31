// Adapted from NeriPlayer (cwuom and contributors), GPL-3.0. See docs/lyric-alignment.md.
package com.origami.files.media.alignment

import java.io.IOException
import java.nio.FloatBuffer

internal class HeardSong(sampleRate: Int, private val listeners: Int) : PcmConsumer<HeardSong>, AutoCloseable {
    private var handle = LyricAlignNativeBridge.createSong(sampleRate)
    var windows = 0
        private set

    init {
        if (handle == 0L) throw IOException("Unsupported sample rate: $sampleRate")
    }

    override fun push(mid: FloatArray, side: FloatArray, count: Int) =
        check(LyricAlignNativeBridge.pushAudio(handle, mid, count)) { "audio was not accepted" }

    override fun finish(): HeardSong {
        windows = LyricAlignNativeBridge.finishAudio(handle, listeners)
        if (windows == 0) throw IOException("Decoder produced no audio")
        return this
    }

    fun readWindow(index: Int, target: FloatBuffer) =
        check(LyricAlignNativeBridge.readWindow(handle, index, target)) { "window $index is not available" }

    fun storeScores(listener: Int, index: Int, scores: FloatBuffer, layout: ScoreLayout) =
        check(LyricAlignNativeBridge.storeScores(handle, listener, index, scores, layout.symbols, layout.voiced)) {
            "scores of window $index were not accepted from model $listener"
        }

    fun align(plan: LyricAlignPlan): LyricAlignment? = likelierReading(read(plan), plan.cantonese?.let(::read))?.alignment

    private fun read(plan: LyricAlignPlan): LyricReading? {
        val times = IntArray(plan.unitEnds.size * 2)
        val confidence = FloatArray(plan.lineEnds.size)
        val trusted = BooleanArray(plan.lineEnds.size)
        val offset = LyricAlignNativeBridge.align(
            handle = handle,
            symbols = plan.symbols,
            unitEnds = plan.unitEnds,
            lineEnds = plan.lineEnds,
            asides = plan.asides,
            lineStartMs = plan.lineStartMs,
            times = times,
            confidence = confidence,
            trusted = trusted,
        )
        if (offset == LyricAlignNativeBridge.FAILED) return null
        return LyricReading(
            alignment = plan.toAlignment(
                times = times,
                trusted = trusted,
                offsetMs = offset.takeIf { it != LyricAlignNativeBridge.NO_OFFSET },
            ),
            confidence = confidence,
        )
    }

    override fun close() {
        LyricAlignNativeBridge.releaseSong(handle)
        handle = 0L
    }
}
