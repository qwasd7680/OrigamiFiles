package com.origami.files.data.archive

import android.content.Context
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import dev.hatchzip.app.engine.Native
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal val ArchiveFormat.supportsInPlace: Boolean
    get() = container != Container.RAR && codec != Codec.LZ4 && codec != Codec.LZMA

internal fun createInPlaceExtractor(context: Context): InPlaceEngine = InPlaceExtractor(
    File(context.noBackupFilesDir, "archive-runs"),
    Environment.getExternalStorageDirectory(),
)

/** The Android bridge holds the actual file descriptor and journals cuts in app-private storage. */
internal class InPlaceExtractor(private val stateDir: File, private val primary: File) : InPlaceEngine {
    private val ready by lazy {
        try {
            response(Native.init(stateDir.absolutePath))
        } catch (e: LinkageError) {
            throw IOException(AppStrings.get(R.string.archive_engine_unavailable), e)
        }
    }

    override fun supports(source: ArchiveSource): Boolean =
        source.format?.supportsInPlace == true &&
            source.file.canonicalFile.toPath().startsWith(primary.canonicalFile.toPath())

    override fun paused(): List<PausedExtraction> {
        // A completed run leaves an empty runs/ directory. Normal extraction
        // needs no JNI in that case. Never ignore a possible recovery journal.
        val runsDir = File(stateDir, "runs")
        if (Files.notExists(runsDir.toPath(), NOFOLLOW_LINKS) || runsDir.list()?.isEmpty() == true) {
            return emptyList()
        }
        ready
        val runs = response(Native.listRuns()).getJSONArray("ok")
        return buildList {
            for (i in 0 until runs.length()) {
                val info = runs.getJSONObject(i)
                val id = info.getString("run")
                // A process death after the final commit may leave only a record.
                // Forget that record, never delete a path based on it.
                if (info.getBoolean("finished")) {
                    response(Native.finish(id))
                } else {
                    add(PausedExtraction(
                        id, File(info.getString("documentUri")), File(info.getString("outputDir")),
                        info.getLong("bytesFreed"), info.getLong("bytesDone"), info.getLong("bytesTotal"),
                    ))
                }
            }
        }
    }

    override fun plan(source: ArchiveSource, password: String, paused: PausedExtraction?): ExtractionPlan =
        withHandle(source) { handle ->
            if (paused == null) source.validateSplitEnd()
            val output = paused?.output ?: source.nextDestination()
            val info = response(Native.plan(handle, output.path, password, false)).getJSONObject("ok")
            check(!info.getBoolean("keptNotInPlace") && !info.getBoolean("keptForOtherVolume")) {
                AppStrings.get(R.string.archive_not_in_place)
            }
            check(output.absolutePath == info.getString("outputDir") && (!output.exists() || paused != null)) {
                AppStrings.get(R.string.err_dest_name_exists)
            }
            ExtractionPlan(
                source, output, info.getLong("needed"), info.getLong("normalNeeds"), info.getLong("free"),
                info.getInt("renamedCount"), info.getBoolean("archiveKeptWhole"), paused,
            )
        }

    /** Called on the transfer queue's I/O dispatcher. Never leave the native worker running
     * after its Kotlin job releases the local transfer slot. */
    override suspend fun extract(
        plan: ExtractionPlan,
        password: String,
        onProgress: (ExtractionProgress) -> Unit,
    ): List<String> {
        val ctx = currentCoroutineContext()
        val source = plan.source
        check(plan.fits) { AppStrings.get(R.string.archive_no_space) }
        source.verify()
        if (plan.paused == null) {
            check(Files.notExists(plan.output.toPath(), NOFOLLOW_LINKS)) { AppStrings.get(R.string.err_dest_name_exists) }
            source.validateSplitEnd()
            if (source.format?.container == Container.ZIP && (password.isEmpty() || !source.format.split)) {
                ArchiveReader(source.file, password.ifEmpty { null }) { ctx.ensureActive() }.verifyZip(plan.normal)
            }
        }
        ctx.ensureActive()
        return withHandle(source) { handle ->
            ctx.ensureActive()
            if (plan.paused == null) {
                check(Files.notExists(plan.output.toPath(), NOFOLLOW_LINKS)) { AppStrings.get(R.string.err_dest_name_exists) }
            }
            val run = response(Native.start(handle, plan.output.path, password, "", false)).getString("ok")
            // Cancellation requests a pause at the next safe batch boundary. Continue polling
            // even if it raced with the final commit so the finished run can still be closed.
            withContext(NonCancellable) {
                var stopping = false
                var info: JSONObject
                do {
                    if (!ctx.isActive && !stopping) {
                        response(Native.cancel(run))
                        stopping = true
                    }
                    info = response(Native.progress(run)).getJSONObject("ok")
                    onProgress(ExtractionProgress(
                        info.getLong("bytesDone"), info.getLong("bytesTotal"), info.getLong("bytesFreed"),
                    ))
                    if (info.getString("state") == "Running") delay(125)
                } while (info.getString("state") == "Running")
                when (info.getString("state")) {
                    "Finished" -> {
                        val removed = removeEmptiedVolumes(source, info)
                        response(Native.finish(run))
                        removed
                    }
                    "Paused" -> throw CancellationException("Extraction paused")
                    else -> fail(info.optJSONObject("error"))
                }
            }
        }
    }

    override fun restore(source: ArchiveSource, paused: PausedExtraction, password: String) {
        check(source.file == paused.file)
        withHandle(source) {
            val report = response(Native.restoreWith(paused.id, password)).getJSONObject("ok")
            check(report.getString("how") == "Rebuilt") { AppStrings.get(R.string.archive_restore_failed) }
        }
    }

    private inline fun <T> withHandle(source: ArchiveSource, action: (Long) -> T): T {
        ready
        check(supports(source)) { AppStrings.get(R.string.archive_not_in_place) }
        source.verify()
        val handle = openVolumes(source)
        try {
            return action(handle)
        } finally {
            Native.release(handle)
        }
    }

    private fun openVolumes(source: ArchiveSource): Long {
        val opened = mutableListOf<ParcelFileDescriptor>()
        try {
            val parts = JSONArray()
            for (volume in source.volumes) {
                val file = volume.file
                val parcel = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE)
                opened += parcel
                val held = Os.fstat(parcel.fileDescriptor)
                val path = Os.lstat(file.path)
                check(
                    OsConstants.S_ISREG(held.st_mode) && held.st_nlink == 1L &&
                        held.st_dev == path.st_dev && held.st_ino == path.st_ino && held.st_size == volume.size,
                ) { AppStrings.get(R.string.err_source_changed, file.name) }
                parts.put(JSONObject().put("fd", parcel.fd).put("uri", file.path).put("name", file.name))
            }
            source.verify()
            val first = source.file
            val result = if (opened.size == 1) {
                Native.open(opened.single().detachFd(), first.path, first.name, true)
            } else {
                val json = parts.toString()
                opened.forEach { it.detachFd() }
                Native.openSet(json, requireNotNull(first.parent), true)
            }
            return response(result).getJSONObject("ok").getLong("handle")
        } finally {
            opened.forEach { it.close() }
        }
    }

    // Keep zero-length volume names until the final commit. Their blocks are free
    // already, and their presence lets the same first volume reopen a paused set.
    private fun removeEmptiedVolumes(source: ArchiveSource, info: JSONObject): List<String> = buildList {
        val parts = info.getJSONArray("partsEmptied")
        val allowed = source.volumes.drop(1).associateBy { it.file.path }
        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            val file = allowed[part.getString("uri")]?.file ?: continue
            if (removeEmptied(file, part.getLong("inode"))) add(file.path)
        }
        if (info.getBoolean("archiveEmptied") && removeEmptied(source.file, info.getLong("archiveInode"))) {
            add(source.file.path)
        }
    }

    // The native descriptor remains open until finish(), so its inode cannot be recycled.
    private fun removeEmptied(file: File, inode: Long): Boolean = runCatching {
        val actual = Os.lstat(file.path)
        inode != 0L && actual.st_ino == inode && actual.st_size == 0L &&
            OsConstants.S_ISREG(actual.st_mode) && file.delete()
    }.getOrDefault(false)

    private fun response(json: String?): JSONObject {
        if (json.isNullOrEmpty()) throw IOException(AppStrings.get(R.string.archive_engine_unavailable))
        return JSONObject(json).also { it.optJSONObject("err")?.let(::fail) }
    }

    private fun fail(error: JSONObject?): Nothing {
        when (error?.optString("kind")) {
            "PasswordNeeded" -> throw ArchivePasswordRequired(false)
            "WrongPassword" -> throw ArchivePasswordRequired(true)
            "NotEnoughSpace" -> throw IOException(AppStrings.get(R.string.archive_no_space))
        }
        val id = when (error?.optJSONObject("detail")?.optString("code")) {
            "noSpace" -> R.string.archive_no_space
            "damaged" -> R.string.err_zip_checksum
            "refusedName" -> R.string.err_zip_invalid_path
            "caseClash" -> R.string.err_dest_name_exists
            "unsupported" -> R.string.archive_not_in_place
            "allExtracted" -> R.string.archive_finish_instead
            else -> null
        }
        throw IOException(id?.let { AppStrings.get(it) } ?: error?.optString("message")
            ?: AppStrings.get(R.string.common_unknown_error))
    }
}
