package com.origami.files.data

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class AppReleaseAsset(val name: String, val downloadUrl: String, val sizeBytes: Long)

data class AppReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val body: String,
    val htmlUrl: String,
    val publishedAt: String,
    val isPrerelease: Boolean,
    val apkAsset: AppReleaseAsset?,
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val currentVersion: String, val latestTag: String?, val checkedAtMs: Long) : AppUpdateState
    data class NoReleaseYet(val currentVersion: String, val checkedAtMs: Long) : AppUpdateState
    data class UpdateAvailable(val release: AppReleaseInfo) : AppUpdateState
    data class Downloading(
        val release: AppReleaseInfo,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : AppUpdateState
    data class ReadyToInstall(val release: AppReleaseInfo, val apkPath: String) : AppUpdateState
    data class Error(val message: String) : AppUpdateState
}

object AppVersionComparator {
    data class ParsedVersion(val coreParts: List<Int>, val prereleaseParts: List<String>)

    fun parseVersion(raw: String): ParsedVersion {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val core = cleaned.substringBefore('-')
            .split('.')
            .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
            .ifEmpty { listOf(0) }
        val pre = cleaned.substringAfter('-', "").split('.').filter { it.isNotBlank() }
        return ParsedVersion(core, pre)
    }

    fun compare(a: String, b: String): Int {
        val va = parseVersion(a)
        val vb = parseVersion(b)
        for (i in 0 until maxOf(va.coreParts.size, vb.coreParts.size)) {
            val cmp = va.coreParts.getOrElse(i) { 0 }.compareTo(vb.coreParts.getOrElse(i) { 0 })
            if (cmp != 0) return cmp
        }
        val aPre = va.prereleaseParts
        val bPre = vb.prereleaseParts
        if (aPre.isEmpty() || bPre.isEmpty()) {
            return if (aPre.isEmpty() && bPre.isEmpty()) 0 else if (aPre.isEmpty()) 1 else -1
        }
        for (i in 0 until maxOf(aPre.size, bPre.size)) {
            val ap = aPre.getOrNull(i) ?: return -1
            val bp = bPre.getOrNull(i) ?: return 1
            val aNum = ap.toLongOrNull()
            val bNum = bp.toLongOrNull()
            val cmp = when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1
                bNum != null -> 1
                else -> ap.lowercase().compareTo(bp.lowercase())
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    fun isNewer(remoteTag: String, currentVersion: String): Boolean = compare(remoteTag, currentVersion) > 0
}

internal object SimpleJson {
    private const val MAX_DEPTH = 64
    fun parse(input: String): Any? = Parser(input).parseValue(0)

    private class Parser(private val s: String) {
        private var pos = 0

        fun parseValue(depth: Int = 0): Any? {
            if (depth > MAX_DEPTH) throw IllegalArgumentException("JSON nesting exceeds maximum depth $MAX_DEPTH")
            skipWs()
            if (pos >= s.length) return null
            return when (val ch = s[pos]) {
                '{' -> parseObject(depth + 1)
                '[' -> parseArray(depth + 1)
                '"' -> parseString()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected JSON char '$ch' at $pos")
            }
        }

        private fun parseObject(depth: Int): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek() == '}') {
                pos++
                return map
            }
            while (pos < s.length) {
                skipWs()
                val key = parseString()
                skipWs()
                expect(':')
                map[key] = parseValue(depth)
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
            throw IllegalArgumentException("Unterminated JSON object")
        }

        private fun parseArray(depth: Int): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWs()
            if (peek() == ']') {
                pos++
                return list
            }
            while (pos < s.length) {
                list.add(parseValue(depth))
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
            throw IllegalArgumentException("Unterminated JSON array")
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < s.length) {
                when (val ch = s[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw IllegalArgumentException("Invalid unicode escape")
                                val hex = s.substring(pos, pos + 4)
                                if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                    throw IllegalArgumentException("Invalid unicode escape: \\u$hex")
                                }
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < s.length && s[pos].isDigit()) pos++
            var isDouble = false
            if (peek() == '.') {
                isDouble = true
                pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            if (peek() == 'e' || peek() == 'E') {
                isDouble = true
                pos++
                if (peek() == '+' || peek() == '-') pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            val tok = s.substring(start, pos)
            return if (isDouble) tok.toDouble() else tok.toLongOrNull() ?: tok.toDouble()
        }

        private fun literal(lit: String, value: Any?): Any? {
            if (!s.startsWith(lit, pos)) throw IllegalArgumentException("Expected '$lit' at $pos")
            pos += lit.length
            return value
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? = if (pos < s.length) s[pos] else null

        private fun expect(ch: Char) {
            if (peek() != ch) throw IllegalArgumentException("Expected '$ch' at $pos")
            pos++
        }
    }
}

class AppUpdateRepository(private val context: Context) {
    companion object {
        const val REPO_OWNER = "qwasd7680"
        const val REPO_NAME = "OrigamiFiles"
        const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
        const val RELEASES_URL = "$REPO_URL/releases"
        const val ISSUES_URL = "$REPO_URL/issues"
        const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
        const val RELEASES_LIST_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=5"

        private const val DOWNLOAD_BUFFER_SIZE = 16 * 1024
        private val UNIVERSAL_APK_REGEX = Regex("(^|[^a-z0-9])(universal|all)([^a-z0-9]|$)")
        private val EDITION_TOKEN = Regex("(^|[^a-z0-9])(full|lite)(?=[^a-z0-9]|$)", RegexOption.IGNORE_CASE)
        private val SAFE_NAME_REGEX = Regex("[^A-Za-z0-9._-]")

        fun parseReleaseObject(json: String, supportedAbis: List<String> = emptyList()): AppReleaseInfo? =
            (runCatching { SimpleJson.parse(json) as? Map<*, *> }.getOrNull())?.let { mapToRelease(it, supportedAbis) }

        fun parseReleaseList(json: String, supportedAbis: List<String> = emptyList()): List<AppReleaseInfo> =
            (runCatching { SimpleJson.parse(json) as? List<*> }.getOrNull())
                ?.mapNotNull { (it as? Map<*, *>)?.let { m -> mapToRelease(m, supportedAbis) } }
                .orEmpty()

        fun selectBestApkAsset(
            assets: List<AppReleaseAsset>,
            supportedAbis: List<String>,
            edition: String = BuildConfig.FLAVOR,
        ): AppReleaseAsset? {
            // Choose the edition before the ABI. Releases predating flavors are Full builds.
            val byEdition = assets
                .filter { it.name.endsWith(".apk", true) && !it.name.endsWith("-unsigned.apk", true) }
                .groupBy { EDITION_TOKEN.find(it.name)?.groupValues?.get(2)?.lowercase() }
            val apks = byEdition[edition] ?: if (edition == "full") byEdition[null].orEmpty() else return null
            for (abi in supportedAbis) {
                val pattern = Regex("(^|[^a-z0-9_])${Regex.escape(abi.lowercase())}([^a-z0-9_]|$)")
                apks.firstOrNull { pattern.containsMatchIn(it.name.lowercase()) }?.let { return it }
            }
            return apks.firstOrNull { UNIVERSAL_APK_REGEX.containsMatchIn(it.name.lowercase()) }
                ?: apks.firstOrNull {
                    val l = it.name.lowercase()
                    "arm64" !in l && "armeabi" !in l && "x86" !in l
                }
        }

        private fun mapToRelease(map: Map<*, *>, supportedAbis: List<String>): AppReleaseInfo? {
            if (map["draft"] as? Boolean == true) return null
            val tagName = (map["tag_name"] as? String).orEmpty().trim().ifEmpty { return null }
            val parsedAssets = (map["assets"] as? List<*>)?.mapNotNull { raw ->
                val a = raw as? Map<*, *> ?: return@mapNotNull null
                val name = (a["name"] as? String).orEmpty().trim()
                val url = (a["browser_download_url"] as? String).orEmpty().trim()
                if (name.isEmpty() || url.isEmpty()) null else AppReleaseAsset(name, url, (a["size"] as? Number)?.toLong() ?: 0L)
            }.orEmpty()
            return AppReleaseInfo(
                tagName = tagName,
                releaseName = (map["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: tagName,
                body = (map["body"] as? String).orEmpty().trim(),
                htmlUrl = (map["html_url"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: RELEASES_URL,
                publishedAt = (map["published_at"] as? String).orEmpty().trim(),
                isPrerelease = map["prerelease"] as? Boolean ?: false,
                apkAsset = selectBestApkAsset(parsedAssets, supportedAbis),
            )
        }
    }

    private val apiClient by lazy { httpClient(15_000L) }
    private val downloadClient by lazy { httpClient(30_000L) }

    private fun httpClient(readTimeoutMs: Long) = OkHttpClient.Builder()
        .connectTimeout(10_000L, TimeUnit.MILLISECONDS).readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .followRedirects(true).followSslRedirects(false).build()

    suspend fun checkLatestRelease(currentVersion: String): AppUpdateState = withContext(Dispatchers.IO) {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        try {
            val latest = fetchJson(LATEST_RELEASE_API, currentVersion)
            when (latest.first) {
                HttpURLConnection.HTTP_OK -> evaluateRelease(parseReleaseObject(latest.second, abis), currentVersion)
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    val list = fetchJson(RELEASES_LIST_API, currentVersion)
                    when (list.first) {
                        HttpURLConnection.HTTP_OK -> {
                            val newest = parseReleaseList(list.second, abis)
                                .maxWithOrNull { a, b -> AppVersionComparator.compare(a.tagName, b.tagName) }
                            evaluateRelease(newest, currentVersion)
                        }
                        HttpURLConnection.HTTP_NOT_FOUND -> AppUpdateState.NoReleaseYet(currentVersion, System.currentTimeMillis())
                        403, 429 -> AppUpdateState.Error(AppStrings.get(R.string.err_update_rate_limited))
                        else -> AppUpdateState.Error(AppStrings.get(R.string.err_update_check_http, list.first))
                    }
                }
                403, 429 -> AppUpdateState.Error(AppStrings.get(R.string.err_update_rate_limited))
                else -> AppUpdateState.Error(AppStrings.get(R.string.err_update_check_http, latest.first))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppUpdateState.Error(
                AppStrings.get(R.string.err_update_check_network, e.message ?: AppStrings.get(R.string.err_check_network)),
            )
        }
    }

    private fun evaluateRelease(release: AppReleaseInfo?, currentVersion: String): AppUpdateState = when {
        release == null -> AppUpdateState.NoReleaseYet(currentVersion, System.currentTimeMillis())
        AppVersionComparator.isNewer(release.tagName, currentVersion) -> AppUpdateState.UpdateAvailable(release)
        else -> AppUpdateState.UpToDate(currentVersion, release.tagName, System.currentTimeMillis())
    }

    suspend fun downloadApk(
        release: AppReleaseInfo,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit,
        isCancelled: () -> Boolean,
    ): Result<File> = withContext(Dispatchers.IO) {
        val asset = release.apkAsset
            ?: return@withContext Result.failure(IllegalStateException(AppStrings.get(R.string.err_update_no_apk)))
        val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeName = asset.name.replace(SAFE_NAME_REGEX, "_").ifBlank { "update.apk" }
        val targetFile = File(updateDir, safeName)
        val partFile = File(updateDir, "$safeName.part")
        val request = Request.Builder()
            .url(asset.downloadUrl)
            .header("User-Agent", "OrigamiFiles/update")
            .header("Accept", "application/octet-stream")
            .build()
        val call = downloadClient.newCall(request)
        val cancelHook = currentCoroutineContext().job.invokeOnCompletion { if (it != null) call.cancel() }
        val cancelMsg = AppStrings.get(R.string.err_download_cancelled)
        try {
            if (isCancelled()) {
                call.cancel()
                throw CancellationException(cancelMsg)
            }
            partFile.delete()
            call.execute().use { resp ->
                if (resp.code !in 200..299) {
                    return@withContext Result.failure(
                        IllegalStateException(AppStrings.get(R.string.err_update_download_http, resp.code)),
                    )
                }
                val body = resp.body ?: return@withContext Result.failure(
                    IllegalStateException(AppStrings.get(R.string.err_update_download_http, resp.code)),
                )
                val total = body.contentLength().takeIf { it > 0L } ?: asset.sizeBytes
                var downloaded = 0L
                var lastEmit = 0L
                val buf = ByteArray(DOWNLOAD_BUFFER_SIZE)
                body.byteStream().use { input ->
                    BufferedOutputStream(FileOutputStream(partFile), DOWNLOAD_BUFFER_SIZE).use { output ->
                        while (true) {
                            if (isCancelled() || call.isCanceled()) {
                                call.cancel()
                                throw CancellationException(cancelMsg)
                            }
                            val r = input.read(buf)
                            if (r == -1) break
                            if (isCancelled() || call.isCanceled()) {
                                call.cancel()
                                throw CancellationException(cancelMsg)
                            }
                            output.write(buf, 0, r)
                            downloaded += r
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 100L || (total > 0L && downloaded >= total)) {
                                lastEmit = now
                                val progress = if (total > 0L) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
                                onProgress(progress, downloaded, total)
                            }
                        }
                        output.flush()
                    }
                }
                if (isCancelled() || call.isCanceled()) throw CancellationException(cancelMsg)
                check(total <= 0L || downloaded == total) { AppStrings.get(R.string.err_file_size_mismatch, asset.name) }
                targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                onProgress(1f, downloaded, if (total > 0L) total else downloaded)
                Result.success(targetFile)
            }
        } catch (e: CancellationException) {
            partFile.delete()
            throw e
        } catch (e: Exception) {
            partFile.delete()
            if (isCancelled() || call.isCanceled()) throw CancellationException(cancelMsg)
            Result.failure(e)
        } finally {
            cancelHook.dispose()
        }
    }

    fun openUrl(url: String): Boolean = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    private suspend fun fetchJson(url: String, currentVersion: String): Pair<Int, String> {
        val call = apiClient.newCall(
            Request.Builder().url(url).header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28").header("User-Agent", "OrigamiFiles/$currentVersion").build(),
        )
        val hook = currentCoroutineContext().job.invokeOnCompletion { if (it != null) call.cancel() }
        return try {
            call.execute().use { it.code to it.body?.string().orEmpty() }
        } finally {
            hook.dispose()
        }
    }
}
