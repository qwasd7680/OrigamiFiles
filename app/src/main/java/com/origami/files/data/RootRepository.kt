package com.origami.files.data

import java.util.concurrent.TimeoutException
import java.util.concurrent.Executors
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
        private val FULL_TIME_FORMAT get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        private val SHORT_DATE_FORMAT get() = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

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
            directoryLinks: Set<String> = emptySet(),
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

                val isDir = perms.startsWith('d') || (isSymlink && displayName in directoryLinks)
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
        execSuText("id", 5).getOrNull()?.contains("uid=0") == true
    }

    private fun runSu(
        command: String,
        timeoutSec: Long,
        maxBytes: Int = 16 * 1024 * 1024,
        input: ByteArray? = null,
        timeoutMessage: Int = R.string.err_root_timeout,
        failureMessage: Int? = null,
    ): ByteArray {
        val workers = Executors.newFixedThreadPool(3)
        val process = ProcessBuilder("su", "-c", command).start()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSec)
        fun remaining() = (deadline - System.nanoTime()).coerceAtLeast(1L)
        try {
            val output = workers.submit<ByteArray> {
                process.inputStream.use { stream ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        if (count > maxBytes - out.size()) {
                            process.destroyForcibly()
                            error(AppStrings.get(R.string.err_preview_mem_limit, FileFormatters.formatBytes(maxBytes.toLong())))
                        }
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                }
            }
            val errors = workers.submit<String> {
                process.errorStream.bufferedReader().use { reader ->
                    val buf = CharArray(4096)
                    val message = StringBuilder()
                    while (true) {
                        val count = reader.read(buf)
                        if (count < 0) break
                        if (message.length < 8192) message.append(buf, 0, count)
                    }
                    message.toString()
                }
            }
            val writer = workers.submit { process.outputStream.use { if (input != null) it.write(input) } }
            if (!process.waitFor(remaining(), TimeUnit.NANOSECONDS)) throw TimeoutException()
            val result = output.get(remaining(), TimeUnit.NANOSECONDS)
            val stderr = errors.get(remaining(), TimeUnit.NANOSECONDS)
            check(process.exitValue() == 0) {
                stderr.ifBlank {
                    failureMessage?.let { AppStrings.get(it) }
                        ?: AppStrings.get(R.string.err_root_exit_code, process.exitValue())
                }
            }
            writer.get(remaining(), TimeUnit.NANOSECONDS)
            return result
        } catch (_: TimeoutException) {
            error(AppStrings.get(timeoutMessage))
        } finally {
            if (process.isAlive) process.destroyForcibly()
            workers.shutdownNow()
        }
    }

    private fun execSuText(command: String, timeoutSec: Long = 15): Result<String> =
        runCatching { runSu(command, timeoutSec).decodeToString() }

    suspend fun listDirectory(
        path: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
        smartNumericSort: Boolean = true,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        val quoted = shellQuote(path)
        val outResult = execSuText("ls -la --full-time $quoted 2>/dev/null || ls -la $quoted")
        outResult.mapCatching { out ->
            val initial = parseLsOutput(out, path, showHidden)
            val links = initial.filter { it.permissions?.startsWith('l') == true }
            val items = if (links.isEmpty()) initial else {
                val script = links.mapIndexed { index, link ->
                    "if [ -d ${shellQuote(link.path)} ]; then echo $index; fi"
                }.joinToString("\n")
                val dirs = execSuText(script).getOrThrow().lineSequence()
                    .mapNotNull { it.toIntOrNull()?.let(links::getOrNull)?.name }.toSet()
                parseLsOutput(out, path, showHidden, dirs)
            }
            FileSorter.sort(items, sortField, sortAscending, smartNumericSort).items
        }
    }

    suspend fun readFileBytes(
        path: String,
        maxBytes: Int = 64 * 1024 * 1024,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            runSu("cat ${shellQuote(path)}", 20, maxBytes,
                timeoutMessage = R.string.err_read_timeout, failureMessage = R.string.err_root_read_failed)
        }
    }

    suspend fun readTextFile(path: String, maxBytes: Int = 512 * 1024): Result<TextPreview> =
        withContext(Dispatchers.IO) {
            runCatching {
                runSu("head -c ${maxBytes + 1} ${shellQuote(path)}", 20, maxBytes + 1,
                    timeoutMessage = R.string.err_read_timeout, failureMessage = R.string.err_root_read_failed)
                    .inputStream().readTextPreview(maxBytes)
            }
        }

    suspend fun writeTextFile(path: String, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = content.toByteArray(Charsets.UTF_8)
            val q = shellQuote(path)
            // Keep the original file until stdin has been fully written and checked.
            val script = """
                set -e
                [ -f $q ] && [ ! -L $q ] || exit 1
                tmp=$(mktemp $q.origami.XXXXXX)
                trap 'rm -f "${'$'}tmp"' EXIT
                cp -p $q "${'$'}tmp"
                cat > "${'$'}tmp"
                [ "$(wc -c < "${'$'}tmp")" -eq ${bytes.size} ]
                mv -f "${'$'}tmp" $q
            """.trimIndent()
            runSu(script, 15, input = bytes, timeoutMessage = R.string.err_write_timeout, failureMessage = R.string.err_write_failed)
            Unit
        }
    }

    private fun isUnsafeRootPath(path: String): Boolean {
        if (path.isBlank() || !path.startsWith("/")) return true
        val norm = runCatching { java.nio.file.Paths.get(path).normalize().toString().replace('\\', '/') }
            .getOrNull() ?: return true
        return norm.isEmpty() || norm == "/"
    }

    suspend fun createFolder(parentPath: String, name: String): Result<Unit> = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (!validLeaf(clean)) return@withContext Result.failure(IllegalArgumentException("Invalid folder name"))
        val target = if (parentPath == "/") "/$clean" else "${parentPath.trimEnd('/')}/$clean"
        execSuText("mkdir ${shellQuote(target)}").map { }
    }

    suspend fun createTextFile(parentPath: String, name: String): Result<Unit> = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (!validLeaf(clean)) return@withContext Result.failure(IllegalArgumentException("Invalid file name"))
        val target = if (parentPath == "/") "/$clean" else "${parentPath.trimEnd('/')}/$clean"
        execSuText("[ ! -e ${shellQuote(target)} ] && [ ! -L ${shellQuote(target)} ] && (set -C; : > ${shellQuote(target)})").map { }
    }

    suspend fun rename(path: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        val clean = newName.trim()
        if (!validLeaf(clean) || isUnsafeRootPath(path)) return@withContext Result.failure(IllegalArgumentException("Invalid rename path"))
        val parent = path.substringBeforeLast('/').ifEmpty { "/" }
        val dest = if (parent == "/") "/$clean" else "$parent/$clean"
        execSuText("[ ! -e ${shellQuote(dest)} ] && [ ! -L ${shellQuote(dest)} ] && mv ${shellQuote(path)} ${shellQuote(dest)}").map { }
    }

    suspend fun exists(path: String): Boolean = withContext(Dispatchers.IO) {
        if (path.isBlank()) return@withContext false
        execSuText("[ -e ${shellQuote(path)} ] || [ -L ${shellQuote(path)} ]").isSuccess
    }

    suspend fun deletePaths(paths: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var count = 0
            for (p in paths) {
                if (isUnsafeRootPath(p)) continue
                val q = shellQuote(p)
                execSuText("rm -rf $q && [ ! -e $q ] && [ ! -L $q ]").getOrThrow()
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
                    if (isUnsafeRootPath(p)) {
                        append("echo FAIL:$idx\n")
                    } else {
                        val q = shellQuote(p)
                        append("rm -rf $q 2>/dev/null; if [ ! -e $q ] && [ ! -L $q ]; then echo OK:$idx; else echo FAIL:$idx; fi\n")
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
                val cmd = if (isMove) "mv" else "cp -RP"
                for (src in paths) {
                    val source = shellQuote(src)
                val destination = shellQuote(destDir)
                require(!java.io.File(destDir).toPath().normalize().startsWith(java.io.File(src).toPath().normalize()))
                    val target = shellQuote(java.io.File(destDir, java.io.File(src).name).path)
                    execSuText("""
                    from=$(realpath $source) || exit 1
                    dest=$(realpath $destination) || exit 1
                    case "${'$'}dest/" in "${'$'}from/"*) exit 1;; esac
                    [ ! -e $target ] && [ ! -L $target ] && $cmd $source $target
                """.trimIndent()).getOrThrow()
                }
            }
        }

    suspend fun chmod(path: String, mode: String): Result<Unit> = withContext(Dispatchers.IO) {
        execSuText("chmod ${shellQuote(mode)} ${shellQuote(path)}").map { }
    }
}
