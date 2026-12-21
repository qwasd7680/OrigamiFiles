package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

class RootRepository {

    companion object {
        private val FULL_TIME_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        private val SHORT_DATE_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

        // Matches Toybox/BusyBox `ls -la --full-time` lines:
        // drwxr-xr-x  2 root root   4096 2026-12-20 12:34:56.000000000 +0800 dirname
        // -rw-r--r--  1 u0_a1 u0_a1 1234 2026-12-20 12:34:56 +0800 file name.txt
        private val FULL_TIME_REGEX = Regex(
            """^([bcdlps-][rwxstST-]{9}\+?)\s+\d+\s+\S+\s+\S+\s+(?:\d+,\s*)?(\d+)\s+(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2})(?:\.\d+)?\s+[+-]?\d{4}\s+(.+)$""",
        )

        // Fallback for `ls -la` with `YYYY-MM-DD HH:MM filename`
        private val SHORT_DATE_REGEX = Regex(
            """^([bcdlps-][rwxstST-]{9}\+?)\s+\d+\s+\S+\s+\S+\s+(?:\d+,\s*)?(\d+)\s+(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2})\s+(.+)$""",
        )

        // Generic fallback for classic POSIX `Mon DD HH:MM` or `Mon DD YYYY`
        private val POSIX_REGEX = Regex(
            """^([bcdlps-][rwxstST-]{9}\+?)\s+\d+\s+\S+\s+\S+\s+(?:\d+,\s*)?(\d+)\s+[A-Za-z]{3}\s+\d{1,2}\s+\S+\s+(.+)$""",
        )

        fun shellQuote(arg: String): String = "'${arg.replace("'", "'\"'\"'")}'"

        fun parseLsOutput(
            output: String,
            parentPath: String,
            showHidden: Boolean,
        ): List<FileItem> {
            val cleanParent = parentPath.trimEnd('/').ifEmpty { "/" }
            val result = mutableListOf<FileItem>()
            for (rawLine in output.lineSequence()) {
                val line = rawLine.trimEnd('\r')
                if (line.isBlank() || line.startsWith("total ")) continue

                val perms: String
                val size: Long
                val modifiedMs: Long
                val rawName: String

                val m1 = FULL_TIME_REGEX.matchEntire(line)
                val m2 = if (m1 == null) SHORT_DATE_REGEX.matchEntire(line) else null
                val m3 = if (m1 == null && m2 == null) POSIX_REGEX.matchEntire(line) else null

                when {
                    m1 != null -> {
                        perms = m1.groupValues[1]
                        size = m1.groupValues[2].toLongOrNull() ?: 0L
                        modifiedMs = runCatching { FULL_TIME_FORMAT.parse(m1.groupValues[3])?.time ?: 0L }.getOrDefault(0L)
                        rawName = m1.groupValues[4]
                    }
                    m2 != null -> {
                        perms = m2.groupValues[1]
                        size = m2.groupValues[2].toLongOrNull() ?: 0L
                        modifiedMs = runCatching { SHORT_DATE_FORMAT.parse(m2.groupValues[3])?.time ?: 0L }.getOrDefault(0L)
                        rawName = m2.groupValues[4]
                    }
                    m3 != null -> {
                        perms = m3.groupValues[1]
                        size = m3.groupValues[2].toLongOrNull() ?: 0L
                        modifiedMs = 0L
                        rawName = m3.groupValues[3]
                    }
                    else -> continue
                }

                val isSymlink = perms.startsWith('l')
                val displayName = if (isSymlink && rawName.contains(" -> ")) {
                    rawName.substringBefore(" -> ")
                } else {
                    rawName
                }
                if (displayName == "." || displayName == ".." || displayName.isEmpty()) continue
                if (!showHidden && displayName.startsWith('.')) continue

                val isDir = perms.startsWith('d') || (isSymlink && !displayName.contains('.'))
                val fullPath = if (cleanParent == "/") "/$displayName" else "$cleanParent/$displayName"

                result.add(
                    FileItem(
                        path = fullPath,
                        name = displayName,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else size,
                        lastModifiedMs = modifiedMs,
                        category = FileCategory.fromFileName(displayName, isDir),
                        isRootProtected = true,
                        permissions = perms,
                    ),
                )
            }
            return result
        }
    }

    suspend fun checkRootAccess(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val process = ProcessBuilder("su", "-c", "id").start()
            val finished = process.waitFor(5, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return@runCatching false
            }
            val output = process.inputStream.bufferedReader().readText()
            process.exitValue() == 0 && output.contains("uid=0")
        }.getOrDefault(false)
    }

    private fun execSuText(command: String, timeoutSec: Long = 15): Result<String> = runCatching {
        val process = ProcessBuilder("su", "-c", command).start()
        val stdout = process.inputStream.bufferedReader().readText()
        val stderr = process.errorStream.bufferedReader().readText()
        val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            error(AppStrings.get(R.string.err_root_timeout))
        }
        if (process.exitValue() != 0 && stdout.isBlank()) {
            error(stderr.ifBlank { AppStrings.get(R.string.err_root_exit_code, process.exitValue()) })
        }
        stdout
    }

    suspend fun listDirectory(
        path: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
        smartNumericSort: Boolean = true,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        val quoted = shellQuote(path)
        val outResult = execSuText("ls -la --full-time $quoted 2>/dev/null || ls -la $quoted")
        outResult.map { out ->
            val items = parseLsOutput(out, path, showHidden)
            FileSorter.sort(items, sortField, sortAscending, smartNumericSort).items
        }
    }

    suspend fun readFileBytes(
        path: String,
        maxBytes: Int = 64 * 1024 * 1024,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val process = ProcessBuilder("su", "-c", "cat ${shellQuote(path)}").start()
            try {
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                process.inputStream.use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        if (out.size() + read > maxBytes) {
                            process.destroyForcibly()
                            error(AppStrings.get(R.string.err_preview_mem_limit, FileFormatters.formatBytes(maxBytes.toLong())))
                        }
                        out.write(buf, 0, read)
                    }
                }
                val finished = process.waitFor(20, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    error(AppStrings.get(R.string.err_read_timeout))
                }
                if (process.exitValue() != 0) {
                    val err = process.errorStream.bufferedReader().readText()
                    error(err.ifBlank { AppStrings.get(R.string.err_root_read_failed) })
                }
                out.toByteArray()
            } finally {
                runCatching { process.destroy() }
            }
        }
    }

    suspend fun readTextFile(
        path: String,
        maxBytes: Int = 512 * 1024,
    ): Result<TextPreview> = withContext(Dispatchers.IO) {
        readFileBytes(path, maxBytes).mapCatching { bytes ->
            bytes.inputStream().use { it.readTextPreview(maxBytes) }
        }
    }

    suspend fun writeTextFile(path: String, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val process = ProcessBuilder("su", "-c", "cat > ${shellQuote(path)}").start()
            process.outputStream.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val finished = process.waitFor(15, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                error(AppStrings.get(R.string.err_write_timeout))
            }
            if (process.exitValue() != 0) {
                error(process.errorStream.bufferedReader().readText().ifBlank { AppStrings.get(R.string.err_write_failed) })
            }
        }
    }

    suspend fun createFolder(parentPath: String, name: String): Result<Unit> = withContext(Dispatchers.IO) {
        val target = if (parentPath == "/") "/$name" else "${parentPath.trimEnd('/')}/$name"
        execSuText("mkdir -p ${shellQuote(target)}").map { }
    }

    suspend fun createTextFile(parentPath: String, name: String): Result<Unit> = withContext(Dispatchers.IO) {
        val target = if (parentPath == "/") "/$name" else "${parentPath.trimEnd('/')}/$name"
        execSuText("touch ${shellQuote(target)}").map { }
    }

    suspend fun rename(path: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        val parent = path.substringBeforeLast('/').ifEmpty { "/" }
        val dest = if (parent == "/") "/$newName" else "$parent/$newName"
        execSuText("[ ! -e ${shellQuote(dest)} ] && mv ${shellQuote(path)} ${shellQuote(dest)}").map { }
    }

    suspend fun exists(path: String): Boolean = withContext(Dispatchers.IO) {
        if (path.isBlank()) return@withContext false
        execSuText("[ -e ${shellQuote(path)} ]").isSuccess
    }

    suspend fun deletePaths(paths: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var count = 0
            for (p in paths) {
                if (p == "/" || p.isBlank()) continue
                val q = shellQuote(p)
                execSuText("rm -rf $q && [ ! -e $q ]").getOrThrow()
                count++
            }
            count
        }
    }

    suspend fun deletePathsIndividually(paths: List<String>): Pair<List<String>, List<String>> =
        withContext(Dispatchers.IO) {
            if (paths.isEmpty()) return@withContext emptyList<String>() to emptyList()
            val script = buildString {
                paths.forEachIndexed { idx, p ->
                    if (p == "/" || p.isBlank()) {
                        append("echo FAIL:$idx\n")
                    } else {
                        val q = shellQuote(p)
                        append("rm -rf $q 2>/dev/null; if [ ! -e $q ]; then echo OK:$idx; else echo FAIL:$idx; fi\n")
                    }
                }
            }
            val result = execSuText(script, timeoutSec = 30)
            if (result.isFailure) {
                return@withContext emptyList<String>() to paths
            }
            val output = result.getOrThrow()
            val okIndices = mutableSetOf<Int>()
            for (line in output.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("OK:")) {
                    trimmed.removePrefix("OK:").toIntOrNull()?.let { okIndices.add(it) }
                }
            }
            val deleted = mutableListOf<String>()
            val failed = mutableListOf<String>()
            paths.forEachIndexed { idx, p ->
                if (idx in okIndices) deleted.add(p) else failed.add(p)
            }
            deleted to failed
        }

    suspend fun copyOrMove(paths: List<String>, destDir: String, isMove: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cmd = if (isMove) "mv" else "cp -r"
                for (src in paths) {
                    requireOutside(java.io.File(src), java.io.File(destDir))
                    val target = shellQuote(java.io.File(destDir, java.io.File(src).name).path)
                    execSuText("[ ! -e $target ] && [ ! -L $target ] && $cmd ${shellQuote(src)} $target").getOrThrow()
                }
            }
        }

    suspend fun chmod(path: String, mode: String): Result<Unit> = withContext(Dispatchers.IO) {
        execSuText("chmod ${shellQuote(mode)} ${shellQuote(path)}").map { }
    }
}
