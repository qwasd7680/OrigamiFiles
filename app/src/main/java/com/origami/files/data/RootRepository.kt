package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Paths
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RootRepository {
    companion object {
        private val fullTimeFmt = ThreadLocal.withInitial {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        }
        private val shortDateFmt = ThreadLocal.withInitial {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        }
        private val ioPool: ExecutorService = Executors.newCachedThreadPool { r ->
            Thread(r, "root-su-io").apply { isDaemon = true }
        }

        private val FULL_TIME_REGEX = Regex("""^([bcdlps-][rwxstST-]{9}\+?)\s+\d+\s+\S+\s+\S+\s+(?:\d+,\s*)?(\d+)\s+(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2})(?:\.\d+)?\s+[+-]?\d{4}\s+(.+)$""")
        private val SHORT_DATE_REGEX = Regex("""^([bcdlps-][rwxstST-]{9}\+?)\s+\d+\s+\S+\s+\S+\s+(?:\d+,\s*)?(\d+)\s+(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2})\s+(.+)$""")
        private val POSIX_REGEX = Regex("""^([bcdlps-][rwxstST-]{9}\+?)\s+\d+\s+\S+\s+\S+\s+(?:\d+,\s*)?(\d+)\s+[A-Za-z]{3}\s+\d{1,2}\s+\S+\s+(.+)$""")

        fun shellQuote(arg: String): String = "'${arg.replace("'", "'\"'\"'")}'"

        private data class ParsedLs(
            val perms: String,
            val size: Long,
            val modifiedMs: Long,
            val rawName: String,
        )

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
                val m1 = FULL_TIME_REGEX.matchEntire(line)
                val m2 = if (m1 == null) SHORT_DATE_REGEX.matchEntire(line) else null
                val m3 = if (m1 == null && m2 == null) POSIX_REGEX.matchEntire(line) else null
                val parsed = when {
                    m1 != null -> ParsedLs(
                        perms = m1.groupValues[1],
                        size = m1.groupValues[2].toLongOrNull() ?: 0L,
                        modifiedMs = runCatching {
                            fullTimeFmt.get()?.parse(m1.groupValues[3])?.time ?: 0L
                        }.getOrDefault(0L),
                        rawName = m1.groupValues[4],
                    )
                    m2 != null -> ParsedLs(
                        perms = m2.groupValues[1],
                        size = m2.groupValues[2].toLongOrNull() ?: 0L,
                        modifiedMs = runCatching {
                            shortDateFmt.get()?.parse(m2.groupValues[3])?.time ?: 0L
                        }.getOrDefault(0L),
                        rawName = m2.groupValues[4],
                    )
                    m3 != null -> ParsedLs(
                        perms = m3.groupValues[1],
                        size = m3.groupValues[2].toLongOrNull() ?: 0L,
                        modifiedMs = 0L,
                        rawName = m3.groupValues[3],
                    )
                    else -> continue
                }
                val isSymlink = parsed.perms.startsWith('l')
                val displayName = if (isSymlink && parsed.rawName.contains(" -> ")) {
                    parsed.rawName.substringBefore(" -> ")
                } else {
                    parsed.rawName
                }
                val skip = displayName == "." ||
                    displayName == ".." ||
                    displayName.isEmpty() ||
                    (!showHidden && displayName.startsWith('.'))
                if (skip) continue
                val isDir = parsed.perms.startsWith('d') || (isSymlink && displayName in directoryLinks)
                val fullPath = if (cleanParent == "/") "/$displayName" else "$cleanParent/$displayName"
                result.add(
                    FileItem(
                        path = fullPath,
                        name = displayName,
                        isDirectory = isDir,
                        sizeBytes = if (isDir) 0L else parsed.size,
                        lastModifiedMs = parsed.modifiedMs,
                        category = FileCategory.fromFileName(displayName, isDir),
                        isRootProtected = true,
                        permissions = parsed.perms,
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
        redirectTo: File? = null,
    ): ByteArray {
        val process = ProcessBuilder("su", "-c", command).apply {
            if (redirectTo != null) redirectOutput(redirectTo)
        }.start()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSec)
        fun remaining() = (deadline - System.nanoTime()).coerceAtLeast(1L)
        val output = ioPool.submit<ByteArray> {
            process.inputStream.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val count = stream.read(buf)
                    if (count < 0) break
                    if (count > maxBytes - out.size()) {
                        process.destroyForcibly()
                        error(
                            AppStrings.get(
                                R.string.err_preview_mem_limit,
                                FileFormatters.formatBytes(maxBytes.toLong()),
                            ),
                        )
                    }
                    out.write(buf, 0, count)
                }
                out.toByteArray()
            }
        }
        val errors = ioPool.submit<String> {
            process.errorStream.bufferedReader().use { reader ->
                val buf = CharArray(4096)
                val msg = StringBuilder()
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    if (msg.length < 8192) msg.append(buf, 0, n)
                }
                msg.toString()
            }
        }
        val writer = ioPool.submit {
            process.outputStream.use { if (input != null) it.write(input) }
        }
        return try {
            if (!process.waitFor(remaining(), TimeUnit.NANOSECONDS)) throw TimeoutException()
            val result = output.get(remaining(), TimeUnit.NANOSECONDS)
            val stderr = errors.get(remaining(), TimeUnit.NANOSECONDS)
            check(process.exitValue() == 0) {
                stderr.ifBlank {
                    failureMessage?.let(AppStrings::get)
                        ?: AppStrings.get(R.string.err_root_exit_code, process.exitValue())
                }
            }
            writer.get(remaining(), TimeUnit.NANOSECONDS)
            result
        } catch (_: TimeoutException) {
            error(AppStrings.get(timeoutMessage))
        } finally {
            if (process.isAlive) process.destroyForcibly()
            output.cancel(true)
            errors.cancel(true)
            writer.cancel(true)
        }
    }

    private fun execSuText(command: String, timeoutSec: Long = 15): Result<String> =
        runCatching { runSu(command, timeoutSec).decodeToString() }

    private fun joinChild(parent: String, leaf: String) =
        if (parent == "/") "/$leaf" else "${parent.trimEnd('/')}/$leaf"

    private fun isUnsafeRootPath(path: String): Boolean {
        if (path.isBlank() || !path.startsWith("/")) return true
        val norm = runCatching {
            Paths.get(path).normalize().toString().replace('\\', '/')
        }.getOrNull() ?: return true
        return norm.isEmpty() || norm == "/"
    }

    suspend fun listDirectory(
        path: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
        smartNumericSort: Boolean = true,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        val q = shellQuote(path)
        execSuText("ls -la --full-time $q 2>/dev/null || ls -la $q").mapCatching { out ->
            val initial = parseLsOutput(out, path, showHidden)
            val links = initial.filter { it.permissions?.startsWith('l') == true }
            val items = if (links.isEmpty()) {
                initial
            } else {
                val script = links.mapIndexed { i, link ->
                    "if [ -d ${shellQuote(link.path)} ]; then echo $i; fi"
                }.joinToString("\n")
                val dirs = execSuText(script).getOrThrow().lineSequence()
                    .mapNotNull { it.toIntOrNull()?.let(links::getOrNull)?.name }
                    .toSet()
                parseLsOutput(out, path, showHidden, dirs)
            }
            FileSorter.sort(items, sortField, sortAscending, smartNumericSort).items
        }
    }

    /** APKs can be much larger than the in-memory preview limit. Only the app opens the cache file. */
    internal suspend fun stagePackage(path: String, destination: File) = withContext(Dispatchers.IO) {
        val quoted = shellQuote(path)
        runSu(
            command = "[ -f $quoted ] && cat $quoted",
            timeoutSec = 180,
            timeoutMessage = R.string.err_read_timeout,
            failureMessage = R.string.err_root_read_failed,
            redirectTo = destination,
        )
        Unit
    }

    suspend fun readFileBytes(path: String, maxBytes: Int = 64 * 1024 * 1024): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                runSu(
                    command = "cat ${shellQuote(path)}",
                    timeoutSec = 20,
                    maxBytes = maxBytes,
                    timeoutMessage = R.string.err_read_timeout,
                    failureMessage = R.string.err_root_read_failed,
                )
            }
        }

    suspend fun readTextFile(path: String, maxBytes: Int = 512 * 1024): Result<TextPreview> =
        withContext(Dispatchers.IO) {
            runCatching {
                runSu(
                    command = "head -c ${maxBytes + 1} ${shellQuote(path)}",
                    timeoutSec = 20,
                    maxBytes = maxBytes + 1,
                    timeoutMessage = R.string.err_read_timeout,
                    failureMessage = R.string.err_root_read_failed,
                ).inputStream().readTextPreview(maxBytes)
            }
        }

    suspend fun writeTextFile(path: String, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = content.toByteArray(Charsets.UTF_8)
                val q = shellQuote(path)
                val script =
                    "set -e\n" +
                        "[ -f $q ] && [ ! -L $q ] || exit 1\n" +
                        "tmp=\$(mktemp $q.origami.XXXXXX)\n" +
                        "trap 'rm -f \"\$tmp\"' EXIT\n" +
                        "cp -p $q \"\$tmp\"\n" +
                        "cat > \"\$tmp\"\n" +
                        "[ \"\$(wc -c < \"\$tmp\")\" -eq ${bytes.size} ]\n" +
                        "mv -f \"\$tmp\" $q"
                runSu(
                    command = script,
                    timeoutSec = 15,
                    input = bytes,
                    timeoutMessage = R.string.err_write_timeout,
                    failureMessage = R.string.err_write_failed,
                )
                Unit
            }
        }

    suspend fun createFolder(parentPath: String, name: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val clean = name.trim()
            if (!validLeaf(clean)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid folder name"))
            }
            execSuText("mkdir ${shellQuote(joinChild(parentPath, clean))}").map { }
        }

    suspend fun createTextFile(parentPath: String, name: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val clean = name.trim()
            if (!validLeaf(clean)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid file name"))
            }
            val t = shellQuote(joinChild(parentPath, clean))
            execSuText("[ ! -e $t ] && [ ! -L $t ] && (set -C; : > $t)").map { }
        }

    suspend fun rename(path: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        val clean = newName.trim()
        if (!validLeaf(clean) || isUnsafeRootPath(path)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid rename path"))
        }
        val d = shellQuote(joinChild(path.substringBeforeLast('/').ifEmpty { "/" }, clean))
        execSuText("[ ! -e $d ] && [ ! -L $d ] && mv ${shellQuote(path)} $d").map { }
    }

    suspend fun exists(path: String): Boolean = withContext(Dispatchers.IO) {
        path.isNotBlank() && execSuText("[ -e ${shellQuote(path)} ] || [ -L ${shellQuote(path)} ]").isSuccess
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
                paths.forEachIndexed { i, p ->
                    if (isUnsafeRootPath(p)) {
                        append("echo FAIL:$i\n")
                    } else {
                        val q = shellQuote(p)
                        append(
                            "rm -rf $q 2>/dev/null; " +
                                "if [ ! -e $q ] && [ ! -L $q ]; then echo OK:$i; else echo FAIL:$i; fi\n",
                        )
                    }
                }
            }
            val output = execSuText(script, 30).getOrNull()
                ?: return@withContext emptyList<String>() to paths
            val ok = output.lineSequence()
                .mapNotNull {
                    it.trim().takeIf { l -> l.startsWith("OK:") }?.removePrefix("OK:")?.toIntOrNull()
                }
                .toSet()
            paths.indices.filter { it in ok }.map(paths::get) to
                paths.indices.filter { it !in ok }.map(paths::get)
        }

    suspend fun copyOrMove(paths: List<String>, destDir: String, isMove: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cmd = if (isMove) "mv" else "cp -RP"
                for (src in paths) {
                    val source = shellQuote(src)
                    val destination = shellQuote(destDir)
                    require(!File(destDir).toPath().normalize().startsWith(File(src).toPath().normalize()))
                    val target = shellQuote(File(destDir, File(src).name).path)
                    val script =
                        "from=\$(realpath $source) || exit 1\n" +
                            "dest=\$(realpath $destination) || exit 1\n" +
                            "case \"\$dest/\" in \"\$from/\"*) exit 1;; esac\n" +
                            "[ ! -e $target ] && [ ! -L $target ] && $cmd $source $target"
                    execSuText(script).getOrThrow()
                }
            }
        }

    suspend fun chmod(path: String, mode: String): Result<Unit> = withContext(Dispatchers.IO) {
        execSuText("chmod ${shellQuote(mode)} ${shellQuote(path)}").map { }
    }
}
