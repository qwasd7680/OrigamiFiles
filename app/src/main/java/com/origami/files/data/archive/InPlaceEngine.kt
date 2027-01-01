package com.origami.files.data.archive

import java.io.File

/** Only Full provides this engine. Ordinary extraction never depends on native code here. */
internal interface InPlaceEngine {
    fun supports(source: ArchiveSource): Boolean
    fun paused(): List<PausedExtraction>
    fun plan(source: ArchiveSource, password: String, paused: PausedExtraction?): ExtractionPlan
    suspend fun extract(
        plan: ExtractionPlan,
        password: String,
        onProgress: (ExtractionProgress) -> Unit,
    ): List<String>
    fun restore(source: ArchiveSource, paused: PausedExtraction, password: String)
}

internal data class PausedExtraction(
    val id: String,
    val file: File,
    val output: File,
    val freed: Long,
    val done: Long,
    val total: Long,
)

internal data class ExtractionPlan(
    val source: ArchiveSource,
    val output: File,
    val required: Long,
    val normal: Long,
    val free: Long,
    val renamed: Int,
    val whole: Boolean,
    val paused: PausedExtraction?,
) {
    val fits get() = required <= free
}

internal data class ExtractionProgress(val bytes: Long, val total: Long, val freed: Long)
